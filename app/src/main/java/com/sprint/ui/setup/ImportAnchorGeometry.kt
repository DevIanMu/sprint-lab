package com.sprint.ui.setup

import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val MIN_ANCHOR_COORD = 0.05f
private const val MAX_ANCHOR_COORD = 0.95f
private const val IDEAL_UP_LENGTH = 0.75f
private const val IDEAL_DOWN_LENGTH = 0.01f
private const val MIN_DERIVED_GATE_LENGTH = 0.25f

data class GroundAnchor(
    val x: Float,
    val y: Float,
    val frameIndex: Long,
    val frameTimestampUs: Long,
    val origin: String,
    val footLabel: String? = null,
)

fun deriveParallelGatesFromAnchors(
    startAnchor: GroundAnchor,
    finishAnchor: GroundAnchor,
    angleDeg: Float = 0f,
): GatePair {
    require(angleDeg.isFinite()) { "Gate angle must be finite" }
    val angleRad = (angleDeg * PI / 180.0).toFloat()
    val upX = sin(angleRad)
    val upY = -cos(angleRad)
    return GatePair(
        start = gateThroughAnchor(startAnchor, upX, upY),
        finish = gateThroughAnchor(finishAnchor, upX, upY),
    )
}

private fun gateThroughAnchor(anchor: GroundAnchor, upX: Float, upY: Float): Gate {
    require(anchor.x in MIN_ANCHOR_COORD..MAX_ANCHOR_COORD && anchor.y in MIN_ANCHOR_COORD..MAX_ANCHOR_COORD) {
        "Ground anchor must be inside the safe preview area"
    }
    val upRoom = distanceInsideSafeArea(anchor, upX, upY)
    val downRoom = distanceInsideSafeArea(anchor, -upX, -upY)
    require(upRoom + downRoom >= MIN_DERIVED_GATE_LENGTH) {
        "Ground anchor and angle leave too little room for a gate"
    }

    var upLength = minOf(IDEAL_UP_LENGTH, upRoom)
    var downLength = minOf(IDEAL_DOWN_LENGTH, downRoom)
    val missingLength = MIN_DERIVED_GATE_LENGTH - upLength - downLength
    if (missingLength > 0f) {
        val extraDown = minOf(missingLength, downRoom - downLength)
        downLength += extraDown
        upLength += minOf(missingLength - extraDown, upRoom - upLength)
    }

    return Gate(
        a = Point(anchor.x - upX * downLength, anchor.y - upY * downLength),
        b = Point(anchor.x + upX * upLength, anchor.y + upY * upLength),
    )
}

private fun distanceInsideSafeArea(anchor: GroundAnchor, directionX: Float, directionY: Float): Float {
    var distance = Float.POSITIVE_INFINITY
    if (directionX > 0f) {
        distance = minOf(distance, (MAX_ANCHOR_COORD - anchor.x) / directionX)
    } else if (directionX < 0f) {
        distance = minOf(distance, (MIN_ANCHOR_COORD - anchor.x) / directionX)
    }
    if (directionY > 0f) {
        distance = minOf(distance, (MAX_ANCHOR_COORD - anchor.y) / directionY)
    } else if (directionY < 0f) {
        distance = minOf(distance, (MIN_ANCHOR_COORD - anchor.y) / directionY)
    }
    return distance.coerceAtLeast(0f)
}
