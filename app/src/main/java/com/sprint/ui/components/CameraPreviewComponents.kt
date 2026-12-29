package com.sprint.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import com.sprint.camera.CaptureConfig
import com.sprint.camera.SprintCameraController
import com.sprint.camera.VideoSize
import com.sprint.camera.isHighSpeedCapture
import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.data.RunningDirection
import com.sprint.ui.setup.GateRole
import com.sprint.ui.setup.gateCenterX
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.hypot
import kotlin.math.roundToInt

data class CameraPermissionHandle(
    val state: CameraPermissionStateHolder,
    val request: () -> Unit,
)

typealias CameraPermissionStateHolder = com.sprint.ui.capture.CameraPermissionState

@Composable
fun rememberCameraPermissionGate(
    onChanged: (com.sprint.ui.capture.CameraPermissionState) -> Unit = {},
    autoRequest: Boolean = false,
): CameraPermissionHandle {
    val context = LocalContext.current
    var permission by remember {
        mutableStateOf(
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                com.sprint.ui.capture.CameraPermissionState.Granted
            } else {
                com.sprint.ui.capture.CameraPermissionState.Denied
            },
        )
    }
    var autoRequested by rememberSaveable { mutableStateOf(false) }
    val latestOnChanged = rememberUpdatedState(onChanged)
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val granted = result[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        permission = if (granted) {
            com.sprint.ui.capture.CameraPermissionState.Granted
        } else {
            com.sprint.ui.capture.CameraPermissionState.Denied
        }
        latestOnChanged.value(permission)
    }
    LaunchedEffect(autoRequest, permission) {
        if (shouldAutoRequestCameraPermission(autoRequest, permission, autoRequested)) {
            autoRequested = true
            launcher.launch(arrayOf(Manifest.permission.CAMERA))
        }
    }
    return CameraPermissionHandle(
        state = permission,
        request = { launcher.launch(arrayOf(Manifest.permission.CAMERA)) },
    )
}

internal fun shouldAutoRequestCameraPermission(
    autoRequestEnabled: Boolean,
    state: CameraPermissionStateHolder,
    alreadyRequested: Boolean,
): Boolean = autoRequestEnabled && state != com.sprint.ui.capture.CameraPermissionState.Granted && !alreadyRequested

internal fun previewBufferSize(config: CaptureConfig?): VideoSize? = config?.size

internal fun setupPreviewSessionKey(config: CaptureConfig, surfaceIdentity: Int): String =
    "${config.cameraId}:${config.size.width}x${config.size.height}:${config.fps}:$surfaceIdentity"

