package com.sprint.analysis

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SprintAnalyzerMeasuredFrameRateTest {
    private val gates = GatePair(
        Gate(Point(0.2f, 1f), Point(0.2f, 0f)),
        Gate(Point(0.8f, 1f), Point(0.8f, 0f)),
    )

    @Test
    fun `analysis reports measured PTS rate while preserving nominal decoder rate`() {
        val frames = listOf(0L, 33_333L, 66_666L, 166_666L, 199_999L, 233_332L).mapIndexed { index, timestamp ->
            AnalyzedFrame(index.toLong(), timestamp, emptyList())
        }

        val result = SprintAnalyzer({ EmptyAnalysisSession(frames, actualFrameRate = 59.94) })
            .analyze(gates, distanceM = 5.0)

        assertEquals(59.94, result.actualFrameRate)
        assertEquals(30.0003, requireNotNull(result.measuredFrameRate), 0.0001)
    }

    @Test
    fun `analysis without enough timestamps has no measured frame rate`() {
        val frames = listOf(AnalyzedFrame(0L, 0L, emptyList()))

        val result = SprintAnalyzer({ EmptyAnalysisSession(frames) }).analyze(gates, distanceM = 5.0)

        assertNull(result.measuredFrameRate)
    }

    private class EmptyAnalysisSession(
        frames: List<AnalyzedFrame>,
        override val actualFrameRate: Double? = null,
    ) : AnalysisSession {
        private val iterator = frames.iterator()

        override fun next(): AnalyzedFrame? = if (iterator.hasNext()) iterator.next() else null

        override fun close() = Unit
    }
}
