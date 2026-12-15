// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class QrPayloadTest {
    private val fakeKey = """
        -----BEGIN OPENSSH PRIVATE KEY-----
        b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAAAMwAAAAtzc2gtZW
        QyNTUxOQAAACBfakekeybytesfakekeybytesfakekeybytesfakekeyby
        -----END OPENSSH PRIVATE KEY-----
    """.trimIndent()

    @Test
    fun parsesRawTomlQr() {
        val cfg = YaltConfig.vanityhostPreset("viewer@198.51.100.10")
        val parsed = QrPayload.parse(cfg.toToml()).getOrThrow()
        assertTrue(parsed is QrImport.ConfigOnly)
        val c = (parsed as QrImport.ConfigOnly).config
        assertEquals("viewer@198.51.100.10", c.sshHost)
        assertEquals(6, c.tabs.size)
    }

    @Test
    fun parsesRawOpenSshKeyQr() {
        val parsed = QrPayload.parse(fakeKey).getOrThrow()
        assertTrue(parsed is QrImport.KeyOnly)
        val k = parsed as QrImport.KeyOnly
        assertTrue(String(k.keyBytes, Charsets.UTF_8).startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
    }

    @Test
    fun roundTripsCompressedAllInOneBundle() {
        val cfg = YaltConfig.vanityhostPreset("viewer@198.51.100.10")
        val hostKeyBytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val hostKeyB64 = Base64.getEncoder().encodeToString(hostKeyBytes)

        val qr = QrPayload.encodeBundle(
            toml = cfg.toToml(),
            privateKey = fakeKey,
            keyLabel = "yala_phone_ed25519",
            hostKeyLine = "198.51.100.10 ssh-ed25519 $hostKeyB64",
        )
        assertTrue(qr.startsWith(QrPayload.BUNDLE_PREFIX))
        // Compact enough for a single easy-to-scan QR code
        assertTrue("Bundle QR should be compact (got ${qr.length})", qr.length < 1200)

        val parsed = QrPayload.parse(qr).getOrThrow() as QrImport.Bundle
        assertNotNull(parsed.config)
        assertEquals(6, parsed.config!!.tabs.size)
        assertEquals("yala_phone_ed25519", parsed.keyLabel)
        assertNotNull(parsed.keyBytes)
        assertNotNull(parsed.hostKey)
        assertEquals("198.51.100.10", parsed.hostKey!!.hostPortKey)
        assertEquals("ssh-ed25519", parsed.hostKey!!.keyType)
        assertArrayEquals(hostKeyBytes, parsed.hostKey!!.keyBytes)
    }

    @Test
    fun rejectsGarbagePayload() {
        assertTrue(QrPayload.parse("https://example.com/not-yala").isFailure)
        assertTrue(QrPayload.parse("yala://v1/!!!invalid!!!").isFailure)
    }
}
