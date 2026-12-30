package com.sprint.ui.analysis

import com.sprint.analysis.AnalysisResult
import com.sprint.core.measurement.AttemptCandidate
import com.sprint.core.measurement.CrossingEvent
import com.sprint.core.measurement.SprintResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftAnalysisRecomputeTest {
    @Test
    fun singleRecomputedCandidateIsSuggestedAndGenerationBecomesActive() {
        val controller = DraftAnalysisController(
            videoPath = "video.mp4",
            initialState = successState(selectedTrackId = 9L),
        )
        val result = analysisWith(candidate(3L))

        val updated = controller.applyRecomputedResult(result)

        assertSame(result, updated.result)
        assertEquals(3L, updated.selectedTrackId)
        assertTrue(controller.isCurrentResultGeneration(updated.generation))
    }

    @Test
    fun multiCandidateKeepsOnlyStillPresentSelection() {
        val retained = DraftAnalysisController(
            videoPath = "video.mp4",
            initialState = successState(selectedTrackId = 2L),
        )
        val retainedResult = analysisWith(candidate(1L), candidate(2L))
        assertEquals(2L, retained.applyRecomputedResult(retainedResult).selectedTrackId)

        val removed = DraftAnalysisController(
            videoPath = "video.mp4",
            initialState = successState(selectedTrackId = 9L),
        )
        val removedResult = analysisWith(candidate(1L), candidate(2L))
        assertNull(removed.applyRecomputedResult(removedResult).selectedTrackId)
    }

    @Test
    fun runningOrUnverifiedStateRejectsRecomputedResult() {
        val running = DraftAnalysisController(videoPath = "video.mp4")
        val runningBefore = running.state
        assertSame(runningBefore, running.applyRecomputedResult(analysisWith(candidate(1L))))

        val unverified = DraftAnalysisController(
            videoPath = "video.mp4",
            initialState = successState(selectedTrackId = 1L).copy(gatesVerified = false),
        )
        val unverifiedBefore = unverified.state
        assertSame(unverifiedBefore, unverified.applyRecomputedResult(analysisWith(candidate(1L))))
    }

    private fun successState(selectedTrackId: Long?) = AnalysisUiState(
        videoPath = "video.mp4",
        draftId = "draft",
        phase = AnalysisUiState.Phase.Success,
        result = analysisWith(candidate(1L), candidate(2L)),
        selectedTrackId = selectedTrackId,
        gatesVerified = true,
    )

    private fun analysisWith(vararg candidates: AttemptCandidate) = AnalysisResult(
        candidates = candidates.toList(),
        allTrackCount = candidates.size,
        discardedReverseTrackIds = emptyList(),
        actualFrameRate = 30.0,
        warnings = emptyList(),
    )

    private fun candidate(trackId: Long) = AttemptCandidate(
        trackId = trackId,
        start = CrossingEvent(10L, 11L, 1_000_000L),
        finish = CrossingEvent(20L, 21L, 2_000_000L),
        confidence = 0.9f,
        result = SprintResult.fromDistance(5.0, 1_000_000L, 2_000_000L),
    )
}
