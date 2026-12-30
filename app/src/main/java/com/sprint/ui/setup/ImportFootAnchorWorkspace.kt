package com.sprint.ui.setup

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.sprint.analysis.MediaPipePoseEngine
import com.sprint.analysis.VideoFrame
import com.sprint.core.measurement.FrameTime
import com.sprint.core.measurement.TestTarget
import com.sprint.data.DraftConfigSnapshot
import com.sprint.data.RunningDirection
import com.sprint.data.SiteTemplate
import com.sprint.data.defaultGatePair
import com.sprint.data.videoCreatedAtSourceLabel
import com.sprint.ui.components.CameraDrawerCard
import com.sprint.ui.components.CameraDrawerSectionTitle
import com.sprint.ui.components.SprintChoiceTile
import com.sprint.ui.components.SprintNumberField
import com.sprint.ui.components.SprintSecondaryButton
import com.sprint.ui.components.formatTimingNumber
import com.sprint.ui.review.LeasedFrame
import com.sprint.ui.review.ReviewFrameDecoderSession
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

private enum class ImportMode { FootPathAnchor, DirectFirstFrame }
private enum class AnchorStep { PickStartFoot, PickFinishFoot, ReviewGeneratedGates }

private data class DisplayedAnchorFrame(
    val frameIndex: Long,
    val timestampUs: Long,
    val bitmap: Bitmap,
)

private class AnchorLeaseHolder {
    var lease: LeasedFrame? = null
}

private class FootEngineHolder {
    private var engine: MediaPipePoseEngine? = null
    private var closed = false

    @Synchronized
    fun detect(context: Context, frame: VideoFrame): List<com.sprint.analysis.PoseObservation>? {
        if (closed) return null
        val active = engine ?: MediaPipePoseEngine(
            context.applicationContext,
            runningMode = RunningMode.IMAGE,
            numPoses = 4,
        ).also { engine = it }
        return runCatching { active.detect(frame) }.getOrNull()
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        runCatching { engine?.close() }
        engine = null
    }
}

