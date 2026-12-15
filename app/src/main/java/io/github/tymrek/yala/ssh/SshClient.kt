// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.ssh

import android.util.Base64
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import io.github.tymrek.yala.core.SshEndpoint
import io.github.tymrek.yala.security.SecureKeyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.BufferedReader
import java.io.InputStreamReader
import java.security.Security
import java.util.Properties

data class HostKeyPrompt(
    val hostPortKey: String,
    val keyType: String,
    val sha256Fingerprint: String,
    val rawKey: ByteArray,
    val mismatchPreviousFingerprint: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HostKeyPrompt) return false
        return hostPortKey == other.hostPortKey &&
            keyType == other.keyType &&
            sha256Fingerprint == other.sha256Fingerprint &&
            mismatchPreviousFingerprint == other.mismatchPreviousFingerprint &&
            rawKey.contentEquals(other.rawKey)
    }

    override fun hashCode(): Int {
        var result = hostPortKey.hashCode()
        result = 31 * result + keyType.hashCode()
        result = 31 * result + sha256Fingerprint.hashCode()
        result = 31 * result + rawKey.contentHashCode()
        result = 31 * result + (mismatchPreviousFingerprint?.hashCode() ?: 0)
        return result
    }
}

class HostKeyVerificationException(val prompt: HostKeyPrompt) :
    Exception(
        if (prompt.mismatchPreviousFingerprint != null) {
            "HOST KEY CHANGED for ${prompt.hostPortKey} (${prompt.sha256Fingerprint})"
        } else {
            "Unknown host key for ${prompt.hostPortKey} (${prompt.sha256Fingerprint})"
        }
    )

/**
 * Manages a single multiplexed JSch SSH session shared across all streaming and polling tabs.
 *
 * Security properties matching desktop YaLt:
 * - Strict host key checking backed by pinned SHA-256 keys (never silently trusts unknown hosts)
 * - Public-key authentication only (`PreferredAuthentications=publickey`, no password prompts)
 * - No PTY allocated (`setPty(false)` == `ssh -T`)
 * - Modern Ed25519 / OpenSSH private key support via BouncyCastle provider + mwiede/jsch
 */
