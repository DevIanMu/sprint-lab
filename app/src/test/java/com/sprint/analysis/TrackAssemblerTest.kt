package com.sprint.analysis

import com.sprint.core.measurement.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackAssemblerTest {
    @Test
    fun `stable ids follow geometry instead of detection order or track hints`() {
        val assembler = TrackAssembler(maxGapFrames = 3)
        val first = assembler.update(
            0,
            listOf(observationBox(0.1f, trackHint = 0), observationBox(0.9f, trackHint = 1)),
        )
        val leftId = first.single { it.timed.point.x == 0.1f }.trackId
        val rightId = first.single { it.timed.point.x == 0.9f }.trackId

        val second = assembler.update(
            1,
            listOf(observationBox(0.89f, trackHint = 0), observationBox(0.11f, trackHint = 1)),
        )

        assertEquals(rightId, second.single { it.timed.point.x == 0.89f }.trackId)
        assertEquals(leftId, second.single { it.timed.point.x == 0.11f }.trackId)
    }

    @Test
    fun `one detection at a crossing cannot be consumed by two tracks`() {
        val assembler = TrackAssembler()
        val initial = assembler.update(
            0,
            listOf(observationBox(0.4f), observationBox(0.6f)),
        )

        val crossing = assembler.update(1, listOf(observationBox(0.5f)))

        assertEquals(1, crossing.size)
        assertTrue(crossing.single().trackId in initial.map { it.trackId })
    }

    @Test
    fun `track can use its next match after losing a contested detection`() {
        val assembler = TrackAssembler()
        val initial = assembler.update(
            0,
            listOf(observationAt(0f), observationAt(0.2f)),
        )
        val firstId = initial[0].trackId
        val secondId = initial[1].trackId

        val next = assembler.update(
            1,
            listOf(observationAt(0.08f), observationAt(0.4f)),
        )

        assertEquals(firstId, next[0].trackId)
        assertEquals(secondId, next[1].trackId)
    }

    @Test
    fun `global assignment preserves the feasible complete matching`() {
        val assembler = TrackAssembler()
        val initial = assembler.update(
            0,
            listOf(observationAt(0f), observationAt(0.2f)),
        )

        val next = assembler.update(
            1,
            listOf(observationAt(0.15f), observationAt(0.9f)),
        )

        assertEquals(listOf(initial[0].trackId, initial[1].trackId), next.map { it.trackId })
    }

    @Test
    fun `gap of three frames retains id and longer gap creates a new id`() {
        val assembler = TrackAssembler(maxGapFrames = 3)
        val original = assembler.update(10, listOf(observationBox(0.2f))).single()

        val withinGap = assembler.update(13, listOf(observationBox(0.2f))).single()
        val afterGap = assembler.update(17, listOf(observationBox(0.2f))).single()

        assertEquals(original.trackId, withinGap.trackId)
        assertNotEquals(original.trackId, afterGap.trackId)
    }

    @Test
    fun `two hips use their midpoint and original confidence`() {
        val sample = TrackAssembler().update(
            frameIndex = 9,
            observations = listOf(
                PoseObservation(
                    trackHint = 8,
                    leftHip = Point(0.2f, 0.4f),
                    rightHip = Point(0.4f, 0.6f),
                    confidence = 0.8f,
                    boundingBox = BoundingBox(0.1f, 0.1f, 0.5f, 0.9f),
                ),
            ),
            timestampUs = 123_456,
        ).single()

        assertEquals(9, sample.timed.frameIndex)
        assertEquals(123_456, sample.timed.timestampUs)
        assertEquals(Point(0.3f, 0.5f), sample.timed.point)
        assertEquals(0.8f, sample.confidence)
    }

    @Test
    fun `one hip uses its point and seventy percent confidence`() {
        val sample = TrackAssembler().update(
            0,
            listOf(
                PoseObservation(
                    trackHint = 0,
                    leftHip = null,
                    rightHip = Point(0.4f, 0.6f),
                    confidence = 0.8f,
                ),
            ),
        ).single()

        assertEquals(Point(0.4f, 0.6f), sample.timed.point)
        assertEquals(0.56f, sample.confidence)
    }

    @Test
    fun `non finite confidence becomes zero for one or two hips`() {
        listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY).forEach { confidence ->
            val twoHips = TrackAssembler().update(
                0,
                listOf(observationBox(0.2f).copy(confidence = confidence)),
            ).single()
            val oneHip = TrackAssembler().update(
                0,
                listOf(observationAt(0.2f).copy(confidence = confidence)),
            ).single()

            assertEquals(0f, twoHips.confidence)
            assertEquals(0f, oneHip.confidence)
        }
    }

    @Test
    fun `missing hips do not emit a sample`() {
        val samples = TrackAssembler().update(
            0,
            listOf(PoseObservation(0, null, null, 0f, BoundingBox(0f, 0f, 1f, 1f))),
        )

        assertTrue(samples.isEmpty())
    }

    @Test
    fun `assemble produces the same samples as sequential updates`() {
        val frames = listOf(
            listOf(observationBox(0.1f), observationBox(0.8f)),
            listOf(observationBox(0.79f), observationBox(0.11f)),
            listOf(observationBox(0.12f), observationBox(0.78f)),
        )
        val updating = TrackAssembler()
        val expected = frames.flatMapIndexed { index, observations ->
            updating.update(index.toLong(), observations)
        }

        val actual = TrackAssembler().assemble(frames)

        assertEquals(expected, actual)
    }

    private fun observationAt(x: Float) = PoseObservation(
        trackHint = 0,
        leftHip = Point(x, 0.5f),
        rightHip = null,
        confidence = 0.9f,
    )

    private fun observationBox(centerX: Float, trackHint: Int = 0) = PoseObservation(
        trackHint = trackHint,
        leftHip = Point(centerX - 0.01f, 0.5f),
        rightHip = Point(centerX + 0.01f, 0.5f),
        confidence = 0.9f,
        boundingBox = BoundingBox(centerX - 0.05f, 0.1f, centerX + 0.05f, 0.9f),
    )
}
