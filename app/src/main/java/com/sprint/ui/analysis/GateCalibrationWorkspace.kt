package com.sprint.ui.analysis

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sprint.core.measurement.GatePair
import com.sprint.data.ResolvedDraftMeasurement
import com.sprint.ui.components.SprintPrimaryButton
import com.sprint.ui.components.VideoAspectFrame
import com.sprint.ui.review.FrameEvidenceOverlay
import com.sprint.ui.review.ReviewFrameDecoderSession
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import androidx.compose.material3.Text
import java.util.Locale

@Composable
fun GateCalibrationWorkspace(
    videoPath: String?,
    initialResolved: ResolvedDraftMeasurement,
    saving: Boolean,
    errorMessage: String?,
    onSaveCalibration: (GatePair, Boolean) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    previewFrameBitmap: Bitmap? = null,
) {
    var gates by remember(initialResolved.configSnapshotJson) { mutableStateOf(initialResolved.gates) }
    var editStart by remember { mutableStateOf(true) }
    var frameIndex by remember(initialResolved.configSnapshotJson) { mutableLongStateOf(0L) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    val session = remember(videoPath) { videoPath?.let { ReviewFrameDecoderSession(it) } }
    val leaseHolder = remember(session) { CalibLeaseHolder() }
    var leasedBitmap by remember(session) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(session, frameIndex) {
        val prev = leaseHolder.current
        leaseHolder.current = null
        leasedBitmap = null
        prev?.release()
        val next = if (session == null) null else try { session.leaseFrame(frameIndex) } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Throwable) { null }
        if (next != null) {
            leaseHolder.current = next
            leasedBitmap = next.bitmap
        }
    }
    DisposableEffect(session) {
        onDispose {
            leaseHolder.current?.release()
            leaseHolder.current = null
            session?.close()
        }
    }

    val effectiveBitmap = leasedBitmap ?: previewFrameBitmap
    val frameLoaded = effectiveBitmap != null
    val saveCheck = validateGateCalibrationForSave(
        frameLoaded = frameLoaded,
        gates = gates,
        direction = initialResolved.direction,
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SprintColors.CameraCanvas)
            .testTag("gateCalibrationWorkspace"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(SprintColors.CameraSurface)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .height(44.dp)
                    .clip(SprintShapes.Sm)
                    .clickable(onClick = onCancel)
                    .testTag("calibrationCancelButton")
                    .semantics { contentDescription = "保留视频返回" }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹ 保留视频返回", color = SprintColors.CameraInk, style = SprintType.Caption)
            }
            Text(
                "真实帧门线标定",
                color = SprintColors.CameraInk,
                style = SprintType.Button.copy(fontSize = 15.sp),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "协议 ${initialResolved.runUpMeters}m 助跑 / ${initialResolved.distanceM}m 分段",
                color = SprintColors.CameraInkMuted,
                style = SprintType.Caption.copy(fontSize = 11.sp),
                maxLines = 1,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .background(SprintColors.TagOrange, SprintShapes.Sm)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = initialResolved.gateSourceNote ?: "门线未经本次录像快照确认",
                color = SprintColors.Ink,
                style = SprintType.Caption.copy(fontSize = 12.sp),
                modifier = Modifier.testTag("gateCalibrationSourceWarning"),
            )
            Text(
                text = "模板或默认门线只作占位，不生成正式成绩。请拖动或微调起终点门线，保存快照后自动重新分析。",
                color = SprintColors.InkMuted,
                style = SprintType.Caption.copy(fontSize = 11.sp),
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(SprintColors.CameraCanvas)
                .onSizeChanged { boxSize = it }
                .pointerInput(gates, editStart) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        gates = GateCalibrationLogic.shiftSelectedGate(
                            gates,
                            isStartGate = editStart,
                            dx = dragAmount.x / w,
                            dy = dragAmount.y / h,
                        )
                    }
                }
                .testTag("gateCalibrationVideo"),
            contentAlignment = Alignment.Center,
        ) {
            VideoAspectFrame(width = effectiveBitmap?.width ?: 16, height = effectiveBitmap?.height ?: 9) {
                Box(modifier = Modifier.fillMaxSize().background(SprintColors.CameraSurface)) {
                    if (effectiveBitmap != null) {
                        Image(
                            bitmap = effectiveBitmap.asImageBitmap(),
                            contentDescription = "用于门线标定的真实视频解码帧",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text("解码真实视频帧中…", color = SprintColors.CameraInkMuted, modifier = Modifier.align(Alignment.Center))
                    }
                    FrameEvidenceOverlay(gates = gates)
                }
            }
        }

        errorMessage?.let {
            Text(
                it,
                color = SprintColors.AccentOrange,
                style = SprintType.Caption,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SprintColors.CameraSurface)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CompactCalibButton("‹ 前一帧", onClick = { if (frameIndex > 0L) frameIndex -= 1L }, tag = "calibrationPrevFrame", modifier = Modifier.weight(1f))
                Text("参考帧 $frameIndex", color = SprintColors.CameraInk, style = SprintType.Caption, maxLines = 1)
                CompactCalibButton("后一帧 ›", onClick = { frameIndex += 1L }, tag = "calibrationNextFrame", modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                CompactCalibButton(
                    label = if (editStart) "✓起点门" else "选起点门",
                    onClick = { editStart = true },
                    tag = "calibrationSelectStart",
                    accent = SprintColors.GateStart,
                    modifier = Modifier.weight(1f),
                )
                CompactCalibButton(
                    label = if (!editStart) "✓终点门" else "选终点门",
                    onClick = { editStart = false },
                    tag = "calibrationSelectFinish",
                    accent = SprintColors.GateFinish,
                    modifier = Modifier.weight(1f),
                )
                CompactCalibButton("左移", onClick = {
                    gates = GateCalibrationLogic.shiftSelectedGate(gates, editStart, -0.01f, 0f)
                }, tag = "calibrationShiftLeft", modifier = Modifier.weight(0.7f))
                CompactCalibButton("右移", onClick = {
                    gates = GateCalibrationLogic.shiftSelectedGate(gates, editStart, 0.01f, 0f)
                }, tag = "calibrationShiftRight", modifier = Modifier.weight(0.7f))
            }
            Text(
                text = String.format(Locale.US, "起点中线 x=%.2f · 终点中线 x=%.2f（选中门线可左右拖动）", midX(gates.start.a.x, gates.start.b.x), midX(gates.finish.a.x, gates.finish.b.x)),
                color = SprintColors.CameraInkMuted,
                style = SprintType.Caption.copy(fontSize = 11.sp),
                maxLines = 1,
            )
            if (!saveCheck.allowed) {
                Text(
                    text = saveCheck.reasons.firstOrNull().orEmpty(),
                    color = SprintColors.TagOrange,
                    style = SprintType.Caption.copy(fontSize = 11.sp),
                    maxLines = 1,
                    modifier = Modifier.testTag("gateCalibrationValidationError"),
                )
            }
            SprintPrimaryButton(
                text = if (saving) "正在保存门线快照…" else "保存门线快照并重新分析",
                onClick = { onSaveCalibration(gates, frameLoaded) },
                enabled = !saving && saveCheck.allowed,
                modifier = Modifier.fillMaxWidth().testTag("saveGateCalibrationButton"),
            )
        }
    }
}

@Composable
private fun CompactCalibButton(
    label: String,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    accent: androidx.compose.ui.graphics.Color? = null,
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(SprintShapes.Sm)
            .background(SprintColors.CameraSurfaceElevated)
            .border(1.dp, accent ?: SprintColors.CameraHairline, SprintShapes.Sm)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = SprintColors.CameraInk, style = SprintType.Button.copy(fontSize = 12.sp), maxLines = 1)
    }
}

private fun midX(a: Float, b: Float): Float = (a + b) / 2f

private class CalibLeaseHolder {
    var current: com.sprint.ui.review.LeasedFrame? = null
}
