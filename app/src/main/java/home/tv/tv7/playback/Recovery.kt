package home.tv.tv7.playback

/** Backoff for reloading a failed or stalled stream; reset only after steady playback, not at the first frame. */
class Recovery(private val delaysMs: LongArray = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000)) {
    var failures: Int = 0
        private set

    fun nextDelayMs(): Long {
        val delay = delaysMs[failures.coerceAtMost(delaysMs.size - 1)]
        failures++
        return delay
    }

    fun reset() {
        failures = 0
    }

    companion object {
        /** A stream that fails right after its first frame would otherwise reload every few seconds with no message. */
        const val STEADY_PLAY_MS = 10_000L
        /** Buffering this long after playing reloads the stream. */
        const val STALL_MS = 12_000L
        /** Returning to a multicast group left in the last ~12 s takes up to ~9 s before the first datagram. */
        const val MULTICAST_FIRST_START_MS = 20_000L
        /** No multicast datagram for this long shows the IGMP hint; loading carries on. */
        const val NO_DATA_HINT_MS = 6_000L
    }
}
