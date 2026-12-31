package com.sprint.ui.setup

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.TestTarget
import com.sprint.core.measurement.TimingConfig
import com.sprint.data.RunningDirection
import com.sprint.data.SiteTemplate
import com.sprint.ui.capture.CameraPermissionState
import com.sprint.ui.components.CameraConfirmCircleButton
import com.sprint.ui.components.CameraDrawerCard
import com.sprint.ui.components.CameraDrawerSectionTitle
import com.sprint.ui.components.CameraPreviewSurface
import com.sprint.ui.components.CameraSingleScreenShell
import com.sprint.ui.components.GateOverlay
import com.sprint.ui.components.ProtocolNoteBox
import com.sprint.ui.components.ReferenceImageOverlay
import com.sprint.ui.components.SetupPreviewBridge
import com.sprint.ui.components.SprintBadge
import com.sprint.ui.components.SprintChoiceTile
import com.sprint.ui.components.SprintNumberField
import com.sprint.ui.components.SprintSecondaryButton
import com.sprint.ui.components.VideoAspectFrame
import com.sprint.ui.components.captureReferenceFrame
import com.sprint.ui.components.formatTimingNumber
import com.sprint.ui.components.rememberCameraPermissionGate
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

/** [fpsText] 使用 "30.0fps" 这类紧凑格式，完整来源说明放在抽屉信息卡。 */
data class StaticPreviewMeta(
    val displayName: String,
    val createdAtText: String,
    val fpsText: String,
    val resolutionAndDurationText: String,
    val fpsSourceText: String = "",
)

