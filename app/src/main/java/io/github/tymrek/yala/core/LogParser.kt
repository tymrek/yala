// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.core

import java.net.InetAddress

/**
 * Pure-JVM port of desktop YaLt's ANSI coloring, keyword highlighting, URL/IP extraction,
 * and `(should be 0)` alert-signature logic.
 */
object LogColors {
    const val BASE_DARK: Long = 0xFFD8DEE9L
    const val GRAY_DIM: Long = 0xFF7D7D7DL
    const val RED_ANSI: Long = 0xFFFF6E6EL
    const val RED_ALERT: Long = 0xFFFF5A5AL
    const val RED_BG: Long = 0xFF961E1EL
    const val GREEN: Long = 0xFF78DC78L
    const val YELLOW: Long = 0xFFF0C850L
    const val ORANGE: Long = 0xFFFFA53CL
    const val MAGENTA: Long = 0xFFDC82DCL
    const val CYAN: Long = 0xFF6EC8EBL
    const val WHITE: Long = 0xFFFFFFFFL
    const val LINK: Long = 0xFF79C0FFL
    const val TRANSPARENT: Long = 0x00000000L
}

data class StyledSpan(
    val text: String,
    val fgArgb: Long,
    val bgArgb: Long = LogColors.TRANSPARENT,
    val isUrl: Boolean = false,
)

object LogParser {
    private val ANSI_RE = Regex("\u001b\\[[0-9;]*[A-Za-z]")

    fun stripAnsi(s: String): String =
        if (!s.contains('\u001b')) s else ANSI_RE.replace(s, "")

    fun ansiColor(code: String): Long? = when (code) {
        "2", "90" -> LogColors.GRAY_DIM
        "31" -> LogColors.RED_ANSI
        "32" -> LogColors.GREEN
        "33" -> LogColors.YELLOW
        "35" -> LogColors.MAGENTA
        "36" -> LogColors.CYAN
        "97" -> LogColors.WHITE
        else -> null
    }

    /**
     * Parses vanityhost's `(should be 0)` status lines (e.g. `foo: 0  (should be 0)`).
     * Returns `true` when the counter is 0 (OK), `false` when > 0 (problem), `null` otherwise.
     */
    fun shouldBeZero(line: String): Boolean? {
        if (!line.contains("(should be 0)")) return null
        val afterColon = line.split(':', limit = 2).getOrNull(1) ?: return true
        val numToken = afterColon.trim().split(Regex("\\s+")).firstOrNull() ?: return true
        return (numToken.toLongOrNull() ?: 0L) == 0L
    }

    fun keywordColor(line: String, baseArgb: Long = LogColors.BASE_DARK): Long {
        shouldBeZero(line)?.let { ok ->
            return if (ok) LogColors.GREEN else LogColors.RED_ALERT
        }
        return when {
            line.contains("DEFCON 1") || line.contains("HONEY-OUT") -> LogColors.RED_ALERT
            line.contains("DEFCON 2") || line.contains("silent") || line.contains("failed") ->
                LogColors.ORANGE
            line.contains("DEFCON 3") -> LogColors.YELLOW
            line.contains("acknowledged") || line.contains("logging again") -> LogColors.GREEN
            line.startsWith("---") || line.startsWith("===") -> LogColors.CYAN
            else -> baseArgb
        }
    }

    /**
     * Returns true when a streaming line warrants a red tab alert on a background tab.
     */
    fun isStreamAlertLine(line: String): Boolean {
        val clean = stripAnsi(line)
        return clean.contains("DEFCON 1") ||
            clean.contains("DEFCON 2") ||
            clean.contains("HONEY-OUT") ||
            clean.contains("CANARY-OUT") ||
            shouldBeZero(clean) == false
    }

    fun problemSignature(lines: List<String>): String =
        lines
            .filter { shouldBeZero(it) == false }
            .joinToString("\n") { stripAnsi(it) }

