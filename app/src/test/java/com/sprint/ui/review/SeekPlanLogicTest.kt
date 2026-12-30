package com.sprint.ui.review

import org.junit.Assert.assertEquals
import org.junit.Test

class SeekPlanLogicTest {
    private val pts = listOf(100L, 140L, 180L, 240L)

    @Test
    fun findGlobalIndexForPtsReturnsExactMatch() {
        assertEquals(0L, findGlobalIndexForPts(pts, 100L))
        assertEquals(2L, findGlobalIndexForPts(pts, 180L))
        assertEquals(3L, findGlobalIndexForPts(pts, 240L))
    }

    @Test
    fun findGlobalIndexForPtsReturnsFloorBetweenSamples() {
        assertEquals(0L, findGlobalIndexForPts(pts, 139L))
        assertEquals(1L, findGlobalIndexForPts(pts, 179L))
        assertEquals(2L, findGlobalIndexForPts(pts, 239L))
    }

    @Test
    fun findGlobalIndexForPtsClampsOutsideTimeline() {
        assertEquals(0L, findGlobalIndexForPts(pts, 99L))
        assertEquals(3L, findGlobalIndexForPts(pts, 999L))
        assertEquals(0L, findGlobalIndexForPts(emptyList(), 100L))
    }

    @Test
    fun cachedTargetAlwaysUsesCache() {
        assertEquals(
            DecodeStepStrategy.CACHE_HIT,
            chooseDecodeStrategy(
                targetIndex = 12L,
                cachedIndices = setOf(12L),
                lastDecodedGlobalIndex = null,
                hasOpenDecoder = false,
            ),
        )
    }

    @Test
    fun openDecoderUsesForwardPathInsideThreshold() {
        assertEquals(
            DecodeStepStrategy.FORWARD_SEQUENTIAL,
            chooseDecodeStrategy(
                targetIndex = 50L,
                cachedIndices = emptySet(),
                lastDecodedGlobalIndex = 10L,
                hasOpenDecoder = true,
                forwardThreshold = 40,
            ),
        )
    }

    @Test
    fun distantBackwardAndClosedDecoderTargetsUseKeyframeSeek() {
        assertEquals(
            DecodeStepStrategy.SEEK_KEYFRAME,
            chooseDecodeStrategy(
                targetIndex = 51L,
                cachedIndices = emptySet(),
                lastDecodedGlobalIndex = 10L,
                hasOpenDecoder = true,
                forwardThreshold = 40,
            ),
        )
        assertEquals(
            DecodeStepStrategy.SEEK_KEYFRAME,
            chooseDecodeStrategy(
                targetIndex = 9L,
                cachedIndices = emptySet(),
                lastDecodedGlobalIndex = 10L,
                hasOpenDecoder = true,
            ),
        )
        assertEquals(
            DecodeStepStrategy.SEEK_KEYFRAME,
            chooseDecodeStrategy(
                targetIndex = 11L,
                cachedIndices = emptySet(),
                lastDecodedGlobalIndex = 10L,
                hasOpenDecoder = false,
            ),
        )
    }
}
