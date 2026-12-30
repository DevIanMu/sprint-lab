package com.sprint.ui.result

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.SprintResult
import com.sprint.core.measurement.TestTarget
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
import com.sprint.data.ResolvedDraftMeasurement
import com.sprint.data.SiteTemplate
import com.sprint.data.SprintRepository
import com.sprint.data.VideoStore
import com.sprint.analysis.decodeFramesNearTimestamps
import com.sprint.ui.analysis.DraftAnalysisSessionCache
import com.sprint.ui.components.ClipPlaybackDialog
import com.sprint.ui.components.SprintBadge
import com.sprint.ui.components.SprintCardSurface
import com.sprint.ui.components.SprintPrimaryButton
import com.sprint.ui.components.SprintSecondaryButton
import com.sprint.ui.components.VideoAspectFrame
import com.sprint.ui.components.formatTimingNumber
import com.sprint.ui.review.FrameEvidenceOverlay
import com.sprint.ui.review.ReviewPolicy
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

data class ResultScreenState(
    val draftId: String,
    val videoPath: String?,
    val startUs: Long,
    val finishUs: Long,
    val result: SprintResult,
    val protocol: ProtocolKey,
    val runUpMeters: Double,
    val distanceMeters: Double,
    val reviewed: Boolean,
    val lowConfidence: Boolean,
    val candidateCount: Int,
    val recentRecordSeconds: Double?,
    val recentDeltaSeconds: Double?,
    val bestBeforeSpeedMps: Double?,
    val saving: Boolean = false,
    val savedRecord: RecordEntity? = null,
    val savedIsPb: Boolean = false,
    val saveError: String? = null,
    val alreadyConfirmedAtLoad: Boolean = false,
    val gatesVerified: Boolean = false,
    val pbQueryFailed: Boolean = false,
    val recentQueryFailed: Boolean = false,
    val comparisonLoading: Boolean = false,
) {
    val pbStatusLabel: String
        get() = when {
            comparisonLoading && savedRecord == null -> "PB 状态：查询中…"
            pbQueryFailed -> "PB 状态：PB 查询异常，暂不可比较"
            savedRecord != null -> if (savedIsPb) "PB 结果：已保存，刷新同协议 PB" else "PB 结果：已保存正式成绩（非当前 PB）"
            alreadyConfirmedAtLoad -> "PB 状态：该记录已确认，CONFIRMED 不可覆盖"
            isPbPreview -> "PB 预览：当前速度将刷新同协议 PB（保存后生效）"
            bestBeforeSpeedMps != null -> String.format(Locale.US, "PB 对比：未超当前 PB（%.2f m/s）", bestBeforeSpeedMps)
            else -> "PB 状态：同协议暂无 PB"
        }
    val recentDiffLabel: String
        get() = if (recentQueryFailed) "同协议最近差值：查询异常，暂不可比较" else "同协议最近差值：" + formatRecentDelta(recentDeltaSeconds)
    val canSave: Boolean
        get() = !saving && savedRecord == null && !alreadyConfirmedAtLoad && gatesVerified &&
            ReviewPolicy.canSave(lowConfidence, reviewed)

    val isPbPreview: Boolean
        get() = !pbQueryFailed && (bestBeforeSpeedMps == null || result.speedMps > bestBeforeSpeedMps)

    companion object {
        fun formatRecentDelta(deltaSeconds: Double?): String {
            if (deltaSeconds == null) return "暂无同协议最近一次正式成绩可比较"
            val relation = when {
                deltaSeconds < -0.0005 -> "快于上次"
                deltaSeconds > 0.0005 -> "慢于上次"
                else -> "与上次持平"
            }
            return String.format(Locale.US, "%+.3f s（%s）", deltaSeconds, relation)
        }
    }
}

