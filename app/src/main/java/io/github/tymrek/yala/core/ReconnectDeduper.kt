// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.core

/**
 * Exact port of desktop YaLt's `ReconnectDeduper`.
 *
 * Keeps a rolling window of the last [maxOverlap] emitted lines. On reconnect, incoming backlog
 * lines are matched against the suffix of `recent` so overlapping lines aren't duplicated, then a
 * single [ReconnectEvent.Marker] is emitted before any genuinely new lines.
 */
sealed interface ReconnectEvent {
    data object Marker : ReconnectEvent
    data class Line(val text: String) : ReconnectEvent
}

class ReconnectDeduper(private val maxOverlap: Int = DEFAULT_RECONNECT_BACKLOG) {
    private val recent = ArrayDeque<String>()
    private var reconnecting: ReconnectState? = null

    private data class ReconnectState(
        val tail: List<String>,
        val buf: MutableList<String> = mutableListOf(),
        var bestMatch: Int = 0,
        var markerEmitted: Boolean = false,
    )

    val isReconnecting: Boolean
        get() = reconnecting != null

    private fun record(line: String) {
        if (maxOverlap <= 0) return
        if (recent.size == maxOverlap) {
            recent.removeFirst()
        }
        recent.addLast(line)
    }

    fun startReconnect() {
        reconnecting = ReconnectState(tail = recent.toList())
    }

    fun abortReconnect() {
        reconnecting = null
    }

    fun push(line: String): List<ReconnectEvent> {
        val st = reconnecting ?: run {
            record(line)
            return listOf(ReconnectEvent.Line(line))
        }
        reconnecting = null

        if (st.tail.isEmpty()) {
            val out = mutableListOf<ReconnectEvent>()
            if (!st.markerEmitted) out.add(ReconnectEvent.Marker)
            record(line)
            out.add(ReconnectEvent.Line(line))
            return out
        }

        st.buf.add(line)
        val blen = st.buf.size
        val tlen = st.tail.size

        var anyMatch = false
        var canExtend = false
        if (blen <= tlen) {
            val maxStart = tlen - blen
            for (s in 0..maxStart) {
                var eq = true
                for (k in 0 until blen) {
                    if (st.tail[s + k] != st.buf[k]) {
                        eq = false
                        break
                    }
                }
                if (eq) {
                    anyMatch = true
                    if (s == maxStart) {
                        st.bestMatch = blen
                    } else {
                        canExtend = true
                    }
                }
            }
        }

        if (anyMatch && canExtend) {
            reconnecting = st
            return emptyList()
        }

        return emitResolved(st)
    }

    fun finishBacklog(): List<ReconnectEvent> {
        val st = reconnecting ?: return emptyList()
        reconnecting = null
        return emitResolved(st)
    }

    private fun emitResolved(st: ReconnectState): List<ReconnectEvent> {
        val out = mutableListOf<ReconnectEvent>()
        if (!st.markerEmitted) {
            out.add(ReconnectEvent.Marker)
        }
        for (i in st.bestMatch until st.buf.size) {
            val l = st.buf[i]
            record(l)
            out.add(ReconnectEvent.Line(l))
        }
        return out
    }

    companion object {
        const val DEFAULT_INITIAL_LINES = 200
        const val DEFAULT_RECONNECT_BACKLOG = 20
        const val RECONNECTED_MARKER = "\u001b[90m--- reconnected ---\u001b[0m"
    }
}
