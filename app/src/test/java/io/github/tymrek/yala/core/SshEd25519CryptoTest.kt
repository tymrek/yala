// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.core

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SshEd25519CryptoTest {
    // Disposable test-only key generated via `ssh-keygen -t ed25519 -N "test-passphrase-123"`.
    private val encryptedOpenSshEd25519 = """
        -----BEGIN OPENSSH PRIVATE KEY-----
        b3BlbnNzaC1rZXktdjEAAAAACmFlczI1Ni1jdHIAAAAGYmNyeXB0AAAAGAAAABBxVtFQvc
        zsxh4QbqZafrfyAAAAEAAAAAEAAAAzAAAAC3NzaC1lZDI1NTE5AAAAINtw02kKtJYqeAUJ
        FKntfH24IQGKVOr1AqUcadLRaKxWAAAAoMD9KPb1QbWQdDN/OYTsTO1N824IrJHWDpIUls
        jq8X9M3MvwGXxPWC6WBIx3SapTFGWjivwn9iUU3Bv1SEzsXTFr7WydFz6V6qJu2JdPZhN9
        qL85WJhpt4u+eQxXd31nnZWPe9CsBKrQfQGJmKa2ud+ISfrJEot8tUZ0J6MSquNC0OINbV
        RGTrRJVntPAriy25pIHlCPWEIEUUvFkWY87cs=
        -----END OPENSSH PRIVATE KEY-----
    """.trimIndent() + "\n"

    @Test
    fun bouncyCastleEd25519DecryptsOpenSshKeyAndSigns() {
        JSch.setConfig("xdh", "com.jcraft.jsch.bc.XDH")
        JSch.setConfig("keypairgen.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
        JSch.setConfig("keypairgen_fromprivate.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
        JSch.setConfig("ssh-ed25519", "com.jcraft.jsch.bc.SignatureEd25519")
        JSch.setConfig("ssh-ed448", "com.jcraft.jsch.bc.SignatureEd448")
        JSch.setConfig("chacha20-poly1305@openssh.com", "com.jcraft.jsch.bc.ChaCha20Poly1305")

        val jsch = JSch()
        val loaded = KeyPair.load(jsch, encryptedOpenSshEd25519.toByteArray(Charsets.UTF_8), null)
        try {
            assertTrue("Expected encrypted Ed25519 key", loaded.isEncrypted)
            assertFalse("Wrong passphrase must fail", loaded.decrypt("wrong".toByteArray(Charsets.UTF_8)))
            assertTrue(
                "Correct passphrase must decrypt",
                loaded.decrypt("test-passphrase-123".toByteArray(Charsets.UTF_8)),
            )

            val sig = loaded.getSignature("hello-yala".toByteArray(Charsets.UTF_8), "ssh-ed25519")
            assertTrue("Expected non-empty Ed25519 signature", sig != null && sig.isNotEmpty())
        } finally {
            loaded.dispose()
        }
    }
}
