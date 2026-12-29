package com.sprint.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipPlaybackWindowTest {
    @Test
    fun `window start applies pre roll and clamps at zero and end applies post roll`() {
        val early = ClipPlaybackWindow(startUs = 300_000L, finishUs = 1_200_000L)
        assertEquals(0L, early.windowStartUs)
        assertEquals(2_000_000L, early.windowEndUs)

        val normal = ClipPlaybackWindow(startUs = 2_000_000L, finishUs = 3_126_000L)
        assertEquals(1_200_000L, normal.windowStartUs)
        assertEquals(3_926_000L, normal.windowEndUs)
        assertEquals(1_200L, normal.windowStartMs)
        assertEquals(3_926L, normal.windowEndMs)
    }

    @Test
    fun `position polling pauses once at window end and resumes after reset`() {
        val window = ClipPlaybackWindow(startUs = 2_000_000L, finishUs = 3_000_000L)
        assertEquals(ClipPlaybackAction.Continue, window.onPlaybackPosition(1_200L))
        assertEquals(ClipPlaybackAction.Continue, window.onPlaybackPosition(3_700L))
        assertEquals(ClipPlaybackAction.PauseAtWindowEnd, window.onPlaybackPosition(3_800L))
        assertEquals(ClipPlaybackAction.Continue, window.onPlaybackPosition(3_850L))

        window.resetForReplay()
        assertEquals(ClipPlaybackAction.Continue, window.onPlaybackPosition(1_200L))
        assertEquals(ClipPlaybackAction.PauseAtWindowEnd, window.onPlaybackPosition(3_800L))
    }

    @Test
    fun `window end is clamped to real media duration when provided`() {
        val window = ClipPlaybackWindow(startUs = 2_000_000L, finishUs = 3_500_000L)
        assertEquals(4_300L, window.clampedWindowEndMs(10_000L))
        assertEquals(3_600L, window.clampedWindowEndMs(3_600L))
    }
}
