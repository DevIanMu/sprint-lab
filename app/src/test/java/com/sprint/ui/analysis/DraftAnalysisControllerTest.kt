package com.sprint.ui.analysis

import com.sprint.analysis.AnalysisResult
import com.sprint.analysis.AnalysisStage
import com.sprint.core.measurement.AttemptCandidate
import com.sprint.core.measurement.CrossingEvent
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.PoseSample
import com.sprint.core.measurement.FrameTime
import com.sprint.core.measurement.SprintResult
import com.sprint.core.measurement.TestTarget
import com.sprint.core.measurement.ProtocolKey
import com.sprint.data.FakeRecordDao
import com.sprint.data.SprintRepository
import com.sprint.ui.SprintDestination
import com.sprint.ui.decodeDestination
import com.sprint.ui.encodeDestination
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DraftAnalysisControllerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun candidate(
        trackId: Long,
        startUs: Long = 2_000_000L,
        finishUs: Long = 3_126_000L,
        confidence: Float = 0.92f,
    ) = AttemptCandidate(
        trackId = trackId,
        start = CrossingEvent(100L, 101L, startUs),
        finish = CrossingEvent(162L, 163L, finishUs),
        confidence = confidence,
        result = SprintResult.fromDistance(10.0, startUs, finishUs),
    )

    private fun resultWith(vararg candidates: AttemptCandidate) = AnalysisResult(
        candidates = candidates.toList(),
        allTrackCount = candidates.size + 2,
        discardedReverseTrackIds = listOf(90L, 91L),
        actualFrameRate = 60.0,
        warnings = if (candidates.isEmpty()) listOf("未找到完整候选") else emptyList(),
        trackSamples = listOf(PoseSample(7L, com.sprint.core.measurement.TimedPoint(1L, 10L, Point(0.5f, 0.5f)), 0.9f)),
        frameTimeline = listOf(FrameTime(0L, 0L), FrameTime(1L, 16_667L)),
    )

    @Test
    fun `multi candidate requires explicit selection and never updates PB before save`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        repo.createDraft(ProtocolKey(TestTarget.MaxSpeed, 3000, 10000), videoUri = "/v/a.mp4", id = "d-multi")
        val controller = DraftAnalysisController(videoPath = "/v/a.mp4", initialDraftId = "d-multi")
        val analysis = resultWith(candidate(1L), candidate(2L, startUs = 4_000_000L, finishUs = 5_100_000L))

        val finalState = controller.runAnalysis(gatesVerified = true) { onProgress ->
            onProgress(AnalysisStage.ReadingVideo, 0L)
            onProgress(AnalysisStage.ExtractingHips, 10L)
            onProgress(AnalysisStage.TrackingPeople, 20L)
            analysis
        }

        assertEquals(AnalysisUiState.Phase.Success, finalState.phase)
        assertNull(finalState.selectedTrackId)
        assertFalse(finalState.confirmEnabled)
        assertNull(controller.confirmSelectionTarget())
        assertEquals(0, dao.confirmCallCount)
        assertNull(repo.byId("d-multi")?.speedMps)

        controller.selectCandidate(2L)
        assertEquals(2L, controller.state.selectedTrackId)
        assertTrue(controller.state.confirmEnabled)
        assertEquals(0, dao.confirmCallCount)
        assertNull(repo.best(ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)))

        val target = controller.confirmSelectionTarget()
        assertTrue(target is SelectionDestination.ToResult)
        assertEquals(2L, (target as SelectionDestination.ToResult).candidate.trackId)
        assertEquals(0, dao.confirmCallCount)
    }

    @Test
    fun `single candidate is suggested but low confidence routes to review`() {
        val high = DraftAnalysisController("/v/a.mp4")
        kotlinx.coroutines.runBlocking {
            high.runAnalysis(gatesVerified = true) { resultWith(candidate(5L, confidence = 0.95f)) }
        }
        assertEquals(5L, high.state.selectedTrackId)
        assertFalse(high.state.selectionNeedsReview)
        assertTrue(high.confirmSelectionTarget() is SelectionDestination.ToResult)

        val low = DraftAnalysisController("/v/a.mp4")
        kotlinx.coroutines.runBlocking {
            low.runAnalysis(gatesVerified = true) { resultWith(candidate(6L, confidence = 0.62f)) }
        }
        assertEquals(6L, low.state.selectedTrackId)
        assertTrue(low.state.selectionNeedsReview)
        val target = low.confirmSelectionTarget()
        assertTrue(target is SelectionDestination.ToReview)
        assertTrue((target as SelectionDestination.ToReview).lowConfidence)
    }

    @Test
    fun `none of the above enters manual review with null bounds and retains video`() = runBlocking {
        val dir = tempFolder.newFolder("videos")
        val video = dir.resolve("d-none.mp4").apply { writeText("video-bytes") }
        val controller = DraftAnalysisController(video.absolutePath, initialDraftId = "d-none")
        controller.runAnalysis(gatesVerified = true) { resultWith(candidate(1L), candidate(2L)) }

        controller.selectCandidate(1L)
        val manual = controller.noneOfTheAboveTarget()
        assertNull(manual.startUs)
        assertNull(manual.finishUs)
        assertTrue(manual.lowConfidence)
        assertEquals(1L, manual.trackId)
        assertTrue(video.isFile)
        assertEquals("video-bytes", video.readText())
    }

    @Test
    fun `reverse tracks only appear in exclusion summary not candidate cards`() = runBlocking {
        val controller = DraftAnalysisController("/v/a.mp4")
        controller.runAnalysis(gatesVerified = true) { resultWith(candidate(3L)) }
        val state = controller.state

        assertEquals(listOf(3L), state.candidates.map { it.trackId })
        val summary = state.exclusionSummary()
        assertTrue(summary.contains("2") || summary.contains("反向"))
        assertFalse(summary.contains("90"))
        assertFalse(summary.contains("91"))
    }

    @Test
    fun `analysis failure and cancel retain video and allow retry`() = runBlocking {
        val video = tempFolder.newFile("only-copy.mp4").apply { writeText("precious-video") }
        val controller = DraftAnalysisController(video.absolutePath, initialDraftId = "d-fail")

        val failed = controller.runAnalysis(gatesVerified = true) { throw IllegalStateException("MediaCodec decode failed") }
        assertEquals(AnalysisUiState.Phase.Failed, failed.phase)
        assertTrue(failed.errorMessage!!.contains("MediaCodec decode failed") || failed.errorMessage!!.contains("保留"))
        assertTrue(video.isFile)
        assertEquals("precious-video", video.readText())

        val retried = controller.runAnalysis(gatesVerified = true) {
            it(AnalysisStage.ReadingVideo, 0L)
            resultWith(candidate(11L))
        }
        assertEquals(AnalysisUiState.Phase.Success, retried.phase)
        assertEquals(11L, retried.selectedTrackId)

        val cancelling = DraftAnalysisController(video.absolutePath)
        val cancelled = cancelling.runAnalysis { _ ->
            cancelling.cancel()
            throw kotlinx.coroutines.CancellationException("user cancelled")
        }
        assertEquals(AnalysisUiState.Phase.Cancelled, cancelled.phase)
        assertTrue(video.isFile)
    }

    @Test
    fun `fallback unverified gates block confirmation even for high confidence candidate`() = runBlocking {
        val controller = DraftAnalysisController("/v/fallback.mp4")
        controller.runAnalysis(gatesVerified = false) { resultWith(candidate(9L, confidence = 0.98f)) }

        assertEquals(9L, controller.state.selectedTrackId)
        assertFalse(controller.state.gatesVerified)
        assertFalse(controller.state.confirmEnabled)
        assertNull(controller.confirmSelectionTarget())
    }

    @Test
    fun `gate calibration shifting stays inside frame and preserves gate segment vector`() {
        val base = com.sprint.core.measurement.Gate(Point(0.98f, 0.8f), Point(0.98f, 0.2f))
        val shifted = GateCalibrationLogic.shiftGate(base, 0.05f, -0.1f)
        assertTrue(shifted.a.x <= 0.98f && shifted.b.x <= 0.98f)
        assertEquals(shifted.b.x - shifted.a.x, base.b.x - base.a.x, 0.0001f)
        assertEquals(shifted.b.y - shifted.a.y, base.b.y - base.a.y, 0.0001f)

        val left = GateCalibrationLogic.shiftGate(base, -0.2f, 0.5f)
        assertTrue(left.a.x >= 0.0f && left.b.x >= 0.0f)
        assertTrue(left.a.y <= 1.0f && left.b.y <= 1.0f)
    }

    @Test
    fun `navigation state codec survives rotation and process recreation with video path and bounds`() {
        val videoPath = "/data/user/0/com.sprint/files/videos/draft-99.mp4"
        val frozenSample = "{\"runUpCm\":3000,\"distanceMm\":10000,\"gatesVerified\":true}"
        val destinations = listOf(
            SprintDestination.Analysis("draft-99", videoPath, "rec-99", "capture warn", entryId = "e-a", siteId = "site-9"),
            SprintDestination.Result("draft-99", videoPath, 1_234_567L, 2_345_678L, reviewed = true, lowConfidence = true, candidateCount = 3, trackId = 42L, siteId = "site-9", entryId = "e-r", frozenConfigJson = frozenSample),
            SprintDestination.Review("draft-99", videoPath, 1_000_000L, 2_000_000L, currentFrame = 88L, currentFrameUs = 1_100_000L, lowConfidence = true, candidateCount = 4, trackId = 7L, entryId = "e-v", frozenConfigJson = frozenSample),
            SprintDestination.Review(null, videoPath, null, null, lowConfidence = true, candidateCount = 0, entryId = "e-manual"),
        )

        destinations.forEach { original ->
            val decoded = decodeDestination(encodeDestination(original))
            assertEquals(original, decoded)
        }
    }
}
