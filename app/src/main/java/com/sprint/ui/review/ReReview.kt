package com.sprint.ui.review

import com.sprint.core.measurement.FrameTime
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
import com.sprint.data.resolvedMeasurementFromSnapshotJson
import com.sprint.ui.SprintDestination

fun nearestFrameToTimestamp(timeline: List<FrameTime>, targetUs: Long?): Pair<Long, Long> {
    if (timeline.isEmpty()) return 0L to (targetUs ?: 0L)
    val target = targetUs ?: return timeline.first().let { it.frameIndex to it.timestampUs }
    val nearest = timeline.minByOrNull { kotlin.math.abs(it.timestampUs - target) } ?: return 0L to target
    return nearest.frameIndex to nearest.timestampUs
}

fun reReviewDestinationForRecord(
    record: RecordEntity,
    videoPath: String? = null,
    stagedVideoPath: String? = null,
    currentFrame: Long = 0L,
    currentFrameUs: Long? = null,
): SprintDestination.Review? {
    if (record.status != RecordStatus.CONFIRMED) return null
    val resolved = resolvedMeasurementFromSnapshotJson(record.configSnapshotJson) ?: return null
    if (!resolved.gatesVerified) return null
    val snapshot = DraftConfigSnapshotCodec.decode(record.configSnapshotJson) ?: return null
    val resolvedVideoPath = videoPath ?: record.videoUri
    if (resolvedVideoPath.isBlank()) return null
    return SprintDestination.Review(
        draftId = record.id,
        videoPath = resolvedVideoPath,
        startUs = record.startUs,
        finishUs = record.finishUs,
        currentFrame = currentFrame,
        currentFrameUs = currentFrameUs ?: record.startUs ?: 0L,
        suggestedStartUs = record.autoStartUs ?: record.startUs,
        suggestedFinishUs = record.autoFinishUs ?: record.finishUs,
        lowConfidence = false,
        candidateCount = record.candidateCount,
        trackId = snapshot.selectedTrackId,
        frozenConfigJson = resolved.configSnapshotJson,
        reReviewRecordId = record.id,
        reReviewStagedVideoPath = stagedVideoPath,
    )
}
