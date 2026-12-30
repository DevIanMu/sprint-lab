package com.sprint.data

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.TestTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DraftConfigSnapshotAnchorMetaTest {
    private val gates = GatePair(
        Gate(Point(0.2f, 0.9f), Point(0.2f, 0.1f)),
        Gate(Point(0.8f, 0.9f), Point(0.8f, 0.1f)),
    )

    @Test
    fun `anchor metadata codec roundtrip preserves timestamp order and duplicates`() {
        val original = snapshot().copy(
            gateAnchorMethod = "FootCrossingPositions",
            gateAnchorFrameTimestampsUs = listOf(900_000L, 1_250_000L, 1_250_000L),
        )

        val decoded = DraftConfigSnapshotCodec.decode(DraftConfigSnapshotCodec.encode(original))

        assertEquals(original, decoded)
        assertEquals(listOf(900_000L, 1_250_000L, 1_250_000L), decoded?.gateAnchorFrameTimestampsUs)
    }

    @Test
    fun `missing or null anchor metadata decodes as null`() {
        val missing = DraftConfigSnapshotCodec.decode(
            "{\"siteId\":\"legacy\",\"prep\":60,\"window\":60,\"reason\":\"ImportedVideo\"}",
        )
        val explicitNull = DraftConfigSnapshotCodec.decode(DraftConfigSnapshotCodec.encode(snapshot()))

        assertNull(missing?.gateAnchorMethod)
        assertNull(missing?.gateAnchorFrameTimestampsUs)
        assertNull(explicitNull?.gateAnchorMethod)
        assertNull(explicitNull?.gateAnchorFrameTimestampsUs)
    }

    @Test
    fun `canonical resolution and gate calibration preserve anchor metadata`() {
        val original = snapshot().copy(
            gateAnchorMethod = "FootCrossingPositions",
            gateAnchorFrameTimestampsUs = listOf(900_000L, 1_250_000L),
        )
        val resolved = requireNotNull(
            resolveDraftMeasurement(
                draft = null,
                templates = emptyList(),
                fallbackSite = null,
                sidecarConfigJson = DraftConfigSnapshotCodec.encode(original),
            ),
        )
        val canonical = DraftConfigSnapshotCodec.decode(resolved.configSnapshotJson)
        assertAnchorMetadata(canonical)

        val calibrated = requireNotNull(
            applyGateCalibrationToMeasurement(
                resolved,
                gates,
                frameLoaded = true,
                nowEpochMs = 2_000L,
            ),
        )
        assertAnchorMetadata(DraftConfigSnapshotCodec.decode(calibrated.configSnapshotJson))
    }

    private fun snapshot() = DraftConfigSnapshot(
        siteId = "imported_video",
        prepSeconds = 60,
        windowSeconds = 60,
        fps = 30,
        reason = "ImportedVideo",
        target = TestTarget.MaxSpeed,
        runUpMeters = 30.0,
        distanceMeters = 5.0,
        direction = RunningDirection.LeftToRight,
        gates = gates,
        runUpCm = 3000,
        distanceMm = 5000,
        gatesVerified = true,
        updatedAtEpochMs = 1_000L,
    )

    private fun assertAnchorMetadata(snapshot: DraftConfigSnapshot?) {
        assertEquals("FootCrossingPositions", snapshot?.gateAnchorMethod)
        assertEquals(listOf(900_000L, 1_250_000L), snapshot?.gateAnchorFrameTimestampsUs)
    }
}
