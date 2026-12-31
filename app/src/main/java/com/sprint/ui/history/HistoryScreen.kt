package com.sprint.ui.history

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sprint.analysis.decodeFramesNearTimestamps
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.RecordEntity
import com.sprint.ui.InfoPageShell
import com.sprint.ui.components.ClipPlaybackDialog
import com.sprint.ui.components.SprintBadge
import com.sprint.ui.components.SprintCardSurface
import com.sprint.ui.components.SprintMeasureText
import com.sprint.ui.components.SprintSecondaryButton
import com.sprint.ui.components.formatFriendlyDateTime
import com.sprint.ui.components.formatTimingNumber
import com.sprint.ui.review.ReviewPolicy
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    result: HistoryListResult?,
    filter: HistoryFilter,
    trend: HistoryTrendResult?,
    trendProtocol: ProtocolKey?,
    trendMetric: TrendMetric,
    onFilterChange: (HistoryFilter) -> Unit,
    onTrendProtocolChange: (ProtocolKey) -> Unit,
    onOpenDetail: (String) -> Unit,
    onRetry: () -> Unit,
    onTab: (com.sprint.ui.SprintDestination) -> Unit,
    modifier: Modifier = Modifier,
    periodDays: Int? = null,
    onPeriodChange: (Int?) -> Unit = {},
    nowEpochMs: Long = System.currentTimeMillis(),
) {
    var filtersExpanded by remember { mutableStateOf(false) }
    var viewByDay by remember { mutableStateOf(false) }
    var expandedDay by remember { mutableStateOf<String?>(null) }

    val displayRecords = remember(result?.records, filter, periodDays, nowEpochMs) {
        filterByPeriod(HistoryLogic.filter(result?.records.orEmpty(), filter), periodDays, nowEpochMs)
    }
    val visiblePoints = remember(trend?.points, periodDays, nowEpochMs) {
        filterTrendPointsByPeriod(trend?.points.orEmpty(), periodDays, nowEpochMs)
    }
    val protocols = result?.protocols.orEmpty()
    val showTargetInTab = protocols.map { it.target }.distinct().size > 1
    val selectedTabProtocol = filter.protocol ?: trendProtocol
    val trendQueryFailed = result?.failed == true || trend?.failed == true
    val trendAligned = trend != null && !trendQueryFailed && trendProtocol != null &&
        trend.protocol == trendProtocol && trend.metric == trendMetric

    InfoPageShell(selectedTab = "history", onTab = onTab, modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("记录", color = SprintColors.Ink, style = SprintType.HeadingLg, modifier = Modifier.testTag("historyTitle"))
            SprintSecondaryButton(
                text = if (filtersExpanded) "收起筛选" else "筛选",
                onClick = { filtersExpanded = !filtersExpanded },
                tag = "historyFilterToggle",
            )
        }
        Text("只统计已确认正式成绩；不同目标、助跑或分段距离分开比较。", color = SprintColors.InkMuted, style = SprintType.Caption)

        val filterSummary = HistoryLogic.activeFilterSummary(filter)
        Text(
            text = when {
                result == null -> "$filterSummary · 正在读取记录数…"
                result.failed -> "$filterSummary · 记录数不可用（查询异常）"
                else -> "$filterSummary · 共 ${result.records.size} 条已确认记录"
            },
            color = if (filter == HistoryFilter()) SprintColors.InkMuted else SprintColors.TagSageInk,
            style = SprintType.BodyMedium,
            modifier = Modifier.testTag("historyFilterSummary"),
        )

        if (filtersExpanded) {
            SprintCardSurface {
                Text("筛选记录", color = SprintColors.Ink, style = SprintType.HeadingSm)
                FilterRow(label = "测试目标") {
                    if (result != null) {
                        result.availableTargets.forEach { target ->
                            FilterPill(
                                text = targetLabel(target),
                                selected = filter.target == target,
                                onClick = { onFilterChange(filter.copy(protocol = null, target = if (filter.target == target) null else target)) },
                                tag = "historyFilterTarget_${target.name}",
                            )
                        }
                    }
                }
                FilterRow(label = "助跑距离") {
                    result?.availableRunUpsCm.orEmpty().forEach { cm ->
                        FilterPill(
                            text = "${formatTimingNumber(cm / 100.0)}m",
                            selected = filter.runUpCm == cm,
                            onClick = { onFilterChange(filter.copy(protocol = null, runUpCm = if (filter.runUpCm == cm) null else cm)) },
                            tag = "historyFilterRunUp_$cm",
                        )
                    }
                }
                FilterRow(label = "分段距离") {
                    result?.availableDistancesMm.orEmpty().forEach { mm ->
                        FilterPill(
                            text = "${formatTimingNumber(mm / 1000.0)}m",
                            selected = filter.distanceMm == mm,
                            onClick = { onFilterChange(filter.copy(protocol = null, distanceMm = if (filter.distanceMm == mm) null else mm)) },
                            tag = "historyFilterDistance_$mm",
                        )
                    }
                }
                SprintSecondaryButton(
                    text = "清除筛选",
                    onClick = { onFilterChange(HistoryFilter()) },
                    modifier = Modifier.testTag("historyFilterClear"),
                )
            }
        }

        if (protocols.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                protocols.forEach { p ->
                    val label = (if (showTargetInTab) targetLabel(p.target) + " · " else "") +
                        "${formatTimingNumber(p.distanceMm / 1000.0)}m · 助跑${formatTimingNumber(p.runUpCm / 100.0)}m"
                    AccentPill(
                        text = label,
                        selected = selectedTabProtocol == p,
                        onClick = {
                            onFilterChange(HistoryFilter(protocol = p))
                            onTrendProtocolChange(p)
                        },
                        tag = "historyProtocolTab_${p.target.name}_${p.runUpCm}_${p.distanceMm}",
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HISTORY_PERIOD_OPTIONS.forEach { days ->
                AccentPill(
                    text = periodOptionLabel(days),
                    selected = periodDays == days,
                    onClick = { onPeriodChange(days) },
                    tag = "historyPeriod_${periodTagSuffix(days)}",
                )
            }
        }

        if (protocols.isNotEmpty() && !trendQueryFailed) {
            val insight = remember(trend?.points, trendAligned, periodDays, nowEpochMs) {
                trend?.takeIf { trendAligned }?.let { t -> evaluatePeriodInsight(t.points, periodDays, nowEpochMs) }
            }
            SprintCardSurface(modifier = Modifier.testTag("historyInsightCard")) {
                if (insight != null) {
                    Text(
                        insight.headline,
                        color = if (insight.direction == PeriodInsightDirection.UP) SprintColors.TagSageInk else SprintColors.Ink,
                        style = SprintType.HeadingMd,
                        modifier = Modifier.testTag("historyInsightHeadline"),
                    )
                    Text(insight.detail, color = SprintColors.Ink, style = SprintType.DataNumber, modifier = Modifier.testTag("historyInsightDetail"))
                    insight.nextStep?.let { step ->
                        Text(step, color = SprintColors.InkMuted, style = SprintType.Caption)
                    }
                } else {
                    Text("当前状态读取中…", color = SprintColors.InkMuted, style = SprintType.Body)
                }
            }
        }

        if (result?.pbByProtocol?.values?.any { it.failed } == true) {
            Text(
                "PB 查询异常，暂不可比较（不等于无记录）",
                color = SprintColors.AccentOrange,
                style = SprintType.Caption,
                modifier = Modifier.testTag("historyPbUnavailable"),
            )
        }

        SprintCardSurface {
            Text("同协议趋势", color = SprintColors.Ink, style = SprintType.HeadingSm)
            Text(
                if (trendProtocol != null) {
                    "当前比较协议：${targetLabel(trendProtocol.target)} · 助跑 ${formatTimingNumber(trendProtocol.runUpCm / 100.0)}m · 分段 ${formatTimingNumber(trendProtocol.distanceMm / 1000.0)}m"
                } else {
                    "尚未选择比较协议"
                },
                color = SprintColors.TagSageInk,
                style = SprintType.Caption,
                modifier = Modifier.testTag("historyTrendProtocolLabel"),
            )
            when {
                result?.failed == true -> Text(
                    "历史记录查询异常，趋势暂不可比较（不等于无记录）",
                    color = SprintColors.AccentOrange,
                    style = SprintType.BodyMedium,
                    modifier = Modifier.testTag("historyTrendError"),
                )
                result != null && result.protocols.isEmpty() -> Text(
                    "当前筛选条件下暂无可比较协议",
                    color = SprintColors.InkMuted,
                    style = SprintType.Body,
                    modifier = Modifier.testTag("historyTrendNoProtocol"),
                )
                trend == null ||
                    trendProtocol == null ||
                    trend.protocol != trendProtocol ||
                    trend.metric != trendMetric -> Text(
                    "趋势读取中…",
                    color = SprintColors.InkMuted,
                    style = SprintType.Body,
                    modifier = Modifier.testTag("historyTrendLoading"),
                )
                trend.failed -> Text(
                    "趋势查询异常，当前协议成绩不可比较（不等于无记录）",
                    color = SprintColors.AccentOrange,
                    style = SprintType.BodyMedium,
                    modifier = Modifier.testTag("historyTrendError"),
                )
                visiblePoints.size < HistoryLogic.MIN_TREND_POINTS -> Text(
                    trendInsufficientNotice(visiblePoints.size, trend.points.size, periodDays),
                    color = SprintColors.InkMuted,
                    style = SprintType.Body,
                    modifier = Modifier.testTag("historyTrendNotice"),
                )
                else -> {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Text("单位：${if (trendMetric == TrendMetric.TIME) "s" else "m/s"}", color = SprintColors.InkMuted, style = SprintType.Caption)
                    }
                    TrendChart(visiblePoints, trendMetric)
                    val unit = if (trendMetric == TrendMetric.TIME) "s" else "m/s"
                    val values = visiblePoints.map { it.value }
                    val avg = values.average()
                    val summaryValue = if (trendMetric == TrendMetric.TIME) values.min() else values.max()
                    Text(
                        "本周期共 ${visiblePoints.size} 条 · 均值 ${formatMetricValue(avg, trendMetric)} $unit · " +
                            "${if (trendMetric == TrendMetric.TIME) "最快" else "最佳"} ${formatMetricValue(summaryValue, trendMetric)} $unit",
                        color = SprintColors.Ink,
                        style = SprintType.DataNumber,
                        modifier = Modifier.testTag("historyTrendSummary"),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("成绩明细", color = SprintColors.Ink, style = SprintType.HeadingSm)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AccentPill(text = "逐次", selected = !viewByDay, onClick = { viewByDay = false }, tag = "historyViewByRecords")
                AccentPill(text = "按天均值", selected = viewByDay, onClick = { viewByDay = true }, tag = "historyViewByDay")
            }
        }

        when {
            result == null -> Text("正在读取历史记录…", color = SprintColors.InkMuted, style = SprintType.Body)
            result.failed -> {
                Text(
                    "历史记录查询异常，暂不可比较（并非无记录）",
                    color = SprintColors.AccentOrange,
                    style = SprintType.Body,
                    modifier = Modifier.testTag("historyListError"),
                )
                SprintSecondaryButton(text = "重试查询", onClick = onRetry, tag = "historyRetryButton")
            }
            displayRecords.isEmpty() -> Text(
                if (periodDays != null && result.records.isNotEmpty()) "该周期内无已确认正式记录，可切换全部查看" else "当前筛选条件下无已确认正式记录",
                color = SprintColors.InkMuted,
                style = SprintType.Body,
            )
            !viewByDay -> displayRecords.forEach { record ->
                HistoryRowCard(record = record, onClick = { onOpenDetail(record.id) })
            }
            else -> {
                val byId = displayRecords.associateBy { it.id }
                val averages = dailyAverages(displayRecords, protocol = filter.protocol ?: trendProtocol)
                if (averages.isEmpty()) {
                    Text("当前条件下无可聚合的速度记录", color = SprintColors.InkMuted, style = SprintType.Body)
                } else {
                    averages.forEach { day ->
                        val expanded = expandedDay == day.dayKey
                        SprintCardSurface(
                            modifier = Modifier
                                .testTag("historyDailyRow_${day.dayKey}")
                                .clickable { expandedDay = if (expanded) null else day.dayKey },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(day.label, color = SprintColors.Ink, style = SprintType.HeadingSm)
                                    Text("基于 ${day.count} 次测试的平均值", color = SprintColors.InkMuted, style = SprintType.Caption)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SprintMeasureText(
                                        value = String.format(Locale.US, "%.2f", day.avgSpeedMps),
                                        unit = "m/s",
                                        color = SprintColors.Ink,
                                        style = SprintType.Stat,
                                        modifier = Modifier.testTag("historyDailyAvgSpeed_${day.dayKey}"),
                                    )
                                    Text(if (expanded) "⌃" else "›", color = SprintColors.InkMuted, style = SprintType.HeadingSm)
                                }
                            }
                        }
                        if (expanded) {
                            day.recordIds.mapNotNull { byId[it] }.forEach { record ->
                                HistoryRowCard(record = record, onClick = { onOpenDetail(record.id) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = SprintColors.InkMuted, style = SprintType.Caption)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = { content() })
    }
}

@Composable
private fun FilterPill(text: String, selected: Boolean, onClick: () -> Unit, tag: String) {
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(SprintShapes.Full)
            .background(if (selected) SprintColors.TintMint else SprintColors.FillSubtle)
            .border(BorderStroke(1.dp, if (selected) SprintColors.AccentSage else SprintColors.HairlineSoft), SprintShapes.Full)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) SprintColors.TagSageInk else SprintColors.Ink, style = SprintType.BodyMedium, maxLines = 1)
    }
}

@Composable
private fun AccentPill(text: String, selected: Boolean, onClick: () -> Unit, tag: String) {
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(SprintShapes.Full)
            .background(if (selected) SprintColors.TintPeach else SprintColors.FillSubtle)
            .border(BorderStroke(1.dp, if (selected) SprintColors.Primary else SprintColors.HairlineSoft), SprintShapes.Full)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) SprintColors.PrimaryCompact else SprintColors.Ink,
            style = SprintType.BodyMedium,
            maxLines = 1,
        )
    }
}