    fun parseLineSpans(line: String, baseArgb: Long = LogColors.BASE_DARK): List<StyledSpan> {
        val rawSpans = if (!line.contains('\u001b')) {
            listOf(StyledSpan(line, keywordColor(line, baseArgb)))
        } else {
            val out = mutableListOf<StyledSpan>()
            var fg = baseArgb
            var bg = LogColors.TRANSPARENT
            var i = 0
            while (i < line.length) {
                val esc = line.indexOf("\u001b[", startIndex = i)
                if (esc < 0) {
                    out.add(StyledSpan(line.substring(i), fg, bg))
                    break
                }
                if (esc > i) {
                    out.add(StyledSpan(line.substring(i, esc), fg, bg))
                }
                val endM = line.indexOf('m', startIndex = esc + 2)
                if (endM < 0) {
                    break
                }
                val codes = line.substring(esc + 2, endM).split(';')
                for (code in codes) {
                    when (code) {
                        "", "0" -> {
                            fg = baseArgb
                            bg = LogColors.TRANSPARENT
                        }
                        "41" -> bg = LogColors.RED_BG
                        else -> ansiColor(code)?.let { fg = it }
                    }
                }
                i = endM + 1
            }
            out
        }

        // Overlay URL highlighting across the visible text while preserving ANSI colors elsewhere.
        val visibleText = rawSpans.joinToString("") { it.text }
        val urls = urlRanges(visibleText)
        if (urls.isEmpty()) return rawSpans

        val result = mutableListOf<StyledSpan>()
        var offset = 0
        for (span in rawSpans) {
            val sStart = offset
            val sEnd = offset + span.text.length
            offset = sEnd
            if (span.text.isEmpty()) continue

            val cuts = sortedSetOf(sStart, sEnd)
            for (u in urls) {
                if (u.first in (sStart + 1) until sEnd) cuts.add(u.first)
                val uExcl = u.last + 1
                if (uExcl in (sStart + 1) until sEnd) cuts.add(uExcl)
            }
            val pts = cuts.toList()
            for (k in 0 until pts.size - 1) {
                val a = pts[k]
                val b = pts[k + 1]
                val isUrl = urls.any { u -> u.first <= a && b <= u.last + 1 }
                result.add(
                    StyledSpan(
                        text = visibleText.substring(a, b),
                        fgArgb = if (isUrl) LogColors.LINK else span.fgArgb,
                        bgArgb = span.bgArgb,
                        isUrl = isUrl,
                    )
                )
            }
        }
        return result
    }

    fun urlRanges(text: String): List<IntRange> {
        val out = mutableListOf<IntRange>()
        var i = 0
        while (i < text.length) {
            val start = text.indexOf("http", startIndex = i)
            if (start < 0) break
            val rest = text.substring(start)
            if (!rest.startsWith("http://") && !rest.startsWith("https://")) {
                i = start + 4
                continue
            }
            var len = rest.indexOfFirst { c -> c.isWhitespace() || c in "\"'<>()[]{}`" }
            if (len < 0) len = rest.length
            var url = rest.substring(0, len)
            url = url.trimEnd { c -> c in ".,;:!?" }
            if (url.length > "https://".length) {
                out.add(start until (start + url.length))
            }
            i = start + maxOf(len, 1)
        }
        return out
    }

    fun findUrls(line: String): List<String> {
        val clean = stripAnsi(line)
        val out = LinkedHashSet<String>()
        for (r in urlRanges(clean)) {
            out.add(clean.substring(r))
        }
        return out.toList()
    }

    fun findIps(line: String): List<String> {
        val clean = stripAnsi(line)
        val out = LinkedHashSet<String>()
        val tokens = clean.split(Regex("[^0-9A-Fa-f.:]+"))
        for (raw in tokens) {
            val tok = raw.trim('.').trimEnd(':')
            if (tok.isEmpty()) continue
            val candidate = when {
                isValidIpLiteral(tok) -> tok
                tok.contains(':') -> {
                    val beforeLastColon = tok.substringBeforeLast(':')
                    if (isValidIpv4(beforeLastColon)) beforeLastColon else null
                }
                else -> null
            }
            if (candidate != null && candidate != "::") {
                out.add(candidate)
            }
        }
        return out.toList()
    }

    private fun isValidIpv4(s: String): Boolean {
        val parts = s.split('.')
        if (parts.size != 4) return false
        return parts.all { p ->
            if (p.isEmpty() || p.length > 3) return false
            if (p.length > 1 && p.startsWith('0')) return false
            val n = p.toIntOrNull() ?: return false
            n in 0..255
        }
    }

    private fun isValidIpv6(s: String): Boolean {
        if (!s.contains(':')) return false
        // Exclude HH:MM:SS timestamps (3 colon-separated 2-digit groups) and 6-group MACs.
        if (!s.contains("::")) {
            val groups = s.split(':')
            if (groups.size != 8) return false
            if (!groups.all { it.length in 1..4 && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }) {
                return false
            }
        } else {
            if (s.indexOf("::") != s.lastIndexOf("::")) return false
        }
        return runCatching {
            val addr = InetAddress.getByName("[$s]")
            addr.address.size == 16
        }.getOrDefault(false)
    }

    private fun isValidIpLiteral(s: String): Boolean = isValidIpv4(s) || isValidIpv6(s)
}
