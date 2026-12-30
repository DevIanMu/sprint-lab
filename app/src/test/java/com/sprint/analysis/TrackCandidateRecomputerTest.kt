package com.sprint.analysis

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackCandidateRecomputerTest {
    private val gatesA = gates(0.2f, 0.8f)
    private val gatesB = gates(0.15f, 0.72f)

    @Test
    fun `recompute matches full analysis for new gates and distance`() {
        val base = analyze(gatesA, distanceM = 5.0)
        val expected = analyze(gatesB, distanceM = 7.5)

        val actual = recomputeCandidatesFromSamples(base, gatesB, distanceM = 7.5)

        assertEquals(expected.candidates, actual.candidates)
        assertEquals(expected.discardedReverseTrackIds, actual.discardedReverseTrackIds)
        assertEquals(expected.warnings, actual.warnings)
        assertEquals(expected.allTrackCount, actual.allTrackCount)
        assertEquals(base.trackSamples, actual.trackSamples)
        assertEquals(base.frameTimeline, actual.frameTimeline)
        assertEquals(base.actualFrameRate, actual.actualFrameRate)
        assertEquals(base.measuredFrameRate, actual.measuredFrameRate)
    }

    @Test
    fun `missing measured rate is derived from retained real timestamps`() {
        val base = analyze(gatesA, distanceM = 5.0).copy(measuredFrameRate = null)

        val recomputed = recomputeCandidatesFromSamples(base, gatesA, distanceM = 5.0)

        assertEquals(
            estimateMeasuredFrameRateFromTimestampsUs(base.frameTimeline.map { it.timestampUs }),
            recomputed.measuredFrameRate,
        )
    }

    private fun analyze(gates: GatePair, distanceM: Double): AnalysisResult =
        SprintAnalyzer({
            FakeAnalysisSession(forwardRun(0) + reverseRun(10), actualFrameRate = 59.94)
        }).analyze(gates, distanceM)

    private fun forwardRun(baseFrame: Long) =
        run(baseFrame, listOf(0.05f, 0.2f, 0.35f, 0.5f, 0.65f, 0.8f, 0.95f))

    private fun reverseRun(baseFrame: Long) =
        run(baseFrame, listOf(0.95f, 0.8f, 0.65f, 0.5f, 0.35f, 0.2f, 0.05f))

    private fun run(baseFrame: Long, positions: List<Float>) = positions.mapIndexed { index, x ->
        AnalyzedFrame(
            frameIndex = baseFrame + index,
            timestampUs = (baseFrame + index) * 10_000L,
            observations = listOf(
                PoseObservation(
                    trackHint = 0,
                    leftHip = Point(x - 0.01f, 0.5f),
                    rightHip = Point(x + 0.01f, 0.5f),
                    confidence = 0.9f,
                    boundingBox = BoundingBox(x - 0.04f, 0.1f, x + 0.04f, 0.9f),
                ),
            ),
        )
    }

    private fun gates(startX: Float, finishX: Float) = GatePair(
        Gate(Point(startX, 1f), Point(startX, 0f)),
        Gate(Point(finishX, 1f), Point(finishX, 0f)),
    )

    private class FakeAnalysisSession(
        frames: List<AnalyzedFrame>,
        override val actualFrameRate: Double?,
    ) : AnalysisSession {
        private val frames = frames.iterator()
        override fun next(): AnalyzedFrame? = if (frames.hasNext()) frames.next() else null
        override fun close() = Unit
    }
}
