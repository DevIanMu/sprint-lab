package com.sprint.ui.history

import com.sprint.core.measurement.ProtocolKey
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
import com.sprint.ui.components.formatFriendlyDateTime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

const val PERIOD_DAY_MS: Long = 86_400_000L
const val FLAT_THRESHOLD_PCT: Double = 0.5

enum class PeriodInsightDirection { UP, FLAT, DOWN, INSUFFICIENT, OVERVIEW_ONLY }

data class PeriodInsight(
    val direction: PeriodInsightDirection,
    val headline: String,
    val detail: String,
    val nextStep: String?,
    val currentCount: Int,
    val previousCount: Int,
    val currentAvgMps: Double?,
    val previousAvgMps: Double?,
    val deltaPct: Double?,
    val deltaMps: Double?,
)

val HISTORY_PERIOD_OPTIONS: List<Int?> = listOf(7, 30, 90, null)

fun periodOptionLabel(periodDays: Int?): String = periodDays?.let { "近${it}天" } ?: "全部"

fun periodTagSuffix(periodDays: Int?): String = periodDays?.toString() ?: "all"

fun filterByPeriod(records: List<RecordEntity>, periodDays: Int?, nowEpochMs: Long): List<RecordEntity> {
    if (periodDays == null || periodDays <= 0) return records
    val windowMs = periodDays.toLong() * PERIOD_DAY_MS
    return records.filter { it.createdAtEpochMs in (nowEpochMs - windowMs)..nowEpochMs }
}

fun filterTrendPointsByPeriod(points: List<TrendPoint>, periodDays: Int?, nowEpochMs: Long): List<TrendPoint> {
    if (periodDays == null || periodDays <= 0) return points
    val windowMs = periodDays.toLong() * PERIOD_DAY_MS
    return points.filter { it.createdAtEpochMs in (nowEpochMs - windowMs)..nowEpochMs }
}

fun resolveEffectivePeriodDays(
    requestedPeriodDays: Int?,
    userTouchedPeriod: Boolean,
    records: List<RecordEntity>,
    nowEpochMs: Long,
): Int? {
    if (requestedPeriodDays != 30 || userTouchedPeriod) return requestedPeriodDays
    val recent = filterByPeriod(records, 30, nowEpochMs)
    return if (recent.isEmpty() && records.isNotEmpty()) null else requestedPeriodDays
}

fun evaluatePeriodInsight(
    points: List<TrendPoint>,
    periodDays: Int?,
    nowEpochMs: Long,
): PeriodInsight {
    val valid = points.filter { it.value.isFinite() && it.value > 0.0 }
    if (periodDays == null || periodDays <= 0) {
        if (valid.isEmpty()) {
            return PeriodInsight(
                direction = PeriodInsightDirection.OVERVIEW_ONLY,
                headline = "暂无同协议记录",
                detail = "当前条件下没有可比较的已确认有效记录",
                nextStep = "完成一次有效测试后可在此查看统计。",
                currentCount = 0,
                previousCount = 0,
                currentAvgMps = null,
                previousAvgMps = null,
                deltaPct = null,
                deltaMps = null,
            )
        }
        val avg = valid.map { it.value }.average()
        val best = valid.maxOf { it.value }
        return PeriodInsight(
            direction = PeriodInsightDirection.OVERVIEW_ONLY,
            headline = "全部记录概览",
            detail = "共 ${valid.size} 次有效测试 · 平均 ${fmt2(avg)} m/s · 最佳 ${fmt2(best)} m/s",
            nextStep = "选择具体周期可对比前后阶段变化。",
            currentCount = valid.size,
            previousCount = 0,
            currentAvgMps = avg,
            previousAvgMps = null,
            deltaPct = null,
            deltaMps = null,
        )
    }

    val windowMs = periodDays.toLong() * PERIOD_DAY_MS
    val current = valid.filter { it.createdAtEpochMs in (nowEpochMs - windowMs)..nowEpochMs }
    val previous = valid.filter { it.createdAtEpochMs in (nowEpochMs - 2 * windowMs) until (nowEpochMs - windowMs) }
    val label = periodOptionLabel(periodDays)
    val prevLabel = "前${periodDays}天"
    val curAvg = current.takeIf { it.isNotEmpty() }?.map { it.value }?.average()
    val prevAvg = previous.takeIf { it.isNotEmpty() }?.map { it.value }?.average()

    if (curAvg == null || prevAvg == null || current.size < 2 || previous.size < 2 || prevAvg <= 0.0) {
        return PeriodInsight(
            direction = PeriodInsightDirection.INSUFFICIENT,
            headline = "样本不足",
            detail = "$label 本期 ${current.size} 次 / $prevLabel 上期 ${previous.size} 次，暂不判断趋势",
            nextStep = "各窗口至少 2 次有效测试后再判断趋势变化。",
            currentCount = current.size,
            previousCount = previous.size,
            currentAvgMps = curAvg,
            previousAvgMps = prevAvg,
            deltaPct = null,
            deltaMps = null,
        )
    }

    val deltaPct = (curAvg - prevAvg) / prevAvg * 100.0
    val deltaMps = curAvg - prevAvg
    val direction = when {
        abs(deltaPct) < FLAT_THRESHOLD_PCT -> PeriodInsightDirection.FLAT
        deltaPct >= FLAT_THRESHOLD_PCT -> PeriodInsightDirection.UP
        else -> PeriodInsightDirection.DOWN
    }
    val labelWord = when (direction) {
        PeriodInsightDirection.UP -> "表现上升"
        PeriodInsightDirection.FLAT -> "基本持平"
        else -> "有所回落"
    }
    val nextStep = when (direction) {
        PeriodInsightDirection.UP -> "下一步：在下一次同协议测试中确认这种变化是否延续。"
        PeriodInsightDirection.FLAT -> "下一步：保持同协议测试节奏，继续观察样本积累。"
        else -> "下一步：结合场地与状态复核，在下一次同协议测试中再验证。"
    }
    return PeriodInsight(
        direction = direction,
        headline = "$labelWord ${String.format(Locale.US, "%+.1f%%", deltaPct)}",
        detail = "$label 均值 ${fmt2(curAvg)} m/s · $prevLabel 均值 ${fmt2(prevAvg)} m/s",
        nextStep = nextStep,
        currentCount = current.size,
        previousCount = previous.size,
        currentAvgMps = curAvg,
        previousAvgMps = prevAvg,
        deltaPct = deltaPct,
        deltaMps = deltaMps,
    )
}

