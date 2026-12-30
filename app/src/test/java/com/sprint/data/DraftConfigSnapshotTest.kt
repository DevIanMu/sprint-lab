package com.sprint.data

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.TestTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftConfigSnapshotTest {
    private val gates = GatePair(
        start = Gate(Point(0.21f, 0.9f), Point(0.23f, 0.1f)),
        finish = Gate(Point(0.77f, 0.88f), Point(0.75f, 0.12f)),
    )

    @Test
    fun `snapshot codec roundtrips gates protocol direction and legacy fields`() {
        val original = DraftConfigSnapshot(
            siteId = "site-42",
            prepSeconds = 45,
            windowSeconds = 60,
            fps = 120,
            reason = "ManualStop",
            target = TestTarget.GeneralFlying,
            runUpMeters = 25.0,
            distanceMeters = 15.0,
            direction = RunningDirection.RightToLeft,
            gates = gates,
        )

        val json = DraftConfigSnapshotCodec.encode(original)
        assertTrue(json.contains("\"reason\":\"ManualStop\""))
        assertTrue(json.contains("site-42"))

        val decoded = DraftConfigSnapshotCodec.decode(json)
        assertEquals(original, decoded)
    }

    @Test
    fun `legacy snapshot without gates still decodes siteId and reason`() {
        val decoded = DraftConfigSnapshotCodec.decode(
            "{\"siteId\":\"legacy-site\",\"prep\":60,\"window\":30,\"fps\":60,\"reason\":\"WindowTimeout\"}",
        )
        assertNotNull(decoded)
        assertEquals("legacy-site", decoded?.siteId)
        assertEquals(60, decoded?.prepSeconds)
        assertEquals("WindowTimeout", decoded?.reason)
        assertNull(decoded?.gates)
        assertNull(decoded?.videoCreatedAtEpochMs)
        assertNull(decoded?.videoCreatedAtSource)
        assertNull(decoded?.sourceVideoName)
        assertNull(decoded?.videoDurationUs)
        assertNull(decoded?.nominalFps)
        assertNull(DraftConfigSnapshotCodec.decode("not json"))
    }

    @Test
    fun `snapshot codec roundtrips imported video provenance fields`() {
        val original = DraftConfigSnapshot(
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
            gatesVerified = false,
            videoCreatedAtEpochMs = 1_782_000_000_123L,
            videoCreatedAtSource = "mvhd",
            sourceVideoName = "训练 视频.mp4",
            videoDurationUs = 12_345_678L,
            nominalFps = 30.0,
        )

        assertEquals(original, DraftConfigSnapshotCodec.decode(DraftConfigSnapshotCodec.encode(original)))
    }

    @Test
    fun `resolveDraftMeasurement prefers draft row and gate snapshot over template edits`() {
        val originalSite = SiteTemplate(
            id = "site-1",
            name = "旧场地",
            target = TestTarget.MaxSpeed,
            runUpMeters = 30.0,
            distanceMeters = 10.0,
            direction = RunningDirection.LeftToRight,
            gates = gates,
        )
        val snapshotJson = DraftConfigSnapshotCodec.encode(
            DraftConfigSnapshot(
                siteId = originalSite.id,
                prepSeconds = 60,
                windowSeconds = 60,
                fps = 60,
                reason = "ManualStop",
                target = originalSite.target,
                runUpMeters = 30.0,
                distanceMeters = 10.0,
                direction = RunningDirection.LeftToRight,
                gates = gates,
            ),
        )
        val draft = RecordEntity(
            id = "draft-1",
            status = RecordStatus.DRAFT,
            createdAtEpochMs = 1L,
            target = TestTarget.MaxSpeed.name,
            runUpCm = 3000,
            distanceMm = 10000,
            videoUri = "/v/draft-1.mp4",
            startUs = null,
            finishUs = null,
            speedMps = null,
            reviewed = false,
            candidateCount = 0,
            configSnapshotJson = snapshotJson,
        )
        val editedSite = originalSite.copy(runUpMeters = 40.0, gates = defaultGatePair())
        val resolved = requireNotNull(resolveDraftMeasurement(draft, listOf(editedSite), editedSite))

        assertEquals(3000, resolved.protocol.runUpCm)
        assertEquals(10000, resolved.protocol.distanceMm)
        assertEquals(10.0, resolved.distanceM, 0.0)
        assertEquals(30.0, resolved.runUpMeters, 0.0)
        assertEquals(gates, resolved.gates)
        assertEquals(RunningDirection.LeftToRight, resolved.direction)
        assertTrue(resolved.gatesVerified)
    }

    @Test
    fun `resolveDraftMeasurement handles missing DB draft row with sidecar or unverified template placeholder`() {
        val site = SiteTemplate(id = "fallback", name = "回退场地", gates = gates, runUpMeters = 20.0, distanceMeters = 5.0)
        val resolved = requireNotNull(resolveDraftMeasurement(null, listOf(site), site))
        assertEquals(2000, resolved.protocol.runUpCm)
        assertEquals(5000, resolved.protocol.distanceMm)
        assertEquals(gates, resolved.gates)
        assertNotNull(resolved.gateSourceNote)
        assertFalse("template fallback gates must never be treated as verified", resolved.gatesVerified)

        val sidecarJson = DraftConfigSnapshotCodec.encode(
            DraftConfigSnapshot(
                siteId = site.id,
                prepSeconds = 5,
                windowSeconds = 30,
                fps = 60,
                reason = "ManualStop",
                target = TestTarget.MaxSpeed,
                runUpMeters = 20.0,
                distanceMeters = 5.0,
                direction = RunningDirection.LeftToRight,
                gates = gates,
                runUpCm = 2000,
                distanceMm = 5000,
                gatesVerified = true,
            ),
        )
        val fromSidecar = requireNotNull(resolveDraftMeasurement(null, listOf(site), site, sidecarConfigJson = sidecarJson))
        assertTrue(fromSidecar.gatesVerified)
        assertEquals(2000, fromSidecar.protocol.runUpCm)

        assertNull("never fabricate default 10m or default gates when nothing real exists", resolveDraftMeasurement(null, emptyList(), null))
    }

    @Test
    fun `gate calibration freezes serializable snapshot independent of later template edits`() {
        val site = SiteTemplate(id = "s-freeze", name = "场地", gates = defaultGatePair(), runUpMeters = 30.0, distanceMeters = 20.0)
        val legacyDraft = RecordEntity(
            id = "legacy-1",
            status = RecordStatus.DRAFT,
            createdAtEpochMs = 1L,
            target = TestTarget.MaxSpeed.name,
            runUpCm = 3000,
            distanceMm = 20000,
            videoUri = "/v/legacy.mp4",
            startUs = null,
            finishUs = null,
            speedMps = null,
            reviewed = false,
            candidateCount = 0,
            configSnapshotJson = "{\"siteId\":\"s-freeze\",\"prep\":60,\"window\":60,\"reason\":\"ManualStop\"}",
        )
        val unverified = requireNotNull(resolveDraftMeasurement(legacyDraft, listOf(site), site))
        assertFalse(unverified.gatesVerified)

        val calibratedGates = GatePair(
            start = Gate(Point(0.35f, 0.85f), Point(0.36f, 0.15f)),
            finish = Gate(Point(0.80f, 0.85f), Point(0.81f, 0.15f)),
        )
        val calibrated = requireNotNull(applyGateCalibrationToMeasurement(unverified, calibratedGates, frameLoaded = true, nowEpochMs = 1000L))
        assertTrue(calibrated.gatesVerified)
        assertEquals(calibratedGates, calibrated.gates)
        assertEquals(20000, calibrated.protocol.distanceMm)

        val changedTemplate = site.copy(runUpMeters = 99.0, distanceMeters = 99.0, gates = defaultGatePair())
        val frozen = requireNotNull(resolvedMeasurementFromSnapshotJson(calibrated.configSnapshotJson))
        assertEquals(calibrated.protocol, frozen.protocol)
        assertEquals(calibratedGates, frozen.gates)
        assertTrue(frozen.gatesVerified)
        assertEquals(calibrated.direction, frozen.direction)
        assertTrue(frozen.distanceM != 99.0)
    }

    @Test
    fun `canonical resolution and gate calibration preserve imported video provenance`() {
        val original = DraftConfigSnapshot(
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
            videoCreatedAtEpochMs = 1_782_000_000_123L,
            videoCreatedAtSource = "mvhd",
            sourceVideoName = "训练 视频.mp4",
            videoDurationUs = 12_345_678L,
            nominalFps = 30.0,
        )

        val resolved = requireNotNull(
            resolveDraftMeasurement(
                draft = null,
                templates = emptyList(),
                fallbackSite = null,
                sidecarConfigJson = DraftConfigSnapshotCodec.encode(original),
            ),
        )
        assertImportedProvenance(DraftConfigSnapshotCodec.decode(resolved.configSnapshotJson))

        val calibrated = requireNotNull(
            applyGateCalibrationToMeasurement(resolved, defaultGatePair(), frameLoaded = true, nowEpochMs = 2_000L),
        )
        assertImportedProvenance(DraftConfigSnapshotCodec.decode(calibrated.configSnapshotJson))
    }

    private fun assertImportedProvenance(snapshot: DraftConfigSnapshot?) {
        assertEquals(1_782_000_000_123L, snapshot?.videoCreatedAtEpochMs)
        assertEquals("mvhd", snapshot?.videoCreatedAtSource)
        assertEquals("训练 视频.mp4", snapshot?.sourceVideoName)
        assertEquals(12_345_678L, snapshot?.videoDurationUs)
        assertEquals(30.0, snapshot?.nominalFps)
    }
}