@Composable
fun CameraPreviewSurface(
    modifier: Modifier = Modifier,
    useSurfaceView: Boolean = true,
    captureConfig: CaptureConfig? = null,
    onSurfaceReady: (Surface, SurfaceView) -> Unit = { _, _ -> },
    onSurfaceDestroyed: () -> Unit = {},
) {
    if (!useSurfaceView) {
        Box(
            modifier = modifier
                .background(SprintColors.CameraSurface)
                .testTag("previewNonCameraPlaceholder"),
            contentAlignment = Alignment.Center,
        ) {
            Text("门线叠加工作区（测试预览，非实拍画面）", color = SprintColors.CameraInkMuted, style = SprintType.Caption)
        }
        return
    }

    val latestReady by rememberUpdatedState(onSurfaceReady)
    val latestDestroyed by rememberUpdatedState(onSurfaceDestroyed)
    val latestConfig by rememberUpdatedState(captureConfig)
    val ref = remember { SurfaceCallbackRef() }

    Box(modifier = modifier) {
        androidx.compose.ui.viewinterop.AndroidView(
            modifier = Modifier.fillMaxSize().testTag("cameraSurfaceView"),
            factory = { ctx ->
                val bufferSize = previewBufferSize(captureConfig)
                ref.bufferSize = bufferSize
                val surfaceView = SurfaceView(ctx).apply {
                    holder.setFormat(PixelFormat.OPAQUE)
                    if (bufferSize != null) holder.setFixedSize(bufferSize.width, bufferSize.height)
                }
                val callback = object : SurfaceHolder.Callback {
                    private var lastNotified: Surface? = null
                    private var lastWidth = 0
                    private var lastHeight = 0
                    private var lastConfig: CaptureConfig? = null

                    override fun surfaceCreated(holder: SurfaceHolder) {
                        val frame = holder.surfaceFrame
                        notifyReady(holder, frame.width(), frame.height())
                    }

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        notifyReady(holder, width, height)
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        lastNotified = null
                        latestDestroyed()
                    }

                    fun notifyReady(holder: SurfaceHolder, width: Int, height: Int) {
                        val surface = holder.surface
                        val config = latestConfig
                        if (surface != null && surface.isValid &&
                            (surface != lastNotified || width != lastWidth || height != lastHeight || config != lastConfig)
                        ) {
                            lastNotified = surface
                            lastWidth = width
                            lastHeight = height
                            lastConfig = config
                            latestReady(surface, surfaceView)
                        }
                    }
                }
                surfaceView.holder.addCallback(callback)
                ref.view = surfaceView
                ref.callback = callback
                ref.notifyReady = {
                    val frame = surfaceView.holder.surfaceFrame
                    callback.notifyReady(surfaceView.holder, frame.width(), frame.height())
                }
                surfaceView
            },
            update = { surfaceView ->
                val bufferSize = previewBufferSize(latestConfig)
                val bufferSizeChanged = ref.bufferSize != bufferSize
                ref.bufferSize = bufferSize
                if (bufferSize != null) {
                    surfaceView.holder.setFixedSize(bufferSize.width, bufferSize.height)
                } else {
                    surfaceView.holder.setSizeFromLayout()
                }
                if (!bufferSizeChanged) ref.notifyReady?.invoke()
            },
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            val view = ref.view
            val cb = ref.callback
            if (view != null && cb != null) {
                runCatching { view.holder.removeCallback(cb) }
            }
            ref.view = null
            ref.callback = null
            ref.notifyReady = null
            ref.bufferSize = null
            latestDestroyed()
        }
    }
}

private class SurfaceCallbackRef {
    var view: SurfaceView? = null
    var callback: SurfaceHolder.Callback? = null
    var notifyReady: (() -> Unit)? = null
    var bufferSize: VideoSize? = null
}

@Composable
fun ReferenceImageOverlay(
    imagePath: String?,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!visible || imagePath.isNullOrBlank()) return
    val bitmap by produceState<Bitmap?>(initialValue = null, imagePath) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(imagePath) }.getOrNull()
        }
    }
    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded.asImageBitmap(),
            contentDescription = "参考构图叠加",
            contentScale = ContentScale.Fit,
            alpha = 0.3f,
            modifier = modifier.fillMaxSize().testTag("referenceOverlayImage"),
        )
    }
}

fun captureReferenceFrame(
    surfaceView: SurfaceView?,
    targetDir: File,
    onResult: (String?) -> Unit,
) {
    if (surfaceView == null || !surfaceView.holder.surface.isValid || surfaceView.width <= 0 || surfaceView.height <= 0) {
        onResult(null)
        return
    }
    var pendingBitmap: Bitmap? = null
    runCatching {
        val bitmap = Bitmap.createBitmap(surfaceView.width, surfaceView.height, Bitmap.Config.ARGB_8888)
        pendingBitmap = bitmap
        targetDir.mkdirs()
        val target = File(targetDir, "ref_${System.currentTimeMillis()}.jpg")
        PixelCopy.request(
            surfaceView,
            bitmap,
            { result ->
                pendingBitmap = null
                if (result == PixelCopy.SUCCESS) {
                    val saved = runCatching {
                        FileOutputStream(target).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    }.isSuccess && target.length() > 0L
                    bitmap.recycle()
                    onResult(if (saved) target.absolutePath else null)
                } else {
                    bitmap.recycle()
                    onResult(null)
                }
            },
            Handler(Looper.getMainLooper()),
        )
    }.onFailure {
        runCatching { pendingBitmap?.recycle() }
        onResult(null)
    }
}