@Composable
fun SiteSetupScreen(
    viewModel: SiteSetupViewModel,
    onDone: (SiteTemplate) -> Unit,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
    useSurfacePreview: Boolean = true,
    onSaveTemplate: suspend (SiteTemplate) -> Unit = {},
    onPersistGlobalTiming: suspend (TimingConfig) -> Unit = {},
    onPersistSiteTiming: suspend (String, TimingConfig) -> Unit = { _, _ -> },
    onPersistSessionTiming: (TimingConfig?) -> Unit = {},
    staticPreviewFrame: Bitmap? = null,
    staticPreviewMeta: StaticPreviewMeta? = null,
    externalErrorMessage: String? = null,
    primaryActionEnabled: Boolean = true,
    staticDrawerHeader: (@Composable ColumnScope.() -> Unit)? = null,
    staticPreviewExtraOverlay: (@Composable BoxScope.() -> Unit)? = null,
    staticTopStatus: String? = null,
    staticBottomContent: (@Composable BoxScope.() -> Unit)? = null,
    onPrimaryActionBlocked: (() -> Unit)? = null,
    onManualGateChange: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.uiState.collectAsState()
    val isStaticPreview = staticPreviewFrame != null
    val permissionGate = rememberCameraPermissionGate(autoRequest = useSurfacePreview && !isStaticPreview)
    val bridge = remember { SetupPreviewBridge(context, scope) }
    val latestConfig by rememberUpdatedState(state.captureResolution.config)
    val latestPermission by rememberUpdatedState(permissionGate.state)
    var previewSurfaceTick by remember { mutableStateOf(0) }
    var drawerOpen by remember { mutableStateOf(false) }

    LaunchedEffect(
        isStaticPreview,
        permissionGate.state,
        state.captureResolution.config?.cameraId,
        state.captureResolution.config?.size,
        state.captureResolution.config?.fps,
        previewSurfaceTick,
    ) {
        if (isStaticPreview) return@LaunchedEffect
        bridge.sync(latestConfig, latestPermission == CameraPermissionState.Granted)
    }

    DisposableEffect(Unit) {
        onDispose { bridge.close() }
    }

    val dirText = if (state.direction == RunningDirection.LeftToRight) "左→右" else "右→左"

    CameraSingleScreenShell(
        workspaceTag = "siteSetupWorkspace",
        drawerTitle = "模板设置",
        drawerOpen = drawerOpen,
        onDrawerOpenChange = { drawerOpen = it },
        modifier = modifier,
        topMeta = if (isStaticPreview) {
            "${formatTimingNumber(state.distanceMeters)}m · ${staticPreviewMeta?.fpsText ?: "帧率解析中"}"
        } else {
            "${formatTimingNumber(state.distanceMeters)}m · ${state.captureResolution.actualFps ?: state.requestedFps}fps"
        },
        onBack = onCancel,
        backTag = "setupBackButton",
        rightAction = {
            CameraConfirmCircleButton(
                onClick = {
                    scope.launch {
                        val base = viewModel.buildTemplate()
                        if (base == null) {
                            onPrimaryActionBlocked?.invoke()
                            return@launch
                        }
                        if (isStaticPreview) {
                            val finalTemplate = base.copy(referenceImagePath = null)
                            onSaveTemplate(finalTemplate)
                            onDone(finalTemplate)
                            return@launch
                        }
                        var refPath = base.referenceImagePath
                        if (useSurfacePreview) {
                            val captured = suspendCancellableCoroutine<String?> { cont ->
                                captureReferenceFrame(
                                    surfaceView = bridge.surfaceView,
                                    targetDir = File(context.filesDir, "reference_frames"),
                                ) { path -> if (cont.isActive) cont.resume(path) }
                            }
                            refPath = captured ?: refPath
                        }
                        val finalTemplate = base.copy(referenceImagePath = refPath)
                        onSaveTemplate(finalTemplate)
                        onDone(finalTemplate)
                    }
                },
                enabled = state.gateValidation.isValid && primaryActionEnabled,
                onDisabledClick = onPrimaryActionBlocked,
                contentDescription = if (isStaticPreview) "确认门线并开始分析" else "保存模板并继续",
                tag = "setupPrimaryButton",
            )
        },
        previewContent = { contentModifier ->
            val frame = staticPreviewFrame
            if (isStaticPreview && frame != null) {
                Box(
                    modifier = contentModifier.fillMaxSize().background(SprintColors.CameraCanvas),
                    contentAlignment = Alignment.Center,
                ) {
                    VideoAspectFrame(width = frame.width, height = frame.height) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Image(
                                bitmap = frame.asImageBitmap(),
                                contentDescription = "导入视频第一帧",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                                alignment = Alignment.Center,
                            )
                            GateOverlay(
                                gates = state.gates,
                                direction = state.direction,
                                modifier = Modifier.fillMaxSize(),
                                editable = true,
                                onMoveGate = { role, dx, dy ->
                                    onManualGateChange()
                                    viewModel.moveGate(role, dx, dy)
                                },
                                onMoveEndpoint = { role, endpointA, dx, dy ->
                                    onManualGateChange()
                                    viewModel.dragEndpoint(role, endpointA, dx, dy)
                                },
                            )
                            staticPreviewExtraOverlay?.invoke(this)
                        }
                    }
                }
            } else {
                CameraPreviewSurface(
                    modifier = contentModifier,
                    useSurfaceView = useSurfacePreview,
                    captureConfig = latestConfig,
                    onSurfaceReady = { surface, surfaceView ->
                        bridge.onSurfaceReady(surface, surfaceView, latestConfig, latestPermission == CameraPermissionState.Granted)
                        previewSurfaceTick++
                    },
                    onSurfaceDestroyed = {
                        bridge.onSurfaceDestroyed()
                        previewSurfaceTick++
                    },
                )
                ReferenceImageOverlay(
                    imagePath = state.referenceImagePath,
                    visible = state.showReferenceOverlay,
                )
                GateOverlay(
                    gates = state.gates,
                    direction = state.direction,
                    modifier = Modifier.fillMaxSize(),
                    editable = true,
                    onMoveGate = viewModel::moveGate,
                    onMoveEndpoint = viewModel::dragEndpoint,
                )
            }
        },
        topStatus = {
            Box(
                modifier = Modifier
                    .clip(SprintShapes.Full)
                    .background(Color(0x99151312))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    text = if (isStaticPreview) staticTopStatus ?: "导入视频首帧 · 拖动门线对齐分段起终点 · $dirText" else "拖动门线对齐跑道 · $dirText",
                    color = SprintColors.CameraInk,
                    style = SprintType.Badge,
                )
            }
        },
        overlayContent = {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(
                        start = 14.dp,
                        end = 14.dp,
                        top = 12.dp,
                        bottom = if (isStaticPreview && staticBottomContent != null) 74.dp else 12.dp,
                    )
                    .widthIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!state.gateValidation.isValid) {
                    GateValidationWarning(warnings = state.gateValidation.warnings)
                }
                externalErrorMessage?.takeIf { it.isNotBlank() }?.let { message ->
                    Text(
                        text = message,
                        color = SprintColors.Ink,
                        style = SprintType.Caption,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SprintColors.TagOrange, SprintShapes.Sm)
                            .padding(10.dp)
                            .testTag("importGateSaveError"),
                    )
                }
            }
        },
        bottomControlContent = if (isStaticPreview) staticBottomContent else null,
        drawerContent = {
            if (isStaticPreview) {
                staticDrawerHeader?.invoke(this)
                CameraDrawerSectionTitle("导入视频信息")
                CameraDrawerCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().testTag("importVideoInfoCard"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "文件：${staticPreviewMeta?.displayName ?: "导入视频"}",
                            color = SprintColors.CameraInk,
                            style = SprintType.Body,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "训练时间：${staticPreviewMeta?.createdAtText ?: "解析中"}",
                            color = SprintColors.CameraInk,
                            style = SprintType.Caption,
                            modifier = Modifier.testTag("importVideoCreatedAtText"),
                        )
                        Text(
                            text = buildString {
                                append("视频帧率：${staticPreviewMeta?.fpsText ?: "解析中"}")
                                staticPreviewMeta?.fpsSourceText?.takeIf { it.isNotBlank() }?.let { append("（$it）") }
                            },
                            color = SprintColors.CameraInk,
                            style = SprintType.Caption,
                            modifier = Modifier.testTag("importVideoFpsText"),
                        )
                        Text(
                            text = staticPreviewMeta?.resolutionAndDurationText ?: "分辨率与时长解析中",
                            color = SprintColors.CameraInkMuted,
                            style = SprintType.Caption,
                        )
                        Text(
                            text = "将分析完整视频，请让起终点对应实际卷尺距离（分段默认 5m，可修改）。单趟清晰跑动识别效果最佳。",
                            color = SprintColors.CameraInkMuted,
                            style = SprintType.Caption,
                        )
                    }
                }
            }

            CameraDrawerSectionTitle("门线数值微调")
            CameraDrawerCard {
                GateNudgeRow(
                    title = "起点（绿）",
                    role = GateRole.START,
                    fieldTag = "startGateXField",
                    gate = state.gates.start,
                    viewModel = viewModel,
                )
                GateNudgeRow(
                    title = "终点（珊瑚）",
                    role = GateRole.FINISH,
                    fieldTag = "finishGateXField",
                    gate = state.gates.finish,
                    viewModel = viewModel,
                )
            }

            CameraDrawerSectionTitle("测试目标与距离协议")
            CameraDrawerCard {
                SprintChoiceTile(
                    text = "普通行进间分段",
                    selected = state.target == TestTarget.GeneralFlying,
                    onClick = { viewModel.setTarget(TestTarget.GeneralFlying) },
                    dark = true,
                    modifier = Modifier.testTag("targetGeneral"),
                )
                SprintChoiceTile(
                    text = "最高速度分段（默认 30m 助跑）",
                    selected = state.target == TestTarget.MaxSpeed,
                    onClick = { viewModel.setTarget(TestTarget.MaxSpeed) },
                    dark = true,
                    modifier = Modifier.testTag("targetMaxSpeed"),
                )
                SprintNumberField(
                    value = formatTimingNumber(state.runUpMeters),
                    onValueChange = { raw -> raw.toDoubleOrNull()?.let { viewModel.updateRunUp(it) } },
                    label = "助跑距离",
                    tag = "runUpDistance",
                    unit = "米",
                    dark = true,
                    decimal = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(modifier = Modifier.weight(1f)) {
                        SprintNumberField(
                            value = formatTimingNumber(state.distanceMeters),
                            onValueChange = { raw -> raw.toDoubleOrNull()?.let { viewModel.updateDistance(it) } },
                            label = "分段距离",
                            tag = "segmentDistance",
                            unit = "米",
                            dark = true,
                            decimal = true,
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        SprintNumberField(
                            value = formatTimingNumber(state.decelMeters),
                            onValueChange = { raw -> raw.toDoubleOrNull()?.let { viewModel.updateDecel(it) } },
                            label = "减速余量",
                            tag = "decelDistance",
                            unit = "米",
                            dark = true,
                            decimal = true,
                        )
                    }
                }
                if (!isStaticPreview) {
                    DarkTextField(
                        value = state.templateName,
                        onValueChange = viewModel::setTemplateName,
                        label = "场地名称",
                        tag = "siteNameField",
                    )
                }
                ProtocolNoteBox(
                    text = if (isStaticPreview) {
                        "分段距离默认 5m，可按卷尺实测修改；不同助跑或分段距离的成绩分开比较。"
                    } else {
                        "卷尺确定起终点实际位置，再把画面中的两条门线标到对应线上；不同助跑距离的成绩不直接混算。"
                    },
                )
            }

            if (isStaticPreview) {
                CameraDrawerSectionTitle("方向")
                CameraDrawerCard {
                    SprintSecondaryButton(
                        text = "方向：$dirText（点击交换）",
                        onClick = viewModel::toggleDirection,
                        dark = true,
                        tag = "toggleDirection",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                CameraDrawerSectionTitle("三级时间配置（本次 > 场地 > 全局）")
                CameraDrawerCard {
                    Text("全局默认", color = SprintColors.CameraInkMuted, style = SprintType.Caption)
                    TimingPairFields(
                        prepTag = "globalPrep",
                        windowTag = "globalWindow",
                        prepValue = state.globalTiming.prepSeconds,
                        windowValue = state.globalTiming.windowSeconds,
                        onPrep = { raw ->
                            if (viewModel.setGlobalPrep(raw)) {
                                val snapshot = viewModel.globalTiming.value
                                scope.launch { onPersistGlobalTiming(snapshot) }
                            }
                        },
                        onWindow = { raw ->
                            if (viewModel.setGlobalWindow(raw)) {
                                val snapshot = viewModel.globalTiming.value
                                scope.launch { onPersistGlobalTiming(snapshot) }
                            }
                        },
                    )
                    Text("场地覆盖", color = SprintColors.CameraInkMuted, style = SprintType.Caption)
                    TimingPairFields(
                        prepTag = "sitePrep",
                        windowTag = "siteWindow",
                        prepValue = state.siteTiming.prepSeconds,
                        windowValue = state.siteTiming.windowSeconds,
                        onPrep = { raw ->
                            if (viewModel.setSitePrep(raw)) {
                                val snapshot = viewModel.siteTiming.value
                                scope.launch { onPersistSiteTiming(viewModel.uiState.value.templateId, snapshot) }
                            }
                        },
                        onWindow = { raw ->
                            if (viewModel.setSiteWindow(raw)) {
                                val snapshot = viewModel.siteTiming.value
                                scope.launch { onPersistSiteTiming(viewModel.uiState.value.templateId, snapshot) }
                            }
                        },
                    )
                    Text("本次测试（临时覆盖）", color = SprintColors.CameraInkMuted, style = SprintType.Caption)
                    TimingPairFields(
                        prepTag = "sessionPrep",
                        windowTag = "sessionWindow",
                        prepValue = state.sessionTiming.prepSeconds,
                        windowValue = state.sessionTiming.windowSeconds,
                        onPrep = { raw ->
                            if (viewModel.setSessionPrep(raw)) onPersistSessionTiming(viewModel.sessionOverride.value)
                        },
                        onWindow = { raw ->
                            if (viewModel.setSessionWindow(raw)) onPersistSessionTiming(viewModel.sessionOverride.value)
                        },
                    )
                    SprintSecondaryButton(
                        text = "清除本次临时覆盖",
                        onClick = {
                            viewModel.clearSessionOverride()
                            onPersistSessionTiming(null)
                        },
                        dark = true,
                        tag = "clearSessionOverrideButton",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "当前生效：准备 ${state.effectiveTiming.prepSeconds}s · 窗口 ${state.effectiveTiming.windowSeconds}s",
                        color = SprintColors.CameraInkMuted,
                        style = SprintType.Caption,
                        modifier = Modifier.testTag("effectiveTimingText"),
                    )
                }

                CameraDrawerSectionTitle("方向、镜头与诊断")
                CameraDrawerCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(modifier = Modifier.weight(1f)) {
                            SprintSecondaryButton(
                                text = "方向：$dirText（点击交换）",
                                onClick = viewModel::toggleDirection,
                                dark = true,
                                tag = "toggleDirection",
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    SprintSecondaryButton(
                        text = "镜头：${state.lensLabel}（点击切换）",
                        onClick = viewModel::cycleLens,
                        dark = true,
                        tag = "cycleLensButton",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FpsSelector(
                        requestedFps = state.requestedFps,
                        onSelect = viewModel::selectFps,
                        tagPrefix = "setupFps",
                    )
                    Text(
                        text = "镜头：${state.lensLabel} · 实际 ${state.captureResolution.actualFps ?: "—"} fps · ${state.captureResolution.size.width}×${state.captureResolution.size.height}",
                        color = SprintColors.CameraInkMuted,
                        style = SprintType.Caption,
                    )
                    Text(
                        text = if (useSurfacePreview) cameraStatusText(permissionGate.state, bridge.status) else "测试预览模式：显示门线叠加，未连接硬件",
                        color = SprintColors.CameraInkMuted,
                        style = SprintType.Caption,
                        modifier = Modifier.testTag("setupCameraStatus"),
                    )
                    if (state.captureResolution.message != null) {
                        SprintBadge(
                            text = state.captureResolution.message!!,
                            background = SprintColors.TagOrange,
                            contentColor = SprintColors.AccentOrange,
                            modifier = Modifier.testTag("fpsDegradation"),
                        )
                    }
                    if (permissionGate.state != CameraPermissionState.Granted) {
                        PermissionBanner(onRequest = permissionGate.request, dark = true)
                    }
                }
            }
        },
    )
}

@Composable
fun TemplateConfirmScreen(
    viewModel: SiteSetupViewModel,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onSaveTemplate: suspend (SiteTemplate) -> Unit = {},
    onPersistSessionTiming: (TimingConfig?) -> Unit = {},
    useSurfacePreview: Boolean = true,
    initialDrawerOpen: Boolean = false,
    onOpenDiagnostics: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.uiState.collectAsState()
    val permissionGate = rememberCameraPermissionGate(autoRequest = useSurfacePreview)
    val bridge = remember { SetupPreviewBridge(context, scope) }
    var drawerOpen by remember { mutableStateOf(initialDrawerOpen) }
    val latestConfig by rememberUpdatedState(state.captureResolution.config)
    val latestPermission by rememberUpdatedState(permissionGate.state)
    var previewSurfaceTick by remember { mutableStateOf(0) }

    LaunchedEffect(
        permissionGate.state,
        state.captureResolution.config?.cameraId,
        state.captureResolution.config?.size,
        state.captureResolution.config?.fps,
        previewSurfaceTick,
    ) {
        bridge.sync(latestConfig, latestPermission == CameraPermissionState.Granted)
    }

    DisposableEffect(Unit) {
        onDispose { bridge.close() }
    }

    val dirText = if (state.direction == RunningDirection.LeftToRight) "左→右" else "右→左"

    CameraSingleScreenShell(
        workspaceTag = "confirmWorkspace",
        drawerTitle = "模板设置",
        drawerOpen = drawerOpen,
        onDrawerOpenChange = { drawerOpen = it },
        topMeta = "${formatTimingNumber(state.distanceMeters)}m · ${state.captureResolution.actualFps ?: state.requestedFps}fps",
        onBack = onBack,
        rightAction = {
            CameraConfirmCircleButton(
                onClick = {
                    scope.launch {
                        val updated = viewModel.buildTemplate() ?: return@launch
                        onSaveTemplate(updated)
                        onConfirm()
                    }
                },
                enabled = state.gateValidation.isValid,
                contentDescription = "确认并开始准备",
                tag = "confirmPrimaryButton",
            )
        },
        modifier = modifier,
        previewContent = { contentModifier ->
            CameraPreviewSurface(
                modifier = contentModifier,
                useSurfaceView = useSurfacePreview,
                captureConfig = latestConfig,
                onSurfaceReady = { surface, surfaceView ->
                    bridge.onSurfaceReady(surface, surfaceView, latestConfig, latestPermission == CameraPermissionState.Granted)
                    previewSurfaceTick++
                },
                onSurfaceDestroyed = {
                    bridge.onSurfaceDestroyed()
                    previewSurfaceTick++
                },
            )
            ReferenceImageOverlay(
                imagePath = state.referenceImagePath,
                visible = state.showReferenceOverlay,
            )
            GateOverlay(
                gates = state.gates,
                direction = state.direction,
                modifier = Modifier.fillMaxSize(),
                editable = true,
                onMoveGate = viewModel::moveGate,
                onMoveEndpoint = viewModel::dragEndpoint,
            )
        },
        topStatus = {
            Box(
                modifier = Modifier
                    .clip(SprintShapes.Full)
                    .background(Color(0x99151312))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text("${state.templateName} · 拖门线微调", color = SprintColors.CameraInk, style = SprintType.Badge)
            }
        },
        overlayContent = {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .widthIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!state.gateValidation.isValid) {
                    GateValidationWarning(warnings = state.gateValidation.warnings)
                }
                Text(
                    text = "方向 $dirText · ${bridge.status}",
                    color = SprintColors.CameraInkMuted,
                    style = SprintType.Badge,
                    maxLines = 2,
                    modifier = Modifier
                        .background(Color(0xA6151312), SprintShapes.Full)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("confirmPreviewStatus"),
                )
            }
        },
        drawerContent = {
            CameraDrawerSectionTitle("门线精调（核心）")
            CameraDrawerCard {
                GateNudgeRow(
                    title = "起点（绿）",
                    role = GateRole.START,
                    fieldTag = "startGateXField",
                    gate = state.gates.start,
                    viewModel = viewModel,
                )
                GateNudgeRow(
                    title = "终点（珊瑚）",
                    role = GateRole.FINISH,
                    fieldTag = "finishGateXField",
                    gate = state.gates.finish,
                    viewModel = viewModel,
                )
            }

            CameraDrawerSectionTitle("本次时间（本次 > 场地 > 全局）")
            CameraDrawerCard {
                TimingPairFields(
                    prepTag = "sessionPrep",
                    windowTag = "sessionWindow",
                    prepValue = state.sessionTiming.prepSeconds,
                    windowValue = state.sessionTiming.windowSeconds,
                    onPrep = { raw ->
                        if (viewModel.setSessionPrep(raw)) onPersistSessionTiming(viewModel.sessionOverride.value)
                    },
                    onWindow = { raw ->
                        if (viewModel.setSessionWindow(raw)) onPersistSessionTiming(viewModel.sessionOverride.value)
                    },
                )
                Text(
                    "场地 ${state.siteTiming.prepSeconds}/${state.siteTiming.windowSeconds} 秒 · 全局 ${state.globalTiming.prepSeconds}/${state.globalTiming.windowSeconds} 秒",
                    color = SprintColors.CameraInkMuted,
                    style = SprintType.Caption,
                )
                SprintSecondaryButton(
                    text = "恢复场地时间",
                    onClick = {
                        viewModel.clearSessionOverride()
                        onPersistSessionTiming(null)
                    },
                    dark = true,
                    tag = "confirmResetSession",
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            CameraDrawerSectionTitle("协议与方向")
            CameraDrawerCard {
                Text(
                    text = (if (state.target == TestTarget.MaxSpeed) "最高速度分段" else "普通行进间分段") +
                        " · 助跑 ${formatTimingNumber(state.runUpMeters)}m · 分段 ${formatTimingNumber(state.distanceMeters)}m · 减速 ${formatTimingNumber(state.decelMeters)}m",
                    color = SprintColors.CameraInk,
                    style = SprintType.Caption,
                )
                ProtocolNoteBox(text = "到达助跑起点后先观察跑道，确认安全再起跑；他人正向或反向经过都不会提前结束录像。")
                SprintSecondaryButton(
                    text = "交换跑动方向（当前 $dirText）",
                    onClick = viewModel::toggleDirection,
                    dark = true,
                    tag = "confirmToggleDirection",
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            CameraDrawerSectionTitle("镜头与参考构图")
            CameraDrawerCard {
                SprintSecondaryButton(
                    text = "切换镜头：${state.lensLabel}",
                    onClick = viewModel::cycleLens,
                    dark = true,
                    tag = "confirmCycleLens",
                    modifier = Modifier.fillMaxWidth(),
                )
                FpsSelector(requestedFps = state.requestedFps, onSelect = viewModel::selectFps, tagPrefix = "confirmFps")
                state.captureResolution.message?.let { message ->
                    SprintBadge(
                        text = message,
                        background = SprintColors.TagOrange,
                        contentColor = SprintColors.AccentOrange,
                        modifier = Modifier.testTag("fpsDegradedBadge"),
                    )
                }
                SprintSecondaryButton(
                    text = if (state.showReferenceOverlay) "关闭参考构图叠加" else "开启参考构图叠加",
                    onClick = { viewModel.setReferenceOverlay(!state.showReferenceOverlay) },
                    dark = true,
                    enabled = state.referenceImagePath != null,
                    tag = "toggleReferenceOverlay",
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            CameraDrawerSectionTitle("诊断")
            CameraDrawerCard {
                if (permissionGate.state != CameraPermissionState.Granted) {
                    PermissionBanner(onRequest = permissionGate.request, dark = true)
                }
                Text(bridge.status, color = SprintColors.CameraInkMuted, style = SprintType.Caption)
                if (onOpenDiagnostics != null) {
                    SprintSecondaryButton(
                        text = "相机能力诊断",
                        onClick = onOpenDiagnostics,
                        dark = true,
                        tag = "openDiagnosticsFromConfirm",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
    )
}

@Composable
private fun TimingPairFields(
    prepTag: String,
    windowTag: String,
    prepValue: Int,
    windowValue: Int,
    onPrep: (String) -> Unit,
    onWindow: (String) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(modifier = Modifier.weight(1f)) {
            SprintNumberField(
                value = prepValue.toString(),
                onValueChange = onPrep,
                label = "准备（秒）",
                tag = prepTag,
                dark = true,
            )
        }
        Box(modifier = Modifier.weight(1f)) {
            SprintNumberField(
                value = windowValue.toString(),
                onValueChange = onWindow,
                label = "窗口（秒）",
                tag = windowTag,
                dark = true,
            )
        }
    }
}

@Composable
private fun GateNudgeRow(
    title: String,
    role: GateRole,
    fieldTag: String,
    gate: Gate,
    viewModel: SiteSetupViewModel,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = SprintColors.CameraInk, style = SprintType.DataNumber)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) {
                SprintNumberField(
                    value = formatTimingNumber((gate.a.x + gate.b.x) * 50.0),
                    onValueChange = { raw -> raw.toDoubleOrNull()?.let { viewModel.setGateCenterXPercent(role, it) } },
                    label = "中心位置",
                    tag = fieldTag,
                    unit = "%",
                    dark = true,
                    decimal = true,
                )
            }
            SprintSecondaryButton(
                text = "◀",
                onClick = { viewModel.moveGate(role, -0.02f, 0f) },
                dark = true,
                tag = fieldTag + "Left",
            )
            SprintSecondaryButton(
                text = "▶",
                onClick = { viewModel.moveGate(role, 0.02f, 0f) },
                dark = true,
                tag = fieldTag + "Right",
            )
        }
        SprintNumberField(
            value = formatTimingNumber(gateAngleDegrees(gate).toDouble()),
            onValueChange = { raw -> raw.toDoubleOrNull()?.let { viewModel.setGateAngleDegrees(role, it) } },
            label = "倾斜角度（±80°）",
            tag = fieldTag + "Angle",
            unit = "°",
            dark = true,
            decimal = true,
            signed = true,
        )
    }
}

@Composable
private fun FpsSelector(
    requestedFps: Int,
    onSelect: (Int) -> Unit,
    tagPrefix: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(30, 60, 120).forEach { fps ->
                SprintChoiceTile(
                    text = "$fps",
                    selected = requestedFps == fps,
                    onClick = { onSelect(fps) },
                    dark = true,
                    modifier = Modifier.weight(1f).testTag("$tagPrefix$fps"),
                )
            }
        }
        if (requestedFps == 60) {
            Text(
                text = "实测本机 60fps 普通档录像实际为 30fps（HAL 限制），建议选 120 高速档",
                color = SprintColors.AccentOrange,
                style = SprintType.Caption,
                modifier = Modifier.testTag("fpsSixtyHalHint"),
            )
        }
    }
}

@Composable
private fun DarkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    tag: String,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = SprintType.Caption) },
        singleLine = true,
        textStyle = SprintType.Body.copy(color = SprintColors.CameraInk, fontSize = 16.sp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag),
        shape = SprintShapes.Sm,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = SprintColors.CameraInk,
            unfocusedTextColor = SprintColors.CameraInk,
            focusedContainerColor = SprintColors.CameraSurfaceElevated,
            unfocusedContainerColor = SprintColors.CameraSurfaceElevated,
            focusedBorderColor = SprintColors.Focus,
            unfocusedBorderColor = SprintColors.CameraHairline,
            focusedLabelColor = SprintColors.AccentTeal,
            unfocusedLabelColor = SprintColors.CameraInkMuted,
            cursorColor = SprintColors.Primary,
        ),
    )
}

