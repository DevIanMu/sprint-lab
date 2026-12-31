package com.sprint.ui.history

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.data.DraftConfigSnapshot
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
import com.sprint.data.SprintRepository
import com.sprint.ui.components.formatTimingNumber
import com.sprint.ui.review.ReviewPolicy
import kotlinx.coroutines.CancellationException
import java.io.File

enum class TrendMetric { TIME, SPEED }

data class HistoryFilter(
    val target: TestTarget? = null,
    val runUpCm: Int? = null,
    val distanceMm: Int? = null,
    val protocol: ProtocolKey? = null,
)

data class PbLookup(
    val record: RecordEntity? = null,
    val failed: Boolean = false,
)

data class TrendPoint(
    val recordId: String,
    val createdAtEpochMs: Long,
    val value: Double,
)

data class HistoryListResult(
    val records: List<RecordEntity>,
    val availableTargets: List<TestTarget>,
    val availableRunUpsCm: List<Int>,
    val availableDistancesMm: List<Int>,
    val protocols: List<ProtocolKey>,
    val pbByProtocol: Map<ProtocolKey, PbLookup>,
    val failed: Boolean = false,
)

data class HistoryTrendResult(
    val protocol: ProtocolKey,
    val metric: TrendMetric,
    val points: List<TrendPoint>,
    val failed: Boolean = false,
)

data class HistoryDetailData(
    val record: RecordEntity,
    val protocol: ProtocolKey?,
    val snapshot: DraftConfigSnapshot?,
    val siteLabel: String,
    val segmentSeconds: Double?,
    val videoAvailable: Boolean,
    val autoStartUs: Long?,
    val autoFinishUs: Long?,
    val manualStartDeltaUs: Long?,
    val manualFinishDeltaUs: Long?,
    val warnings: List<String>,
)

object HistoryLogic {
    const val MIN_TREND_POINTS = 3

    fun protocolOf(record: RecordEntity): ProtocolKey? {
        val target = runCatching { TestTarget.valueOf(record.target) }.getOrNull() ?: return null
        return runCatching { ProtocolKey(target, record.runUpCm, record.distanceMm) }.getOrNull()
    }

    fun segmentSeconds(record: RecordEntity): Double? {
        val start = record.startUs
        val finish = record.finishUs
        if (start != null && finish != null && finish > start) return (finish - start) / 1_000_000.0
        val speed = record.speedMps
        return if (speed != null && speed.isFinite() && speed > 0.0) {
            (record.distanceMm / 1000.0) / speed
        } else {
            null
        }
    }

    fun filter(records: List<RecordEntity>, filter: HistoryFilter): List<RecordEntity> =
        records.filter { record ->
            if (record.status != RecordStatus.CONFIRMED) return@filter false
            if (filter.protocol != null && protocolOf(record) != filter.protocol) return@filter false
            (filter.target == null || record.target == filter.target.name) &&
                (filter.runUpCm == null || record.runUpCm == filter.runUpCm) &&
                (filter.distanceMm == null || record.distanceMm == filter.distanceMm)
        }.sortedWith(compareByDescending<RecordEntity> { it.createdAtEpochMs }.thenBy { it.id })

    fun activeFilterSummary(filter: HistoryFilter): String {
        val target = filter.target ?: filter.protocol?.target
        val runUp = filter.runUpCm ?: filter.protocol?.runUpCm
        val distance = filter.distanceMm ?: filter.protocol?.distanceMm
        val parts = listOfNotNull(
            target?.let(::targetLabel),
            runUp?.let { "助跑 ${formatTimingNumber(it / 100.0)}m" },
            distance?.let { "分段 ${formatTimingNumber(it / 1000.0)}m" },
        )
        return if (parts.isEmpty()) "全部协议" else parts.joinToString(" · ")
    }

    private fun isRecognitionIncompleteWarning(warning: String): Boolean =
        warning.contains("未找到完整候选") ||
            warning.contains("低置信度分流警告") ||
            warning.contains("识别置信度偏低")

    fun rowWarningText(reviewed: Boolean, warnings: List<String>): String? {
        if (warnings.isEmpty()) return null
        if (!reviewed) return "质量警告：${warnings.joinToString("；")}"
        val hasIncomplete = warnings.any(::isRecognitionIncompleteWarning)
        val factual = warnings.filterNot(::isRecognitionIncompleteWarning)
        return listOfNotNull(
            if (hasIncomplete) "自动识别不完整，结果经人工确认" else null,
            if (factual.isNotEmpty()) "质量提示：${factual.joinToString("；")}" else null,
        ).joinToString("\n")
    }

