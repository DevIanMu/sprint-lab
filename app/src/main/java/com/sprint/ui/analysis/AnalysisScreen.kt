package com.sprint.ui.analysis

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sprint.analysis.AnalysisResult
import com.sprint.analysis.AnalysisStage
import com.sprint.analysis.CodecVideoFrameDecoder
import com.sprint.analysis.MediaPipePoseEngine
import com.sprint.analysis.SprintAnalyzer
import com.sprint.analysis.decodeFramesNearTimestamps
import com.sprint.analysis.recomputeCandidatesFromSamples
import com.sprint.core.measurement.AttemptCandidate
import com.sprint.data.ResolvedDraftMeasurement
import com.sprint.data.applyGateCalibrationToMeasurement
import com.sprint.ui.components.ClipPlaybackDialog
import com.sprint.ui.components.ProtocolNoteBox
import com.sprint.ui.components.SprintBadge
import com.sprint.ui.components.SprintCardSurface
import com.sprint.ui.components.SprintPrimaryButton
import com.sprint.ui.components.SprintSecondaryButton
import com.sprint.ui.review.ReviewPolicy
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

internal object DraftAnalysisSessionCache {
    private const val MAX_ENTRIES = 4
    private val lock = Any()
    private val results = object : LinkedHashMap<String, AnalysisResult>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AnalysisResult>?): Boolean =
            size > MAX_ENTRIES
    }

    fun put(videoPath: String, result: AnalysisResult) {
        synchronized(lock) { results[videoPath] = result }
    }

    fun get(videoPath: String?): AnalysisResult? {
        if (videoPath.isNullOrBlank()) return null
        return synchronized(lock) { results[videoPath] }
    }
}

