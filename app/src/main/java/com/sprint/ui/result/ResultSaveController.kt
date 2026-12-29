package com.sprint.ui.result

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.SprintResult
import com.sprint.core.measurement.TestTarget
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.DraftMeasurementConfigStore
import com.sprint.data.RecordEntity
import com.sprint.data.SprintRepository
import com.sprint.data.VideoStore
import kotlinx.coroutines.CancellationException

data class ResultComparison(
    val recentRecord: RecordEntity?,
    val recentDeltaSeconds: Double?,
    val bestBefore: RecordEntity?,
    val wouldSetPb: Boolean,
    val pbQueryFailed: Boolean = false,
    val recentQueryFailed: Boolean = false,
)

data class ResultSaveRequest(
    val draftId: String,
    val protocol: ProtocolKey,
    val videoPath: String?,
    val configSnapshotJson: String?,
    val startUs: Long,
    val finishUs: Long,
    val reviewed: Boolean,
    val lowConfidence: Boolean,
    val candidateCount: Int,
    val gatesVerified: Boolean = false,
    val confidence: Double? = null,
    val autoStartUs: Long? = null,
    val autoFinishUs: Long? = null,
    val selectedTrackId: Long? = null,
    val actualFps: Double? = null,
    val qualityWarnings: List<String> = emptyList(),
)

sealed interface ResultSaveOutcome {
    val videoRetained: Boolean

    data class Success(
        val record: RecordEntity,
        val isPb: Boolean,
        val recentDeltaSeconds: Double?,
        val pbQueryFailed: Boolean = false,
    ) : ResultSaveOutcome {
        override val videoRetained: Boolean get() = true
    }

    data class Blocked(val reason: String) : ResultSaveOutcome {
        override val videoRetained: Boolean get() = true
    }

    data class Failed(
        val message: String,
        val cause: Throwable,
        override val videoRetained: Boolean = true,
    ) : ResultSaveOutcome
}

data class DraftDeleteOutcome(
    val deleted: Boolean,
    val videoDeleted: Boolean,
    val message: String? = null,
)

