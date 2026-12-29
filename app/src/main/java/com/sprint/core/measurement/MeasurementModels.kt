package com.sprint.core.measurement

data class TimedPoint(
    val frameIndex: Long,
    val timestampUs: Long,
    val point: Point,
)

data class FrameTime(
    val frameIndex: Long,
    val timestampUs: Long,
)

data class CrossingEvent(
    val frameBefore: Long,
    val frameAfter: Long,
    val timestampUs: Long,
)

data class SprintResult(
    val segmentSeconds: Double,
    val speedMps: Double,
) {
    companion object {
        fun fromDistance(distanceM: Double, startUs: Long, finishUs: Long): SprintResult {
            require(distanceM > 0) { "distanceM must be positive" }
            require(finishUs > startUs) { "finish must follow start" }
            val seconds = (finishUs - startUs) / 1_000_000.0
            return SprintResult(seconds, distanceM / seconds)
        }
    }
}

enum class TestTarget {
    GeneralFlying,
    MaxSpeed,
}

data class ProtocolKey(
    val target: TestTarget,
    val runUpCm: Int,
    val distanceMm: Int,
) {
    init {
        require(runUpCm >= 0)
        require(distanceMm > 0)
    }

    fun sameComparableProtocol(other: ProtocolKey): Boolean = this == other
}

data class GatePair(val start: Gate, val finish: Gate)

data class PoseSample(
    val trackId: Long,
    val timed: TimedPoint,
    val confidence: Float,
)

data class AttemptCandidate(
    val trackId: Long,
    val start: CrossingEvent,
    val finish: CrossingEvent,
    val confidence: Float,
    val result: SprintResult,
)
