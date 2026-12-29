package com.sprint.ui.capture

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sprint.camera.CaptureConfig
import com.sprint.camera.assessStorage
import com.sprint.core.measurement.GatePair
import com.sprint.data.RunningDirection
import com.sprint.data.defaultGatePair
import com.sprint.ui.components.CameraDrawerCard
import com.sprint.ui.components.CameraDrawerSectionTitle
import com.sprint.ui.components.CameraPreviewSurface
import com.sprint.ui.components.CameraShutterButton
import com.sprint.ui.components.CameraSingleScreenShell
import com.sprint.ui.components.GateOverlay
import com.sprint.ui.components.ProtocolNoteBox
import com.sprint.ui.components.SprintBadge
import com.sprint.ui.components.SprintNumberField
import com.sprint.ui.components.SprintSecondaryButton
import com.sprint.ui.components.formatClock
import com.sprint.ui.components.formatTimingNumber
import com.sprint.ui.setup.PermissionBanner as SharedPermissionBanner
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale

@Composable
fun CaptureScreen(
    viewModel: CaptureViewModel,
    modifier: Modifier = Modifier,
    gates: GatePair = defaultGatePair(),
    direction: RunningDirection = RunningDirection.LeftToRight,
    runUpMeters: Double = 30.0,
    distanceMeters: Double = 10.0,
    lensLabel: String = "",
    captureConfig: CaptureConfig? = null,
    onSessionFinished: (CaptureCompletion) -> Unit = {},
    onExit: () -> Unit = {},
    onOpenDiagnostics: (() -> Unit)? = null,
    onRequestPermission: (() -> Unit)? = null,
    onCaptureOutputAllocated: (outputFile: java.io.File) -> Unit = {},
    timerEnabled: Boolean = true,
    useSurfacePreview: Boolean = true,
    voiceEnabled: Boolean = true,
    initialDrawerOpen: Boolean = false,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    val permissionGate = com.sprint.ui.components.rememberCameraPermissionGate(autoRequest = useSurfacePreview)
    var drawerOpen by remember { mutableStateOf(initialDrawerOpen) }

    val latestFinishCallback by rememberUpdatedState(onSessionFinished)
    val latestOutputAllocatedCallback by rememberUpdatedState(onCaptureOutputAllocated)
    val activeBridge = remember(viewModel, captureConfig, useSurfacePreview) {
        if (useSurfacePreview && captureConfig != null) {
            viewModel.getOrCreateBridge(context, captureConfig).apply {
                setOnCaptureOutputAllocated { output -> latestOutputAllocatedCallback(output) }
            }
        } else {
            null
        }
    }

    DisposableEffect(viewModel, activeBridge) {
        viewModel.attachListener(activeBridge)
        onDispose { viewModel.attachListener(null) }
    }
    DisposableEffect(viewModel) {
        onDispose {
            if (context.findActivity()?.isChangingConfigurations != true) {
                viewModel.closeBridgeOnExit()
            }
        }
    }

    val localView = LocalView.current
    DisposableEffect(localView) {
        val previous = localView.keepScreenOn
        localView.keepScreenOn = true
        onDispose { localView.keepScreenOn = previous }
    }

    LaunchedEffect(timerEnabled, viewModel) {
        if (timerEnabled) {
            while (isActive) {
                delay(1000L)
                viewModel.tick()
            }
        }
    }

    LaunchedEffect(captureConfig, timerEnabled) {
        if (captureConfig != null) {
            while (isActive) {
                val assessment = assessStorage(
                    availableBytes = context.filesDir.usableSpace,
                    size = captureConfig.size,
                    fps = captureConfig.fps,
                    windowSeconds = viewModel.initialWindowSeconds,
                )
                viewModel.updateStorage(assessment.isSufficient, assessment.message)
                if (!timerEnabled) break
                delay(1000L)
            }
        }
    }

    LaunchedEffect(permissionGate.state, useSurfacePreview, activeBridge) {
        if (useSurfacePreview) {
            viewModel.updatePermission(permissionGate.state)
            activeBridge?.onPermissionChanged(permissionGate.state == CameraPermissionState.Granted)
        }
    }

    LaunchedEffect(state.completion) {
        state.completion?.let(latestFinishCallback)
    }

    val speaker = remember { if (voiceEnabled) TtsCueSpeaker(context) else null }
    DisposableEffect(speaker) {
        onDispose { speaker?.shutdown() }
    }
    LaunchedEffect(state.voiceCue, voiceEnabled) {
        if (voiceEnabled && state.voiceCue != null) speaker?.speak(state.voiceCue!!)
    }

    val metaText = buildString {
        append("${formatTimingNumber(distanceMeters)}m 分段")
        if (lensLabel.isNotBlank()) append(" · $lensLabel")
        captureConfig?.let { append(" · ${it.fps}fps") }
    }

    val shutterDescription = when (state.phase) {
        CapturePhase.Recording -> "结束拍摄"
        CapturePhase.Preparing -> "倒计时进行中"
        else -> "开始拍摄"
    }

    CameraSingleScreenShell(
        workspaceTag = "captureWorkspace",
        drawerTitle = "拍摄设置",
        drawerOpen = drawerOpen,
        onDrawerOpenChange = { drawerOpen = it },
        topMeta = metaText,
        onBack = {
            if (state.phase == CapturePhase.Recording) viewModel.interruptRecording() else onExit()
        },
        rightAction = {
            CameraShutterButton(
                isRecording = state.phase == CapturePhase.Recording,
                onClick = viewModel::onShutterClick,
                contentDescription = shutterDescription,
                tag = "capturePrimaryButton",
                enabled = state.phase != CapturePhase.ReadyToAnalyze,
            )
        },
        modifier = modifier,
        previewContent = { contentModifier ->
            CameraPreviewSurface(
                modifier = contentModifier,
                useSurfaceView = useSurfacePreview,
                captureConfig = captureConfig,
                onSurfaceReady = { surface, surfaceView ->
                    activeBridge?.onSurfaceReady(surface, surfaceView)
                },
                onSurfaceDestroyed = {
                    activeBridge?.onSurfaceDestroyed()
                },
            )
            GateOverlay(
                gates = gates,
                direction = direction,
                modifier = Modifier.fillMaxSize(),
                editable = false,
            )
        },
        topStatus = {
            when (state.phase) {
                CapturePhase.Idle -> {
                    Box(
                        modifier = Modifier
                            .clip(SprintShapes.Full)
                            .background(Color(0xA6151312))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text("确认门线后点右侧红钮", color = SprintColors.CameraInk, style = SprintType.Badge)
                    }
                }
                CapturePhase.Preparing, CapturePhase.Blocked -> {
                    Column(
                        modifier = Modifier
                            .clip(SprintShapes.Full)
                            .background(Color(0xB8151312))
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (state.phase == CapturePhase.Blocked) "已阻止" else "${state.prepSecondsLeft}s",
                                color = if (state.prepSecondsLeft in 1..10 && state.phase == CapturePhase.Preparing) {
                                    SprintColors.PrimaryLip
                                } else {
                                    SprintColors.CameraInk
                                },
                                style = SprintType.Stat.copy(fontSize = 20.sp),
                                modifier = Modifier.testTag("prepCountdown"),
                            )
                            Text(
                                text = if (state.phase == CapturePhase.Blocked) "点红钮重试" else "后自动开拍",
                                color = SprintColors.CameraInkMuted,
                                style = SprintType.Badge,
                            )
                        }
                    }
                }
                CapturePhase.Recording, CapturePhase.ReadyToAnalyze -> {
                    Row(
                        modifier = Modifier
                            .clip(SprintShapes.Full)
                            .background(Color(0xB8151312))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("recordingIndicator"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Canvas(modifier = Modifier.size(10.dp)) {
                            drawCircle(color = SprintColors.Primary)
                        }
                        Text("REC", color = SprintColors.AccentCoral, style = SprintType.Badge)
                        Text(
                            formatClock(state.elapsedRecordingSeconds),
                            color = SprintColors.CameraInk,
                            style = SprintType.Stat.copy(fontSize = 18.sp),
                        )
                        Text(
                            "剩 ${state.windowRemainingSeconds}s",
                            color = SprintColors.CameraInk,
                            style = SprintType.Badge,
                            modifier = Modifier.testTag("windowRemaining"),
                        )
                    }
                }
                CapturePhase.Cancelled -> Unit
            }
        },
        overlayContent = {
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 64.dp)
                    .widthIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.cameraPermission != CameraPermissionState.Granted) {
                    SharedPermissionBanner(
                        onRequest = onRequestPermission ?: permissionGate.request,
                        dark = true,
                    )
                }
                if (!state.storageSufficient) {
                    SprintBadge(
                        text = state.storageMessage ?: "存储空间不足，请先清理后再开始录像",
                        background = SprintColors.TagOrange,
                        contentColor = SprintColors.AccentOrange,
                        modifier = Modifier.testTag("storageWarningBanner"),
                    )
                }
                state.fpsDegradationMessage?.let { message ->
                    SprintBadge(
                        text = message,
                        background = SprintColors.TagOrange,
                        contentColor = SprintColors.AccentOrange,
                        modifier = Modifier.testTag("fpsDegradedBadge"),
                    )
                }
                activeBridge?.errorMessage?.let { message ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SprintColors.TagOrange, SprintShapes.Sm)
                            .padding(8.dp)
                            .testTag("cameraErrorBanner"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(message, color = SprintColors.Ink, style = SprintType.Caption)
                        SprintSecondaryButton(
                            text = "保留文件并返回",
                            onClick = onExit,
                            tag = "cameraErrorExit",
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .widthIn(max = 420.dp),
            ) {
                Text(
                    text = state.statusMessage,
                    color = SprintColors.CameraInk,
                    style = SprintType.Badge,
                    maxLines = 2,
                    modifier = Modifier
                        .background(Color(0xA6151312), SprintShapes.Full)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("captureStatusText"),
                )
            }
        },
        drawerContent = {
            CameraDrawerSectionTitle("本次协议与时间（已锁定）")
            CameraDrawerCard {
                Text(
                    text = "助跑 ${formatTimingNumber(runUpMeters)} m · 分段 ${formatTimingNumber(distanceMeters)} m · 方向 ${if (direction == RunningDirection.LeftToRight) "左→右" else "右→左"}",
                    color = SprintColors.CameraInk,
                    style = SprintType.DataNumber,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(modifier = Modifier.weight(1f)) {
                        SprintNumberField(
                            value = viewModel.initialPrepSeconds.toString(),
                            onValueChange = {},
                            label = "准备（秒）",
                            tag = "sessionPrep",
                            unit = "秒",
                            dark = true,
                            enabled = false,
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        SprintNumberField(
                            value = viewModel.initialWindowSeconds.toString(),
                            onValueChange = {},
                            label = "窗口（秒）",
                            tag = "sessionWindow",
                            unit = "秒",
                            dark = true,
                            enabled = false,
                        )
                    }
                }
                Text(
                    state.voicePromptStatus,
                    color = SprintColors.CameraInkMuted,
                    style = SprintType.Caption,
                    modifier = Modifier.testTag("voicePromptStatus"),
                )
            }

            CameraDrawerSectionTitle("镜头与预览")
            CameraDrawerCard {
                Text(
                    text = "${if (lensLabel.isBlank()) "当前镜头" else lensLabel} · ${captureConfig?.size?.let { "${it.width}×${it.height}" } ?: "未连接相机"} @ ${captureConfig?.fps?.toString() ?: "—"} fps",
                    color = SprintColors.CameraInk,
                    style = SprintType.Caption,
                )
                Text(activeBridge?.status ?: "预览模式（未启动硬件录像后端）", color = SprintColors.CameraInkMuted, style = SprintType.Caption)
            }

            CameraDrawerSectionTitle("人员经过与诊断")
            CameraDrawerCard {
                ProtocolNoteBox(text = "正向、反向或局部经过都保留在完整录像中，绝不提前停止；轨迹跑后本地分离。")
                SprintSecondaryButton(
                    text = "模拟人员经过（不停止录像）",
                    onClick = { viewModel.onPersonCrossed() },
                    dark = true,
                    tag = "simulatePersonCrossed",
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "本窗口已记录经过次数：${state.personCrossingCount}",
                    color = SprintColors.CameraInkMuted,
                    style = SprintType.DataNumber,
                )
                if (onOpenDiagnostics != null) {
                    SprintSecondaryButton(
                        text = "相机能力诊断",
                        onClick = {
                            viewModel.interruptRecording()
                            onOpenDiagnostics()
                        },
                        dark = true,
                        tag = "openDiagnosticsFromCapture",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            CameraDrawerSectionTitle("辅助操作")
            CameraDrawerCard {
                if (state.phase == CapturePhase.Blocked || state.phase == CapturePhase.Cancelled) {
                    SprintSecondaryButton(
                        text = "重新进入准备倒计时",
                        onClick = { viewModel.retryPreparation() },
                        dark = true,
                        tag = "retryPreparationButton",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SprintSecondaryButton(
                    text = "取消本次测试并返回",
                    onClick = {
                        viewModel.cancel()
                        onExit()
                    },
                    dark = true,
                    tag = "cancelCaptureButton",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    )
}

private class TtsCueSpeaker(context: Context) {
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false

    init {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                runCatching { tts?.setLanguage(Locale.CHINA) }
            }
        }
    }

    fun speak(text: String) {
        val engine = tts ?: return
        runCatching {
            if (!ready) return@runCatching
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "sprint_${System.nanoTime()}")
        }
    }

    fun shutdown() {
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
