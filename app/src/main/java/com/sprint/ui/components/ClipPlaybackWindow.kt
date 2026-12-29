package com.sprint.ui.components

enum class ClipPlaybackAction {
    Continue,
    PauseAtWindowEnd,
}

class ClipPlaybackWindow(
    val startUs: Long,
    val finishUs: Long,
    val preRollUs: Long = 800_000L,
    val postRollUs: Long = 800_000L,
) {
    private var pausedAtEnd = false

    val windowStartUs: Long = (startUs - preRollUs).coerceAtLeast(0L)
    val windowEndUs: Long = (finishUs + postRollUs).coerceAtLeast(windowStartUs + 1_000L)
    val windowStartMs: Long get() = windowStartUs / 1000L
    val windowEndMs: Long get() = windowEndUs / 1000L

    fun onPlaybackPosition(positionMs: Long, durationMs: Long? = null): ClipPlaybackAction {
        if (!pausedAtEnd && positionMs >= clampedWindowEndMs(durationMs)) {
            pausedAtEnd = true
            return ClipPlaybackAction.PauseAtWindowEnd
        }
        return ClipPlaybackAction.Continue
    }

    fun resetForReplay() {
        pausedAtEnd = false
    }

    fun clampedWindowEndMs(durationMs: Long?): Long {
        val raw = windowEndMs
        return if (durationMs != null && durationMs > 0L) minOf(raw, durationMs) else raw
    }
}