@Composable
fun ResultScreen(
    state: ResultScreenState,
    onSave: () -> Unit,
    onOpenReview: () -> Unit,
    onRetest: () -> Unit,
    onDeleteDraft: () -> Unit,
    onPlayClip: () -> Unit,
    onBack: () -> Unit,
    onGoHome: () -> Unit,
    modifier: Modifier = Modifier,
    startFrame: Bitmap? = null,
    finishFrame: Bitmap? = null,
    gates: GatePair? = null,
) {
    val targetLabel = if (state.protocol.target == TestTarget.MaxSpeed) "最高速度分段（分段平均速度）" else "普通行进间分段"
    val isSavedOrConfirmed = state.savedRecord != null || state.alreadyConfirmedAtLoad

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SprintColors.Canvas)
            .testTag("resultScreen"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(SprintShapes.Sm)
                    .clickable(onClick = onBack)
                    .testTag("resultBackButton")
                    .semantics { contentDescription = "返回" },
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", color = SprintColors.Ink, style = SprintType.HeadingMd)
            }
            Text(
                text = "成绩与证据确认",
                color = SprintColors.Ink,
                style = SprintType.HeadingSm,
                modifier = Modifier.weight(1f),
            )
            SprintBadge(
                text = when {
                    isSavedOrConfirmed -> "正式成绩已保存"
                    state.reviewed -> "已人工复核"
                    else -> "未人工复核"
                },
                background = if (isSavedOrConfirmed || state.reviewed) SprintColors.TagSage else SprintColors.FillSubtle,
                contentColor = if (isSavedOrConfirmed || state.reviewed) SprintColors.TagSageInk else SprintColors.InkMuted,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SprintCardSurface {
                Text(
                    text = targetLabel,
                    color = SprintColors.TagSageInk,
                    style = SprintType.Kicker,
                )
                Text(
                    text = String.format(Locale.US, "%.3f s", state.result.segmentSeconds),
                    color = SprintColors.Ink,
                    style = SprintType.StatXl,
                    modifier = Modifier.testTag("resultSegmentTime"),
                )
                Text(
                    text = String.format(Locale.US, "平均速度 %.2f m/s · %.2f km/h", state.result.speedMps, state.result.speedMps * 3.6),
                    color = SprintColors.Ink,
                    style = SprintType.Stat,
                    modifier = Modifier.testTag("resultSpeed"),
                )
                Text(
                    text = "协议：$targetLabel · 助跑 ${formatTimingNumber(state.runUpMeters)} m · 分段 ${formatTimingNumber(state.distanceMeters)} m",
                    color = SprintColors.Ink,
                    style = SprintType.DataNumber,
                    modifier = Modifier.testTag("resultProtocol"),
                )
                Text(
                    text = state.recentDiffLabel,
                    color = SprintColors.InkMuted,
                    style = SprintType.DataNumber,
                    modifier = Modifier.testTag("resultRecentDiff"),
                )
                Text(
                    text = state.pbStatusLabel,
                    color = SprintColors.TagSageInk,
                    style = SprintType.DataNumber,
                    modifier = Modifier.testTag("resultPbStatus"),
                )
            }

            if (!state.gatesVerified) {
                SprintCardSurface {
                    SprintBadge("门线未确认 · 禁止保存", SprintColors.TagOrange, SprintColors.AccentOrange)
                    Text(
                        text = "当前门线来自模板占位或未经本次快照确认，不能用于正式成绩与 PB。仅修改起终点时间不能替代门线确认；请返回分析页在真实帧标定门线并保存门线快照后重跑分析。",
                        color = SprintColors.Ink,
                        style = SprintType.Body,
                        modifier = Modifier.testTag("unverifiedGatesWarning"),
                    )
                }
            }

            if (state.lowConfidence && !state.reviewed) {
                SprintCardSurface {
                    SprintBadge("低置信度 · 必须复核", SprintColors.TagOrange, SprintColors.AccentOrange)
                    Text(
                        text = "识别置信度偏低或来自人工选帧，需先在关键帧复核页确认复核结果（reviewed=true）后才能保存正式成绩。当前不会更新 PB。",
                        color = SprintColors.Ink,
                        style = SprintType.Body,
                        modifier = Modifier.testTag("lowConfidenceReviewWarning"),
                    )
                }
            }

            state.saveError?.let { error ->
                SprintCardSurface {
                    SprintBadge("保存未完成 · 视频保留", SprintColors.TagOrange, SprintColors.AccentOrange)
                    Text(
                        text = error,
                        color = SprintColors.Ink,
                        style = SprintType.Body,
                        modifier = Modifier.testTag("saveErrorText"),
                    )
                }
            }

            state.savedRecord?.let { saved ->
                SprintCardSurface {
                    SprintBadge("已保存正式成绩", SprintColors.TagSage, SprintColors.TagSageInk)
                    Text(
                        text = "记录已确认（CONFIRMED）并进入同协议统计与 PB；正式记录默认保留原视频。",
                        color = SprintColors.Ink,
                        style = SprintType.Body,
                        modifier = Modifier.testTag("savedSuccessBanner"),
                    )
                    Text("记录 ID：${saved.id}", color = SprintColors.InkMuted, style = SprintType.Caption)
                    SprintPrimaryButton(
                        text = "返回测速首页",
                        onClick = onGoHome,
                        modifier = Modifier.fillMaxWidth().testTag("goHomeButton"),
                    )
                }
            }

            SprintCardSurface {
                Text("过线关键帧证据", color = SprintColors.Ink, style = SprintType.HeadingSm)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EvidenceSnapshotCard(
                        label = "起点截图",
                        timeUs = state.startUs,
                        bitmap = startFrame,
                        gates = gates,
                        isStart = true,
                        modifier = Modifier.weight(1f).testTag("startFrameCard"),
                    )
                    EvidenceSnapshotCard(
                        label = "终点截图",
                        timeUs = state.finishUs,
                        bitmap = finishFrame,
                        gates = gates,
                        isStart = false,
                        modifier = Modifier.weight(1f).testTag("finishFrameCard"),
                    )
                }
                SprintSecondaryButton(
                    text = "播放过线片段",
                    onClick = onPlayClip,
                    tag = "playClipButton",
                    modifier = Modifier.fillMaxWidth(),
                )
                SprintSecondaryButton(
                    text = "进入关键帧复核",
                    onClick = onOpenReview,
                    enabled = !state.alreadyConfirmedAtLoad,
                    tag = "openReviewButton",
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.alreadyConfirmedAtLoad) {
                    Text("已确认正式成绩不可覆盖修改；如需重测请新建测试。", color = SprintColors.InkMuted, style = SprintType.Caption)
                }
            }

            SprintCardSurface {
                Text("草稿管理", color = SprintColors.Ink, style = SprintType.HeadingSm)
                Text(
                    text = "保存前每次测试仅为草稿，不影响 PB 与历史。删除草稿会清理其草稿记录与受管临时视频；CONFIRMED 正式记录不可作为草稿删除。",
                    color = SprintColors.InkMuted,
                    style = SprintType.Caption,
                )
                SprintSecondaryButton(
                    text = "重新测试",
                    onClick = onRetest,
                    tag = "retestButton",
                    modifier = Modifier.fillMaxWidth(),
                )
                SprintSecondaryButton(
                    text = if (isSavedOrConfirmed) "已保存正式成绩不可按草稿删除" else "删除草稿（二次确认后清理）",
                    onClick = onDeleteDraft,
                    enabled = !isSavedOrConfirmed,
                    tag = "deleteDraftButton",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SprintColors.Surface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = when {
                    state.saving -> "正在写入数据库…"
                    state.savedRecord != null -> "已确认保存，重复点击不会重复写入或覆盖"
                    !state.gatesVerified -> "门线未确认：仅改时间不可保存，须重新标定门线"
                    state.lowConfidence && !state.reviewed -> "需完成关键帧复核后才能保存"
                    state.alreadyConfirmedAtLoad -> "记录已是 CONFIRMED，不可覆盖"
                    else -> "保存后调用 SprintRepository.confirm，PB 与历史才更新"
                },
                color = SprintColors.InkMuted,
                style = SprintType.Caption,
            )
            SprintPrimaryButton(
                text = when {
                    state.saving -> "正在保存…"
                    isSavedOrConfirmed -> "已保存正式成绩"
                    !state.gatesVerified -> "门线未确认，不可保存"
                    state.lowConfidence && !state.reviewed -> "需先复核关键帧"
                    else -> "保存成绩"
                },
                onClick = onSave,
                enabled = state.canSave,
                modifier = Modifier.fillMaxWidth().testTag("saveResultButton"),
            )
        }
    }
}

