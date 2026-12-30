package com.sprint.ui.setup

import com.sprint.analysis.PoseObservation
import com.sprint.core.measurement.Point
import kotlin.math.abs
import kotlin.math.hypot

data class FootCandidate(
    val x: Float,
    val y: Float,
    val partLabel: String,
    val personSlot: Int,
    val kind: String,
    val flatnessScore: Float,
)

data class FootAnchorPick(
    val x: Float,
    val y: Float,
    val origin: String,
    val footLabel: String?,
    val snapped: Boolean,
)

fun footCandidatesFromObservations(observations: List<PoseObservation>): List<FootCandidate> {
    val candidates = mutableListOf<FootCandidate>()
    observations.forEachIndexed { personSlot, observation ->
        val feet = observation.feet ?: return@forEachIndexed
        feet.leftAnkle?.let { ankle ->
            candidates += FootCandidate(
                x = ankle.x,
                y = ankle.y,
                partLabel = "左脚踝",
                personSlot = personSlot,
                kind = "ankle",
                flatnessScore = footFlatness(feet.leftHeel, feet.leftFootIndex),
            )
        }
        feet.rightAnkle?.let { ankle ->
            candidates += FootCandidate(
                x = ankle.x,
                y = ankle.y,
                partLabel = "右脚踝",
                personSlot = personSlot,
                kind = "ankle",
                flatnessScore = footFlatness(feet.rightHeel, feet.rightFootIndex),
            )
        }
        footBase(feet.leftHeel, feet.leftFootIndex)?.let { base ->
            candidates += FootCandidate(base.x, base.y, "左脚底", personSlot, "footBase", footFlatness(feet.leftHeel, feet.leftFootIndex))
        }
        footBase(feet.rightHeel, feet.rightFootIndex)?.let { base ->
            candidates += FootCandidate(base.x, base.y, "右脚底", personSlot, "footBase", footFlatness(feet.rightHeel, feet.rightFootIndex))
        }
    }
    return candidates.sortedByDescending { it.flatnessScore }
}

fun resolveFootAnchor(
    tapX: Float,
    tapY: Float,
    candidates: List<FootCandidate>,
    maxSnapDistance: Float = 0.05f,
): FootAnchorPick {
    var nearest: FootCandidate? = null
    var nearestDistance = Float.POSITIVE_INFINITY
    candidates.forEach { candidate ->
        val distance = hypot(candidate.x - tapX, candidate.y - tapY)
        if (distance < nearestDistance) {
            nearest = candidate
            nearestDistance = distance
        }
    }
    val selected = nearest
    return if (selected != null && nearestDistance <= maxSnapDistance) {
        FootAnchorPick(selected.x, selected.y, "AutoFoot", selected.partLabel, snapped = true)
    } else {
        FootAnchorPick(tapX, tapY, "ManualTap", footLabel = null, snapped = false)
    }
}

fun sortedCandidateLabels(candidates: List<FootCandidate>, limit: Int = 8): List<FootCandidate> =
    candidates.sortedWith(compareBy<FootCandidate> { it.x }.thenBy { it.y }.thenBy { it.personSlot })
        .take(limit.coerceAtLeast(0))

fun footCandidateButtonText(c: FootCandidate): String =
    "${c.partLabel} (${(c.x * 100).toInt()}%, ${(c.y * 100).toInt()}%)"

private fun footFlatness(heel: Point?, footIndex: Point?): Float =
    if (heel != null && footIndex != null) 1f / (1f + abs(heel.y - footIndex.y) * 20f) else 0.5f

private fun footBase(heel: Point?, footIndex: Point?): Point? =
    if (heel != null && footIndex != null) {
        Point((heel.x + footIndex.x) / 2f, (heel.y + footIndex.y) / 2f)
    } else {
        null
    }
