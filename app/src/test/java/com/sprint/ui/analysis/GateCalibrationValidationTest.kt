package com.sprint.ui.analysis

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.TestTarget
import com.sprint.data.RunningDirection
import com.sprint.data.SiteTemplate
import com.sprint.data.applyGateCalibrationToMeasurement
import com.sprint.data.resolveDraftMeasurement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GateCalibrationValidationTest {
    private val validGates = GatePair(
        start = Gate(Point(0.3f, 0.85f), Point(0.3f, 0.15f)),
        finish = Gate(Point(0.72f, 0.85f), Point(0.72f, 0.15f)),
    )

    private fun unverifiedBase(direction: RunningDirection = RunningDirection.LeftToRight) = requireNotNull(
        resolveDraftMeasurement(
            draft = null,
            templates = listOf(SiteTemplate(id = "s1", name = "场地", direction = direction, runUpMeters = 30.0, distanceMeters = 15.0)),
            fallbackSite = null,
            siteIdHint = "s1",
        ),
    )

    @Test
    fun `frame not loaded blocks save and never sets gatesVerified`() {
        val base = unverifiedBase()
        val check = validateGateCalibrationForSave(frameLoaded = false, gates = validGates, direction = base.direction)
        assertFalse(check.allowed)

        val applied = applyGateCalibrationToMeasurement(base, validGates, frameLoaded = false, nowEpochMs = 1000L)
        assertNull(applied)
        assertFalse(base.gatesVerified)
    }

    @Test
    fun `overlap crossing out of bounds and wrong direction order all rejected`() {
        val baseLtr = unverifiedBase(RunningDirection.LeftToRight)
        val overlapClose = GatePair(
            start = Gate(Point(0.50f, 0.85f), Point(0.50f, 0.15f)),
            finish = Gate(Point(0.51f, 0.85f), Point(0.51f, 0.15f)),
        )
        val crossing = GatePair(
            start = Gate(Point(0.25f, 0.2f), Point(0.7f, 0.8f)),
            finish = Gate(Point(0.7f, 0.2f), Point(0.25f, 0.8f)),
        )
        val outOfBounds = validGates.copy(start = Gate(Point(0.01f, 0.85f), Point(0.01f, 0.15f)))
        val wrongOrderLtr = GatePair(
            start = Gate(Point(0.75f, 0.85f), Point(0.75f, 0.15f)),
            finish = Gate(Point(0.25f, 0.85f), Point(0.25f, 0.15f)),
        )

        listOf(overlapClose, crossing, outOfBounds, wrongOrderLtr).forEach { invalid ->
            val check = validateGateCalibrationForSave(true, invalid, RunningDirection.LeftToRight)
            assertFalse("expected invalid for $invalid", check.allowed)
            assertTrue(check.reasons.isNotEmpty())
            assertNull(applyGateCalibrationToMeasurement(baseLtr, invalid, frameLoaded = true, nowEpochMs = 1000L))
        }

        val wrongOrderRtl = validGates
        assertFalse(validateGateCalibrationForSave(true, wrongOrderRtl, RunningDirection.RightToLeft).allowed)
        val baseRtl = unverifiedBase(RunningDirection.RightToLeft)
        assertNull(applyGateCalibrationToMeasurement(baseRtl, wrongOrderRtl, frameLoaded = true, nowEpochMs = 1000L))
        assertFalse(baseLtr.gatesVerified)
    }

    @Test
    fun `valid gates on decoded frame verify and bump monotonic revision even when clock goes back`() {
        val baseLtr = unverifiedBase()
        val validApplied = applyGateCalibrationToMeasurement(baseLtr, validGates, frameLoaded = true, nowEpochMs = 10_000L)
        assertTrue(validApplied != null)
        assertTrue(validApplied!!.gatesVerified)
        assertEquals(baseLtr.protocol, validApplied.protocol)

        val baseTs = com.sprint.data.DraftConfigSnapshotCodec.decode(validApplied.configSnapshotJson)?.updatedAtEpochMs ?: 0L
        assertTrue(baseTs >= 10_000L)

        val next = applyGateCalibrationToMeasurement(validApplied, validGates.copy(
            finish = Gate(Point(0.74f, 0.85f), Point(0.74f, 0.15f)),
        ), frameLoaded = true, nowEpochMs = 5_000L)
        assertTrue(next != null && next.gatesVerified)
        val nextTs = com.sprint.data.DraftConfigSnapshotCodec.decode(next!!.configSnapshotJson)?.updatedAtEpochMs ?: 0L
        assertTrue("revision must increase monotonically", nextTs > baseTs)
    }
}
