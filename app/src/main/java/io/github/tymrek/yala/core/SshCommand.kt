// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.core

/**
 * Safe POSIX shell quoting and remote command assembly matching desktop YaLt's `sh_quote`
 * and `-n 200` / `-n 20` backlog flags.
 */
object SshCommand {
    fun shQuote(token: String): String {
        if (token.isNotEmpty() && token.all { c ->
                c.isLetterOrDigit() || c in "._/:@+=-"
            }
        ) {
            return token
        }
        return "'" + token.replace("'", "'\\''") + "'"
    }

    fun buildExecCommand(
        tab: TabConfig,
        isFirstConnect: Boolean = true,
        reconnectBacklog: Int = ReconnectDeduper.DEFAULT_RECONNECT_BACKLOG,
    ): String {
        val tokens = tab.commandTokens().toMutableList()
        if (tab.mode == TabMode.STREAM && tab.appendLinesFlag) {
            tokens.add("-n")
            tokens.add(
                if (isFirstConnect) {
                    ReconnectDeduper.DEFAULT_INITIAL_LINES.toString()
                } else {
                    reconnectBacklog.toString()
                }
            )
        }
        return tokens.joinToString(" ") { shQuote(it) }
    }
}
