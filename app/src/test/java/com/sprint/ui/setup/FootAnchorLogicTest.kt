package com.sprint.ui.setup

import com.sprint.analysis.FootLandmarks
import com.sprint.analysis.PoseObservation
import com.sprint.core.measurement.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FootAnchorLogicTest {
    @Test
    fun observationsExpandToDeterministicFootCandidates() {
        val observations = listOf(
            observation(
                slot = 0,
                feet = FootLandmarks(
                    leftAnkle = Point(0.30f, 0.70f),
                    rightAnkle = Point(0.36f, 0.71f),
                    leftHeel = Point(0.29f, 0.71f),
                    leftFootIndex = Point(0.32f, 0.71f),
                    rightHeel = Point(0.35f, 0.72f),
                    rightFootIndex = Point(0.38f, 0.73f),
                ),
            ),
            observation(slot = 1, feet = null),
            observation(slot = 2, feet = FootLandmarks()),
        )

        val candidates = footCandidatesFromObservations(observations)

        assertEquals(4, candidates.size)
        assertEquals(listOf("左脚踝", "左脚底", "右脚踝", "右脚底"), candidates.map { it.partLabel })
        assertEquals(listOf(0, 0, 0, 0), candidates.map { it.personSlot })
        assertEquals(listOf("ankle", "footBase", "ankle", "footBase"), candidates.map { it.kind })
        assertEquals(0.305f, candidates[1].x, 0.0001f)
        assertEquals(0.71f, candidates[1].y, 0.0001f)
        assertTrue(candidates[0].flatnessScore > candidates[2].flatnessScore)
    }

    @Test
    fun nearbyTapSnapsToNearestFoot() {
        val candidates = listOf(
            FootCandidate(0.30f, 0.70f, "左脚踝", 0, "ankle", 1f),
            FootCandidate(0.60f, 0.70f, "右脚踝", 0, "ankle", 1f),
        )

        val pick = resolveFootAnchor(0.32f, 0.71f, candidates)

        assertTrue(pick.snapped)
        assertEquals("AutoFoot", pick.origin)
        assertEquals("左脚踝", pick.footLabel)
        assertEquals(0.30f, pick.x, 0.0001f)
        assertEquals(0.70f, pick.y, 0.0001f)
    }

    @Test
    fun distantTapKeepsExactManualPosition() {
        val candidates = listOf(FootCandidate(0.30f, 0.70f, "左脚踝", 0, "ankle", 1f))

        val pick = resolveFootAnchor(0.60f, 0.40f, candidates)

        assertFalse(pick.snapped)
        assertEquals("ManualTap", pick.origin)
        assertNull(pick.footLabel)
        assertEquals(0.60f, pick.x, 0.0001f)
        assertEquals(0.40f, pick.y, 0.0001f)
    }

    @Test
    fun candidateButtonTextContainsLabelAndNormalizedPosition() {
        val candidate = FootCandidate(0.324f, 0.689f, "左脚踝", 0, "ankle", 1f)

        val text = footCandidateButtonText(candidate)

        assertTrue(text.contains("左脚踝"))
        assertTrue(text.contains("32%"))
        assertTrue(text.contains("68%"))
        assertEquals(listOf(candidate), sortedCandidateLabels(listOf(candidate)))
    }

    private fun observation(slot: Int, feet: FootLandmarks?) = PoseObservation(
        trackHint = slot,
        leftHip = Point(0.4f, 0.4f),
        rightHip = Point(0.45f, 0.4f),
        confidence = 0.9f,
        boundingBox = null,
        feet = feet,
    )
}