class ResultSaveController(
    private val repository: SprintRepository,
    private val configStore: DraftMeasurementConfigStore? = null,
) {
    suspend fun compare(
        protocol: ProtocolKey,
        excludeId: String,
        startUs: Long,
        finishUs: Long,
    ): ResultComparison {
        val recentQuery = runCatching { repository.recentConfirmed(protocol, excludeId = excludeId) }
        val bestQuery = runCatching { repository.best(protocol) }
        val recent = recentQuery.getOrNull()
        val best = bestQuery.getOrNull()
        val pbQueryFailed = bestQuery.isFailure
        val recentQueryFailed = recentQuery.isFailure
        val distanceM = protocol.distanceMm / 1000.0
        val currentSeconds = if (finishUs > startUs) (finishUs - startUs) / 1_000_000.0 else null
        val currentSpeed = currentSeconds?.takeIf { it > 0 }?.let { distanceM / it }
        val recentSeconds = recent?.let { segmentSeconds(it, distanceM) }
        val delta = if (currentSeconds != null && recentSeconds != null) currentSeconds - recentSeconds else null
        val bestSpeed = best?.speedMps
        val wouldPb = !pbQueryFailed && currentSpeed != null && (bestSpeed == null || currentSpeed > bestSpeed)
        return ResultComparison(recent, delta, best, wouldPb, pbQueryFailed, recentQueryFailed)
    }

    suspend fun save(request: ResultSaveRequest): ResultSaveOutcome {
        if (request.startUs < 0L || request.finishUs <= request.startUs) {
            return ResultSaveOutcome.Blocked("起终点时间无效（起点须早于终点），未写入数据库；原视频已保留")
        }
        if (!request.gatesVerified) {
            return ResultSaveOutcome.Blocked(
                "门线未经本次录像门线快照或人工标定确认（当前仅为占位门线），禁止保存正式成绩或更新 PB；仅修改时间不能替代门线标定，请在真实帧标定门线并保存快照后重跑分析。原视频已保留",
            )
        }
        if (!com.sprint.ui.review.ReviewPolicy.canSave(request.lowConfidence, request.reviewed)) {
            return ResultSaveOutcome.Blocked("低置信度成绩必须先在关键帧复核页确认复核（reviewed=true）后才能保存；原视频已保留")
        }

        val enrichedSnapshotJson = enrichSnapshot(request)
        enrichedSnapshotJson?.takeIf { it.isNotBlank() && it != "{}" }?.let { json ->
            runCatching { configStore?.write(request.draftId, json) }
        }

        val existing = try {
            repository.byId(request.draftId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return ResultSaveOutcome.Failed(
                message = "读取草稿数据库失败：${failure.readableMessage()}。原视频已保留，可重试保存。",
                cause = failure,
            )
        }

        if (existing != null) {
            val existingProtocol = runCatching {
                ProtocolKey(TestTarget.valueOf(existing.target), existing.runUpCm, existing.distanceMm)
            }.getOrNull()
            if (existingProtocol == null || !existingProtocol.sameComparableProtocol(request.protocol)) {
                return ResultSaveOutcome.Blocked(
                    "协议不一致：本次测量协议（${request.protocol.target.name}/${request.protocol.runUpCm}/${request.protocol.distanceMm}）与草稿记录协议（${existing.target}/${existing.runUpCm}/${existing.distanceMm}）不一致，已拒绝 confirm。原视频已保留",
                )
            }
        }

        if (existing == null) {
            try {
                repository.createDraft(
                    protocol = request.protocol,
                    videoUri = request.videoPath.orEmpty(),
                    configSnapshotJson = enrichedSnapshotJson ?: "{}",
                    candidateCount = request.candidateCount,
                    id = request.draftId,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                return ResultSaveOutcome.Failed(
                    message = "草稿数据库写入失败：${failure.readableMessage()}。原视频已保留，可重试保存。",
                    cause = failure,
                )
            }
        }

        val comparison = compare(request.protocol, request.draftId, request.startUs, request.finishUs)
        val speed = try {
            SprintResult.fromDistance(request.protocol.distanceMm / 1000.0, request.startUs, request.finishUs).speedMps
        } catch (failure: Throwable) {
            return ResultSaveOutcome.Blocked("成绩计算参数无效：${failure.readableMessage()}")
        }

        val confirmed = try {
            repository.confirm(
                id = request.draftId,
                startUs = request.startUs,
                finishUs = request.finishUs,
                speedMps = speed,
                reviewed = request.reviewed,
                candidateCount = request.candidateCount,
                videoUri = request.videoPath,
                configSnapshotJson = enrichedSnapshotJson,
                confidence = request.confidence?.takeIf { it.isFinite() },
                autoStartUs = request.autoStartUs,
                autoFinishUs = request.autoFinishUs,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return ResultSaveOutcome.Failed(
                message = "保存失败：${failure.readableMessage()}。原视频已保留，数据库未部分确认，可重试保存。",
                cause = failure,
            )
        }

        val bestAfterQuery = runCatching { repository.best(request.protocol) }
        val bestAfter = bestAfterQuery.getOrNull()
        val isPb = !bestAfterQuery.isFailure && bestAfter != null && bestAfter.id == request.draftId
        return ResultSaveOutcome.Success(
            record = confirmed,
            isPb = isPb,
            recentDeltaSeconds = comparison.recentDeltaSeconds,
            pbQueryFailed = bestAfterQuery.isFailure,
        )
    }

    suspend fun deleteDraft(
        draftId: String,
        videoPath: String?,
        videoStore: VideoStore? = null,
    ): DraftDeleteOutcome {
        val deleted = try {
            repository.deleteDraft(draftId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return DraftDeleteOutcome(false, false, "删除草稿失败：${failure.readableMessage()}，草稿与视频均保留")
        }
        if (!deleted) {
            return DraftDeleteOutcome(false, false, "该记录已是正式成绩或不存在，未删除；CONFIRMED 记录与视频保持原样")
        }
        val videoDeleted = videoStore?.deleteOwnedFile(videoPath) ?: false
        val note = if (videoPath != null && !videoDeleted) {
            "草稿记录已删除；视频不在受管视频目录内或已不存在，未删除目录外文件"
        } else {
            null
        }
        return DraftDeleteOutcome(true, videoDeleted, note)
    }

    private fun enrichSnapshot(request: ResultSaveRequest): String? {
        val json = request.configSnapshotJson ?: return null
        val hasEvidence = request.selectedTrackId != null || request.actualFps != null || request.qualityWarnings.isNotEmpty()
        if (!hasEvidence) return json
        val decoded = DraftConfigSnapshotCodec.decode(json) ?: return json
        return DraftConfigSnapshotCodec.encode(
            decoded.copy(
                selectedTrackId = request.selectedTrackId ?: decoded.selectedTrackId,
                actualFps = request.actualFps ?: decoded.actualFps,
                qualityWarnings = (decoded.qualityWarnings + request.qualityWarnings).distinct(),
            ),
        )
    }

    private fun segmentSeconds(record: RecordEntity, distanceM: Double): Double? {
        val s = record.startUs
        val f = record.finishUs
        if (s != null && f != null && f > s) return (f - s) / 1_000_000.0
        val speed = record.speedMps
        return if (speed != null && speed > 0.0 && speed.isFinite()) distanceM / speed else null
    }

    private fun Throwable.readableMessage(): String = message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
}