class SetupPreviewBridge(
    private val context: android.content.Context,
    private val scope: CoroutineScope,
) {
    var status by mutableStateOf("等待预览 Surface")
        private set
    var surfaceView: SurfaceView? = null
        private set

    private var surface: Surface? = null
    private var controller: SprintCameraController? = null
    private var prepareJob: Job? = null
    private var activeKey: String? = null
    private var tempOutput: File? = null

    fun onSurfaceReady(surface: Surface, view: SurfaceView, config: CaptureConfig?, permissionGranted: Boolean) {
        this.surface = surface
        this.surfaceView = view
        sync(config, permissionGranted)
    }

    fun onSurfaceDestroyed() {
        surface = null
        closeController()
        activeKey = null
        status = "预览 Surface 已销毁，等待系统重建"
    }

    fun sync(config: CaptureConfig?, permissionGranted: Boolean) {
        val currentSurface = surface
        when {
            !permissionGranted -> {
                closeController()
                status = "相机权限未授予：可先用门线预览标定，授权后连接相机"
                return
            }
            currentSurface == null || !currentSurface.isValid -> {
                status = "预览 Surface 尚未就绪"
                return
            }
            config == null || config.cameraId.isBlank() -> {
                closeController()
                status = "Surface 已就绪；尚未选择可用镜头（可在参数中检查诊断）"
                return
            }
        }
        val key = setupPreviewSessionKey(config, System.identityHashCode(currentSurface))
        if (key == activeKey && controller != null) return
        activeKey = key
        closeController()

        val c = SprintCameraController(context)
        controller = c
        val out = File(File(context.cacheDir, "preview_probe"), "probe_${System.currentTimeMillis()}.mp4")
        tempOutput = out
        status = "正在配置 Camera2 预览会话（${config.size.width}×${config.size.height} @ ${config.fps} fps）…"
        prepareJob = scope.launch {
            try {
                c.prepare(config, currentSurface, out)
                c.startPreview()
                if (controller === c) {
                    status = "Camera2 实时预览已连接（${config.size.width}×${config.size.height} @ ${config.fps} fps）"
                }
            } catch (failure: Exception) {
                runCatching { c.close() }
                if (controller === c) {
                    controller = null
                    status = "相机预览准备失败：${failure.message ?: failure.javaClass.simpleName}（门线标定仍可用）"
                }
            }
        }
    }

    private fun closeController() {
        prepareJob?.cancel()
        prepareJob = null
        runCatching { controller?.close() }
        controller = null
        tempOutput?.let { file -> if (file.isFile && file.length() == 0L) runCatching { file.delete() } }
        tempOutput = null
    }

    fun close() {
        closeController()
        activeKey = null
    }
}