@Composable
fun PermissionBanner(
    onRequest: () -> Unit,
    dark: Boolean = true,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SprintColors.TagOrange, SprintShapes.Sm)
            .padding(10.dp)
            .testTag("permissionDeniedBanner"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "需要摄像头权限才能实时预览和录像。请点击下方按钮授权。",
            color = SprintColors.Ink,
            style = SprintType.Caption,
        )
        SprintSecondaryButton(
            text = "重新授权相机权限",
            onClick = onRequest,
            dark = false,
            tag = "requestPermissionButton",
        )
    }
}

@Composable
fun GateValidationWarning(warnings: List<String>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SprintColors.TagOrange, SprintShapes.Sm)
            .border(1.dp, SprintColors.PrimaryLip, SprintShapes.Sm)
            .padding(8.dp)
            .testTag("gateValidationWarning"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text("门线需调整后才能保存：", color = SprintColors.Ink, style = SprintType.Badge)
        warnings.forEach { warning ->
            Text("• $warning", color = SprintColors.Ink, style = SprintType.Badge)
        }
    }
}

private fun cameraStatusText(permission: CameraPermissionState, bridgeStatus: String): String =
    if (permission == CameraPermissionState.Granted) bridgeStatus else "相机权限未授予：可先用门线预览标定，授权后连接相机"