class SshSessionManager(
    private val keyStore: SecureKeyStore,
) {
    private val sessionMutex = Mutex()
    @Volatile
    private var session: Session? = null
    @Volatile
    private var sessionEndpoint: SshEndpoint? = null

    init {
        ensureCryptoProvider()
    }

    suspend fun ensureSession(endpoint: SshEndpoint): Session = sessionMutex.withLock {
        val current = session
        if (current != null && current.isConnected && sessionEndpoint == endpoint) {
            return current
        }
        disconnectLocked()

        val keyBytes = keyStore.loadPrivateKey()
            ?: throw IllegalStateException("No SSH private key imported (open Settings)")
        val passphrase = keyStore.loadPassphrase()

        withContext(Dispatchers.IO) {
            val jsch = JSch()
            // Validate key parsing & passphrase up front so missing/wrong passphrases report clearly
            // instead of silently failing public-key auth with a generic "USERAUTH fail".
            val kp = try {
                KeyPair.load(jsch, keyBytes, null)
            } catch (e: Exception) {
                throw IllegalStateException("Cannot parse SSH private key: ${e.message ?: "unsupported format"}")
            }
            try {
                if (kp.isEncrypted) {
                    if (passphrase == null || passphrase.isEmpty()) {
                        throw IllegalStateException("SSH key is passphrase-protected — enter passphrase in Settings")
                    }
                    if (!kp.decrypt(passphrase)) {
                        throw IllegalStateException("Incorrect SSH key passphrase — update passphrase in Settings")
                    }
                }
            } finally {
                kp.dispose()
            }
            jsch.addIdentity("yala-key", keyBytes, null, passphrase)

            var rejectedPrompt: HostKeyPrompt? = null
            val pinned = keyStore.loadPinnedHostKeys()

            jsch.hostKeyRepository = object : HostKeyRepository {
                override fun check(host: String, key: ByteArray): Int {
                    val lookup = pinned[endpoint.hostPortKey] ?: pinned[host]
                    val fp = SecureKeyStore.sha256Fingerprint(key)
                    val hk = HostKey(endpoint.hostPortKey, key)
                    if (lookup == null) {
                        rejectedPrompt = HostKeyPrompt(
                            hostPortKey = endpoint.hostPortKey,
                            keyType = hk.type,
                            sha256Fingerprint = fp,
                            rawKey = key.copyOf(),
                        )
                        return HostKeyRepository.NOT_INCLUDED
                    }
                    val expected = Base64.decode(lookup.keyBase64, Base64.DEFAULT)
                    return if (expected.contentEquals(key)) {
                        HostKeyRepository.OK
                    } else {
                        rejectedPrompt = HostKeyPrompt(
                            hostPortKey = endpoint.hostPortKey,
                            keyType = hk.type,
                            sha256Fingerprint = fp,
                            rawKey = key.copyOf(),
                            mismatchPreviousFingerprint = lookup.sha256Fingerprint,
                        )
                        HostKeyRepository.CHANGED
                    }
                }

                override fun add(hostkey: HostKey, ui: UserInfo?) {}
                override fun remove(host: String, type: String?) {}
                override fun remove(host: String, type: String?, key: ByteArray?) {}
                override fun getKnownHostsRepositoryID(): String = "yala-pinned-host-keys"
                override fun getHostKey(): Array<HostKey> = emptyArray()
                override fun getHostKey(host: String, type: String?): Array<HostKey> = emptyArray()
            }

            val s = jsch.getSession(endpoint.user, endpoint.host, endpoint.port)
            val config = Properties().apply {
                put("StrictHostKeyChecking", "yes")
                put("PreferredAuthentications", "publickey")
                put("MaxAuthTries", "2")
            }
            s.setConfig(config)
            s.serverAliveInterval = 15_000
            s.serverAliveCountMax = 3
            s.timeout = 20_000

            try {
                s.connect(15_000)
            } catch (e: Exception) {
                runCatching { s.disconnect() }
                rejectedPrompt?.let { throw HostKeyVerificationException(it) }
                throw e
            }

            session = s
            sessionEndpoint = endpoint
            s
        }
    }

    /**
     * Streams stdout lines from an SSH exec channel until EOF, cancellation, or transport drop.
     */
    suspend fun streamCommand(
        endpoint: SshEndpoint,
        command: String,
        onConnected: () -> Unit,
        onLine: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val s = ensureSession(endpoint)
        val ch = (s.openChannel("exec") as ChannelExec).apply {
            setPty(false)
            setCommand(command)
            setInputStream(null)
        }
        val stdout = ch.inputStream
        val stderr = ch.errStream
        try {
            ch.connect(15_000)
            onConnected()
            val reader = BufferedReader(InputStreamReader(stdout, Charsets.UTF_8))
            while (currentCoroutineContext().isActive) {
                val line = reader.readLine() ?: break
                onLine(line)
            }
            if (currentCoroutineContext().isActive && ch.exitStatus > 0) {
                val errText = stderr.bufferedReader(Charsets.UTF_8).readText().trim()
                if (errText.isNotEmpty()) {
                    throw IllegalStateException(errText.lineSequence().first().take(120))
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (!s.isConnected) invalidateSession(s)
            throw e
        } finally {
            runCatching { ch.disconnect() }
        }
    }

    /**
     * Runs a one-shot command over the multiplexed SSH session and returns all stdout lines.
     */
    suspend fun runOnce(endpoint: SshEndpoint, command: String): List<String> =
        withContext(Dispatchers.IO) {
            val s = ensureSession(endpoint)
            val ch = (s.openChannel("exec") as ChannelExec).apply {
                setPty(false)
                setCommand(command)
                setInputStream(null)
            }
            val stdout = ch.inputStream
            val stderr = ch.errStream
            try {
                ch.connect(15_000)
                val lines = stdout.bufferedReader(Charsets.UTF_8).readLines()
                val errText = stderr.bufferedReader(Charsets.UTF_8).readText().trim()
                if (lines.isEmpty() && errText.isNotEmpty() && ch.exitStatus != 0) {
                    throw IllegalStateException(errText.lineSequence().first().take(120))
                }
                lines
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (!s.isConnected) invalidateSession(s)
                throw e
            } finally {
                runCatching { ch.disconnect() }
            }
        }

    suspend fun disconnect() = sessionMutex.withLock {
        disconnectLocked()
    }

    private suspend fun invalidateSession(broken: Session) = sessionMutex.withLock {
        if (session === broken) {
            disconnectLocked()
        }
    }

    private fun disconnectLocked() {
        runCatching { session?.disconnect() }
        session = null
        sessionEndpoint = null
    }

    companion object {
        @Volatile
        private var cryptoReady = false

        private fun ensureCryptoProvider() {
            if (cryptoReady) return
            synchronized(this) {
                if (cryptoReady) return
                // Android ships a stripped BouncyCastle provider; replace/prepend full bcprov so
                // Ed25519 / X25519 / OpenSSH keys work reliably on API 26+.
                runCatching {
                    Security.removeProvider("BC")
                    Security.insertProviderAt(BouncyCastleProvider(), 1)
                }
                // Android D8 dexes JSch's Java 8 base classes (not META-INF/versions/15), where
                // jce.SignatureEd25519 / jce.KeyPairGenEdDSA are stubs that throw "requires Java15+".
                // Force JSch's bundled BouncyCastle implementations explicitly on Android.
                JSch.setConfig("xdh", "com.jcraft.jsch.bc.XDH")
                JSch.setConfig("keypairgen.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
                JSch.setConfig("keypairgen_fromprivate.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
                JSch.setConfig("ssh-ed25519", "com.jcraft.jsch.bc.SignatureEd25519")
                JSch.setConfig("ssh-ed448", "com.jcraft.jsch.bc.SignatureEd448")
                JSch.setConfig("chacha20-poly1305@openssh.com", "com.jcraft.jsch.bc.ChaCha20Poly1305")
                JSch.setConfig("scrypt", "com.jcraft.jsch.bc.SCrypt")
                JSch.setConfig("Argon2d", "com.jcraft.jsch.bc.Argon2")
                JSch.setConfig("Argon2i", "com.jcraft.jsch.bc.Argon2")
                JSch.setConfig("Argon2id", "com.jcraft.jsch.bc.Argon2")
                cryptoReady = true
            }
        }
    }
}
