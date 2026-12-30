package com.sprint.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoTimingProbeTest {
    @Test
    fun `empty single and non increasing timestamps have no measured frame rate`() {
        assertNull(estimateMeasuredFrameRateFromTimestampsUs(emptyList()))
        assertNull(estimateMeasuredFrameRateFromTimestampsUs(listOf(0L)))
        assertNull(estimateMeasuredFrameRateFromTimestampsUs(listOf(10L, 10L, 9L)))
    }

    @Test
    fun `constant 30 and 60 fps timestamps are estimated from adjacent deltas`() {
        val fps30 = List(301) { it * 33_333L }
        val fps60 = List(301) { it * 16_667L }

        assertEquals(30.0003, requireNotNull(estimateMeasuredFrameRateFromTimestampsUs(fps30)), 0.0001)
        assertEquals(59.9988, requireNotNull(estimateMeasuredFrameRateFromTimestampsUs(fps60)), 0.0001)
    }

    @Test
    fun `alternating vivo VFR deltas produce average measured frame rate`() {
        val timestamps = mutableListOf(0L)
        repeat(120) { index ->
            timestamps += timestamps.last() + if (index % 2 == 0) 33_000L else 34_000L
        }

        assertEquals(29.850746, requireNotNull(estimateMeasuredFrameRateFromTimestampsUs(timestamps)), 0.000001)
    }

    @Test
    fun `single long pause is excluded from measured frame rate`() {
        val timestamps = listOf(0L, 33_333L, 66_666L, 166_666L, 199_999L, 233_332L, 266_665L)

        assertEquals(30.0003, requireNotNull(estimateMeasuredFrameRateFromTimestampsUs(timestamps)), 0.0001)
    }

    @Test
    fun `zero and negative deltas are ignored when positive samples remain`() {
        val measured = estimateMeasuredFrameRateFromTimestampsUs(listOf(0L, 33_333L, 33_333L, 20_000L, 53_333L))

        assertEquals(30.0003, requireNotNull(measured), 0.0001)
    }
}
