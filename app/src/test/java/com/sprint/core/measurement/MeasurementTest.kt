package com.sprint.core.measurement

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MeasurementTest {
    private val gate = Gate(Point(100f, 200f), Point(100f, 0f))

    @Test
    fun `crossing uses real timestamps`() {
        val before = TimedPoint(10, 1_000_000, Point(90f, 100f))
        val after = TimedPoint(11, 1_020_000, Point(110f, 100f))

        val event = interpolateCrossing(gate, before, after)!!

        assertEquals(1_010_000, event.timestampUs)
        assertEquals(10, event.frameBefore)
        assertEquals(11, event.frameAfter)
    }

    @Test
    fun `crossing on same side returns null`() {
        val before = TimedPoint(10, 1_000_000, Point(80f, 100f))
        val after = TimedPoint(11, 1_020_000, Point(90f, 100f))

        assertNull(interpolateCrossing(gate, before, after))
    }

    @Test
    fun `score uses known distance`() {
        val result = SprintResult.fromDistance(5.0, 1_000_000, 1_625_000)

        assertEquals(0.625, result.segmentSeconds, 0.000001)
        assertEquals(8.0, result.speedMps, 0.000001)
    }

    @Test
    fun `different runups do not share protocol`() {
        val first = ProtocolKey(TestTarget.MaxSpeed, 3000, 500)
        val second = first.copy(runUpCm = 4000)

        assertEquals(false, first.sameComparableProtocol(second))
    }

    @Test
    fun `session timing overrides site and global`() {
        val global = TimingConfig(60, 60)
        val site = TimingConfig(45, 75)
        val session = TimingConfig(90, 120)

        assertEquals(session, global.forSite(site).forSession(session))
    }
}
