// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.core

enum class TabMode {
    STREAM,
    EVERY,
}

data class TabConfig(
    val title: String,
    val command: String,
    val mode: TabMode = TabMode.STREAM,
    val intervalSecs: Int = 60,
    val appendLinesFlag: Boolean = true,
) {
    fun commandTokens(): List<String> =
        command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

    fun validate(index: Int): List<String> {
        val errors = mutableListOf<String>()
        if (title.isBlank()) errors.add("tabs[$index].title must not be empty")
        if (commandTokens().isEmpty()) errors.add("tabs[$index].command must not be empty")
        if (mode == TabMode.EVERY && intervalSecs < 1) {
            errors.add("tabs[$index].interval_secs must be >= 1")
        }
        return errors
    }
}

data class SshEndpoint(
    val user: String,
    val host: String,
    val port: Int,
) {
    val hostPortKey: String get() = if (port == 22) host else "[$host]:$port"
}

data class YaltConfig(
    val title: String = "YaLa",
    val sshHost: String = "viewer@198.51.100.10",
    val sshPort: Int = 22,
    val sshArgs: List<String> = emptyList(),
    val wgInterface: String = "wg0",
    val requireVpn: Boolean = true,
    val tabs: List<TabConfig> = defaultTabs(),
) {
    fun resolveEndpoint(): Result<SshEndpoint> {
        val raw = sshHost.trim()
        if (raw.isEmpty()) return Result.failure(IllegalArgumentException("ssh_host must not be empty"))
        val at = raw.indexOf('@')
        if (at <= 0 || at == raw.lastIndex) {
            return Result.failure(
                IllegalArgumentException("ssh_host must be in 'user@host' format (got '$raw')")
            )
        }
        val user = raw.substring(0, at)
        val hostPart = raw.substring(at + 1)

        var port = sshPort
        // Also honour `-p PORT` if imported from a desktop yalt.toml ssh_args list.
        val pIdx = sshArgs.indexOf("-p")
        if (pIdx >= 0 && pIdx + 1 < sshArgs.size) {
            sshArgs[pIdx + 1].toIntOrNull()?.let { port = it }
        }

        val (host, parsedPort) = if (hostPart.startsWith("[")) {
            val close = hostPart.indexOf(']')
            if (close < 0) {
                return Result.failure(IllegalArgumentException("unclosed IPv6 bracket in ssh_host"))
            }
            val h = hostPart.substring(1, close)
            val rest = hostPart.substring(close + 1)
            val p = if (rest.startsWith(":")) {
                rest.substring(1).toIntOrNull()
                    ?: return Result.failure(IllegalArgumentException("invalid port in ssh_host"))
            } else {
                port
            }
            h to p
        } else if (hostPart.count { it == ':' } == 1) {
            val colon = hostPart.indexOf(':')
            val h = hostPart.substring(0, colon)
            val p = hostPart.substring(colon + 1).toIntOrNull()
                ?: return Result.failure(IllegalArgumentException("invalid port in ssh_host"))
            h to p
        } else {
            hostPart to port
        }

        if (host.isBlank()) return Result.failure(IllegalArgumentException("empty hostname in ssh_host"))
        if (parsedPort !in 1..65535) {
            return Result.failure(IllegalArgumentException("SSH port out of range: $parsedPort"))
        }
        return Result.success(SshEndpoint(user = user, host = host, port = parsedPort))
    }

    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        resolveEndpoint().onFailure { errors.add(it.message ?: "invalid ssh_host") }
        if (tabs.isEmpty()) errors.add("at least one [[tabs]] entry is required")
        tabs.forEachIndexed { idx, tab -> errors.addAll(tab.validate(idx)) }
        return errors
    }

    fun toToml(): String = buildString {
        appendLine("# YaLa / YaLt configuration (compatible with desktop yalt.toml)")
        appendLine("title = ${tomlQuote(title)}")
        appendLine("ssh_host = ${tomlQuote(sshHost)}")
        if (sshPort != 22) {
            appendLine("ssh_port = $sshPort")
        }
        if (sshArgs.isNotEmpty()) {
            appendLine("ssh_args = [${sshArgs.joinToString(", ") { tomlQuote(it) }}]")
        }
        appendLine("wg_interface = ${tomlQuote(if (requireVpn) wgInterface.ifBlank { "wg0" } else "")}")
        appendLine()
        for (tab in tabs) {
            appendLine("[[tabs]]")
            appendLine("title = ${tomlQuote(tab.title)}")
            appendLine("command = ${tomlQuote(tab.command)}")
            appendLine("mode = ${tomlQuote(if (tab.mode == TabMode.STREAM) "stream" else "every")}")
            if (tab.mode == TabMode.EVERY) {
                appendLine("interval_secs = ${tab.intervalSecs}")
            }
            if (!tab.appendLinesFlag) {
                appendLine("append_lines_flag = false")
            }
            appendLine()
        }
    }

    companion object {
        fun defaultTabs(): List<TabConfig> = listOf(
            TabConfig("System", "journalctl -f", TabMode.STREAM),
            TabConfig("Auth", "journalctl -u ssh -f", TabMode.STREAM),
            TabConfig("Status", "uptime", TabMode.EVERY, intervalSecs = 60),
        )

        fun vanityhostPreset(sshHost: String = "viewer@198.51.100.10"): YaltConfig = YaltConfig(
            title = "YaLa · vanityhost",
            sshHost = sshHost,
            sshPort = 22,
            wgInterface = "wg0",
            requireVpn = true,
            tabs = listOf(
                TabConfig("Web · www", "weblog -w", TabMode.STREAM),
                TabConfig("Telescope · host", "scopelog", TabMode.STREAM),
                TabConfig("Honeypot · honey", "honeylog", TabMode.STREAM),
                TabConfig("defcon · logmon", "defconlog", TabMode.STREAM),
                TabConfig("Attack check", "attackcheck 10", TabMode.EVERY, intervalSecs = 60),
                TabConfig("DNS · ns", "dnscheck", TabMode.EVERY, intervalSecs = 300),
            ),
        )

        fun parseToml(text: String): Result<YaltConfig> = TomlConfigParser.parse(text)
    }
}