class DraftAnalysisFlowViewModel(
    videoPath: String,
    draftId: String?,
    captureWarning: String?,
) : ViewModel() {
    val controller = DraftAnalysisController(
        videoPath = videoPath,
        initialDraftId = draftId,
        initialCaptureWarning = captureWarning,
    )
    private val thumbnailCache = com.sprint.ui.components.OwnedResourceCache<Long, Bitmap>(maxEntries = 32) { bmp ->
        if (!bmp.isRecycled) bmp.recycle()
    }
    val thumbnailLeases = mutableStateMapOf<Long, com.sprint.ui.components.OwnedResourceLease<Bitmap>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val retryRunner = DraftAnalysisRetryRunner(scope)

    fun startOrRetry(appContext: android.content.Context, resolved: ResolvedDraftMeasurement) {
        if (!resolved.gatesVerified) return
        val videoPath = controller.state.videoPath
        if (videoPath.isBlank() || !File(videoPath).isFile) {
            controller.failWithMessage("未找到可读取的本地视频文件（$videoPath）")
            return
        }
        val context = appContext.applicationContext
        retryRunner.submit {
            clearThumbnails()
            val result = controller.runAnalysis(gatesVerified = resolved.gatesVerified) { onProgress ->
                withContext(Dispatchers.IO) {
                    val ioScope = this
                    MediaPipePoseEngine(context).use { pose ->
                        val analyzer = SprintAnalyzer(
                            decoderFactory = { CodecVideoFrameDecoder(File(videoPath)) },
                            pose = pose,
                        )
                        analyzer.analyze(
                            gates = resolved.gates,
                            distanceM = resolved.distanceM,
                            onProgress = { stage, frames ->
                                ioScope.ensureActive()
                                onProgress(stage, frames)
                            },
                        )
                    }
                }
            }
            val analysis = result.result
            if (result.phase == AnalysisUiState.Phase.Success && analysis != null &&
                controller.isCurrentResultGeneration(result.generation)
            ) {
                DraftAnalysisSessionCache.put(videoPath, analysis)
                loadThumbnails(videoPath, analysis.candidates, result.generation)
            }
        }
    }

    suspend fun recomputeFromCachedTracks(resolved: ResolvedDraftMeasurement): Boolean {
        if (!resolved.gatesVerified) return false
        val videoPath = controller.state.videoPath
        val cached = DraftAnalysisSessionCache.get(videoPath) ?: return false
        if (cached.trackSamples.isEmpty() && cached.frameTimeline.isEmpty()) return false

        retryRunner.cancelAll()
        controller.cancel()
        val recomputed = try {
            withContext(Dispatchers.Default) {
                recomputeCandidatesFromSamples(cached, resolved.gates, resolved.distanceM)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            return false
        }
        val updatedState = controller.applyRecomputedResult(recomputed)
        if (updatedState.phase != AnalysisUiState.Phase.Success || updatedState.result !== recomputed) return false

        DraftAnalysisSessionCache.put(videoPath, recomputed)
        clearThumbnails()
        loadThumbnails(videoPath, recomputed.candidates, updatedState.generation)
        return true
    }

    private suspend fun loadThumbnails(videoPath: String, candidates: List<AttemptCandidate>, generation: Long) {
        if (candidates.isEmpty()) return
        val targets = candidates.map { it.trackId to it.start.timestampUs }
        val decoded = runCatching {
            withContext(Dispatchers.IO) { decodeFramesNearTimestamps(videoPath, targets, maxWidth = 360) }
        }.getOrDefault(emptyMap())
        if (!controller.isCurrentResultGeneration(generation)) {
            decoded.values.forEach { bmp -> runCatching { bmp.recycle() } }
            return
        }
        decoded.forEach { (trackId, bitmap) ->
            if (!controller.isCurrentResultGeneration(generation)) {
                runCatching { bitmap.recycle() }
            } else {
                thumbnailCache.put(trackId, bitmap)
                val lease = thumbnailCache.acquire(trackId)
                if (lease != null) {
                    val previous = thumbnailLeases.put(trackId, lease)
                    previous?.release()
                }
            }
        }
    }

    private fun clearThumbnails() {
        val old = thumbnailLeases.values.toList()
        thumbnailLeases.clear()
        old.forEach { it.release() }
        thumbnailCache.clear()
    }

    fun cancelAnalysis() {
        retryRunner.cancelAll()
        controller.cancel()
    }

    override fun onCleared() {
        retryRunner.cancelAll()
        scope.cancel()
        clearThumbnails()
        thumbnailCache.close()
        super.onCleared()
    }
}

@Composable
fun AnalysisDestination(
    draftId: String?,
    initialVideoPath: String?,
    recoveryDraftId: String?,
    initialCaptureWarning: String?,
    resolved: ResolvedDraftMeasurement,
    sprintRepo: com.sprint.data.SprintRepository,
    configStore: com.sprint.data.DraftMeasurementConfigStore,
    onOpenResult: (candidate: AttemptCandidate, reviewed: Boolean, candidateCount: Int, frozenConfigJson: String) -> Unit,
    onOpenReview: (SelectionDestination.ToReview, Int, String) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val effectiveVideoPath = initialVideoPath.orEmpty()
    val sidecarId = remember(draftId, recoveryDraftId) {
        draftId ?: recoveryDraftId ?: java.util.UUID.randomUUID().toString()
    }
    val vm: DraftAnalysisFlowViewModel = viewModel(
        key = "analysis-flow-${draftId ?: recoveryDraftId ?: effectiveVideoPath}",
    ) {
        DraftAnalysisFlowViewModel(effectiveVideoPath, draftId ?: recoveryDraftId, initialCaptureWarning)
    }
    var activeResolved by remember(resolved.configSnapshotJson) { mutableStateOf(resolved) }
    var calibrationRequested by remember(resolved.configSnapshotJson) { mutableStateOf(!resolved.gatesVerified) }
    var calibSaving by remember { mutableStateOf(false) }
    var calibError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(vm, activeResolved.configSnapshotJson) {
        if (activeResolved.gatesVerified && vm.controller.state.phase == AnalysisUiState.Phase.Running && vm.controller.state.result == null) {
            vm.startOrRetry(context.applicationContext, activeResolved)
        }
    }

    var playingCandidate by remember { mutableStateOf<AttemptCandidate?>(null) }
    val state = vm.controller.state

    BackHandler {
        if (calibrationRequested && activeResolved.gatesVerified) {
            calibrationRequested = false
        } else {
            vm.cancelAnalysis()
            onExit()
        }
    }

    if (calibrationRequested || !activeResolved.gatesVerified) {
        GateCalibrationWorkspace(
            videoPath = effectiveVideoPath,
            initialResolved = activeResolved,
            saving = calibSaving,
            errorMessage = calibError,
            onSaveCalibration = { newGates, frameLoaded ->
                if (!calibSaving) {
                    scope.launch {
                        calibSaving = true
                        calibError = null
                        val existingSidecarTs = kotlinx.coroutines.withContext(Dispatchers.IO) {
                            com.sprint.data.DraftConfigSnapshotCodec.decode(configStore.read(sidecarId))
                                ?.updatedAtEpochMs ?: 0L
                        }
                        val nowTs = maxOf(System.currentTimeMillis(), existingSidecarTs)
                        val updated = applyGateCalibrationToMeasurement(
                            base = activeResolved,
                            newGates = newGates,
                            frameLoaded = frameLoaded,
                            nowEpochMs = nowTs,
                        )
                        if (updated == null) {
                            calibError = validateGateCalibrationForSave(frameLoaded, newGates, activeResolved.direction)
                                .reasons.joinToString("；")
                                .ifBlank { "门线几何校验未通过或参考帧未加载" }
                            calibSaving = false
                            return@launch
                        }

                        val dbLookupFailure = arrayOfNulls<Throwable>(1)
                        val dbRow = kotlinx.coroutines.withContext(Dispatchers.IO) {
                            try {
                                sprintRepo.byId(sidecarId)
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (t: Throwable) {
                                dbLookupFailure[0] = t
                                null
                            }
                        }
                        if (dbLookupFailure[0] != null) {
                            calibError = "数据库草稿读取失败（${dbLookupFailure[0]?.message}），未写入侧车绕过 DB 同步，也未启动分析；视频已保留，请重试"
                            calibSaving = false
                            return@launch
                        }
                        val dbExisted = dbRow != null
                        val sidecarOk = kotlinx.coroutines.withContext(Dispatchers.IO) {
                            runCatching { configStore.write(sidecarId, updated.configSnapshotJson) }.getOrDefault(false)
                        }
                        val dbSynced = if (dbExisted) {
                            val dbSaved = kotlinx.coroutines.withContext(Dispatchers.IO) {
                                runCatching { sprintRepo.updateDraftConfigSnapshot(sidecarId, updated.configSnapshotJson) }.getOrNull()
                            }
                            dbSaved?.configSnapshotJson == updated.configSnapshotJson
                        } else {
                            false
                        }
                        if (!shouldProceedWithCalibratedConfig(dbExisted, sidecarOk, dbSynced)) {
                            calibError = "门线快照未同步一致：数据库更新或本地快照写入未完成，未使用新门线重跑分析。新配置保留在持久化快照中供恢复同步，请重试保存或稍后恢复"
                            calibSaving = false
                        } else {
                            calibSaving = false
                            activeResolved = updated
                            calibrationRequested = false
                            if (!vm.recomputeFromCachedTracks(updated)) {
                                vm.startOrRetry(context.applicationContext, updated)
                            }
                        }
                    }
                }
            },
            onCancel = {
                if (activeResolved.gatesVerified) calibrationRequested = false else onExit()
            },
            modifier = modifier,
        )
        return
    }

    AnalysisScreen(
        state = state,
        onSelectCandidate = { vm.controller.selectCandidate(it) },
        onConfirmCandidate = {
            when (val target = vm.controller.confirmSelectionTarget()) {
                is SelectionDestination.ToResult ->
                    onOpenResult(target.candidate, target.reviewed, state.candidates.size, activeResolved.configSnapshotJson)
                is SelectionDestination.ToReview ->
                    onOpenReview(target, state.candidates.size, activeResolved.configSnapshotJson)
                null -> Unit
            }
        },
        onNoneOfTheAbove = {
            onOpenReview(vm.controller.noneOfTheAboveTarget(), state.candidates.size, activeResolved.configSnapshotJson)
        },
        onRetry = { vm.startOrRetry(context.applicationContext, activeResolved) },
        onCancel = { vm.cancelAnalysis() },
        onBack = {
            vm.cancelAnalysis()
            onExit()
        },
        onPlayCandidate = { playingCandidate = it },
        onCalibrateGates = { calibrationRequested = true },
        onAdjustGates = { calibrationRequested = true },
        thumbnails = vm.thumbnailLeases.mapValues { it.value.value },
        modifier = modifier,
    )

    val clip = playingCandidate
    if (clip != null) {
        ClipPlaybackDialog(
            videoPath = state.videoPath,
            startUs = clip.start.timestampUs,
            finishUs = clip.finish.timestampUs,
            onDismiss = { playingCandidate = null },
            title = "候选轨迹片段回放",
        )
    }
}

@Composable
fun AnalysisScreen(
    state: AnalysisUiState,
    onSelectCandidate: (Long) -> Unit,
    onConfirmCandidate: () -> Unit,
    onNoneOfTheAbove: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
    onPlayCandidate: (AttemptCandidate) -> Unit = { _ -> },
    onCalibrateGates: () -> Unit = {},
    onAdjustGates: (() -> Unit)? = null,
    thumbnails: Map<Long, Bitmap> = emptyMap(),
    modifier: Modifier = Modifier,
) {
    var localSelectedTrackId by remember(state.phase, state.result) { mutableStateOf(state.selectedTrackId) }
    val selectedId = localSelectedTrackId ?: state.selectedTrackId
    val effectiveSelected = state.candidates.firstOrNull { it.trackId == selectedId }
    val effectiveConfirmEnabled = state.phase == AnalysisUiState.Phase.Success && effectiveSelected != null && state.gatesVerified
    val effectiveNeedsReview = ReviewPolicy.requiresReview(effectiveSelected)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SprintColors.Canvas)
            .testTag("analysisScreen"),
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
                    .testTag("analysisBackButton")
                    .semantics { contentDescription = "返回，保留视频" },
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", color = SprintColors.Ink, style = SprintType.HeadingMd)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("本地分析与候选确认", color = SprintColors.Ink, style = SprintType.HeadingSm, maxLines = 1)
                Text("原视频始终保留在本机，确认保存前不影响 PB", color = SprintColors.InkMuted, style = SprintType.Caption)
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            state.initialCaptureWarning?.takeIf { it.isNotBlank() }?.let { warning ->
                item {
                    SprintCardSurface {
                        SprintBadge("录像草稿恢复提示", SprintColors.TagOrange, SprintColors.AccentOrange)
                        Text(warning, color = SprintColors.Ink, style = SprintType.Caption)
                        Text(
                            "视频位置：${state.videoPath}（分析继续直接读取该本地文件）",
                            color = SprintColors.InkMuted,
                            style = SprintType.Caption,
                        )
                    }
                }
            }

            if (!state.gatesVerified) {
                item {
                    SprintCardSurface {
                        SprintBadge("门线来源警告 · 仅占位门线", SprintColors.TagOrange, SprintColors.AccentOrange)
                        Text(
                            text = state.result?.let { "当前门线缺少本次录像快照确认（来自模板或占位配置），不能据此生成正式成绩或更新 PB。" }
                                ?: (state.gateSourceNoteForDisplay()),
                            color = SprintColors.Ink,
                            style = SprintType.Body,
                            modifier = Modifier.testTag("unverifiedGatesWarning"),
                        )
                        SprintPrimaryButton(
                            text = "在真实帧标定门线并保存快照",
                            onClick = onCalibrateGates,
                            modifier = Modifier.fillMaxWidth().testTag("calibrateGatesButton"),
                        )
                    }
                }
            }

            when (state.phase) {
                AnalysisUiState.Phase.Running -> item {
                    SprintCardSurface {
                        SprintBadge("正在本地离线分析", SprintColors.TintMint, SprintColors.TagSageInk)
                        Text(
                            text = "当前阶段：${state.currentStage.label}",
                            color = SprintColors.Ink,
                            style = SprintType.HeadingMd,
                            modifier = Modifier.testTag("analysisStageLabel"),
                        )
                        Text(
                            text = "已解码并处理 ${state.processedFrames} 帧（仅显示真实阶段与处理帧数，不伪造百分比）",
                            color = SprintColors.InkMuted,
                            style = SprintType.Caption,
                            modifier = Modifier.testTag("analysisProcessedFrames"),
                        )
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.testTag("analysisStageChecklist"),
                        ) {
                            AnalysisStage.entries.forEach { stage ->
                                val status = when {
                                    stage == state.currentStage -> "▶ 进行中"
                                    stage in state.visitedStages -> "✓ 已执行"
                                    else -> "· 待执行"
                                }
                                Text(
                                    text = "$status  ${stage.label}",
                                    color = if (stage == state.currentStage) SprintColors.TagSageInk else SprintColors.InkMuted,
                                    style = SprintType.DataNumber,
                                )
                            }
                        }
                        ProtocolNoteBox(text = "可取消或返回；取消、失败或退出均不会删除已录制的唯一视频副本。")
                        SprintSecondaryButton(
                            text = "取消分析（视频保留）",
                            onClick = onCancel,
                            modifier = Modifier.fillMaxWidth(),
                            tag = "cancelAnalysisButton",
                        )
                    }
                }

                AnalysisUiState.Phase.Failed, AnalysisUiState.Phase.Cancelled -> item {
                    SprintCardSurface {
                        SprintBadge(
                            text = if (state.phase == AnalysisUiState.Phase.Failed) "分析失败 · 视频已保留" else "分析已取消 · 视频已保留",
                            background = SprintColors.TagOrange,
                            contentColor = SprintColors.AccentOrange,
                        )
                        Text(
                            text = state.errorMessage ?: "分析未完成，原视频已保留",
                            color = SprintColors.Ink,
                            style = SprintType.Body,
                            modifier = Modifier.testTag("analysisErrorMessage"),
                        )
                        Text(
                            text = "原视频位置：${state.videoPath}（不会被删除）",
                            color = SprintColors.InkMuted,
                            style = SprintType.Caption,
                            modifier = Modifier.testTag("analysisVideoRetained"),
                        )
                        SprintPrimaryButton(
                            text = "重试分析",
                            onClick = onRetry,
                            modifier = Modifier.fillMaxWidth().testTag("analysisRetryButton"),
                        )
                        SprintSecondaryButton(
                            text = "人工选帧（保留视频）",
                            onClick = onNoneOfTheAbove,
                            modifier = Modifier.fillMaxWidth(),
                            tag = "manualReviewButton",
                        )
                    }
                }

                AnalysisUiState.Phase.Success -> {
                    val result = state.result
                    item {
                        SprintCardSurface {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                SprintBadge(
                                    text = "识别到 ${state.candidates.size} 个正向候选",
                                    background = SprintColors.TagSage,
                                    contentColor = SprintColors.TagSageInk,
                                )
                                Text(
                                    text = result?.let { it.measuredFrameRate ?: it.actualFrameRate }?.let { String.format(Locale.US, "%.2f fps", it) } ?: "帧率按时间戳",
                                    color = SprintColors.InkMuted,
                                    style = SprintType.Caption,
                                )
                            }
                            Text(
                                text = state.exclusionSummary(),
                                color = SprintColors.InkMuted,
                                style = SprintType.Caption,
                                modifier = Modifier.testTag("reverseExclusionSummary"),
                            )
                            Text(
                                text = "正向快速通过者不能仅凭方向认定为本人；请选择本人候选后再进入成绩保存流程。",
                                color = SprintColors.Ink,
                                style = SprintType.Caption,
                            )
                            result?.warnings.orEmpty().forEach { warning ->
                                Text(warning, color = SprintColors.AccentOrange, style = SprintType.Caption)
                            }
                            if (onAdjustGates != null) {
                                SprintSecondaryButton(
                                    text = "调整门线快速重算",
                                    onClick = onAdjustGates,
                                    modifier = Modifier.fillMaxWidth(),
                                    tag = "analysisAdjustGatesButton",
                                )
                            }
                        }
                    }

                    if (state.candidates.isEmpty()) {
                        item {
                            SprintCardSurface {
                                Text("未找到自动候选，可全人工选帧", color = SprintColors.Ink, style = SprintType.HeadingSm)
                                Text(
                                    "可能缺少起点、终点或完整有效轨迹。下方可进入逐帧人工选帧，原视频保留。",
                                    color = SprintColors.InkMuted,
                                    style = SprintType.Caption,
                                )
                                SprintPrimaryButton(
                                    text = "进入人工选帧（保留视频）",
                                    onClick = onNoneOfTheAbove,
                                    modifier = Modifier.fillMaxWidth().testTag("manualReviewButton"),
                                )
                            }
                        }
                    } else {
                        itemsIndexed(state.candidates, key = { _, item -> item.trackId }) { index, candidate ->
                            CandidateCard(
                                index = index,
                                candidate = candidate,
                                selected = candidate.trackId == selectedId,
                                singleSuggested = state.candidates.size == 1 && candidate.trackId == selectedId,
                                thumbnail = thumbnails[candidate.trackId],
                                onSelect = {
                                    localSelectedTrackId = candidate.trackId
                                    onSelectCandidate(candidate.trackId)
                                },
                                onPlay = { onPlayCandidate(candidate) },
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(4.dp)) }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SprintColors.Surface)
                .border(BorderStroke(1.dp, SprintColors.HairlineSoft), RoundedCornerShape(0.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (state.phase == AnalysisUiState.Phase.Success) {
                Text(
                    text = when {
                        !state.gatesVerified -> "门线未确认（仅占位）：禁止候选确认与 PB，请先标定门线"
                        !effectiveConfirmEnabled -> "未选择本人候选前不可确认，也不会更新 PB"
                        effectiveNeedsReview -> "所选候选置信度偏低，确认后先进入关键帧复核"
                        state.candidates.size == 1 -> "单候选建议成绩，可直接查看成绩或选择人工复核"
                        else -> "确认本人候选后进入成绩页，保存后才写入正式成绩"
                    },
                    color = SprintColors.InkMuted,
                    style = SprintType.Caption,
                    modifier = Modifier.testTag("candidateConfirmHint"),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SprintSecondaryButton(
                        text = "都不是",
                        onClick = onNoneOfTheAbove,
                        tag = "noneOfTheAboveButton",
                    )
                    SprintPrimaryButton(
                        text = if (!state.gatesVerified) "需先确认门线" else if (effectiveNeedsReview) "复核所选候选" else "这是我的本次测试",
                        onClick = onConfirmCandidate,
                        enabled = effectiveConfirmEnabled,
                        modifier = Modifier.weight(1f).testTag("confirmCandidate"),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SprintSecondaryButton(
                        text = "重新分析",
                        onClick = onRetry,
                        tag = "analysisRetryButton",
                        modifier = Modifier.weight(1f),
                    )
                    SprintSecondaryButton(
                        text = "取消并保留视频返回",
                        onClick = onCancel,
                        tag = "cancelAnalysisButton",
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                SprintSecondaryButton(
                    text = "保留视频并返回",
                    onClick = onBack,
                    tag = "analysisBottomBackButton",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CandidateCard(
    index: Int,
    candidate: AttemptCandidate,
    selected: Boolean,
    singleSuggested: Boolean,
    thumbnail: Bitmap?,
    onSelect: () -> Unit,
    onPlay: () -> Unit,
) {
    val lowConfidence = ReviewPolicy.requiresReview(candidate)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SprintShapes.Md)
            .background(if (selected) SprintColors.TintMint else SprintColors.Surface)
            .border(
                BorderStroke(1.dp, if (selected) SprintColors.AccentSage else SprintColors.HairlineSoft),
                SprintShapes.Md,
            )
            .clickable(onClick = onSelect)
            .testTag("candidate-${candidate.trackId}")
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .size(width = 88.dp, height = 68.dp)
                    .clip(SprintShapes.Sm)
                    .background(SprintColors.CameraSurface)
                    .testTag("candidateThumbnail-${candidate.trackId}"),
                contentAlignment = Alignment.Center,
            ) {
                if (thumbnail != null) {
                    Image(
                        bitmap = thumbnail.asImageBitmap(),
                        contentDescription = "候选人物缩略图",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text("缩略图解码中", color = SprintColors.CameraInkMuted, fontSize = 10.sp)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("候选 ${index + 1}（轨迹 #${candidate.trackId}，非排名）", color = SprintColors.Ink, style = SprintType.DataNumber)
                Text(
                    text = "进入起点 ${String.format(Locale.US, "%.3f", candidate.start.timestampUs / 1_000_000.0)} s · 帧 ${candidate.start.frameBefore}/${candidate.start.frameAfter}",
                    color = SprintColors.InkMuted,
                    style = SprintType.Caption,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (selected) {
                        SprintBadge("已选中" + if (singleSuggested) "·单候选建议" else "", SprintColors.TintMint, SprintColors.TagSageInk)
                    }
                    if (lowConfidence) {
                        Box(
                            modifier = Modifier
                                .clip(SprintShapes.Xs)
                                .background(SprintColors.TagOrange)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("candidateLowConfidence-${candidate.trackId}"),
                        ) {
                            Text("低置信度·需复核", color = SprintColors.AccentOrange, style = SprintType.Badge)
                        }
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = String.format(Locale.US, "分段 %.3f s", candidate.result.segmentSeconds),
                color = SprintColors.Ink,
                style = SprintType.Stat,
                modifier = Modifier.testTag("candidateSegmentTime-${candidate.trackId}"),
            )
            Text(
                text = String.format(Locale.US, "%.2f m/s", candidate.result.speedMps),
                color = SprintColors.TagSageInk,
                style = SprintType.Stat,
                modifier = Modifier.testTag("candidateSpeed-${candidate.trackId}"),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "置信度 ${String.format(Locale.US, "%.0f", candidate.confidence * 100f)}% · 过线帧 ${candidate.finish.frameBefore}–${candidate.finish.frameAfter}",
                color = SprintColors.InkMuted,
                style = SprintType.Caption,
            )
            SprintSecondaryButton(
                text = "播放片段",
                onClick = onPlay,
                tag = "playCandidateClip-${candidate.trackId}",
            )
        }
    }
}

private fun AnalysisUiState.gateSourceNoteForDisplay(): String =
    initialCaptureWarning?.takeIf { it.isNotBlank() } ?: "当前未使用经确认的门线快照，仅可进入真实帧标定后重新分析。"