data class DailyAverage(
    val dayKey: String,
    val label: String,
    val count: Int,
    val avgSpeedMps: Double,
    val bestSpeedMps: Double,
    val recordIds: List<String>,
)

fun dailyAverages(
    records: List<RecordEntity>,
    protocol: ProtocolKey? = null,
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<DailyAverage> {
    val targetProtocol = protocol ?: records.firstNotNullOfOrNull { HistoryLogic.protocolOf(it) } ?: return emptyList()
    val formatterKey = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
    val formatterLabel = DateTimeFormatter.ofPattern("MM-dd", Locale.US)
    val valid = records.filter { record ->
        record.status == RecordStatus.CONFIRMED &&
            HistoryLogic.protocolOf(record) == targetProtocol &&
            record.speedMps != null &&
            record.speedMps.isFinite() &&
            record.speedMps > 0.0
    }
    return valid.groupBy { record ->
        Instant.ofEpochMilli(record.createdAtEpochMs).atZone(zoneId).toLocalDate()
    }.map { (date: LocalDate, rows: List<RecordEntity>) ->
        val speeds = rows.map { it.speedMps!! }
        DailyAverage(
            dayKey = date.format(formatterKey),
            label = date.format(formatterLabel),
            count = rows.size,
            avgSpeedMps = speeds.average(),
            bestSpeedMps = speeds.max(),
            recordIds = rows.sortedWith(compareByDescending<RecordEntity> { it.createdAtEpochMs }.thenBy { it.id }).map { it.id },
        )
    }.sortedByDescending { it.dayKey }
}

data class HistoryRowDisplay(
    val timeText: String,
    val secondsText: String,
    val speedValue: String,
    val speedUnit: String,
)

fun toHistoryRowDisplay(
    record: RecordEntity,
    nowMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): HistoryRowDisplay {
    val seconds = HistoryLogic.segmentSeconds(record)
    val speed = record.speedMps?.takeIf { it.isFinite() && it > 0.0 }
    return HistoryRowDisplay(
        timeText = formatFriendlyDateTime(record.createdAtEpochMs, nowMs, zoneId),
        secondsText = seconds?.let { String.format(Locale.US, "分段 %.2f s", it) } ?: "耗时不可用",
        speedValue = speed?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
        speedUnit = "m/s",
    )
}

fun formatSpeedDeltaVsPb(latest: RecordEntity, pb: RecordEntity): String {
    val latestSpeed = latest.speedMps?.takeIf { it.isFinite() && it > 0.0 } ?: return "成绩差值暂不可用"
    val pbSpeed = pb.speedMps?.takeIf { it.isFinite() && it > 0.0 } ?: return "成绩差值暂不可用"
    if (latest.id == pb.id) return "当前即同条件最佳"
    val diff = latestSpeed - pbSpeed
    return when {
        abs(diff) < 0.005 -> "与同条件最佳持平"
        diff < 0 -> "比同条件最佳慢 ${fmt2(-diff)} m/s"
        else -> "比同条件最佳快 ${fmt2(diff)} m/s"
    }
}

fun formatLatestHomeSummary(latest: RecordEntity, pb: RecordEntity?): String {
    val speed = latest.speedMps?.takeIf { it.isFinite() && it > 0.0 }?.let { fmt2(it) } ?: "—"
    val seconds = HistoryLogic.segmentSeconds(latest)?.let { String.format(Locale.US, "%.2fs", it) } ?: "耗时不可用"
    val base = "上次测试：$speed m/s · $seconds · ${formatFriendlyDateTime(latest.createdAtEpochMs)}"
    val delta = pb?.let { formatSpeedDeltaVsPb(latest, it) }?.let { "（$it）" }.orEmpty()
    return "$base$delta"
}

fun trendInsufficientNotice(visibleCount: Int, allProtocolCount: Int, periodDays: Int?): String {
    val minPoints = HistoryLogic.MIN_TREND_POINTS
    return if (periodDays != null && visibleCount < minPoints && allProtocolCount >= minPoints) {
        "当前周期内有效记录不足 ${minPoints} 条（本协议共 ${allProtocolCount} 条），可切换「全部」查看趋势"
    } else {
        "再完成 ${(minPoints - visibleCount).coerceAtLeast(1)} 条同条件有效记录后显示趋势"
    }
}

private fun fmt2(value: Double): String = String.format(Locale.US, "%.2f", value)
