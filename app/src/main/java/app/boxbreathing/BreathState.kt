package app.boxbreathing

/** What is happening right now. Shared by the service, the app screen and the widget. */
data class BreathState(
    val running: Boolean = false,
    /** PHASE_IDLE, PHASE_READY, 0..3 (in, hold, out, hold), or PHASE_DONE */
    val phase: Int = PHASE_IDLE,
    /** elapsedRealtime when this phase began */
    val phaseStart: Long = 0L,
    val phaseMs: Long = 0L,
    val secondsLeft: Int = 0,
    /** 1-based round number while running; rounds completed when done */
    val round: Int = 0,
    /** 0 means no limit */
    val totalRounds: Int = 0,
    val lastRounds: Int = 0,
) {
    companion object {
        const val PHASE_IDLE = -2
        const val PHASE_READY = -1
        const val PHASE_DONE = 4

        val LABELS = arrayOf("Breathe in", "Hold", "Breathe out", "Hold")

        // in, hold (full), out, hold (empty)
        val COLORS = intArrayOf(
            0xFF7CC0FF.toInt(),
            0xFFB7A6FF.toInt(),
            0xFF6FDCAE.toInt(),
            0xFFB7A6FF.toInt(),
        )
        const val ACCENT = 0xFF7CC0FF.toInt()
    }
}