@Composable
fun GateOverlay(
    gates: GatePair,
    direction: RunningDirection,
    modifier: Modifier = Modifier,
    editable: Boolean = true,
    onMoveGate: (GateRole, Float, Float) -> Unit = { _, _, _ -> },
    onMoveEndpoint: (GateRole, Boolean, Float, Float) -> Unit = { _, _, _, _ -> },
) {
    BoxWithConstraints(modifier = modifier.testTag("gateOverlay")) {
        var areaSize by remember { mutableStateOf(IntSize.Zero) }
        val videoW = if (areaSize.width > 0) areaSize.width.toFloat() else constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val videoH = if (areaSize.height > 0) areaSize.height.toFloat() else constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val strokePx = 3.5.dp
        val density = androidx.compose.ui.platform.LocalDensity.current
        val labelHalfWidthPx = with(density) { 34.dp.toPx() }
        val labelTopMinPx = with(density) { 64.dp.toPx() }
        val labelHeightPx = with(density) { 26.dp.toPx() }
        val labelGapPx = with(density) { 8.dp.toPx() }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { areaSize = it },
        ) {
            val gridColor = Color.White.copy(alpha = 0.14f)
            val gridStroke = 1.dp.toPx()
            for (i in 1..2) {
                val x = size.width * i / 3f
                drawLine(color = gridColor, start = Offset(x, 0f), end = Offset(x, size.height), strokeWidth = gridStroke)
                val y = size.height * i / 3f
                drawLine(color = gridColor, start = Offset(0f, y), end = Offset(size.width, y), strokeWidth = gridStroke)
            }

            val startColor = SprintColors.GateStart
            val finishColor = SprintColors.GateFinish
            val startA = Offset(gates.start.a.x * size.width, gates.start.a.y * size.height)
            val startB = Offset(gates.start.b.x * size.width, gates.start.b.y * size.height)
            val finishA = Offset(gates.finish.a.x * size.width, gates.finish.a.y * size.height)
            val finishB = Offset(gates.finish.b.x * size.width, gates.finish.b.y * size.height)
            drawLine(color = Color(0x7A000000), start = startA, end = startB, strokeWidth = (strokePx + 3.dp).toPx())
            drawLine(color = Color(0x7A000000), start = finishA, end = finishB, strokeWidth = (strokePx + 3.dp).toPx())
            drawLine(color = startColor, start = startA, end = startB, strokeWidth = strokePx.toPx())
            drawLine(color = finishColor, start = finishA, end = finishB, strokeWidth = strokePx.toPx())
            listOf(gates.start to startColor, gates.finish to finishColor).forEach { (gate, color) ->
                listOf(gate.a, gate.b).forEach { point ->
                    val center = Offset(point.x * size.width, point.y * size.height)
                    drawCircle(color = Color(0xB3151312), radius = 7.5.dp.toPx(), center = center)
                    drawCircle(color = color, radius = 5.5.dp.toPx(), center = center)
                }
                drawCircle(
                    color = color,
                    radius = 10.dp.toPx(),
                    center = Offset(gateCenterX(gate) * size.width, ((gate.a.y + gate.b.y) / 2f) * size.height),
                    style = Stroke(width = 2.5.dp.toPx()),
                )
            }
        }

        GateLabel(
            text = "● 起点",
            color = SprintColors.GateStart,
            centerXPx = gateCenterX(gates.start) * videoW,
            videoWidthPx = videoW,
            halfWidthPx = labelHalfWidthPx,
            topPx = (minOf(gates.start.a.y, gates.start.b.y) * videoH - labelHeightPx - labelGapPx).coerceAtLeast(labelTopMinPx),
            tag = "startGateLabel",
        )
        GateLabel(
            text = "◆ 终点",
            color = SprintColors.GateFinish,
            centerXPx = gateCenterX(gates.finish) * videoW,
            videoWidthPx = videoW,
            halfWidthPx = labelHalfWidthPx,
            topPx = (minOf(gates.finish.a.y, gates.finish.b.y) * videoH - labelHeightPx - labelGapPx).coerceAtLeast(labelTopMinPx),
            tag = "finishGateLabel",
        )

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 14.dp, top = 12.dp)
                .background(SprintColors.CameraCanvas.copy(alpha = 0.72f), SprintShapes.Full)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Text(
                text = if (direction == RunningDirection.LeftToRight) "方向 →" else "← 方向",
                color = SprintColors.CameraInk,
                style = SprintType.Badge,
            )
        }

        InteractiveGateStrip(
            gate = gates.start,
            role = GateRole.START,
            label = "起点门线，可拖动",
            tag = "startGate",
            videoW = videoW,
            videoH = videoH,
            editable = editable,
            onMoveGate = onMoveGate,
        )
        InteractiveGateStrip(
            gate = gates.finish,
            role = GateRole.FINISH,
            label = "终点门线，可拖动",
            tag = "finishGate",
            videoW = videoW,
            videoH = videoH,
            editable = editable,
            onMoveGate = onMoveGate,
        )

        if (editable) {
            EndpointHandle(GateRole.START, true, gates.start.a, videoW, videoH, "起点门线端点 A，可拖动调整倾斜") { r, a, dx, dy ->
                onMoveEndpoint(r, a, dx, dy)
            }
            EndpointHandle(GateRole.START, false, gates.start.b, videoW, videoH, "起点门线端点 B，可拖动调整倾斜") { r, a, dx, dy ->
                onMoveEndpoint(r, a, dx, dy)
            }
            EndpointHandle(GateRole.FINISH, true, gates.finish.a, videoW, videoH, "终点门线端点 A，可拖动调整倾斜") { r, a, dx, dy ->
                onMoveEndpoint(r, a, dx, dy)
            }
            EndpointHandle(GateRole.FINISH, false, gates.finish.b, videoW, videoH, "终点门线端点 B，可拖动调整倾斜") { r, a, dx, dy ->
                onMoveEndpoint(r, a, dx, dy)
            }
        }
    }
}