private fun tomlQuote(s: String): String = buildString {
    append('"')
    for (ch in s) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(ch)
        }
    }
    append('"')
}

/**
 * Lightweight, strict TOML parser tailored to desktop `yalt.toml` and YaLa configs.
 * Supports comments, quoted strings (basic & literal), integers, booleans, string arrays,
 * and `[[tabs]]` tables while rejecting unknown keys (matching YaLt's deny_unknown_fields).
 */
internal object TomlConfigParser {
    private val TOP_KEYS = setOf(
        "title",
        "ssh_host",
        "ssh_port",
        "ssh_args",
        "wg_interface",
        "wg_unit",
        "require_vpn",
        "heartbeat_remote",
        "heartbeat_key",
        "digest_file",
    )

    private val TAB_KEYS = setOf(
        "title",
        "command",
        "mode",
        "interval_secs",
        "append_lines_flag",
    )

    fun parse(raw: String): Result<YaltConfig> = runCatching {
        var title = "YaLa"
        var sshHost = "viewer@198.51.100.10"
        var sshPort = 22
        var sshArgs = emptyList<String>()
        var wgInterface = ""
        var requireVpnExplicit: Boolean? = null

        val tabs = mutableListOf<MutableMap<String, Any>>()
        var currentTab: MutableMap<String, Any>? = null

        val lines = raw.replace("\r\n", "\n").split('\n')
        var idx = 0
        while (idx < lines.size) {
            val lineNo = idx + 1
            val stripped = stripComment(lines[idx]).trim()
            idx++
            if (stripped.isEmpty()) continue

            if (stripped == "[[tabs]]") {
                val map = mutableMapOf<String, Any>()
                tabs.add(map)
                currentTab = map
                continue
            }
            if (stripped.startsWith("[")) {
                throw IllegalArgumentException("line $lineNo: unsupported TOML table '$stripped'")
            }

            val eq = stripped.indexOf('=')
            if (eq <= 0) {
                throw IllegalArgumentException("line $lineNo: expected key = value")
            }
            val key = stripped.substring(0, eq).trim()
            var valueText = stripped.substring(eq + 1).trim()

            // Allow multi-line arrays like ssh_args = [\n "-i", "..." \n]
            if (valueText.startsWith("[") && !arrayClosed(valueText)) {
                val sb = StringBuilder(valueText)
                while (idx < lines.size && !arrayClosed(sb.toString())) {
                    sb.append(' ').append(stripComment(lines[idx]).trim())
                    idx++
                }
                valueText = sb.toString().trim()
            }

            if (currentTab == null) {
                if (key !in TOP_KEYS) {
                    throw IllegalArgumentException("line $lineNo: unknown config key '$key'")
                }
                when (key) {
                    "title" -> title = parseString(valueText, lineNo)
                    "ssh_host" -> sshHost = parseString(valueText, lineNo)
                    "ssh_port" -> sshPort = parseInt(valueText, lineNo)
                    "ssh_args" -> sshArgs = parseStringArray(valueText, lineNo)
                    "wg_interface" -> wgInterface = parseString(valueText, lineNo)
                    "require_vpn" -> requireVpnExplicit = parseBool(valueText, lineNo)
                    // Accepted for desktop yalt.toml compatibility; unused on Android v1:
                    "wg_unit", "heartbeat_remote", "heartbeat_key", "digest_file" -> {
                        parseString(valueText, lineNo)
                    }
                }
            } else {
                if (key !in TAB_KEYS) {
                    throw IllegalArgumentException("line $lineNo: unknown [[tabs]] key '$key'")
                }
                when (key) {
                    "title" -> currentTab[key] = parseString(valueText, lineNo)
                    "command" -> currentTab[key] = parseString(valueText, lineNo)
                    "mode" -> currentTab[key] = parseString(valueText, lineNo)
                    "interval_secs" -> currentTab[key] = parseInt(valueText, lineNo)
                    "append_lines_flag" -> currentTab[key] = parseBool(valueText, lineNo)
                }
            }
        }

        val parsedTabs = if (tabs.isEmpty()) {
            YaltConfig.defaultTabs()
        } else {
            tabs.mapIndexed { i, m ->
                val tabTitle = m["title"] as? String
                    ?: throw IllegalArgumentException("tabs[$i]: missing required 'title'")
                val command = m["command"] as? String
                    ?: throw IllegalArgumentException("tabs[$i]: missing required 'command'")
                val modeStr = (m["mode"] as? String) ?: "stream"
                val mode = when (modeStr.lowercase()) {
                    "stream" -> TabMode.STREAM
                    "every" -> TabMode.EVERY
                    else -> throw IllegalArgumentException(
                        "tabs[$i]: mode must be 'stream' or 'every' (got '$modeStr')"
                    )
                }
                val interval = (m["interval_secs"] as? Int) ?: 60
                val appendLines = (m["append_lines_flag"] as? Boolean) ?: true
                TabConfig(
                    title = tabTitle,
                    command = command,
                    mode = mode,
                    intervalSecs = interval,
                    appendLinesFlag = appendLines,
                )
            }
        }

        val requireVpn = requireVpnExplicit ?: wgInterface.isNotBlank()
        val cfg = YaltConfig(
            title = title,
            sshHost = sshHost,
            sshPort = sshPort,
            sshArgs = sshArgs,
            wgInterface = wgInterface,
            requireVpn = requireVpn,
            tabs = parsedTabs,
        )
        val errs = cfg.validate()
        if (errs.isNotEmpty()) {
            throw IllegalArgumentException(errs.joinToString("; "))
        }
        cfg
    }

