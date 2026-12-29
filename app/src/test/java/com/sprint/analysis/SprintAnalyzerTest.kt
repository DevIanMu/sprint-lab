package com.sprint.analysis

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class SprintAnalyzerTest {
    private val gates = GatePair(
        Gate(Point(0.2f, 1f), Point(0.2f, 0f)),
        Gate(Point(0.8f, 1f), Point(0.8f, 0f)),
    )

    @Test
    fun `two forward people return two candidates without automatic selection`() {
        val session = FakeAnalysisSession(forwardRun(0) + forwardRun(10), actualFrameRate = 59.94)

        val result = SprintAnalyzer({ session }).analyze(gates, distanceM = 5.0)

        assertEquals(2, result.candidates.size)
        assertEquals(2, result.candidates.map { it.trackId }.distinct().size)
        assertEquals(2, result.allTrackCount)
        assertEquals(emptyList<Long>(), result.discardedReverseTrackIds)
        assertEquals(59.94, result.actualFrameRate)
        assertTrue(result.warnings.isEmpty())
        assertTrue(session.closed)
    }

    @Test
    fun `reverse candidate is reported in discarded reverse track ids`() {
        val result = SprintAnalyzer({
            FakeAnalysisSession(forwardRun(0) + reverseRun(10))
        }).analyze(gates, distanceM = 5.0)

        assertEquals(1, result.candidates.size)
        assertEquals(result.toString(), 1, result.discardedReverseTrackIds.size)
        assertNotEquals(
            result.candidates.single().trackId,
            result.discardedReverseTrackIds.single(),
        )
        assertEquals(2, result.allTrackCount)
    }

    @Test
    fun `missing finish returns no candidate and a warning`() {
        val frames = listOf(0.1f, 0.26f, 0.42f, 0.58f, 0.7f).mapIndexed { index, x ->
            AnalyzedFrame(index.toLong(), index * 10_000L, listOf(observationAt(x)))
        }

        val result = SprintAnalyzer({ FakeAnalysisSession(frames) }).analyze(gates, distanceM = 5.0)

        assertTrue(result.candidates.isEmpty())
        assertEquals(listOf("未找到完整候选"), result.warnings)
    }

    @Test
    fun `candidate crossings retain real decoder frame indices and timestamps`() {
        val frames = forwardRun(baseFrame = 40, baseTimestampUs = 9_000_000)

        val result = SprintAnalyzer({ FakeAnalysisSession(frames) }).analyze(gates, distanceM = 5.0)

        val candidate = result.candidates.single()
        assertEquals(40, candidate.start.frameBefore)
        assertEquals(41, candidate.start.frameAfter)
        assertTrue(candidate.start.timestampUs > 9_000_000)
        assertTrue(candidate.start.timestampUs < 9_010_000)
    }

    @Test
    fun `two hip NaN confidence does not generate a candidate`() {
        val frames = forwardRun(0).map { frame ->
            frame.copy(observations = frame.observations.map { it.copy(confidence = Float.NaN) })
        }

        val result = SprintAnalyzer({ FakeAnalysisSession(frames) }).analyze(gates, distanceM = 5.0)

        assertTrue(result.candidates.isEmpty())
    }

    @Test
    fun `single hip NaN confidence does not generate a candidate`() {
        val frames = forwardRun(0).map { frame ->
            frame.copy(
                observations = frame.observations.map { observation ->
                    val x = (observation.leftHip!!.x + observation.rightHip!!.x) / 2
                    observation.copy(
                        leftHip = null,
                        rightHip = Point(x, 0.5f),
                        confidence = Float.NaN,
                    )
                },
            )
        }

        val result = SprintAnalyzer({ FakeAnalysisSession(frames) }).analyze(gates, distanceM = 5.0)

        assertTrue(result.candidates.isEmpty())
    }

    @Test
    fun `observations are consumed before the next frame is requested`() {
        val result = SprintAnalyzer({
            InvalidatingAnalysisSession(forwardRun(0))
        }).analyze(gates, distanceM = 5.0)

        assertEquals(1, result.candidates.size)
    }

    @Test
    fun `decoder closes when analysis fails`() {
        val decoder = FailingDecoder()
        val analyzer = SprintAnalyzer(
            decoderFactory = { decoder },
            pose = object : PoseEngine {
                override fun detect(frame: VideoFrame): List<PoseObservation> = emptyList()
                override fun close() = Unit
            },
        )

        assertThrows(IllegalStateException::class.java) { analyzer.analyze(gates, 5.0) }
        assertTrue(decoder.closed)
    }

    @Test
    fun `analyze reports real executed stages and retains track samples and frame timeline`() {
        val events = mutableListOf<Pair<AnalysisStage, Long>>()
        val result = SprintAnalyzer({ FakeAnalysisSession(forwardRun(40, baseTimestampUs = 400_000L)) }).analyze(
            gates = gates,
            distanceM = 5.0,
            onProgress = { stage, frames -> events += stage to frames },
        )

        val stages = events.map { it.first }.toSet()
        assertTrue(AnalysisStage.ReadingVideo in stages)
        assertTrue(AnalysisStage.TrackingPeople in stages)
        assertTrue(AnalysisStage.ExtractingHips in stages)
        assertTrue(AnalysisStage.FilteringCandidates in stages)
        assertTrue(AnalysisStage.DetectingCrossings in stages)
        assertTrue(AnalysisStage.ComputingResult in stages)
        assertEquals(AnalysisStage.ComputingResult, events.last().first)

        assertEquals(6, result.frameTimeline.size)
        assertEquals(listOf(40L, 41L, 42L, 43L, 44L, 45L), result.frameTimeline.map { it.frameIndex })
        assertEquals(400_000L, result.frameTimeline.first().timestampUs)
        assertEquals(6, result.trackSamples.size)
    }

    private fun forwardRun(baseFrame: Long, baseTimestampUs: Long = baseFrame * 10_000) =
        run(baseFrame, baseTimestampUs, listOf(0.1f, 0.26f, 0.42f, 0.58f, 0.74f, 0.9f))

    private fun reverseRun(baseFrame: Long) =
        run(baseFrame, baseFrame * 10_000, listOf(0.9f, 0.74f, 0.58f, 0.42f, 0.26f, 0.1f))

    private fun run(baseFrame: Long, baseTimestampUs: Long, positions: List<Float>) =
        positions.mapIndexed { index, x ->
            AnalyzedFrame(
                frameIndex = baseFrame + index,
                timestampUs = baseTimestampUs + index * 10_000L,
                observations = listOf(observationAt(x)),
            )
        }

    private fun observationAt(x: Float) = PoseObservation(
        trackHint = 0,
        leftHip = Point(x - 0.01f, 0.5f),
        rightHip = Point(x + 0.01f, 0.5f),
        confidence = 0.9f,
        boundingBox = BoundingBox(x - 0.04f, 0.1f, x + 0.04f, 0.9f),
    )

    private class FakeAnalysisSession(
        frames: List<AnalyzedFrame>,
        override val actualFrameRate: Double? = null,
    ) : AnalysisSession {
        private val frames = frames.iterator()
        var closed = false
            private set

        override fun next(): AnalyzedFrame? = if (frames.hasNext()) frames.next() else null

        override fun close() {
            closed = true
        }
    }

    private class InvalidatingAnalysisSession(frames: List<AnalyzedFrame>) : AnalysisSession {
        private val frames = frames.iterator()
        private var previousObservations: MutableList<PoseObservation>? = null
        override val actualFrameRate: Double? = null

        override fun next(): AnalyzedFrame? {
            previousObservations?.clear()
            if (!frames.hasNext()) return null
            val frame = frames.next()
            val observations = frame.observations.toMutableList()
            previousObservations = observations
            return frame.copy(observations = observations)
        }

        override fun close() = Unit
    }

    private class FailingDecoder : VideoFrameDecoder {
        override val actualFrameRate: Double? = null
        var closed = false
            private set

        override fun next(): VideoFrame? = throw IllegalStateException("decode failed")

        override fun close() {
            closed = true
        }
    }
}