@Composable
private fun GateLabel(
    text: String,
    color: Color,
    centerXPx: Float,
    videoWidthPx: Float,
    halfWidthPx: Float,
    topPx: Float,
    tag: String,
) {
    val x = (centerXPx - halfWidthPx).roundToInt().coerceIn(0, (videoWidthPx - halfWidthPx * 2f).coerceAtLeast(0f).roundToInt())
    Box(
        modifier = Modifier
            .offset { IntOffset(x, topPx.roundToInt()) }
            .background(SprintColors.CameraSurface.copy(alpha = 0.94f), SprintShapes.Xs)
            .border(1.dp, color, SprintShapes.Xs)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag(tag),
    ) {
        Text(text = text, color = color, style = SprintType.Badge)
    }
}

@Composable
private fun InteractiveGateStrip(
    gate: Gate,
    role: GateRole,
    label: String,
    tag: String,
    videoW: Float,
    videoH: Float,
    editable: Boolean,
    onMoveGate: (GateRole, Float, Float) -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val midX = (gate.a.x + gate.b.x) / 2f
    val midY = (gate.a.y + gate.b.y) / 2f
    val lengthPx = hypot(
        ((gate.b.x - gate.a.x) * videoW).toDouble(),
        ((gate.b.y - gate.a.y) * videoH).toDouble(),
    ).toFloat()
    val stripWidthDp = 48.dp
    val stripWidthPx = with(density) { stripWidthDp.toPx() }
    val stripHeightPx = lengthPx.coerceIn(88f, (videoH * 1.1f).coerceAtLeast(120f))
    val stripHeightDp = with(density) { stripHeightPx.toDp() }

    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (midX * videoW - stripWidthPx / 2f).roundToInt(),
                    (midY * videoH - stripHeightPx / 2f).roundToInt(),
                )
            }
            .width(stripWidthDp)
            .height(stripHeightDp)
            .testTag(tag)
            .semantics {
                contentDescription = label
                customActions = listOf(
                    CustomAccessibilityAction("向左移动 2%") {
                        onMoveGate(role, -0.02f, 0f)
                        true
                    },
                    CustomAccessibilityAction("向右移动 2%") {
                        onMoveGate(role, 0.02f, 0f)
                        true
                    },
                    CustomAccessibilityAction("向上移动 2%") {
                        onMoveGate(role, 0f, -0.02f)
                        true
                    },
                    CustomAccessibilityAction("向下移动 2%") {
                        onMoveGate(role, 0f, 0.02f)
                        true
                    },
                )
            }
            .pointerInput(tag, editable, videoW, videoH) {
                if (editable) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        if (videoW > 0f && videoH > 0f) {
                            onMoveGate(role, dragAmount.x / videoW, dragAmount.y / videoH)
                        }
                    }
                }
            },
    )
}

@Composable
private fun EndpointHandle(
    role: GateRole,
    endpointA: Boolean,
    point: com.sprint.core.measurement.Point,
    videoW: Float,
    videoH: Float,
    description: String,
    onDrag: (GateRole, Boolean, Float, Float) -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val handleSize = 44.dp
    val handlePx = with(density) { handleSize.toPx() }
    val tag = when {
        role == GateRole.START && endpointA -> "startGateEndpointA"
        role == GateRole.START -> "startGateEndpointB"
        endpointA -> "finishGateEndpointA"
        else -> "finishGateEndpointB"
    }
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (point.x * videoW - handlePx / 2f).roundToInt(),
                    (point.y * videoH - handlePx / 2f).roundToInt(),
                )
            }
            .size(handleSize)
            .testTag(tag)
            .semantics { contentDescription = description }
            .pointerInput(tag, videoW, videoH) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    if (videoW > 0f && videoH > 0f) {
                        onDrag(role, endpointA, dragAmount.x / videoW, dragAmount.y / videoH)
                    }
                }
            },
    )
}
