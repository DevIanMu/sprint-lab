package com.sprint.ui.setup

import com.sprint.core.measurement.Point
import com.sprint.core.measurement.signedSide
import com.sprint.data.RunningDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class ImportAnchorGeometryTest {
    @Test
    fun derivedGatesAreParallelAndPassThroughAnchors() {
        val start = anchor(x = 0.26f, y = 0.78f)
        val finish = anchor(x = 0.73f, y = 0.82f, frameIndex = 42L)

        listOf(0f, 5f, -8f).forEach { angle ->
            val gates = deriveParallelGatesFromAnchors(start, finish, angle)

            assertEquals(angle.toDouble(), gateAngleDegrees(gates.start).toDouble(), 0.001)
            assertEquals(gateAngleDegrees(gates.start).toDouble(), gateAngleDegrees(gates.finish).toDouble(), 0.001)
            assertEquals(0f, signedSide(gates.start, Point(start.x, start.y)), 0.0001f)
            assertEquals(0f, signedSide(gates.finish, Point(finish.x, finish.y)), 0.0001f)
            assertGateInsideSafeArea(gates.start.a, gates.start.b)
            assertGateInsideSafeArea(gates.finish.a, gates.finish.b)
            assertTrue(gateLength(gates.start.a, gates.start.b) >= 0.2)
            assertTrue(gateLength(gates.finish.a, gates.finish.b) >= 0.2)
            assertTrue(gates.start.a.y > gates.start.b.y)
            assertTrue(gates.finish.a.y > gates.finish.b.y)
            assertTrue(validateGates(gates, RunningDirection.LeftToRight).isValid)
        }
    }

    @Test
    fun anchorsNearTopAndBottomKeepValidSegmentsThroughGroundPoints() {
        val start = anchor(x = 0.30f, y = 0.12f)
        val finish = anchor(x = 0.70f, y = 0.88f)

        val gates = deriveParallelGatesFromAnchors(start, finish)

        assertEquals(0f, signedSide(gates.start, Point(start.x, start.y)), 0.0001f)
        assertEquals(0f, signedSide(gates.finish, Point(finish.x, finish.y)), 0.0001f)
        assertTrue(gateLength(gates.start.a, gates.start.b) >= 0.2)
        assertTrue(gateLength(gates.finish.a, gates.finish.b) >= 0.2)
        assertGateInsideSafeArea(gates.start.a, gates.start.b)
        assertGateInsideSafeArea(gates.finish.a, gates.finish.b)
        assertTrue(validateGates(gates, RunningDirection.LeftToRight).isValid)
    }

    private fun anchor(x: Float, y: Float, frameIndex: Long = 7L) = GroundAnchor(
        x = x,
        y = y,
        frameIndex = frameIndex,
        frameTimestampUs = frameIndex * 33_333L,
        origin = "ManualTap",
    )

    private fun assertGateInsideSafeArea(a: Point, b: Point) {
        listOf(a, b).forEach { point ->
            assertTrue(point.x in 0.05f..0.95f)
            assertTrue(point.y in 0.05f..0.95f)
        }
    }

    private fun gateLength(a: Point, b: Point): Double =
        hypot(abs((b.x - a.x).toDouble()), abs((b.y - a.y).toDouble()))
}
