// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectDeduperTest {
    @Test
    fun deduplicatesOverlappingBacklogAndEmitsMarker() {
        val d = ReconnectDeduper(maxOverlap = 5)
        for (i in 1..5) {
            assertEquals(listOf(ReconnectEvent.Line("line $i")), d.push("line $i"))
        }

        d.startReconnect()
        // Reconnect backlog repeats lines 3, 4, 5 then emits new line 6
        assertEquals(emptyList<ReconnectEvent>(), d.push("line 3"))
        assertEquals(emptyList<ReconnectEvent>(), d.push("line 4"))
        assertEquals(
            listOf(ReconnectEvent.Marker),
            d.push("line 5"),
        )
        assertEquals(
            listOf(ReconnectEvent.Line("line 6")),
            d.push("line 6"),
        )
    }

    @Test
    fun handlesDisjointBacklogAfterLongOutage() {
        val d = ReconnectDeduper(maxOverlap = 3)
        d.push("old 1")
        d.push("old 2")

        d.startReconnect()
        assertEquals(
            listOf(ReconnectEvent.Marker, ReconnectEvent.Line("new 1")),
            d.push("new 1"),
        )
        assertEquals(
            listOf(ReconnectEvent.Line("new 2")),
            d.push("new 2"),
        )
    }

    @Test
    fun flushesPartialBacklogOnFinishBacklog() {
        val d = ReconnectDeduper(maxOverlap = 5)
        d.push("a")
        d.push("b")
        d.push("c")

        d.startReconnect()
        assertEquals(emptyList<ReconnectEvent>(), d.push("b"))
        // Stream quieted down before reaching "c"; finishBacklog emits marker + buffered "b"
        assertEquals(
            listOf(ReconnectEvent.Marker, ReconnectEvent.Line("b")),
            d.finishBacklog(),
        )
    }
}