@Composable
fun ImportFootAnchorWorkspace(
    draftId: String,
    videoPath: String,
    initialSnapshot: DraftConfigSnapshot,
    baseSite: SiteTemplate?,
    onCancel: () -> Unit,
    onConfirmState: (uiState: SiteSetupUiState, gateAnchorMethod: String, anchorTimestampsUs: List<Long>) -> Unit,
    modifier: Modifier = Modifier,
    externalErrorMessage: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val seedTemplate = remember(initialSnapshot, baseSite) {
        baseSite?.copy(
            id = initialSnapshot.siteId.ifBlank { baseSite.id },
            name = initialSnapshot.siteName ?: baseSite.name,
            target = initialSnapshot.target ?: baseSite.target,
            runUpMeters = initialSnapshot.runUpMeters ?: baseSite.runUpMeters,
            distanceMeters = initialSnapshot.distanceMeters ?: 5.0,
            decelMeters = initialSnapshot.decelMeters ?: baseSite.decelMeters,
            prepSeconds = initialSnapshot.prepSeconds,
            windowSeconds = initialSnapshot.windowSeconds,
            videoWidth = initialSnapshot.videoWidth ?: baseSite.videoWidth,
            videoHeight = initialSnapshot.videoHeight ?: baseSite.videoHeight,
            fps = initialSnapshot.fps ?: baseSite.fps,
            direction = initialSnapshot.direction ?: baseSite.direction,
            gates = initialSnapshot.gates ?: baseSite.gates,
            referenceImagePath = null,
        ) ?: SiteTemplate(
            id = initialSnapshot.siteId.ifBlank { "imported_video" },
            name = initialSnapshot.siteName ?: "导入视频",
            target = initialSnapshot.target ?: TestTarget.MaxSpeed,
            runUpMeters = initialSnapshot.runUpMeters ?: 30.0,
            distanceMeters = initialSnapshot.distanceMeters ?: 5.0,
            decelMeters = initialSnapshot.decelMeters ?: 20.0,
            prepSeconds = initialSnapshot.prepSeconds,
            windowSeconds = initialSnapshot.windowSeconds,
            cameraId = "",
            lensLabel = "",
            videoWidth = initialSnapshot.videoWidth ?: 1920,
            videoHeight = initialSnapshot.videoHeight ?: 1080,
            fps = initialSnapshot.fps ?: 30,
            direction = initialSnapshot.direction ?: RunningDirection.LeftToRight,
            gates = initialSnapshot.gates ?: defaultGatePair(),
            referenceImagePath = null,
        )
    }
    val vm = viewModel<SiteSetupViewModel>(key = "import-foot-anchor-vm-$draftId") {
        SiteSetupViewModel(
            initialTemplate = seedTemplate,
            initialGates = initialSnapshot.gates ?: seedTemplate.gates,
            initialDirection = initialSnapshot.direction ?: seedTemplate.direction,
            initialRequestedFps = initialSnapshot.fps ?: 30,
        )
    }
    val setupState by vm.uiState.collectAsState()
    val session = remember(videoPath) { ReviewFrameDecoderSession(videoPath) }
    val leaseHolder = remember(videoPath) { AnchorLeaseHolder() }
    val frameRequestGeneration = remember(videoPath) { longArrayOf(0L) }
    val footEngineHolder = remember(videoPath) { FootEngineHolder() }

    var timeline by remember(videoPath) { mutableStateOf<List<FrameTime>>(emptyList()) }
    var browseIndex by remember(videoPath) { mutableLongStateOf(0L) }
    var displayedFrame by remember(videoPath) { mutableStateOf<DisplayedAnchorFrame?>(null) }
    var initialLoadFailed by remember(videoPath) { mutableStateOf(false) }
    var browseError by remember(videoPath) { mutableStateOf<String?>(null) }
    var isPlaying by remember(videoPath) { mutableStateOf(false) }
    var slowMotion by remember(videoPath) { mutableStateOf(true) }

    var mode by remember(videoPath) { mutableStateOf(ImportMode.FootPathAnchor) }
    var step by remember(videoPath) { mutableStateOf(AnchorStep.PickStartFoot) }
    var startAnchor by remember(videoPath) { mutableStateOf<GroundAnchor?>(null) }
    var finishAnchor by remember(videoPath) { mutableStateOf<GroundAnchor?>(null) }
    var pickTargetStart by remember(videoPath) { mutableStateOf(true) }
    var pickingOnCanvas by remember(videoPath) { mutableStateOf(true) }
    var manualGateEdit by remember(videoPath) { mutableStateOf(false) }
    var blockedNotice by remember(videoPath) { mutableStateOf<String?>(null) }
    var sharedAngleDeg by remember(videoPath) { mutableFloatStateOf(0f) }
    var generatedGatesReady by remember(videoPath) { mutableStateOf(false) }
    var detectedCandidates by remember(videoPath) { mutableStateOf<List<FootCandidate>>(emptyList()) }
    var footDetectBusy by remember(videoPath) { mutableStateOf(false) }
    var footDetectNote by remember(videoPath) { mutableStateOf<String?>(null) }
    var confirmClosingEngine by remember(videoPath) { mutableStateOf(false) }
    var lastDirection by remember(videoPath) { mutableStateOf(setupState.direction) }

    BackHandler { onCancel() }

    LaunchedEffect(session) {
        timeline = try {
            withContext(Dispatchers.IO) { session.loadTimeline() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            emptyList()
        }
    }

    val maxFrameIndex = timeline.lastOrNull()?.frameIndex?.coerceAtLeast(0L)
    val requestedFrameIndex = browseIndex.coerceAtLeast(0L).let { target ->
        maxFrameIndex?.let { target.coerceAtMost(it) } ?: target
    }

    LaunchedEffect(session, requestedFrameIndex) {
        val generation = ++frameRequestGeneration[0]
        val next = try {
            withContext(Dispatchers.IO) { session.leaseFrame(requestedFrameIndex) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
        if (generation != frameRequestGeneration[0]) {
            next?.release()
            return@LaunchedEffect
        }
        if (next != null) {
            try {
                currentCoroutineContext().ensureActive()
            } catch (cancelled: CancellationException) {
                next.release()
                throw cancelled
            }
            val old = leaseHolder.lease
            leaseHolder.lease = next
            displayedFrame = DisplayedAnchorFrame(next.frameIndex, next.timestampUs, next.bitmap)
            initialLoadFailed = false
            browseError = null
            old?.release()
        } else if (displayedFrame == null) {
            initialLoadFailed = true
            isPlaying = false
        } else {
            browseError = "参考帧解码失败，已保留当前画面与锚点；可重试切帧。"
            isPlaying = false
        }
    }

    DisposableEffect(session) {
        onDispose {
            leaseHolder.lease?.release()
            leaseHolder.lease = null
            session.close()
        }
    }

    DisposableEffect(footEngineHolder) {
        onDispose { footEngineHolder.close() }
    }

    LaunchedEffect(displayedFrame?.frameIndex) {
        detectedCandidates = emptyList()
        footDetectNote = null
    }

    LaunchedEffect(blockedNotice) {
        val notice = blockedNotice ?: return@LaunchedEffect
        delay(8_000L)
        if (blockedNotice == notice) blockedNotice = null
    }

    LaunchedEffect(isPlaying, slowMotion, session) {
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            val currentIndex = browseIndex.coerceAtLeast(0L)
            val nextFrame = timeline.firstOrNull { it.frameIndex > currentIndex }
            if (nextFrame == null) {
                isPlaying = false
                break
            }
            val currentFrame = timeline.firstOrNull { it.frameIndex == currentIndex }
            val intervalMs = if (currentFrame != null) {
                (nextFrame.timestampUs - currentFrame.timestampUs) / 1_000.0
            } else {
                averageFrameIntervalMs(timeline)
            }
            val speed = if (slowMotion) 0.25 else 1.0
            delay((intervalMs / speed).roundToLong().coerceIn(16L, 2_000L))
            browseIndex = nextFrame.frameIndex
        }
    }

    LaunchedEffect(setupState.direction) {
        if (lastDirection != setupState.direction) {
            val start = startAnchor
            val finish = finishAnchor
            if (start != null && finish != null) {
                startAnchor = finish
                finishAnchor = start
                val derived = deriveParallelGatesFromAnchors(finish, start, sharedAngleDeg)
                vm.applyDerivedGatePair(derived, setupState.direction)
                generatedGatesReady = true
                manualGateEdit = false
                blockedNotice = null
            }
            lastDirection = setupState.direction
        }
    }

    fun regenerateGates(jumpToFirstFrame: Boolean = false) {
        manualGateEdit = false
        blockedNotice = null
        val start = startAnchor
        val finish = finishAnchor
        if (start != null && finish != null) {
            val derived = deriveParallelGatesFromAnchors(start, finish, sharedAngleDeg)
            vm.applyDerivedGatePair(derived, vm.uiState.value.direction)
            generatedGatesReady = true
            step = AnchorStep.ReviewGeneratedGates
            if (jumpToFirstFrame) browseIndex = 0L
        } else {
            generatedGatesReady = false
            step = if (start == null) AnchorStep.PickStartFoot else AnchorStep.PickFinishFoot
        }
    }

    fun placeAnchorAt(x: Float, y: Float, origin: String, footLabel: String?) {
        val frame = displayedFrame ?: return
        val anchor = GroundAnchor(
            x = x.coerceIn(SiteSetupViewModel.MIN_COORD, SiteSetupViewModel.MAX_COORD),
            y = y.coerceIn(SiteSetupViewModel.MIN_COORD, SiteSetupViewModel.MAX_COORD),
            frameIndex = frame.frameIndex,
            frameTimestampUs = frame.timestampUs,
            origin = origin,
            footLabel = footLabel,
        )
        if (pickTargetStart) startAnchor = anchor else finishAnchor = anchor
        pickingOnCanvas = false
        manualGateEdit = false
        detectedCandidates = emptyList()
        blockedNotice = null
        isPlaying = false
        if (startAnchor == null || finishAnchor == null) {
            pickTargetStart = startAnchor == null
        }
        regenerateGates(jumpToFirstFrame = startAnchor != null && finishAnchor != null)
    }

    fun placeWithFootSnap(x: Float, y: Float) {
        val pick = if (detectedCandidates.isEmpty()) {
            FootAnchorPick(x, y, "ManualTap", footLabel = null, snapped = false)
        } else {
            resolveFootAnchor(x, y, detectedCandidates)
        }
        placeAnchorAt(pick.x, pick.y, pick.origin, pick.footLabel)
    }

    val latestPlaceWithFootSnap = rememberUpdatedState<(Float, Float) -> Unit>({ x, y -> placeWithFootSnap(x, y) })
    val frame = displayedFrame
    if (frame == null) {
        ImportAnchorLoading(
            message = if (initialLoadFailed) "视频参考帧解码失败，无法标定；视频与草稿已保留。" else "正在解码参考帧…",
            onCancel = onCancel,
            modifier = modifier,
        )
        return
    }

    val createdAtText = remember(initialSnapshot) {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(
            Date(initialSnapshot.videoCreatedAtEpochMs ?: System.currentTimeMillis()),
        ) + "（${videoCreatedAtSourceLabel(initialSnapshot.videoCreatedAtSource)}）"
    }
    val fpsText = (initialSnapshot.actualFps ?: initialSnapshot.nominalFps)?.let {
        String.format(Locale.US, "%.1ffps", it)
    } ?: "未知"
    val fpsSourceText = when {
        initialSnapshot.actualFps != null -> "PTS 实测"
        initialSnapshot.nominalFps != null -> "标称帧率"
        else -> "计时按真实 PTS"
    }
    val resolutionAndDurationText = buildString {
        append("${initialSnapshot.videoWidth ?: frame.bitmap.width}×${initialSnapshot.videoHeight ?: frame.bitmap.height}")
        initialSnapshot.videoDurationUs?.let { durationUs ->
            append(" · 时长 ${String.format(Locale.US, "%.1f", durationUs / 1_000_000.0)}s")
        }
        append(" · 整段分析")
    }
    val baseTopStatus = when {
        mode == ImportMode.DirectFirstFrame -> null
        step == AnchorStep.PickStartFoot && pickingOnCanvas -> "① 底部滑杆选起点帧 · 点脚位或拖绿门线"
        step == AnchorStep.PickStartFoot -> "① 点底部「①起点」点脚，或直接拖绿门线"
        step == AnchorStep.PickFinishFoot && pickingOnCanvas -> "② 底部滑杆选终点帧 · 点终点脚位"
        step == AnchorStep.PickFinishFoot -> "② 到终点帧后点「②终点」点脚，或拖门线"
        else -> "门线已生成 · 微调后可点右侧✅"
    }
    val topStatus = if (baseTopStatus != null && frame.frameIndex != requestedFrameIndex) {
        "$baseTopStatus · 参考帧对齐中…"
    } else {
        baseTopStatus
    }

    val confirmReadiness = evaluateImportConfirmReadiness(
        isFootAnchorMode = mode == ImportMode.FootPathAnchor,
        startAnchor = startAnchor,
        finishAnchor = finishAnchor,
        manualGateEdit = manualGateEdit,
        footDetectBusy = footDetectBusy,
        confirmClosingEngine = confirmClosingEngine,
        frameLoaded = true,
        frameAligned = frame.frameIndex == requestedFrameIndex,
        gateValidationIsValid = setupState.gateValidation.isValid,
        gateValidationWarnings = setupState.gateValidation.warnings,
    )

    fun runFootDetection() {
        val detectionFrame = displayedFrame ?: return
        if (footDetectBusy) return
        isPlaying = false
        frameRequestGeneration[0]++
        footDetectBusy = true
        footDetectNote = null
        scope.launch {
            try {
                val observations = withContext(Dispatchers.Default) {
                    var detectionLease: LeasedFrame? = null
                    try {
                        detectionLease = session.leaseFrame(detectionFrame.frameIndex)
                        currentCoroutineContext().ensureActive()
                        detectionLease?.let { leased ->
                            footEngineHolder.detect(
                                context,
                                VideoFrame(leased.frameIndex, leased.timestampUs, leased.bitmap),
                            )
                        }
                    } finally {
                        detectionLease?.release()
                    }
                }
                if (observations != null && displayedFrame?.frameIndex == detectionFrame.frameIndex) {
                    detectedCandidates = footCandidatesFromObservations(observations)
                    footDetectNote = if (detectedCandidates.isEmpty()) {
                        "本帧未识别到脚部点，可直接在画面上点脚位置"
                    } else {
                        "识别到 ${detectedCandidates.size} 个脚部候选点，直接点画面脚边圆点或在下方候选按钮确认"
                    }
                } else if (observations == null) {
                    footDetectNote = "本帧未识别到脚部点，可直接在画面上点脚位置"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                footDetectNote = "本帧未识别到脚部点，可直接在画面上点脚位置"
            } finally {
                footDetectBusy = false
            }
        }
    }

    val bottomBarContent: (@Composable BoxScope.() -> Unit)? = if (mode == ImportMode.FootPathAnchor) ({
        ImportBottomControlBar(
            timelineCount = timeline.size,
            frameIndex = frame.frameIndex,
            timestampUs = frame.timestampUs,
            requestedFrameIndex = requestedFrameIndex,
            isPlaying = isPlaying,
            footDetectBusy = footDetectBusy,
            startAnchorTaken = startAnchor != null,
            finishAnchorTaken = finishAnchor != null,
            pickingOnCanvas = pickingOnCanvas,
            pickTargetStart = pickTargetStart,
            onPickStart = {
                pickTargetStart = true
                step = AnchorStep.PickStartFoot
                generatedGatesReady = false
                pickingOnCanvas = true
                isPlaying = false
                blockedNotice = null
            },
            onPickFinish = {
                pickTargetStart = false
                step = AnchorStep.PickFinishFoot
                generatedGatesReady = false
                pickingOnCanvas = true
                isPlaying = false
                blockedNotice = null
            },
            onDetectFoot = { runFootDetection() },
            onPrevFrame = {
                isPlaying = false
                browseIndex = (requestedFrameIndex - 1L).coerceAtLeast(0L)
            },
            onNextFrame = {
                isPlaying = false
                browseIndex = requestedFrameIndex + 1L
            },
            onSliderChange = { value ->
                isPlaying = false
                browseIndex = value.roundToLong().coerceAtLeast(0L)
            },
            onPlayPause = { isPlaying = !isPlaying },
            onJumpFirst = {
                isPlaying = false
                browseIndex = 0L
            },
        )
    }) else null

    SiteSetupScreen(
        viewModel = vm,
        useSurfacePreview = false,
        staticPreviewFrame = frame.bitmap,
        staticPreviewMeta = StaticPreviewMeta(
            displayName = initialSnapshot.sourceVideoName ?: "导入视频",
            createdAtText = createdAtText,
            fpsText = fpsText,
            resolutionAndDurationText = resolutionAndDurationText,
            fpsSourceText = fpsSourceText,
        ),
        externalErrorMessage = blockedNotice ?: externalErrorMessage,
        primaryActionEnabled = confirmReadiness.ready,
        staticTopStatus = topStatus,
        staticBottomContent = bottomBarContent,
        onPrimaryActionBlocked = {
            blockedNotice = confirmReadiness.blockedReason ?: "暂时无法确认门线"
        },
        onManualGateChange = {
            manualGateEdit = true
            blockedNotice = null
        },
        staticPreviewExtraOverlay = {
            if (mode == ImportMode.FootPathAnchor) {
                FootCandidatesCanvasOverlay(detectedCandidates)
                if (pickingOnCanvas) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("importAnchorPickOverlay")
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    latestPlaceWithFootSnap.value(offset.x / size.width, offset.y / size.height)
                                }
                            },
                    )
                }
            }
        },
        staticDrawerHeader = {
            CameraDrawerSectionTitle("标定方式")
            CameraDrawerCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SprintChoiceTile(
                        text = "按脚过线位置画线",
                        selected = mode == ImportMode.FootPathAnchor,
                        onClick = {
                            mode = ImportMode.FootPathAnchor
                            pickingOnCanvas = step != AnchorStep.ReviewGeneratedGates
                        },
                        dark = true,
                        modifier = Modifier.weight(1f).testTag("importModeFootAnchor"),
                    )
                    SprintChoiceTile(
                        text = "首帧直接画线",
                        selected = mode == ImportMode.DirectFirstFrame,
                        onClick = {
                            mode = ImportMode.DirectFirstFrame
                            browseIndex = 0L
                            isPlaying = false
                            pickingOnCanvas = false
                        },
                        dark = true,
                        modifier = Modifier.weight(1f).testTag("importModeDirectFrame"),
                    )
                }
            }

            if (mode == ImportMode.FootPathAnchor) {
                CameraDrawerSectionTitle("脚点门线与角度辅助")
                CameraDrawerCard {
                    Text(
                        text = "选参考帧与点脚在主画面底部条即可完成，无需开抽屉；此处调共享角度、交换方向或选具体候选标签。",
                        color = SprintColors.CameraInkMuted,
                        style = SprintType.Caption,
                    )
                    Text(
                        text = anchorSummary("起点", startAnchor),
                        color = SprintColors.CameraInk,
                        style = SprintType.Caption,
                    )
                    Text(
                        text = anchorSummary("终点", finishAnchor),
                        color = SprintColors.CameraInk,
                        style = SprintType.Caption,
                    )
                    if (pickingOnCanvas) {
                        Text(
                            text = if (pickTargetStart) "当前拾取：起点脚位置（直接点主画面）" else "当前拾取：终点脚位置（直接点主画面）",
                            color = SprintColors.AccentTeal,
                            style = SprintType.Caption,
                        )
                    }
                    footDetectNote?.let { note ->
                        Text(note, color = SprintColors.CameraInkMuted, style = SprintType.Caption)
                    }
                    sortedCandidateLabels(detectedCandidates).forEachIndexed { index, candidate ->
                        SprintSecondaryButton(
                            text = footCandidateButtonText(candidate),
                            onClick = { placeAnchorAt(candidate.x, candidate.y, "AutoFoot", candidate.partLabel) },
                            enabled = !footDetectBusy,
                            dark = true,
                            tag = "footCandidateButton_$index",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    SprintNumberField(
                        value = formatTimingNumber(sharedAngleDeg.toDouble()),
                        onValueChange = { raw ->
                            raw.toDoubleOrNull()?.let { value ->
                                sharedAngleDeg = value.toFloat().coerceIn(-30f, 30f)
                                regenerateGates()
                            }
                        },
                        label = "两线共享倾斜角度",
                        tag = "sharedGateAngleField",
                        unit = "°",
                        decimal = true,
                        signed = true,
                        dark = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SprintSecondaryButton(
                            text = "交换起终点",
                            onClick = vm::toggleDirection,
                            enabled = startAnchor != null && finishAnchor != null && !footDetectBusy,
                            dark = true,
                            tag = "importSwapAnchors",
                            modifier = Modifier.weight(1f),
                        )
                        SprintSecondaryButton(
                            text = "清除锚点",
                            onClick = {
                                startAnchor = null
                                finishAnchor = null
                                generatedGatesReady = false
                                detectedCandidates = emptyList()
                                footDetectNote = null
                                manualGateEdit = false
                                blockedNotice = null
                                pickTargetStart = true
                                pickingOnCanvas = true
                                step = AnchorStep.PickStartFoot
                            },
                            enabled = (startAnchor != null || finishAnchor != null) && !footDetectBusy,
                            dark = true,
                            tag = "importClearAnchors",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = "跨参考帧取点需手机固定机位拍摄；跟拍、变焦或大幅移动的视频建议直接人工复核并谨慎使用。",
                        color = SprintColors.CameraInkMuted,
                        style = SprintType.Caption,
                    )
                    Text(
                        text = "门线位置取自脚过地面标线的位置；成绩时间仍按骨盆中心过门线计算。",
                        color = SprintColors.CameraInkMuted,
                        style = SprintType.Caption,
                    )
                }

                CameraDrawerSectionTitle("参考帧辅助")
                CameraDrawerCard {
                    SprintSecondaryButton(
                        text = if (slowMotion) "速度 0.25×" else "速度 1×",
                        onClick = { slowMotion = !slowMotion },
                        dark = true,
                        tag = "importBrowseSlowMotion",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SprintSecondaryButton(
                            text = "起点帧",
                            onClick = { startAnchor?.let { browseIndex = it.frameIndex; isPlaying = false } },
                            enabled = startAnchor != null && !footDetectBusy,
                            dark = true,
                            tag = "importJumpStartAnchor",
                            modifier = Modifier.weight(1f),
                        )
                        SprintSecondaryButton(
                            text = "终点帧",
                            onClick = { finishAnchor?.let { browseIndex = it.frameIndex; isPlaying = false } },
                            enabled = finishAnchor != null && !footDetectBusy,
                            dark = true,
                            tag = "importJumpFinishAnchor",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    browseError?.let { message ->
                        Text(message, color = SprintColors.CameraInkMuted, style = SprintType.Caption)
                    }
                }
            }
        },
        onSaveTemplate = {},
        onCancel = onCancel,
        onDone = { _ ->
            if (!confirmReadiness.ready) {
                blockedNotice = confirmReadiness.blockedReason
            } else if (!confirmClosingEngine) {
                confirmClosingEngine = true
                isPlaying = false
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { footEngineHolder.close() }
                        onConfirmState(
                            vm.uiState.value,
                            confirmReadiness.anchorMethod,
                            confirmReadiness.anchorTimestampsUs,
                        )
                    } finally {
                        confirmClosingEngine = false
                    }
                }
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun BoxScope.ImportBottomControlBar(
    timelineCount: Int,
    frameIndex: Long,
    timestampUs: Long,
    requestedFrameIndex: Long,
    isPlaying: Boolean,
    footDetectBusy: Boolean,
    startAnchorTaken: Boolean,
    finishAnchorTaken: Boolean,
    pickingOnCanvas: Boolean,
    pickTargetStart: Boolean,
    onPickStart: () -> Unit,
    onPickFinish: () -> Unit,
    onDetectFoot: () -> Unit,
    onPrevFrame: () -> Unit,
    onNextFrame: () -> Unit,
    onSliderChange: (Float) -> Unit,
    onPlayPause: () -> Unit,
    onJumpFirst: () -> Unit,
) {
    Row(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 6.dp)
            .height(54.dp)
            .clip(SprintShapes.Sm)
            .background(SprintColors.CameraSurface.copy(alpha = 0.94f))
            .border(BorderStroke(1.dp, SprintColors.CameraHairline), SprintShapes.Sm)
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ImportBottomBarChip(
            text = if (startAnchorTaken) "起点✓" else "①起点",
            tag = "importPickStartAnchor",
            onClick = onPickStart,
            enabled = !footDetectBusy,
            accent = if (pickingOnCanvas && pickTargetStart) SprintColors.GateStart else null,
        )
        ImportBottomBarChip(
            text = if (finishAnchorTaken) "终点✓" else "②终点",
            tag = "importPickFinishAnchor",
            onClick = onPickFinish,
            enabled = !footDetectBusy,
            accent = if (pickingOnCanvas && !pickTargetStart) SprintColors.GateFinish else null,
        )
        ImportBottomBarChip(
            text = if (footDetectBusy) "识别中…" else "标出脚点",
            tag = "detectFootPointsButton",
            onClick = onDetectFoot,
            enabled = !footDetectBusy,
        )
        ImportBottomBarChip(
            text = "上一帧",
            tag = "importBrowsePrevFrame",
            onClick = onPrevFrame,
            enabled = requestedFrameIndex > 0L && !footDetectBusy,
        )
        Slider(
            value = requestedFrameIndex.toFloat(),
            onValueChange = onSliderChange,
            valueRange = 0f..maxOf(timelineCount - 1L, 0L).toFloat(),
            enabled = timelineCount > 1 && !footDetectBusy,
            colors = SliderDefaults.colors(
                thumbColor = SprintColors.CameraInk,
                activeTrackColor = SprintColors.AccentTeal,
                inactiveTrackColor = SprintColors.CameraHairline,
            ),
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
                .testTag("importBrowseSlider"),
        )
        ImportBottomBarChip(
            text = "下一帧",
            tag = "importBrowseNextFrame",
            onClick = onNextFrame,
            enabled = requestedFrameIndex < maxOf(timelineCount - 1L, 0L) && !footDetectBusy,
        )
        Text(
            text = "帧 $frameIndex/$timelineCount\n" + String.format(Locale.US, "%.3fs", timestampUs / 1_000_000.0),
            color = SprintColors.CameraInk,
            style = SprintType.Badge.copy(fontSize = 11.sp),
            maxLines = 2,
            modifier = Modifier.width(96.dp),
        )
        ImportBottomBarChip(
            text = if (isPlaying) "暂停" else "播放",
            tag = "importBrowsePlayPause",
            onClick = onPlayPause,
            enabled = timelineCount > 1 && !footDetectBusy,
        )
        ImportBottomBarChip(
            text = "首帧",
            tag = "importJumpFirstFrame",
            onClick = onJumpFirst,
            enabled = !footDetectBusy,
        )
    }
}

@Composable
private fun ImportBottomBarChip(
    text: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color? = null,
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(SprintShapes.Sm)
            .background(if (accent != null) accent.copy(alpha = 0.24f) else SprintColors.CameraSurfaceElevated)
            .border(1.dp, accent ?: SprintColors.CameraHairline, SprintShapes.Sm)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) SprintColors.CameraInk else SprintColors.CameraInkMuted,
            style = SprintType.Badge.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
        )
    }
}