@Composable
private fun EvidenceSnapshotCard(
    label: String,
    timeUs: Long,
    bitmap: Bitmap?,
    gates: GatePair?,
    isStart: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(SprintColors.CameraCanvas, SprintShapes.Sm),
            contentAlignment = Alignment.Center,
        ) {
            VideoAspectFrame(width = bitmap?.width ?: 16, height = bitmap?.height ?: 9) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "$label 解码图像",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text("解码中…", color = SprintColors.CameraInkMuted, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
                    }
                    FrameEvidenceOverlay(
                        gates = gates,
                        showStartGate = isStart,
                        showFinishGate = !isStart,
                        showGateLabels = true,
                    )
                }
            }
        }
        Text(
            text = "$label · ${String.format(Locale.US, "%.3f s", timeUs / 1_000_000.0)}",
            color = if (isStart) SprintColors.TagSageInk else SprintColors.Primary,
            style = SprintType.Caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ResultDestination(
    draftId: String?,
    videoPath: String?,
    startUs: Long?,
    finishUs: Long?,
    reviewed: Boolean,
    lowConfidence: Boolean,
    candidateCount: Int,
    suggestedStartUs: Long?,
    suggestedFinishUs: Long?,
    resolved: ResolvedDraftMeasurement,
    sprintRepo: SprintRepository,
    videoStore: VideoStore,
    configStore: com.sprint.data.DraftMeasurementConfigStore? = null,
    onOpenReview: (startUs: Long, finishUs: Long, suggestedStartUs: Long?, suggestedFinishUs: Long?) -> Unit,
    onRetest: (SiteTemplate?) -> Unit,
    onDeletedOrFinished: () -> Unit,
    onBack: () -> Unit,
    onGoHome: () -> Unit,
    modifier: Modifier = Modifier,
    trackId: Long? = null,
) {
    val scope = rememberCoroutineScope()
    val cachedAnalysis = remember(videoPath) { DraftAnalysisSessionCache.get(videoPath) }
    val selectedCandidate = remember(cachedAnalysis, trackId) {
        trackId?.let { id -> cachedAnalysis?.candidates?.firstOrNull { it.trackId == id } }
    }
    val controller = remember(sprintRepo, configStore) { ResultSaveController(sprintRepo, configStore) }
    val fallbackId = remember { java.util.UUID.randomUUID().toString() }
    val recordId = draftId ?: fallbackId
    val video = videoPath

    val sUs = startUs
    val fUs = finishUs
    if (sUs == null || fUs == null || fUs <= sUs) {
        Column(modifier = modifier.fillMaxSize().background(SprintColors.Canvas).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("尚未具备有效起终点时间，未计算成绩", color = SprintColors.Ink, style = SprintType.HeadingSm, modifier = Modifier.testTag("resultMissingBounds"))
            Text("草稿视频保留在 $video", color = SprintColors.InkMuted, style = SprintType.Body)
            SprintPrimaryButton(text = "进入人工选帧", onClick = { onOpenReview(0L, 0L, null, null) }, modifier = Modifier.fillMaxWidth().testTag("resultOpenManualReview"))
            SprintSecondaryButton(text = "返回", onClick = onBack, modifier = Modifier.fillMaxWidth())
        }
        return
    }

    val result = remember(resolved.distanceM, sUs, fUs) {
        SprintResult.fromDistance(resolved.distanceM, sUs, fUs)
    }

    val existingState by produceState<RecordEntity?>(initialValue = null, recordId) {
        value = runCatching { sprintRepo.byId(recordId) }.getOrNull()
    }
    var loadedConfirmed by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(existingState, recordId) {
        if (existingState != null) {
            loadedConfirmed = existingState?.status == RecordStatus.CONFIRMED
        }
    }

    val comparison by produceState<ResultComparison?>(initialValue = null, resolved.protocol, recordId, sUs, fUs) {
        value = controller.compare(resolved.protocol, recordId, sUs, fUs)
    }

    val shotCache = remember {
        com.sprint.ui.components.OwnedResourceCache<String, Bitmap>(maxEntries = 4) { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
    }
    val evidenceBinding = remember { ResultEvidenceBinding(EvidenceParams(video, sUs, fUs)) }
    var shotLeases by remember { mutableStateOf<ScreenshotPairLeases?>(null) }

    androidx.compose.runtime.LaunchedEffect(video, sUs, fUs) {
        val params = EvidenceParams(video, sUs, fUs)
        val oldLeases = shotLeases
        evidenceBinding.beginRequest(params)
        shotLeases = null
        oldLeases?.release()
        shotCache.clear()

        val decoded = try {
            deliverResultEvidenceMap(
                recycleValue = { bmp -> if (!bmp.isRecycled) bmp.recycle() },
                decode = {
                    if (video.isNullOrBlank()) null else decodeFramesNearTimestamps(video, listOf(1L to sUs, 2L to fUs), maxWidth = 640)
                },
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            null
        }

        val success = decoded != null
        if (!evidenceBinding.completeRequest(params, success)) {
            decoded?.values?.forEach { bmp -> runCatching { bmp.recycle() } }
            return@LaunchedEffect
        }
        if (decoded != null) {
            val startBmp = decoded[1L]
            val finishBmp = decoded[2L]
            if (startBmp != null) shotCache.put("start", startBmp)
            if (finishBmp != null) shotCache.put("finish", finishBmp)
            val next = ScreenshotPairLeases(
                start = shotCache.acquire("start"),
                finish = shotCache.acquire("finish"),
            )
            val previous = shotLeases
            shotLeases = next
            previous?.release()
        }
    }

    androidx.compose.runtime.DisposableEffect(shotCache) {
        onDispose {
            val current = shotLeases
            shotLeases = null
            current?.release()
            shotCache.close()
        }
    }

    var saving by remember { mutableStateOf(false) }
    var savedRecord by remember(recordId) { mutableStateOf<RecordEntity?>(null) }
    var savedIsPb by remember(recordId) { mutableStateOf(false) }
    var savedPbQueryFailed by remember(recordId) { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showClipDialog by remember { mutableStateOf(false) }
    var noticeText by remember { mutableStateOf<String?>(null) }

    val screenState = ResultScreenState(
        draftId = recordId,
        videoPath = video,
        startUs = sUs,
        finishUs = fUs,
        result = result,
        protocol = resolved.protocol,
        runUpMeters = resolved.runUpMeters,
        distanceMeters = resolved.distanceM,
        reviewed = reviewed,
        lowConfidence = lowConfidence,
        candidateCount = candidateCount,
        recentRecordSeconds = comparison?.recentRecord?.let { rec ->
            val rs = rec.startUs
            val rf = rec.finishUs
            if (rs != null && rf != null && rf > rs) (rf - rs) / 1_000_000.0 else rec.speedMps?.let { resolved.distanceM / it }
        },
        recentDeltaSeconds = comparison?.recentDeltaSeconds,
        bestBeforeSpeedMps = comparison?.bestBefore?.speedMps,
        saving = saving,
        savedRecord = savedRecord,
        savedIsPb = savedIsPb,
        saveError = saveError ?: noticeText,
        alreadyConfirmedAtLoad = loadedConfirmed,
        gatesVerified = resolved.gatesVerified,
        pbQueryFailed = if (savedRecord != null) savedPbQueryFailed else (comparison?.pbQueryFailed ?: false),
        recentQueryFailed = comparison?.recentQueryFailed ?: false,
        comparisonLoading = savedRecord == null && comparison == null,
    )

    ResultScreen(
        state = screenState,
        onSave = {
            if (saving) return@ResultScreen
            scope.launch {
                saving = true
                saveError = null
                savedPbQueryFailed = false
                val outcome = withContext(Dispatchers.IO) {
                    controller.save(
                        ResultSaveRequest(
                            draftId = recordId,
                            protocol = resolved.protocol,
                            videoPath = video,
                            configSnapshotJson = resolved.configSnapshotJson,
                            startUs = sUs,
                            finishUs = fUs,
                            reviewed = reviewed,
                            lowConfidence = lowConfidence,
                            candidateCount = candidateCount,
                            gatesVerified = resolved.gatesVerified,
                            confidence = selectedCandidate?.confidence?.toDouble()?.takeIf { it.isFinite() },
                            autoStartUs = suggestedStartUs,
                            autoFinishUs = suggestedFinishUs,
                            selectedTrackId = trackId ?: selectedCandidate?.trackId,
                            actualFps = cachedAnalysis?.let { it.measuredFrameRate ?: it.actualFrameRate },
                            qualityWarnings = buildList {
                                addAll(cachedAnalysis?.warnings.orEmpty())
                                if (lowConfidence) add("低置信度分流警告")
                            },
                        ),
                    )
                }
                when (outcome) {
                    is ResultSaveOutcome.Success -> {
                        savedPbQueryFailed = outcome.pbQueryFailed
                        savedRecord = outcome.record
                        savedIsPb = outcome.isPb
                    }
                    is ResultSaveOutcome.Blocked -> saveError = outcome.reason
                    is ResultSaveOutcome.Failed -> saveError = outcome.message
                }
                saving = false
            }
        },
        onOpenReview = {
            onOpenReview(
                sUs,
                fUs,
                suggestedStartUs ?: sUs,
                suggestedFinishUs ?: fUs,
            )
        },
        onRetest = { onRetest(resolved.site) },
        onDeleteDraft = { showDeleteDialog = true },
        onPlayClip = { showClipDialog = true },
        onBack = onBack,
        onGoHome = onGoHome,
        modifier = modifier,
        startFrame = if (evidenceBinding.matchesCurrent) shotLeases?.start?.value else null,
        finishFrame = if (evidenceBinding.matchesCurrent) shotLeases?.finish?.value else null,
        gates = resolved.gates,
    )

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("确认删除本次草稿？", style = SprintType.HeadingSm) },
            text = {
                Text(
                    "将删除未确认草稿记录 ${recordId} 及其在受管目录内的视频文件，此操作不可撤销。已保存的 CONFIRMED 正式成绩不受影响。",
                    style = SprintType.Body,
                )
            },
            confirmButton = {
                SprintPrimaryButton(
                    text = "确认删除草稿",
                    onClick = {
                        showDeleteDialog = false
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) {
                                controller.deleteDraft(recordId, video, videoStore)
                            }
                            if (outcome.deleted) {
                                onDeletedOrFinished()
                            } else {
                                noticeText = outcome.message ?: "删除草稿未完成，草稿与视频均保留"
                            }
                        }
                    },
                    modifier = Modifier.testTag("confirmDeleteDraftButton"),
                )
            },
            dismissButton = {
                SprintSecondaryButton(text = "保留草稿", onClick = { showDeleteDialog = false }, tag = "cancelDeleteDraftButton")
            },
        )
    }

    if (showClipDialog) {
        ClipPlaybackDialog(
            videoPath = video,
            startUs = sUs,
            finishUs = fUs,
            onDismiss = { showClipDialog = false },
        )
    }
}

private class ScreenshotPairLeases(
    val start: com.sprint.ui.components.OwnedResourceLease<Bitmap>?,
    val finish: com.sprint.ui.components.OwnedResourceLease<Bitmap>?,
) {
    fun release() {
        start?.release()
        finish?.release()
    }
}