    private fun stripComment(line: String): String {
        var inDouble = false
        var inSingle = false
        var escaped = false
        for (i in line.indices) {
            val c = line[i]
            if (inDouble) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inDouble = false
                }
            } else if (inSingle) {
                if (c == '\'') inSingle = false
            } else {
                when (c) {
                    '"' -> inDouble = true
                    '\'' -> inSingle = true
                    '#' -> return line.substring(0, i)
                }
            }
        }
        return line
    }

    private fun arrayClosed(text: String): Boolean {
        var inDouble = false
        var inSingle = false
        var escaped = false
        var depth = 0
        for (c in text) {
            if (inDouble) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inDouble = false
            } else if (inSingle) {
                if (c == '\'') inSingle = false
            } else {
                when (c) {
                    '"' -> inDouble = true
                    '\'' -> inSingle = true
                    '[' -> depth++
                    ']' -> depth--
                }
            }
        }
        return depth <= 0
    }

    private fun parseString(raw: String, lineNo: Int): String {
        if (raw.length >= 2 && raw.startsWith("'") && raw.endsWith("'")) {
            return raw.substring(1, raw.length - 1)
        }
        if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            val sb = StringBuilder()
            var i = 1
            val end = raw.length - 1
            while (i < end) {
                val c = raw[i]
                if (c == '\\' && i + 1 < end) {
                    i++
                    when (val esc = raw[i]) {
                        '\\' -> sb.append('\\')
                        '"' -> sb.append('"')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        else -> throw IllegalArgumentException(
                            "line $lineNo: unsupported escape '\\$esc'"
                        )
                    }
                } else {
                    sb.append(c)
                }
                i++
            }
            return sb.toString()
        }
        throw IllegalArgumentException("line $lineNo: expected quoted string (got '$raw')")
    }

    private fun parseInt(raw: String, lineNo: Int): Int =
        raw.replace("_", "").toIntOrNull()
            ?: throw IllegalArgumentException("line $lineNo: expected integer (got '$raw')")

    private fun parseBool(raw: String, lineNo: Int): Boolean = when (raw) {
        "true" -> true
        "false" -> false
        else -> throw IllegalArgumentException("line $lineNo: expected boolean (got '$raw')")
    }

    private fun parseStringArray(raw: String, lineNo: Int): List<String> {
        if (!raw.startsWith("[") || !raw.endsWith("]")) {
            throw IllegalArgumentException("line $lineNo: expected string array")
        }
        val inner = raw.substring(1, raw.length - 1).trim()
        if (inner.isEmpty()) return emptyList()
        val items = mutableListOf<String>()
        var i = 0
        while (i < inner.length) {
            while (i < inner.length && (inner[i].isWhitespace() || inner[i] == ',')) i++
            if (i >= inner.length) break
            val quote = inner[i]
            if (quote != '"' && quote != '\'') {
                throw IllegalArgumentException("line $lineNo: array items must be quoted strings")
            }
            val start = i
            i++
            var escaped = false
            while (i < inner.length) {
                val c = inner[i]
                if (quote == '"' && escaped) {
                    escaped = false
                } else if (quote == '"' && c == '\\') {
                    escaped = true
                } else if (c == quote) {
                    i++
                    break
                }
                i++
            }
            items.add(parseString(inner.substring(start, i), lineNo))
        }
        return items
    }
}
