// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore (AES-256-GCM) storage for SSH private keys, optional key
 * passphrases, pinned SSH host keys (`known_hosts`), and the active `yalt.toml` config.
 */
class SecureKeyStore(context: Context) {
    private val appContext = context.applicationContext
    private val storeDir = File(appContext.filesDir, "yala_vault").apply { mkdirs() }
    private val prefs = appContext.getSharedPreferences("yala_prefs", Context.MODE_PRIVATE)

    private val privateKeyFile = File(storeDir, "ssh_key.enc")
    private val passphraseFile = File(storeDir, "ssh_pass.enc")
    private val configFile = File(storeDir, "yalt.toml")
    private val knownHostsFile = File(storeDir, "known_hosts")

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun encryptToFile(file: File, plaintext: ByteArray) {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext)
        val out = ByteArray(1 + iv.size + ct.size)
        out[0] = iv.size.toByte()
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(ct, 0, out, 1 + iv.size, ct.size)
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeBytes(out)
        if (!tmp.renameTo(file)) {
            file.writeBytes(out)
            tmp.delete()
        }
    }

    private fun decryptFromFile(file: File): ByteArray? {
        if (!file.exists()) return null
        val raw = file.readBytes()
        if (raw.size < 14) return null
        val ivLen = raw[0].toInt() and 0xFF
        if (raw.size <= 1 + ivLen) return null
        val iv = raw.copyOfRange(1, 1 + ivLen)
        val ct = raw.copyOfRange(1 + ivLen, raw.size)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(ct)
    }

    fun savePrivateKey(keyBytes: ByteArray, passphrase: String?, label: String) {
        encryptToFile(privateKeyFile, keyBytes)
        savePassphrase(passphrase)
        prefs.edit().putString(PREF_KEY_LABEL, label).apply()
    }

    fun savePassphrase(passphrase: String?) {
        if (!passphrase.isNullOrEmpty()) {
            encryptToFile(passphraseFile, passphrase.toByteArray(Charsets.UTF_8))
        } else {
            passphraseFile.delete()
        }
    }

    fun loadPrivateKey(): ByteArray? = runCatching { decryptFromFile(privateKeyFile) }.getOrNull()

    fun loadPassphrase(): ByteArray? = runCatching { decryptFromFile(passphraseFile) }.getOrNull()

    fun hasPrivateKey(): Boolean = privateKeyFile.exists() && privateKeyFile.length() > 14

    fun privateKeyLabel(): String = prefs.getString(PREF_KEY_LABEL, "") ?: ""

    fun clearPrivateKey() {
        privateKeyFile.delete()
        passphraseFile.delete()
        prefs.edit().remove(PREF_KEY_LABEL).apply()
    }

    fun saveConfigToml(toml: String) {
        val tmp = File(configFile.parentFile, "${configFile.name}.tmp")
        tmp.writeText(toml, Charsets.UTF_8)
        if (!tmp.renameTo(configFile)) {
            configFile.writeText(toml, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun loadConfigToml(): String? =
        if (configFile.exists()) configFile.readText(Charsets.UTF_8) else null

    /**
     * Pinned SSH host keys stored as `hostPortKey keyType base64Key` (OpenSSH known_hosts format).
     */
    @Synchronized
    fun loadPinnedHostKeys(): Map<String, PinnedHostKey> {
        if (!knownHostsFile.exists()) return emptyMap()
        val out = linkedMapOf<String, PinnedHostKey>()
        for (line in knownHostsFile.readLines(Charsets.UTF_8)) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val parts = trimmed.split(Regex("\\s+"))
            if (parts.size >= 3) {
                val hostKey = parts[0]
                val type = parts[1]
                val b64 = parts[2]
                out[hostKey] = PinnedHostKey(
                    hostPortKey = hostKey,
                    keyType = type,
                    keyBase64 = b64,
                    sha256Fingerprint = sha256FingerprintFromBase64(b64),
                )
            }
        }
        return out
    }

    @Synchronized
    fun pinHostKey(hostPortKey: String, keyType: String, keyBytes: ByteArray) {
        val b64 = Base64.encodeToString(keyBytes, Base64.NO_WRAP)
        val current = loadPinnedHostKeys().toMutableMap()
        current[hostPortKey] = PinnedHostKey(
            hostPortKey = hostPortKey,
            keyType = keyType,
            keyBase64 = b64,
            sha256Fingerprint = sha256Fingerprint(keyBytes),
        )
        writeKnownHosts(current)
    }

    @Synchronized
    fun removePinnedHostKey(hostPortKey: String) {
        val current = loadPinnedHostKeys().toMutableMap()
        current.remove(hostPortKey)
        writeKnownHosts(current)
    }

    private fun writeKnownHosts(entries: Map<String, PinnedHostKey>) {
        val body = buildString {
            appendLine("# YaLa pinned SSH host keys (OpenSSH known_hosts format)")
            for ((_, v) in entries) {
                appendLine("${v.hostPortKey} ${v.keyType} ${v.keyBase64}")
            }
        }
        val tmp = File(knownHostsFile.parentFile, "${knownHostsFile.name}.tmp")
        tmp.writeText(body, Charsets.UTF_8)
        if (!tmp.renameTo(knownHostsFile)) {
            knownHostsFile.writeText(body, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun getFontSizeSp(): Float = prefs.getFloat(PREF_FONT_SIZE, 12.5f).coerceIn(9f, 22f)

    fun setFontSizeSp(sp: Float) {
        prefs.edit().putFloat(PREF_FONT_SIZE, sp.coerceIn(9f, 22f)).apply()
    }

    fun getWordWrap(): Boolean = prefs.getBoolean(PREF_WORD_WRAP, false)

    fun setWordWrap(wrap: Boolean) {
        prefs.edit().putBoolean(PREF_WORD_WRAP, wrap).apply()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "yala_vault_aes256_gcm_v1"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val PREF_KEY_LABEL = "ssh_key_label"
        private const val PREF_FONT_SIZE = "font_size_sp"
        private const val PREF_WORD_WRAP = "word_wrap"

        fun sha256Fingerprint(keyBytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(keyBytes)
            val b64 = Base64.encodeToString(digest, Base64.NO_WRAP or Base64.NO_PADDING)
            return "SHA256:$b64"
        }

        fun sha256FingerprintFromBase64(b64: String): String =
            runCatching { sha256Fingerprint(Base64.decode(b64, Base64.DEFAULT)) }
                .getOrDefault("SHA256:invalid")
    }
}

data class PinnedHostKey(
    val hostPortKey: String,
    val keyType: String,
    val keyBase64: String,
    val sha256Fingerprint: String,
)
