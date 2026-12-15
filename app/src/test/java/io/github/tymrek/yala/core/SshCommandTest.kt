// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SshCommandTest {
    @Test
    fun quotesUnsafeShellCharactersSafely() {
        assertEquals("weblog", SshCommand.shQuote("weblog"))
        assertEquals("-w", SshCommand.shQuote("-w"))
        assertEquals("'a b; rm -rf /'", SshCommand.shQuote("a b; rm -rf /"))
        assertEquals("'it'\\''s'", SshCommand.shQuote("it's"))
    }

    @Test
    fun appendsBacklogFlagOnlyForStreamingTabsWhenEnabled() {
        val streamTab = TabConfig("Web", "weblog -w", TabMode.STREAM, appendLinesFlag = true)
        assertEquals("weblog -w -n 200", SshCommand.buildExecCommand(streamTab, isFirstConnect = true))
        assertEquals("weblog -w -n 20", SshCommand.buildExecCommand(streamTab, isFirstConnect = false))

        val noFlagTab = streamTab.copy(appendLinesFlag = false)
        assertEquals("weblog -w", SshCommand.buildExecCommand(noFlagTab, isFirstConnect = true))

        val everyTab = TabConfig("Check", "attackcheck 10", TabMode.EVERY, intervalSecs = 60)
        assertEquals("attackcheck 10", SshCommand.buildExecCommand(everyTab, isFirstConnect = true))
    }
}
