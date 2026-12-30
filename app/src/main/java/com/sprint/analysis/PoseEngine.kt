package com.sprint.analysis

import com.sprint.core.measurement.Point
import java.io.Closeable

/** Confidence is the weakest retained hip's visibility, or zero when both hips are hidden. */
data class PoseObservation(
    val trackHint: Int,
    val leftHip: Point?,
    val rightHip: Point?,
    val confidence: Float,
    val boundingBox: BoundingBox? = null,
    val feet: FootLandmarks? = null,
)

data class BoundingBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

interface PoseEngine : Closeable {
    fun detect(frame: VideoFrame): List<PoseObservation>
}

internal data class HipLandmark(val point: Point, val visibility: Float)

internal fun poseObservation(
    trackHint: Int,
    left: HipLandmark,
    right: HipLandmark,
    boundingBox: BoundingBox? = visibleBoundingBox(listOf(left, right)),
    feet: FootLandmarks? = null,
): PoseObservation {
    val leftHip = left.point.takeIf { left.visibility >= MIN_HIP_VISIBILITY }
    val rightHip = right.point.takeIf { right.visibility >= MIN_HIP_VISIBILITY }
    val confidence = when {
        leftHip != null && rightHip != null -> minOf(left.visibility, right.visibility)
        leftHip != null -> left.visibility
        rightHip != null -> right.visibility
        else -> 0f
    }
    return PoseObservation(trackHint, leftHip, rightHip, confidence, boundingBox, feet)
}

internal fun visibleBoundingBox(landmarks: List<HipLandmark>): BoundingBox? {
    val visible = landmarks.filter { it.visibility >= MIN_HIP_VISIBILITY }
    if (visible.isEmpty()) return null
    return BoundingBox(
        left = visible.minOf { it.point.x },
        top = visible.minOf { it.point.y },
        right = visible.maxOf { it.point.x },
        bottom = visible.maxOf { it.point.y },
    )
}

private const val MIN_HIP_VISIBILITY = 0.5f
