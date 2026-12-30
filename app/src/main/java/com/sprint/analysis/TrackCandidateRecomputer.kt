package com.sprint.analysis

import com.sprint.core.measurement.CandidateFinder
import com.sprint.core.measurement.FrameTime
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.PoseSample

internal fun buildAnalysisResultFromSamples(
    samples: List<PoseSample>,
    frameTimeline: List<FrameTime>,
    allTrackCount: Int,
    measuredFrameRate: Double?,
    actualFrameRate: Double?,
    gates: GatePair,
    distanceM: Double,
): AnalysisResult {
    val candidates = CandidateFinder(gates, distanceM).find(samples)
    val reverseGates = GatePair(
        start = gates.finish.copy(a = gates.finish.b, b = gates.finish.a),
        finish = gates.start.copy(a = gates.start.b, b = gates.start.a),
    )
    val reverseTrackIds = CandidateFinder(reverseGates, distanceM)
        .find(samples)
        .map { it.trackId }
    return AnalysisResult(
        candidates = candidates,
        allTrackCount = allTrackCount,
        discardedReverseTrackIds = reverseTrackIds,
        actualFrameRate = actualFrameRate,
        warnings = if (candidates.isEmpty()) listOf("未找到完整候选") else emptyList(),
        trackSamples = samples,
        frameTimeline = frameTimeline,
        measuredFrameRate = measuredFrameRate,
    )
}

fun recomputeCandidatesFromSamples(
    base: AnalysisResult,
    newGates: GatePair,
    distanceM: Double,
): AnalysisResult = buildAnalysisResultFromSamples(
    samples = base.trackSamples,
    frameTimeline = base.frameTimeline,
    allTrackCount = base.allTrackCount,
    measuredFrameRate = base.measuredFrameRate
        ?: estimateMeasuredFrameRateFromTimestampsUs(base.frameTimeline.map { it.timestampUs }),
    actualFrameRate = base.actualFrameRate,
    gates = newGates,
    distanceM = distanceM,
)