@Composable
private fun ImportAnchorLoading(message: String, onCancel: () -> Unit, modifier: Modifier) {
    Box(
        modifier = modifier.fillMaxSize().background(SprintColors.CameraCanvas),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(24.dp),
        ) {
            Text(message, color = SprintColors.CameraInk, style = SprintType.Body)
            SprintSecondaryButton(
                text = "返回首页（视频已保留）",
                onClick = onCancel,
                dark = true,
                tag = "importSetupFrameBackButton",
            )
        }
    }
}

@Composable
private fun FootCandidatesCanvasOverlay(candidates: List<FootCandidate>) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        candidates.forEach { candidate ->
            val center = Offset(candidate.x * size.width, candidate.y * size.height)
            drawCircle(
                color = SprintColors.AccentTeal.copy(alpha = 0.35f),
                radius = 8.dp.toPx(),
                center = center,
            )
            drawCircle(
                color = SprintColors.AccentTeal,
                radius = 8.dp.toPx(),
                center = center,
                style = Stroke(width = 2.dp.toPx()),
            )
        }
    }
}

private fun anchorSummary(label: String, anchor: GroundAnchor?): String =
    if (anchor == null) {
        "${label}锚点：未取"
    } else {
        val source = anchor.footLabel ?: if (anchor.origin == "AutoFoot") "自动脚点" else "手点"
        "${label}锚点：✓ 已取（帧 ${anchor.frameIndex} · ${String.format(Locale.US, "%.3f", anchor.frameTimestampUs / 1_000_000.0)}s · $source）"
    }

private fun averageFrameIntervalMs(timeline: List<FrameTime>): Double {
    val intervals = timeline.zipWithNext { a, b -> (b.timestampUs - a.timestampUs) / 1_000.0 }
        .filter { it > 0.0 }
    return if (intervals.isEmpty()) 33.0 else intervals.average()
}
