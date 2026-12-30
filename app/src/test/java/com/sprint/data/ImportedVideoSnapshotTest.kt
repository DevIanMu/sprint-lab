package com.sprint.data

import com.sprint.camera.CaptureResolution
import com.sprint.camera.VideoSize
import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.TestTarget
import com.sprint.core.measurement.TimingConfig
import com.sprint.ui.setup.GateValidation
import com.sprint.ui.setup.SiteSetupUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportedVideoSnapshotTest {
    private val gates = GatePair(
        start = Gate(Point(0.2f, 0.85f), Point(0.2f, 0.15f)),
        finish = Gate(Point(0.8f, 0.85f), Point(0.8f, 0.15f)),
    )

    @Test
    fun `initial imported snapshot defaults to five meters and unverified gates`() {
        val snapshot = buildInitialImportedSnapshot(
            selectedTemplate = null,
            displayName = "训练.mp4",
            measuredFps = 29.85,
            nominalFps = 30.0,
            durationUs = 12_345_678L,
            videoWidth = 1080,
            videoHeight = 1920,
            resolvedTime = ResolvedVideoCreatedTime(1_700_000_000_000L, "importFallback", true),
            nowMs = 1_700_000_000_100L,
        )

        assertEquals("imported_video", snapshot.siteId)
        assertEquals(TestTarget.MaxSpeed, snapshot.target)
        assertEquals(30.0, snapshot.runUpMeters)
        assertEquals(3000, snapshot.runUpCm)
        assertEquals(5.0, snapshot.distanceMeters)
        assertEquals(5000, snapshot.distanceMm)
        assertEquals(20.0, snapshot.decelMeters)
        assertEquals(defaultGatePair(), snapshot.gates)
        assertFalse(snapshot.gatesVerified)
        assertEquals("ImportedVideo", snapshot.reason)
        assertEquals(30, snapshot.fps)
        assertEquals(29.85, snapshot.actualFps)
        assertEquals(30.0, snapshot.nominalFps)
        assertEquals(12_345_678L, snapshot.videoDurationUs)
        assertEquals("训练.mp4", snapshot.sourceVideoName)
        assertTrue(snapshot.qualityWarnings.single().contains("未能确认视频创建时间"))
    }

    @Test
    fun `confirmed imported snapshot synchronizes protocol and preserves provenance`() {
        val previous = initialSnapshot().copy(
            prepSeconds = 45,
            windowSeconds = 90,
            actualFps = 29.85,
            nominalFps = 30.0,
            fps = 60,
            updatedAtEpochMs = 2_000L,
        )
        val state = state(
            target = TestTarget.GeneralFlying,
            runUpMeters = 25.5,
            distanceMeters = 7.5,
            direction = RunningDirection.RightToLeft,
            gates = gates.reversed(),
        ).copy(decelMeters = 24.5)

        val confirmed = requireNotNull(buildConfirmedImportedSnapshot(previous, state, nowEpochMs = 1_000L))

        assertEquals(TestTarget.GeneralFlying, confirmed.target)
        assertEquals(2550, confirmed.runUpCm)
        assertEquals(25.5, confirmed.runUpMeters)
        assertEquals(7500, confirmed.distanceMm)
        assertEquals(7.5, confirmed.distanceMeters)
        assertEquals(RunningDirection.RightToLeft, confirmed.direction)
        assertEquals(gates.reversed(), confirmed.gates)
        assertTrue(confirmed.gatesVerified)
        assertEquals(30, confirmed.fps)
        assertEquals(29.85, confirmed.actualFps)
        assertEquals(30.0, confirmed.nominalFps)
        assertEquals(45, confirmed.prepSeconds)
        assertEquals(90, confirmed.windowSeconds)
        assertEquals(24.5, confirmed.decelMeters)
        assertEquals(2_001L, confirmed.updatedAtEpochMs)
        assertEquals(1_700_000_000_000L, confirmed.videoCreatedAtEpochMs)
        assertEquals("mvhd", confirmed.videoCreatedAtSource)
        assertEquals("训练.mp4", confirmed.sourceVideoName)
        assertEquals(12_345_678L, confirmed.videoDurationUs)
    }

    @Test
    fun `initial snapshot keeps nominal fps separate when measured fps missing`() {
        val snapshot = buildInitialImportedSnapshot(
            selectedTemplate = null,
            displayName = "v.mp4",
            measuredFps = null,
            nominalFps = 30.0,
            durationUs = 5_000_000L,
            videoWidth = 1920,
            videoHeight = 1080,
            resolvedTime = ResolvedVideoCreatedTime(1_700_000_000_000L, "mvhd", false),
            nowMs = 1_700_000_000_100L,
        )

        assertNull(snapshot.actualFps)
        assertEquals(30.0, snapshot.nominalFps)
        assertEquals(30, snapshot.fps)
        assertTrue(snapshot.qualityWarnings.isEmpty())
    }

    @Test
    fun `confirmed imported snapshot rejects invalid protocol and gate geometry`() {
        val previous = initialSnapshot()

        assertNull(buildConfirmedImportedSnapshot(previous, state(distanceMeters = 0.0)))
        assertNull(buildConfirmedImportedSnapshot(previous, state(runUpMeters = -0.01)))
        assertNull(buildConfirmedImportedSnapshot(previous, state(gates = gates.reversed())))
        assertNull(buildConfirmedImportedSnapshot(previous, state().copy(decelMeters = -1.0)))
        assertNull(buildConfirmedImportedSnapshot(previous, state().copy(decelMeters = Double.NaN)))
    }

    @Test
    fun `confirmed snapshot falls back to nominal fps when measured fps missing`() {
        val previous = initialSnapshot().copy(actualFps = null, nominalFps = 29.97, fps = 60)

        val confirmed = requireNotNull(buildConfirmedImportedSnapshot(previous, state()))

        assertNull(confirmed.actualFps)
        assertEquals(30, confirmed.fps)
        assertEquals(29.97, confirmed.nominalFps)
    }

    private fun initialSnapshot() = DraftConfigSnapshot(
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
        updatedAtEpochMs = 1_000L,
        videoCreatedAtEpochMs = 1_700_000_000_000L,
        videoCreatedAtSource = "mvhd",
        sourceVideoName = "训练.mp4",
        videoDurationUs = 12_345_678L,
        nominalFps = 30.0,
    )

    private fun state(
        target: TestTarget = TestTarget.MaxSpeed,
        runUpMeters: Double = 30.0,
        distanceMeters: Double = 5.0,
        direction: RunningDirection = RunningDirection.LeftToRight,
        gates: GatePair = this.gates,
    ) = SiteSetupUiState(
        templateId = "imported_video",
        templateName = "导入视频",
        target = target,
        runUpMeters = runUpMeters,
        distanceMeters = distanceMeters,
        decelMeters = 20.0,
        direction = direction,
        gates = gates,
        gateValidation = GateValidation(isValid = true, warnings = emptyList()),
        selectedCameraId = "",
        lensLabel = "",
        requestedFps = 60,
        captureResolution = CaptureResolution(
            config = null,
            requestedFps = 60,
            actualFps = null,
            degraded = false,
            message = null,
            size = VideoSize(1920, 1080),
        ),
        showReferenceOverlay = false,
        referenceImagePath = null,
        globalTiming = TimingConfig(),
        siteTiming = TimingConfig(),
        sessionTiming = TimingConfig(),
        effectiveTiming = TimingConfig(),
    )

    private fun GatePair.reversed() = GatePair(start = finish, finish = start)
}
