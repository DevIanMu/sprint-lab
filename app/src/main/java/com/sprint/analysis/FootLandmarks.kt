package com.sprint.analysis

import com.sprint.core.measurement.Point

data class FootLandmarks(
    val leftAnkle: Point? = null,
    val rightAnkle: Point? = null,
    val leftHeel: Point? = null,
    val rightHeel: Point? = null,
    val leftFootIndex: Point? = null,
    val rightFootIndex: Point? = null,
)

internal fun buildFootLandmarks(
    leftAnkle: HipLandmark,
    rightAnkle: HipLandmark,
    leftHeel: HipLandmark,
    rightHeel: HipLandmark,
    leftFootIndex: HipLandmark,
    rightFootIndex: HipLandmark,
    minVisibility: Float = 0.5f,
): FootLandmarks? {
    val landmarks = FootLandmarks(
        leftAnkle = leftAnkle.point.takeIf { leftAnkle.visibility >= minVisibility },
        rightAnkle = rightAnkle.point.takeIf { rightAnkle.visibility >= minVisibility },
        leftHeel = leftHeel.point.takeIf { leftHeel.visibility >= minVisibility },
        rightHeel = rightHeel.point.takeIf { rightHeel.visibility >= minVisibility },
        leftFootIndex = leftFootIndex.point.takeIf { leftFootIndex.visibility >= minVisibility },
        rightFootIndex = rightFootIndex.point.takeIf { rightFootIndex.visibility >= minVisibility },
    )
    return landmarks.takeIf {
        listOf(
            it.leftAnkle,
            it.rightAnkle,
            it.leftHeel,
            it.rightHeel,
            it.leftFootIndex,
            it.rightFootIndex,
        ).any { point -> point != null }
    }
}
