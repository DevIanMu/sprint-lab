package com.sprint.core.measurement

import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateFinderTest {
    private val gates = GatePair(
        Gate(Point(100f, 300f), Point(100f, 0f)),
        Gate(Point(500f, 300f), Point(500f, 0f)),
    )

    private fun sample(
        track: Long,
        frame: Long,
        x: Float,
        timestampUs: Long = frame * 10_000,
        confidence: Float = 0.9f,
    ) = PoseSample(
        trackId = track,
        timed = TimedPoint(frame, timestampUs, Point(x, 150f)),
        confidence = confidence,
    )

    @Test
    fun `reverse track is ignored and two forward tracks remain candidates`() {
        val samples = buildList {
            listOf(550f, 450f, 350f, 250f, 150f, 50f).forEachIndexed { index, x ->
                add(sample(9, index.toLong(), x))
            }
            listOf(50f, 150f, 250f, 350f, 450f, 550f).forEachIndexed { index, x ->
                add(sample(1, 10L + index, x))
            }
            listOf(50f, 150f, 250f, 350f, 450f, 550f).forEachIndexed { index, x ->
                add(sample(2, 30L + index, x))
            }
        }

        val candidates = CandidateFinder(gates, 5.0).find(samples)

        assertEquals(listOf(1L, 2L), candidates.map { it.trackId })
    }

    @Test
    fun `missing finish returns no candidate`() {
        val samples = listOf(50f, 150f, 250f, 350f).mapIndexed { index, x ->
            sample(1, index.toLong(), x)
        }

        assertEquals(0, CandidateFinder(gates, 5.0).find(samples).size)
    }

    @Test
    fun `walking speed is not a sprint candidate`() {
        val samples = listOf(50f, 150f, 250f, 350f, 450f, 550f).mapIndexed { index, x ->
            sample(1, index.toLong(), x, timestampUs = index * 1_000_000L)
        }

        assertEquals(0, CandidateFinder(gates, 5.0).find(samples).size)
    }

    @Test
    fun `non finite confidence does not create a crossing`() {
        listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY).forEach { confidence ->
            val samples = listOf(50f, 150f, 250f, 350f, 450f, 550f).mapIndexed { index, x ->
                sample(1, index.toLong(), x, confidence = confidence)
            }

            assertEquals(0, CandidateFinder(gates, 5.0).find(samples).size)
        }
    }

    @Test
    fun `low confidence observations do not create a crossing`() {
        val samples = listOf(50f, 150f, 250f, 350f, 450f, 550f).mapIndexed { index, x ->
            sample(1, index.toLong(), x, confidence = 0.2f)
        }

        assertEquals(0, CandidateFinder(gates, 5.0).find(samples).size)
    }
}
