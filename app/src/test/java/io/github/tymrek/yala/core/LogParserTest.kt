// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogParserTest {
    @Test
    fun parsesShouldBeZeroAndProblemSignature() {
        assertEquals(true, LogParser.shouldBeZero("  HONEY-OUT packets:  0  (should be 0)"))
        assertEquals(false, LogParser.shouldBeZero("  HONEY-OUT packets:  3  (should be 0)"))
        assertNull(LogParser.shouldBeZero("  normal status line"))

        val lines = listOf(
            "\u001b[32m  ok count: 0 (should be 0)\u001b[0m",
            "\u001b[31m  ssh refused then accepted: 2 (should be 0)\u001b[0m",
        )
        assertEquals("  ssh refused then accepted: 2 (should be 0)", LogParser.problemSignature(lines))
    }

    @Test
    fun extractsUrlsAndIpsWithoutFalsePositives() {
        val line = "\u001b[36m2026-12-14T12:34:56Z\u001b[0m src=203.0.113.42:54321 " +
            "dst=2001:db8::1 mac=aa:bb:cc:dd:ee:ff see https://example.com/path?a=1."
        assertEquals(listOf("203.0.113.42", "2001:db8::1"), LogParser.findIps(line))
        assertEquals(listOf("https://example.com/path?a=1"), LogParser.findUrls(line))
    }

    @Test
    fun parsesAnsiSpansAndUrlOverlays() {
        val line = "\u001b[31mALERT\u001b[0m check https://example.com/runbook now"
        val spans = LogParser.parseLineSpans(line)
        assertEquals("ALERT", spans[0].text)
        assertEquals(LogColors.RED_ANSI, spans[0].fgArgb)
        val urlSpan = spans.first { it.isUrl }
        assertEquals("https://example.com/runbook", urlSpan.text)
        assertEquals(LogColors.LINK, urlSpan.fgArgb)
    }

    @Test
    fun detectsStreamAlertLines() {
        assertTrue(LogParser.isStreamAlertLine("2026-12-14 logmon defcon: DEFCON 2 honey-out"))
        assertTrue(LogParser.isStreamAlertLine("2026-12-14 host kernel: HONEY-OUT dst=1.2.3.4"))
        assertFalse(LogParser.isStreamAlertLine("2026-12-14 www caddy: GET / 200"))
    }
}
