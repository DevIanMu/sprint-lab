package com.sprint.analysis

import com.sprint.core.measurement.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FootLandmarksTest {
    @Test
    fun `all hidden foot landmarks produce null`() {
        val feet = buildFootLandmarks(
            leftAnkle = landmark(0.1f, 0.49f),
            rightAnkle = landmark(0.2f, 0.1f),
            leftHeel = landmark(0.3f, 0f),
            rightHeel = landmark(0.4f, 0.2f),
            leftFootIndex = landmark(0.5f, 0.3f),
            rightFootIndex = landmark(0.6f, 0.4f),
        )

        assertNull(feet)
    }

    @Test
    fun `visibility threshold retains each mapped foot point independently`() {
        val feet = buildFootLandmarks(
            leftAnkle = landmark(0.1f, 0.5f),
            rightAnkle = landmark(0.2f, 0.6f),
            leftHeel = landmark(0.3f, 0.49f),
            rightHeel = landmark(0.4f, 0.7f),
            leftFootIndex = landmark(0.5f, 0.8f),
            rightFootIndex = landmark(0.6f, 0.1f),
            minVisibility = 0.5f,
        )

        assertEquals(Point(0.1f, 1f), feet?.leftAnkle)
        assertEquals(Point(0.2f, 1f), feet?.rightAnkle)
        assertNull(feet?.leftHeel)
        assertEquals(Point(0.4f, 1f), feet?.rightHeel)
        assertEquals(Point(0.5f, 1f), feet?.leftFootIndex)
        assertNull(feet?.rightFootIndex)
    }

    private fun landmark(x: Float, visibility: Float) = HipLandmark(Point(x, 1f), visibility)
}