private fun formatMetricValue(value: Double, metric: TrendMetric): String =
    String.format(Locale.US, if (metric == TrendMetric.TIME) "%.3f" else "%.2f", value)

@Composable
private fun TrendChart(points: List<TrendPoint>, metric: TrendMetric) {
    val lineColor = if (metric == TrendMetric.TIME) SprintColors.LinkBlue else SprintColors.TagSageInk
    val gridColor = SprintColors.Hairline
    val inkMutedColor = SprintColors.InkMuted
    val labelColor = SprintColors.Ink
    val primaryColor = SprintColors.PrimaryCompact
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .background(SprintColors.SurfaceIdle, SprintShapes.Sm)
            .testTag("historyTrendChart"),
    ) {
        val padLeft = 26.dp.toPx()
        val padRight = 26.dp.toPx()
        val padTop = 28.dp.toPx()
        val padBottom = 52.dp.toPx()
        val w = (size.width - padLeft - padRight).coerceAtLeast(1f)
        val h = (size.height - padTop - padBottom).coerceAtLeast(1f)
        drawLine(gridColor, Offset(padLeft, size.height - padBottom), Offset(size.width - padRight, size.height - padBottom), 1.dp.toPx())

        val values = points.map { it.value }
        val minV = values.minOrNull() ?: 0.0
        val maxV = values.maxOrNull() ?: 1.0
        val span = (maxV - minV).takeIf { it > 1e-9 } ?: 1.0
        val meanValue = values.average()
        val meanFraction = (((meanValue - minV) / span).coerceIn(0.0, 1.0)).toFloat()
        val refY = (padTop + h) - (h * meanFraction)

        drawLine(
            color = lineColor.copy(alpha = 0.45f),
            start = Offset(padLeft, refY),
            end = Offset(size.width - padRight, refY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)),
        )

        val coords = points.mapIndexed { index, point ->
            val x = if (points.size == 1) padLeft + w / 2 else padLeft + w * index / (points.size - 1)
            val y = (padTop + h) - (h * ((point.value - minV) / span)).toFloat()
            Offset(x, y)
        }
        coords.zipWithNext().forEach { (a, b) -> drawLine(lineColor, a, b, strokeWidth = 2.5.dp.toPx()) }

        val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11.dp.toPx()
            color = labelColor.toArgb()
            textAlign = android.graphics.Paint.Align.CENTER
        }
        val datePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11.dp.toPx()
            color = inkMutedColor.toArgb()
            textAlign = android.graphics.Paint.Align.LEFT
        }
        val dateFormat = SimpleDateFormat("MM-dd", Locale.US)

        coords.forEachIndexed { index, offset ->
            drawCircle(primaryColor, radius = 4.dp.toPx(), center = offset)
            if (index == 0 || index == coords.lastIndex || points[index].value == maxV) {
                val text = String.format(Locale.US, "%.2f", points[index].value)
                val halfW = labelPaint.measureText(text) / 2f
                val tx = offset.x.coerceIn(padLeft + halfW, size.width - padRight - halfW)
                val ty = if (index == coords.lastIndex && index != 0 && points[index].value < meanValue) {
                    offset.y + 22.dp.toPx()
                } else {
                    (offset.y - 10.dp.toPx()).coerceAtLeast(14.dp.toPx())
                }
                drawContext.canvas.nativeCanvas.drawText(text, tx, ty, labelPaint)
            }
        }
        drawContext.canvas.nativeCanvas.drawText(dateFormat.format(Date(points.first().createdAtEpochMs)), padLeft, size.height - 8.dp.toPx(), datePaint)
        datePaint.textAlign = android.graphics.Paint.Align.RIGHT
        drawContext.canvas.nativeCanvas.drawText(dateFormat.format(Date(points.last().createdAtEpochMs)), size.width - padRight, size.height - 8.dp.toPx(), datePaint)
    }
}

