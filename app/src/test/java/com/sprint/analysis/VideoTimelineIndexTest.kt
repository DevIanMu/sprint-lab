package com.sprint.analysis

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoTimelineIndexTest {
    @Test
    fun presentationTimelineSortsBFrameDecodeOrderPtsIntoOrdinalIndices() {
        val timeline = buildPresentationTimeline(listOf(0L, 3L, 1L, 2L))

        assertEquals(listOf(0L, 1L, 2L, 3L), timeline.map { it.frameIndex })
        assertEquals(listOf(0L, 1L, 2L, 3L), timeline.map { it.timestampUs })
    }

    @Test
    fun presentationTimelinePreservesMonotonicInputAndHandlesEmpty() {
        assertEquals(emptyList<Any>(), buildPresentationTimeline(emptyList()))
        val input = listOf(100L, 133L, 166L)
        val result = buildPresentationTimeline(input)
        assertEquals(listOf(100L, 133L, 166L), result.map { it.timestampUs })
        assertEquals(input.indices.map { it.toLong() }, result.map { it.frameIndex })
    }
}
