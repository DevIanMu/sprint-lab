package com.sprint.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoTimestampValidatorTest {
    @Test
    fun videoFramesRequireStrictlyIncreasingTimestamps() {
        val clock = VideoTimestampValidator()
        clock.accept(0)
        clock.accept(17)

        assertThrows(IllegalArgumentException::class.java) { clock.accept(17) }
    }

    @Test
    fun rejectedTimestampDoesNotMoveClockBackward() {
        val clock = VideoTimestampValidator()
        clock.accept(17)

        assertThrows(IllegalArgumentException::class.java) { clock.accept(16) }
        clock.accept(18)

        assertThrows(IllegalArgumentException::class.java) { clock.accept(18) }
    }

    @Test
    fun microsecondConversionCanRejectDistinctVideoFrameTimes() {
        val clock = VideoTimestampValidator()

        clock.accept(frameTimestampMs(17_001))

        assertThrows(IllegalArgumentException::class.java) { clock.accept(frameTimestampMs(17_999)) }
        assertEquals(17, frameTimestampMs(17_999))
    }
}
