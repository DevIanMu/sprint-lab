package com.sprint.analysis

import com.sprint.core.measurement.Point
import com.sprint.core.measurement.PoseSample
import com.sprint.core.measurement.TimedPoint
import kotlin.math.sqrt

class TrackAssembler(
    private val maxGapFrames: Long = 3,
) {
    private val tracks = mutableListOf<Track>()
    private var nextTrackId = 0L

    init {
        require(maxGapFrames >= 0) { "maxGapFrames must not be negative" }
    }

    fun update(
        frameIndex: Long,
        observations: List<PoseObservation>,
        timestampUs: Long = frameIndex,
    ): List<PoseSample> {
        tracks.removeAll { frameIndex - it.lastFrameIndex > maxGapFrames }
        val detections = observations.map { observation ->
            Detection(
                observation = observation,
                center = observation.boundingBox?.center ?: observation.hipCenter,
            )
        }
        val assignments = assign(detections, frameIndex)
        return observations.mapIndexedNotNull { index, observation ->
            val track = assignments[index] ?: return@mapIndexedNotNull null
            observation.toPoseSample(track.id, frameIndex, timestampUs)
        }
    }

    fun assemble(frames: List<List<PoseObservation>>): List<PoseSample> =
        frames.flatMapIndexed { index, observations ->
            update(index.toLong(), observations)
        }

    private fun assign(detections: List<Detection>, frameIndex: Long): Map<Int, Track> {
        val activeTracks = tracks.sortedBy { it.id }
        val costs = activeTracks.map { track ->
            detections.map { detection ->
                val center = track.center
                if (center != null && detection.center != null) {
                    matchCost(track, detection, center, detection.center)
                        .takeIf { it <= MAX_MATCH_COST }
                } else {
                    null
                }
            }
        }
        val current = IntArray(activeTracks.size) { UNASSIGNED }
        var best = current.copyOf()
        var bestMatchedCount = 0
        var bestTotalCost = 0.0
        val usedDetections = BooleanArray(detections.size)

        fun search(trackIndex: Int, matchedCount: Int, totalCost: Double) {
            if (matchedCount + activeTracks.size - trackIndex < bestMatchedCount) return
            if (trackIndex == activeTracks.size) {
                if (matchedCount > bestMatchedCount ||
                    (matchedCount == bestMatchedCount && totalCost < bestTotalCost)
                ) {
                    best = current.copyOf()
                    bestMatchedCount = matchedCount
                    bestTotalCost = totalCost
                }
                return
            }

            current[trackIndex] = UNASSIGNED
            search(trackIndex + 1, matchedCount, totalCost)
            costs[trackIndex].forEachIndexed { detectionIndex, cost ->
                if (cost == null || usedDetections[detectionIndex]) return@forEachIndexed
                usedDetections[detectionIndex] = true
                current[trackIndex] = detectionIndex
                search(trackIndex + 1, matchedCount + 1, totalCost + cost)
                current[trackIndex] = UNASSIGNED
                usedDetections[detectionIndex] = false
            }
        }
        search(trackIndex = 0, matchedCount = 0, totalCost = 0.0)

        val assignments = mutableMapOf<Int, Track>()
        activeTracks.forEachIndexed { trackIndex, track ->
            val detectionIndex = best[trackIndex]
            if (detectionIndex == UNASSIGNED) return@forEachIndexed
            track.update(frameIndex, detections[detectionIndex])
            assignments[detectionIndex] = track
        }
        detections.forEachIndexed { index, detection ->
            if (index in assignments) return@forEachIndexed
            val track = Track(nextTrackId++, frameIndex, detection.center, detection.observation.boundingBox)
            tracks += track
            assignments[index] = track
        }
        return assignments
    }

    private fun matchCost(track: Track, detection: Detection, first: Point, second: Point): Double {
        val dx = (first.x - second.x).toDouble()
        val dy = (first.y - second.y).toDouble()
        val normalizedDistance = sqrt(dx * dx + dy * dy) / NORMALIZED_DIAGONAL
        val iouDistance = 1.0 - intersectionOverUnion(
            track.boundingBox,
            detection.observation.boundingBox,
        )
        return CENTER_WEIGHT * normalizedDistance + IOU_WEIGHT * iouDistance
    }

    private data class Detection(
        val observation: PoseObservation,
        val center: Point?,
    )

    private data class Track(
        val id: Long,
        var lastFrameIndex: Long,
        var center: Point?,
        var boundingBox: BoundingBox?,
    ) {
        fun update(frameIndex: Long, detection: Detection) {
            lastFrameIndex = frameIndex
            center = detection.center
            boundingBox = detection.observation.boundingBox
        }
    }

    private companion object {
        const val CENTER_WEIGHT = 0.6
        const val IOU_WEIGHT = 0.4
        const val MAX_MATCH_COST = 0.75
        const val NORMALIZED_DIAGONAL = 1.4142135623730951
        const val UNASSIGNED = -1
    }
}

private val PoseObservation.hipCenter: Point?
    get() = when {
        leftHip != null && rightHip != null -> Point(
            (leftHip.x + rightHip.x) / 2,
            (leftHip.y + rightHip.y) / 2,
        )
        leftHip != null -> leftHip
        rightHip != null -> rightHip
        else -> null
    }

private fun PoseObservation.toPoseSample(
    trackId: Long,
    frameIndex: Long,
    timestampUs: Long,
): PoseSample? {
    val center = hipCenter ?: return null
    val finiteConfidence = confidence.takeIf { it.isFinite() } ?: 0f
    val sampleConfidence = if (leftHip != null && rightHip != null) {
        finiteConfidence
    } else {
        finiteConfidence * 0.7f
    }
    return PoseSample(
        trackId = trackId,
        timed = TimedPoint(frameIndex, timestampUs, center),
        confidence = sampleConfidence,
    )
}

private val BoundingBox.center: Point
    get() = Point((left + right) / 2, (top + bottom) / 2)

private fun intersectionOverUnion(first: BoundingBox?, second: BoundingBox?): Double {
    if (first == null || second == null) return 0.0
    val intersectionWidth = maxOf(0f, minOf(first.right, second.right) - maxOf(first.left, second.left))
    val intersectionHeight = maxOf(0f, minOf(first.bottom, second.bottom) - maxOf(first.top, second.top))
    val intersection = intersectionWidth.toDouble() * intersectionHeight
    val union = first.area + second.area - intersection
    return if (union > 0) intersection / union else 0.0
}

private val BoundingBox.area: Double
    get() = maxOf(0f, right - left).toDouble() * maxOf(0f, bottom - top)