    fun protocols(records: List<RecordEntity>, filter: HistoryFilter): List<ProtocolKey> =
        filter(records, filter).mapNotNull(::protocolOf).distinct().sortedWith(
            compareBy<ProtocolKey> { it.target.ordinal }.thenBy { it.runUpCm }.thenBy { it.distanceMm },
        )

    fun trendPoints(records: List<RecordEntity>, protocol: ProtocolKey, metric: TrendMetric): List<TrendPoint> =
        records.filter { record ->
            record.status == RecordStatus.CONFIRMED && protocolOf(record) == protocol
        }.mapNotNull { record ->
            val value = when (metric) {
                TrendMetric.TIME -> segmentSeconds(record)
                TrendMetric.SPEED -> record.speedMps?.takeIf { it.isFinite() && it > 0.0 }
            } ?: return@mapNotNull null
            if (!value.isFinite() || value <= 0.0) return@mapNotNull null
            TrendPoint(record.id, record.createdAtEpochMs, value)
        }.sortedWith(compareBy<TrendPoint> { it.createdAtEpochMs }.thenBy { it.recordId })
}

class HistoryQueryService(private val repository: SprintRepository) {
    suspend fun loadList(filter: HistoryFilter = HistoryFilter()): HistoryListResult {
        val allConfirmed = try {
            repository.history()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return HistoryListResult(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyMap(), failed = true)
        }
        val filtered = HistoryLogic.filter(allConfirmed, filter)
        val protocols = HistoryLogic.protocols(allConfirmed, HistoryFilter())
        val pbMap = linkedMapOf<ProtocolKey, PbLookup>()
        for (protocol in protocols) {
            try {
                pbMap[protocol] = PbLookup(record = repository.best(protocol), failed = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                pbMap[protocol] = PbLookup(record = null, failed = true)
            }
        }
        return HistoryListResult(
            records = filtered,
            availableTargets = allConfirmed.mapNotNull { runCatching { TestTarget.valueOf(it.target) }.getOrNull() }.distinct().sortedBy { it.ordinal },
            availableRunUpsCm = allConfirmed.map { it.runUpCm }.distinct().sorted(),
            availableDistancesMm = allConfirmed.map { it.distanceMm }.distinct().sorted(),
            protocols = protocols,
            pbByProtocol = pbMap,
        )
    }

    suspend fun loadTrend(protocol: ProtocolKey, metric: TrendMetric): HistoryTrendResult {
        return try {
            val rows = repository.history(protocol)
            HistoryTrendResult(protocol, metric, HistoryLogic.trendPoints(rows, protocol, metric), failed = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            HistoryTrendResult(protocol, metric, emptyList(), failed = true)
        }
    }
}

object HistoryDetailMapper {
    fun from(
        record: RecordEntity,
        videoAvailable: Boolean = defaultVideoAvailable(record),
    ): HistoryDetailData {
        val snapshot = DraftConfigSnapshotCodec.decode(record.configSnapshotJson)
        val protocol = HistoryLogic.protocolOf(record)
        val warnings = linkedSetOf<String>()
        warnings += snapshot?.qualityWarnings.orEmpty()
        val confidence = record.confidence
        if (confidence != null && confidence.isFinite() && confidence < ReviewPolicy.LOW_CONFIDENCE_THRESHOLD) {
            warnings += "识别置信度偏低（${String.format(java.util.Locale.US, "%.0f", confidence * 100)}%）"
        }
        if (record.videoDeleted) warnings += "原视频已删除，无法复核原始画面"
        val autoStart = record.autoStartUs
        val autoFinish = record.autoFinishUs
        val siteLabel = when {
            !snapshot?.siteName.isNullOrBlank() -> snapshot.siteName!!
            !snapshot?.siteId.isNullOrBlank() -> "场地 ID：${snapshot.siteId}（快照未记录名称）"
            else -> "未记录场地名称"
        }
        return HistoryDetailData(
            record = record,
            protocol = protocol,
            snapshot = snapshot,
            siteLabel = siteLabel,
            segmentSeconds = HistoryLogic.segmentSeconds(record),
            videoAvailable = videoAvailable && !record.videoDeleted,
            autoStartUs = autoStart,
            autoFinishUs = autoFinish,
            manualStartDeltaUs = record.startUs?.let { s -> autoStart?.let { s - it } },
            manualFinishDeltaUs = record.finishUs?.let { f -> autoFinish?.let { f - it } },
            warnings = warnings.toList(),
        )
    }

    private fun defaultVideoAvailable(record: RecordEntity): Boolean {
        if (record.videoDeleted || record.videoUri.isBlank()) return false
        return record.videoUri.startsWith("content://") || File(record.videoUri).isFile
    }
}
