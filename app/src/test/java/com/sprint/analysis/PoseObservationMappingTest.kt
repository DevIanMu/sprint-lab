package com.sprint.analysis

import com.sprint.core.measurement.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PoseObservationMappingTest {
    @Test
    fun singleVisibleHipIsRetainedWithItsOwnConfidence() {
        val observation = poseObservation(
            trackHint = 2,
            left = HipLandmark(Point(0.2f, 0.3f), 0.8f),
            right = HipLandmark(Point(0.4f, 0.3f), 0.2f),
        )

        assertEquals(2, observation.trackHint)
        assertEquals(Point(0.2f, 0.3f), observation.leftHip)
        assertNull(observation.rightHip)
        assertEquals(0.8f, observation.confidence)
    }

    @Test
    fun twoVisibleHipsUseWeakerHipAsConfidence() {
        val observation = poseObservation(
            trackHint = 0,
            left = HipLandmark(Point(0.2f, 0.3f), 0.8f),
            right = HipLandmark(Point(0.4f, 0.3f), 0.6f),
        )

        assertEquals(Point(0.2f, 0.3f), observation.leftHip)
        assertEquals(Point(0.4f, 0.3f), observation.rightHip)
        assertEquals(0.6f, observation.confidence)
    }

    @Test
    fun visibleLandmarksProduceBoundingBoxAndHiddenLandmarksAreExcluded() {
        val boundingBox = visibleBoundingBox(
            listOf(
                HipLandmark(Point(0.2f, 0.3f), 0.9f),
                HipLandmark(Point(0.6f, 0.8f), 0.7f),
                HipLandmark(Point(-1f, 2f), 0.1f),
            ),
        )

        assertEquals(BoundingBox(0.2f, 0.3f, 0.6f, 0.8f), boundingBox)
    }

    @Test
    fun hiddenHipsHaveZeroConfidence() {
        val observation = poseObservation(
            trackHint = 1,
            left = HipLandmark(Point(0.2f, 0.3f), 0.1f),
            right = HipLandmark(Point(0.4f, 0.3f), 0.2f),
        )

        assertNull(observation.leftHip)
        assertNull(observation.rightHip)
        assertEquals(0f, observation.confidence)
    }
}
