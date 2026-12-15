// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class QrHostKey(
    val hostPortKey: String,
    val keyType: String,
    val keyBytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QrHostKey) return false
        return hostPortKey == other.hostPortKey &&
            keyType == other.keyType &&
            keyBytes.contentEquals(other.keyBytes)
    }

    override fun hashCode(): Int {
        var r = hostPortKey.hashCode()
        r = 31 * r + keyType.hashCode()
        r = 31 * r + keyBytes.contentHashCode()
        return r
    }
}

sealed interface QrImport {
    data class ConfigOnly(val config: YaltConfig) : QrImport
    data class KeyOnly(val keyBytes: ByteArray, val label: String) : QrImport
    data class Bundle(
        val config: YaltConfig?,
        val keyBytes: ByteArray?,
        val keyLabel: String,
        val hostKey: QrHostKey?,
    ) : QrImport
}

/**
 * Decodes QR payloads scanned by YaLa:
 * 1. Compressed all-in-one bundle: `yala://v1/<base64url(gzip(sectioned-text))>`
 * 2. Raw OpenSSH / PEM private key text
 * 3. Raw `yalt.toml` config text
 */
object QrPayload {
    const val BUNDLE_PREFIX = "yala://v1/"
    private const val BUNDLE_HEADER = "YALA-BUNDLE-V1"
    private const val MAX_UNCOMPRESSED_BYTES = 64 * 1024

    fun parse(rawInput: String): Result<QrImport> = runCatching {
        val text = rawInput.trim()
        if (text.isEmpty()) {
            throw IllegalArgumentException("Empty QR code")
        }

        if (text.startsWith(BUNDLE_PREFIX)) {
            return@runCatching parseBundle(text.removePrefix(BUNDLE_PREFIX))
        }

        if (looksLikePrivateKey(text)) {
            return@runCatching QrImport.KeyOnly(
                keyBytes = (text + "\n").toByteArray(Charsets.UTF_8),
                label = "qr_scanned_key",
            )
        }

        val cfg = YaltConfig.parseToml(text).getOrElse { err ->
            throw IllegalArgumentException(
                "Unrecognized QR payload (not a yala://v1/ bundle, SSH private key, or yalt.toml: ${err.message})"
            )
        }
        QrImport.ConfigOnly(cfg)
    }

    fun encodeBundle(
        toml: String? = null,
        privateKey: String? = null,
        keyLabel: String = "qr_bundle_key",
        hostKeyLine: String? = null,
    ): String {
        val body = buildString {
            appendLine(BUNDLE_HEADER)
            if (!toml.isNullOrBlank()) {
                appendLine("---TOML---")
                appendLine(toml.trim())
            }
            if (!privateKey.isNullOrBlank()) {
                appendLine("---KEY---")
                appendLine(privateKey.trim())
                appendLine("---KEY-LABEL---")
                appendLine(keyLabel.trim().ifEmpty { "qr_bundle_key" })
            }
            if (!hostKeyLine.isNullOrBlank()) {
                appendLine("---HOST-KEY---")
                appendLine(hostKeyLine.trim())
            }
            appendLine("---END---")
        }
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            gz.write(body.toByteArray(Charsets.UTF_8))
        }
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(baos.toByteArray())
        return BUNDLE_PREFIX + encoded
    }

    private fun parseBundle(b64Payload: String): QrImport.Bundle {
        val compressed = runCatching {
            Base64.getUrlDecoder().decode(b64Payload.trim())
        }.getOrElse {
            throw IllegalArgumentException("Invalid base64url in yala://v1/ bundle")
        }

        val decompressed = gunzipBounded(compressed, MAX_UNCOMPRESSED_BYTES)
        val lines = decompressed.toString(Charsets.UTF_8).replace("\r\n", "\n").split('\n')
        if (lines.firstOrNull()?.trim() != BUNDLE_HEADER) {
            throw IllegalArgumentException("Missing $BUNDLE_HEADER header")
        }

        val sections = mutableMapOf<String, StringBuilder>()
        var current: String? = null
        var sawEnd = false
        for (i in 1 until lines.size) {
            val line = lines[i]
            when (line.trim()) {
                "---TOML---" -> {
                    current = "TOML"
                    sections[current] = StringBuilder()
                }
                "---KEY---" -> {
                    current = "KEY"
                    sections[current] = StringBuilder()
                }
                "---KEY-LABEL---" -> {
                    current = "KEY-LABEL"
                    sections[current] = StringBuilder()
                }
                "---HOST-KEY---" -> {
                    current = "HOST-KEY"
                    sections[current] = StringBuilder()
                }
                "---END---" -> {
                    sawEnd = true
                    break
                }
                else -> {
                    current?.let { sec ->
                        val sb = sections[sec]!!
                        if (sb.isNotEmpty()) sb.append('\n')
                        sb.append(line)
                    }
                }
            }
        }
        if (!sawEnd) {
            throw IllegalArgumentException("Truncated bundle (missing ---END---)")
        }

        val tomlText = sections["TOML"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val config = tomlText?.let { YaltConfig.parseToml(it).getOrThrow() }

        val keyText = sections["KEY"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        if (keyText != null && !looksLikePrivateKey(keyText)) {
            throw IllegalArgumentException("Bundle ---KEY--- does not look like an OpenSSH/PEM private key")
        }
        val keyBytes = keyText?.let { (it + "\n").toByteArray(Charsets.UTF_8) }
        val keyLabel = sections["KEY-LABEL"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: "qr_bundle_key"

        val hostKeyText = sections["HOST-KEY"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val hostKey = hostKeyText?.let { parseHostKeyLine(it) }

        if (config == null && keyBytes == null && hostKey == null) {
            throw IllegalArgumentException("Bundle contains no config, key, or host key")
        }

        return QrImport.Bundle(
            config = config,
            keyBytes = keyBytes,
            keyLabel = keyLabel,
            hostKey = hostKey,
        )
    }

    private fun parseHostKeyLine(line: String): QrHostKey {
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size < 3) {
            throw IllegalArgumentException("Invalid ---HOST-KEY--- format (expected 'host keyType base64')")
        }
        val keyBytes = runCatching { Base64.getDecoder().decode(parts[2]) }.getOrElse {
            throw IllegalArgumentException("Invalid base64 in ---HOST-KEY---")
        }
        if (keyBytes.isEmpty()) {
            throw IllegalArgumentException("Empty host key in ---HOST-KEY---")
        }
        return QrHostKey(hostPortKey = parts[0], keyType = parts[1], keyBytes = keyBytes)
    }

    private fun gunzipBounded(compressed: ByteArray, maxBytes: Int): ByteArray {
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gz ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (true) {
                val n = gz.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) {
                    throw IllegalArgumentException("QR bundle exceeds maximum size ($maxBytes bytes)")
                }
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    private fun looksLikePrivateKey(text: String): Boolean =
        text.contains("-----BEGIN OPENSSH PRIVATE KEY-----") ||
            text.contains("-----BEGIN PRIVATE KEY-----") ||
            text.contains("-----BEGIN RSA PRIVATE KEY-----") ||
            text.contains("-----BEGIN EC PRIVATE KEY-----")
}