@Composable
private fun HistoryRowCard(record: RecordEntity, onClick: () -> Unit) {
    val display = remember(record.id, record.createdAtEpochMs, record.startUs, record.finishUs, record.speedMps, record.distanceMm) {
        toHistoryRowDisplay(record)
    }
    SprintCardSurface(modifier = Modifier.testTag("historyRow_${record.id}").clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    display.timeText,
                    color = SprintColors.Ink,
                    style = SprintType.DataNumber,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("historyMeta_${record.id}"),
                )
                Text(
                    display.secondsText,
                    color = SprintColors.InkMuted,
                    style = SprintType.BodyMedium,
                    modifier = Modifier.testTag("historyDuration_${record.id}"),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SprintMeasureText(
                    value = display.speedValue,
                    unit = display.speedUnit,
                    color = SprintColors.Ink,
                    modifier = Modifier.testTag("historySpeed_${record.id}"),
                    style = SprintType.StatLg,
                )
                Text("›", color = SprintColors.InkMuted, style = SprintType.HeadingSm)
            }
        }
    }
}

@Composable
fun HistoryDetailScreen(
    detail: HistoryDetailData?,
    onBack: () -> Unit,
    onDeleteVideoConfirmed: (String) -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    queryError: String? = null,
    onRetry: () -> Unit = {},
    noticeMessage: String? = null,
    notFound: Boolean = false,
    onDeleteRecord: (String) -> Unit = {},
    onReReview: (String) -> Unit = {},
) {
    var playWindow by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var playTitle by remember { mutableStateOf("回放") }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDeleteRecordConfirm by remember { mutableStateOf(false) }
    val record = detail?.record
    val frameMap = remember(record?.id, record?.updatedAtEpochMs) { mutableStateOf<Map<Long, Bitmap>>(emptyMap()) }

    LaunchedEffect(record?.id, record?.videoUri, record?.videoDeleted, record?.startUs, record?.finishUs, detail?.videoAvailable) {
        frameMap.value.values.forEach { if (!it.isRecycled) it.recycle() }
        frameMap.value = emptyMap()
        val r = record
        if (detail?.videoAvailable == true && r?.startUs != null && r.finishUs != null) {
            val decoded = withContext(Dispatchers.IO) {
                runCatching { decodeFramesNearTimestamps(r.videoUri, listOf(1L to r.startUs, 2L to r.finishUs), maxWidth = 720) }.getOrDefault(emptyMap())
            }
            frameMap.value = decoded
        }
    }
    DisposableEffect(record?.id, record?.updatedAtEpochMs) {
        onDispose {
            frameMap.value.values.forEach { if (!it.isRecycled) it.recycle() }
            frameMap.value = emptyMap()
        }
    }

    Column(
        modifier = modifier.fillMaxSize().background(SprintColors.Canvas).verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier.size(44.dp).clip(SprintShapes.Sm).clickable(onClick = onBack).testTag("historyDetailBack"),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", color = SprintColors.Ink, style = SprintType.HeadingMd)
            }
            Text("记录详情与原始证据", color = SprintColors.Ink, style = SprintType.HeadingMd)
        }

        when {
            queryError != null -> SprintCardSurface {
                Text("记录查询异常，详情暂不可比较（不等于无记录）", color = SprintColors.AccentOrange, style = SprintType.Body, modifier = Modifier.testTag("historyDetailQueryError"))
                Text(queryError, color = SprintColors.InkMuted, style = SprintType.Caption)
                SprintSecondaryButton(text = "重试查询", onClick = onRetry, tag = "historyDetailRetryButton")
            }
            notFound -> Text("未找到该历史记录（记录不存在，非查询异常）", color = SprintColors.InkMuted, style = SprintType.Body, modifier = Modifier.testTag("historyDetailNotFound"))
            loading || detail == null || record == null -> Text("正在读取记录详情…", color = SprintColors.InkMuted, style = SprintType.Body, modifier = Modifier.testTag("historyDetailLoading"))
            else -> {
                val snapshot = detail.snapshot
                Text(
                    "${detail.segmentSeconds?.let { String.format(Locale.US, "%.3f s", it) } ?: "时间不可用"}  ·  ${record.speedMps?.let { String.format(Locale.US, "%.2f m/s", it) } ?: "—"}",
                    color = SprintColors.Ink,
                    style = SprintType.StatLg,
                )
                Text(
                    "${detail.siteLabel} · 助跑 ${record.runUpCm / 100.0} m · 分段 ${record.distanceMm / 1000.0} m · ${detail.protocol?.let { targetLabel(it.target) } ?: record.target}",
                    color = SprintColors.Ink,
                    style = SprintType.BodyMedium,
                    modifier = Modifier.testTag("historyDetailSite"),
                )

                SprintCardSurface {
                    Text("原视频与过线片段", color = SprintColors.Ink, style = SprintType.HeadingSm)
                    Text(
                        when {
                            record.videoDeleted -> "原视频已删除（videoDeleted=true），成绩与冻结配置快照仍保留。路径记录：${record.videoUri}"
                            detail.videoAvailable -> "原视频可用：${record.videoUri}"
                            else -> "原视频文件当前不可读：${record.videoUri}"
                        },
                        color = if (detail.videoAvailable) SprintColors.Ink else SprintColors.AccentOrange,
                        style = SprintType.Caption,
                        modifier = Modifier.testTag("historyDetailVideoState"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SprintSecondaryButton(
                            text = "播放原视频",
                            enabled = detail.videoAvailable,
                            onClick = {
                                playTitle = "原视频回放"
                                playWindow = 0L to 3_600_000_000_000L
                            },
                            tag = "historyDetailPlayOriginal",
                            modifier = Modifier.weight(1f),
                        )
                        SprintSecondaryButton(
                            text = "播放过线片段",
                            enabled = detail.videoAvailable && record.startUs != null && record.finishUs != null,
                            onClick = {
                                val s = record.startUs ?: 0L
                                val f = record.finishUs ?: s + 1L
                                playTitle = "过线片段回放"
                                playWindow = s to f
                            },
                            tag = "historyDetailPlayClip",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (!record.videoDeleted) {
                        SprintSecondaryButton(
                            text = "删除原视频（保留成绩）",
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.fillMaxWidth().testTag("historyDeleteVideoButton"),
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KeyframeCard("起点关键帧", frameMap.value[1L], Modifier.weight(1f).testTag("historyStartFrameCard"))
                    KeyframeCard("终点关键帧", frameMap.value[2L], Modifier.weight(1f).testTag("historyFinishFrameCard"))
                }

                SprintCardSurface {
                    Text("关键帧时间戳与人工修改", color = SprintColors.Ink, style = SprintType.HeadingSm)
                    Text(
                        buildString {
                            append("起点：${formatUsLong(record.startUs)}（${rawUs(record.startUs)}）\n")
                            append("终点：${formatUsLong(record.finishUs)}（${rawUs(record.finishUs)}）\n")
                            append("自动建议：起点 ${formatUsLong(detail.autoStartUs)}（${rawUs(detail.autoStartUs)}），终点 ${formatUsLong(detail.autoFinishUs)}（${rawUs(detail.autoFinishUs)}）")
                        },
                        color = SprintColors.Ink,
                        style = SprintType.DataNumber,
                        modifier = Modifier.testTag("historyDetailTimestamps"),
                    )
                    Text(
                        buildString {
                            append(if (record.reviewed) "人工已确认" else "未经人工复核（自动确认或未复核标记）")
                            append("\n起点相对建议偏移：${signedUs(detail.manualStartDeltaUs)}")
                            append("\n终点相对建议偏移：${signedUs(detail.manualFinishDeltaUs)}")
                        },
                        color = SprintColors.Ink,
                        style = SprintType.Body,
                        modifier = Modifier.testTag("historyDetailManual"),
                    )
                    Text(
                        "创建时间：${formatDate(record.createdAtEpochMs)} · 修改时间：${record.updatedAtEpochMs.takeIf { it > 0L }?.let(::formatDate) ?: "未记录"}",
                        color = SprintColors.InkMuted,
                        style = SprintType.Caption,
                        modifier = Modifier.testTag("historyDetailCreatedUpdated"),
                    )
                }

                SprintCardSurface {
                    Text("冻结配置快照", color = SprintColors.Ink, style = SprintType.HeadingSm)
                    Text(
                        buildString {
                            append("协议：${targetLabelOrRaw(record.target)} · 助跑 ${record.runUpCm / 100.0} m · 分段 ${record.distanceMm / 1000.0} m")
                            append("\n减速余量：${snapshot?.decelMeters?.let { "${formatTimingNumber(it)} m" } ?: "未记录"}")
                            append(" · 准备 ${snapshot?.prepSeconds ?: "—"} s / 窗口 ${snapshot?.windowSeconds ?: "—"} s")
                            append("\n方向：${snapshot?.direction?.name ?: "未记录"} · 门线确认：${if (snapshot?.gatesVerified == true) "已确认快照" else "未标记确认"}")
                        },
                        color = SprintColors.Ink,
                        style = SprintType.Body,
                        modifier = Modifier.testTag("historyDetailProtocol"),
                    )
                    Text(
                        snapshot?.gates?.let { g ->
                            "门线快照：起点 (${fmt(g.start.a.x)}, ${fmt(g.start.a.y)})–(${fmt(g.start.b.x)}, ${fmt(g.start.b.y)})；" +
                                "终点 (${fmt(g.finish.a.x)}, ${fmt(g.finish.a.y)})–(${fmt(g.finish.b.x)}, ${fmt(g.finish.b.y)})"
                        } ?: "未记录门线坐标快照",
                        color = SprintColors.InkMuted,
                        style = SprintType.Caption,
                        modifier = Modifier.testTag("historyDetailGates"),
                    )
                    Text(
                        buildString {
                            append("镜头：${snapshot?.lensLabel?.takeIf { it.isNotBlank() } ?: "未记录"}")
                            append(" · 相机 ID：${snapshot?.cameraId?.takeIf { it.isNotBlank() } ?: "—"}")
                            append("\n分辨率：${snapshot?.videoWidth?.let { w -> snapshot.videoHeight?.let { h -> "${w}×${h}" } } ?: "未记录"}")
                            append(" · 配置 fps：${snapshot?.fps ?: "—"}")
                            append(" · 实际分析帧率：${snapshot?.actualFps?.let { String.format(Locale.US, "%.1f", it) } ?: "未记录"} fps")
                        },
                        color = SprintColors.Ink,
                        style = SprintType.DataNumber,
                        modifier = Modifier.testTag("historyDetailLens"),
                    )
                }

                SprintCardSurface {
                    Text("候选与置信度", color = SprintColors.Ink, style = SprintType.HeadingSm)
                    Text(
                        "所选轨迹 ID：${snapshot?.selectedTrackId?.toString() ?: "未记录"} · 候选数：${record.candidateCount}（其他候选 ${(record.candidateCount - 1).coerceAtLeast(0)} 个）",
                        color = SprintColors.Ink,
                        style = SprintType.Body,
                        modifier = Modifier.testTag("historyDetailCandidates"),
                    )
                    Text(
                        record.confidence?.let { "识别置信度：${String.format(Locale.US, "%.1f", it * 100)}%" } ?: "识别置信度：旧记录未持久化",
                        color = if ((record.confidence ?: 1.0) < ReviewPolicy.LOW_CONFIDENCE_THRESHOLD) SprintColors.AccentOrange else SprintColors.Ink,
                        style = SprintType.Body,
                        modifier = Modifier.testTag("historyDetailConfidence"),
                    )
                    Text(
                        if (detail.warnings.isEmpty()) "质量警告：未记录" else "质量警告：${detail.warnings.joinToString("；")}",
                        color = if (detail.warnings.isEmpty()) SprintColors.InkMuted else SprintColors.AccentOrange,
                        style = SprintType.Body,
                        modifier = Modifier.testTag("historyDetailWarnings"),
                    )
                }
                SprintCardSurface(modifier = Modifier.testTag("historyRecordManageCard")) {
                    Text("记录管理", color = SprintColors.Ink, style = SprintType.HeadingSm)
                    val canReReview = record.status == com.sprint.data.RecordStatus.CONFIRMED &&
                        detail.videoAvailable &&
                        snapshot?.gates != null &&
                        snapshot.gatesVerified
                    SprintSecondaryButton(
                        text = "重新复核（校准起终点）",
                        enabled = canReReview,
                        onClick = { onReReview(record.id) },
                        tag = "historyReReviewButton",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!canReReview) {
                        Text(
                            text = if (!detail.videoAvailable) {
                                "原视频已删除或不可读，不能直接复核画面。可从首页重新导入同一视频，在重复提示中选择复核该记录。"
                            } else {
                                "门线快照未确认或记录状态不可复核。"
                            },
                            color = SprintColors.InkMuted,
                            style = SprintType.Caption,
                            modifier = Modifier.testTag("historyReReviewDisabledHint"),
                        )
                    }
                    SprintSecondaryButton(
                        text = "删除这条记录（保留原视频）",
                        onClick = { showDeleteRecordConfirm = true },
                        tag = "historyDeleteRecordButton",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (noticeMessage != null) {
                    Text(noticeMessage, color = SprintColors.Ink, style = SprintType.Body, modifier = Modifier.testTag("historyDetailNotice"))
                }
            }
        }
    }

    playWindow?.let { (start, finish) ->
        val r = record
        if (r != null && detail?.videoAvailable == true) {
            ClipPlaybackDialog(videoPath = r.videoUri, startUs = start, finishUs = finish, title = playTitle, onDismiss = { playWindow = null })
        }
    }

    if (showDeleteConfirm && record != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("确认删除这条记录的原视频？", style = SprintType.HeadingSm) },
            text = {
                Text(
                    "删除后将失去原视频与关键帧复核证据，此操作不可撤销。正式成绩、PB 资格与冻结配置快照保留，并写入 videoDeleted 元数据标记。仅删除受管目录内文件。",
                    style = SprintType.Body,
                )
            },
            confirmButton = {
                SprintSecondaryButton(
                    text = "确认删除视频",
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteVideoConfirmed(record.id)
                    },
                    modifier = Modifier.testTag("historyConfirmDeleteVideoButton"),
                )
            },
            dismissButton = {
                SprintSecondaryButton(text = "保留视频", onClick = { showDeleteConfirm = false }, tag = "historyCancelDeleteVideoButton")
            },
        )
    }

    if (showDeleteRecordConfirm && record != null) {
        AlertDialog(
            modifier = Modifier.testTag("historyDeleteRecordDialog"),
            onDismissRequest = { showDeleteRecordConfirm = false },
            title = { Text("删除这条记录？", style = SprintType.HeadingSm) },
            text = {
                Text(
                    "只会删除这条成绩记录，记录将从历史、趋势和同协议 PB 统计中移除；原视频文件保留在设备中，不会被删除。此操作不可撤销。",
                    style = SprintType.Body,
                )
            },
            confirmButton = {
                SprintSecondaryButton(
                    text = "确认删除记录",
                    onClick = {
                        showDeleteRecordConfirm = false
                        onDeleteRecord(record.id)
                    },
                    modifier = Modifier.testTag("historyConfirmDeleteRecordButton"),
                )
            },
            dismissButton = {
                SprintSecondaryButton(text = "取消", onClick = { showDeleteRecordConfirm = false }, tag = "historyCancelDeleteRecordButton")
            },
        )
    }
}

@Composable
private fun KeyframeCard(label: String, bitmap: Bitmap?, modifier: Modifier = Modifier) {
    SprintCardSurface(modifier = modifier) {
        Text(label, color = SprintColors.Ink, style = SprintType.BodyMedium)
        Box(modifier = Modifier.fillMaxWidth().height(110.dp).background(SprintColors.SurfaceIdle, SprintShapes.Sm), contentAlignment = Alignment.Center) {
            if (bitmap != null && !bitmap.isRecycled) {
                Image(bitmap = bitmap.asImageBitmap(), contentDescription = label, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                Text("无帧预览", color = SprintColors.InkMuted, style = SprintType.Caption)
            }
        }
    }
}

private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)
private fun formatUsLong(us: Long?): String = us?.let { String.format(Locale.US, "%.6f s", it / 1_000_000.0) } ?: "未记录"
private fun rawUs(us: Long?): String = us?.let { String.format(Locale.US, "%,d µs", it) } ?: "—"
private fun signedUs(delta: Long?): String = delta?.let { String.format(Locale.US, "%+d µs（%+.1f ms）", it, it / 1000.0) } ?: "未记录自动建议，无法比较偏移"
private fun formatDate(epochMs: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(epochMs))

internal fun targetLabel(target: TestTarget): String = when (target) {
    TestTarget.MaxSpeed -> "最高速度分段"
    TestTarget.GeneralFlying -> "普通行进间"
}

internal fun targetLabelOrRaw(raw: String): String = runCatching { TestTarget.valueOf(raw) }.getOrNull()?.let(::targetLabel) ?: raw
