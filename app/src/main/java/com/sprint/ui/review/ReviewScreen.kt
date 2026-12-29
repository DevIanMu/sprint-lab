package com.sprint.ui.review

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sprint.core.measurement.FrameTime
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.PoseSample
import com.sprint.ui.components.ImmersiveCameraEffect
import com.sprint.ui.components.VideoAspectFrame
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ReviewScreen(
    viewModel: ReviewViewModel,
    gates: GatePair,
    onConfirm: (startUs: Long, finishUs: Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    currentFrameBitmap: android.graphics.Bitmap? = null,
    hipPoint: Point? = null,
    hipTrail: List<Point> = emptyList(),
    lowConfidence: Boolean = true,
    gatesVerified: Boolean = true,
    hipOverlayAllowed: Boolean = true,
    frameBoundForActions: Boolean = true,
    displayedTimestampUs: Long? = null,
) {
    LaunchedEffect(viewModel.slowMotion, viewModel.timeline) {
        if (!viewModel.slowMotion) return@LaunchedEffect
        val ts = viewModel.timeline
        val baseIntervalMs = if (ts.size >= 2) {
            ((ts.last().timestampUs - ts.first().timestampUs) / (ts.size - 1)) / 1_000L
        } else {
            16_666L
        }.coerceAtLeast(1L)
        val intervalMs = (baseIntervalMs / viewModel.playbackSpeed).toLong().coerceAtLeast(16L)
        while (isActive && viewModel.slowMotion) {
            kotlinx.coroutines.delay(intervalMs)
            val lastPos = viewModel.timeline.size - 1
            if (viewModel.timeline.isEmpty() || viewModel.currentFramePosition >= lastPos) {
                viewModel.stopSlowMotion()
            } else {
                viewModel.nextFrame()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.stopSlowMotion() }
    }

    ImmersiveCameraEffect(allowCutout = false)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(SprintColors.CameraCanvas)
            .testTag("reviewScreen"),
    ) {
        val landscape = maxWidth >= 560.dp
        val panelWidth = if (landscape) 236.dp else 184.dp

        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .background(SprintColors.CameraSurface)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(SprintShapes.Sm)
                        .clickable(onClick = onBack)
                        .testTag("reviewBackButton")
                        .semantics { contentDescription = "返回，保留视频" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("‹", color = SprintColors.CameraInk, fontSize = 24.sp)
                }
                Text(
                    text = "关键帧复核",
                    color = SprintColors.CameraInk,
                    style = SprintType.Button.copy(fontSize = 14.sp),
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = when {
                        viewModel.reviewed -> "已人工复核"
                        lowConfidence -> "低置信度·未复核"
                        else -> "未复核"
                    },
                    color = if (viewModel.reviewed) SprintColors.TagSageInk else SprintColors.AccentOrange,
                    style = SprintType.Badge.copy(fontSize = 11.sp),
                    modifier = Modifier
                        .clip(SprintShapes.Xs)
                        .background(if (viewModel.reviewed) SprintColors.TagSage else SprintColors.TagOrange)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("reviewStatusBadge"),
                    maxLines = 1,
                )
                DarkGridButton(
                    label = if (viewModel.slowMotion) "停止慢放" else "0.25×慢放",
                    onClick = viewModel::toggleSlowMotion,
                    tag = "slowMotionToggle",
                    modifier = Modifier.width(if (landscape) 96.dp else 84.dp),
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(SprintColors.CameraCanvas)
                        .padding(4.dp)
                        .testTag("reviewVideoArea"),
                    contentAlignment = Alignment.Center,
                ) {
                    VideoAspectFrame(
                        width = currentFrameBitmap?.width ?: 16,
                        height = currentFrameBitmap?.height ?: 9,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(SprintColors.CameraSurface)
                                .border(1.dp, SprintColors.CameraHairline, RoundedCornerShape(2.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (currentFrameBitmap != null) {
                                Image(
                                    bitmap = currentFrameBitmap.asImageBitmap(),
                                    contentDescription = "当前复核帧图像",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Text(
                                    text = "第 ${viewModel.currentFrame} 帧图像加载中或未提供",
                                    color = SprintColors.CameraInkMuted,
                                    style = SprintType.Caption.copy(fontSize = 11.sp),
                                )
                            }
                            FrameEvidenceOverlay(
                                gates = gates,
                                hipPoint = if (hipOverlayAllowed) hipPoint else null,
                                hipTrail = if (hipOverlayAllowed) hipTrail else emptyList(),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .width(panelWidth)
                        .fillMaxHeight()
                        .background(SprintColors.CameraSurface)
                        .padding(horizontal = 8.dp, vertical = if (landscape) 2.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(if (landscape) 2.dp else 3.dp),
                ) {
                    Text(
                        text = viewModel.result?.let { String.format(Locale.US, "%.3f s", it.segmentSeconds) } ?: "未设完整",
                        color = SprintColors.CameraInk,
                        style = SprintType.Stat.copy(
                            fontSize = if (landscape) 19.sp else 20.sp,
                            lineHeight = if (landscape) 22.sp else 24.sp,
                        ),
                        maxLines = 1,
                        modifier = Modifier.testTag("reviewLiveTime"),
                    )
                    Text(
                        text = viewModel.result?.let { String.format(Locale.US, "%.2f m/s", it.speedMps) } ?: "平均速度 -- m/s",
                        color = SprintColors.CameraInkMuted,
                        style = SprintType.DataNumber.copy(fontSize = 13.sp, lineHeight = if (landscape) 15.sp else 16.sp),
                        maxLines = 1,
                        modifier = Modifier.testTag("reviewLiveSpeed"),
                    )
                    Text(
                        text = "起 ${formatSecShort(viewModel.startUs)} · 终 ${formatSecShort(viewModel.finishUs)}",
                        color = SprintColors.CameraInk,
                        style = SprintType.Caption.copy(fontSize = 11.sp, lineHeight = if (landscape) 14.sp else 15.sp),
                        maxLines = 1,
                        modifier = Modifier.testTag("reviewBoundsText"),
                    )
                    Text(
                        text = suggestionDeltaText(viewModel),
                        color = SprintColors.AccentTeal,
                        style = SprintType.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp),
                        maxLines = if (landscape) 1 else 2,
                        modifier = Modifier.testTag("reviewDiffText"),
                    )
                    if (!gatesVerified) {
                        Text(
                            text = "门线未确认：仅改时间不能保存",
                            color = SprintColors.AccentOrange,
                            style = SprintType.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp),
                            maxLines = if (landscape) 1 else 2,
                            modifier = Modifier.testTag("reviewGatesUnverifiedWarning"),
                        )
                    } else {
                        Text(
                            text = if (!hipOverlayAllowed) "帧加载中或未对齐，暂不叠加髋部" else if (hipPoint != null) "髋部叠加：参考点可见" else "髋部叠加：本帧髋部点缺失",
                            color = SprintColors.CameraInkMuted,
                            style = SprintType.Caption.copy(fontSize = 11.sp, lineHeight = if (landscape) 14.sp else 15.sp),
                            maxLines = 1,
                            modifier = Modifier.testTag("hipOverlayStatus"),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DarkGridButton(
                            label = "设为起点",
                            onClick = {
                                if (frameBoundForActions) {
                                    val ts = displayedTimestampUs
                                    if (ts != null) viewModel.setStart(ts) else viewModel.setStartToCurrentFrame()
                                }
                            },
                            enabled = frameBoundForActions,
                            tag = "setStartButton",
                            accentColor = SprintColors.GateStart,
                            height = if (landscape) 38.dp else 44.dp,
                            modifier = Modifier.weight(1f),
                        )
                        DarkGridButton(
                            label = "设为终点",
                            onClick = {
                                if (frameBoundForActions) {
                                    val ts = displayedTimestampUs
                                    if (ts != null) viewModel.setFinish(ts) else viewModel.setFinishToCurrentFrame()
                                }
                            },
                            enabled = frameBoundForActions,
                            tag = "setFinishButton",
                            accentColor = SprintColors.GateFinish,
                            height = if (landscape) 38.dp else 44.dp,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    DarkGridButton(
                        label = "确认复核结果",
                        onClick = {
                            if (viewModel.confirmReview()) {
                                val s = viewModel.startUs
                                val f = viewModel.finishUs
                                if (s != null && f != null) onConfirm(s, f)
                            }
                        },
                        tag = "confirmReviewButton",
                        enabled = viewModel.canConfirm,
                        primary = true,
                        height = if (landscape) 40.dp else 48.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .background(SprintColors.CameraSurface)
                    .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                TimelineScrubber(
                    viewModel = viewModel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 16.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DarkGridButton(
                        label = "‹ 前一帧",
                        onClick = viewModel::previousFrame,
                        tag = "prevFrameButton",
                        height = 40.dp,
                        modifier = Modifier.width(88.dp),
                    )
                    Text(
                        text = buildString {
                            append("帧 ${viewModel.currentFrame}")
                            val pos = viewModel.currentFramePosition
                            if (pos >= 0 && viewModel.timeline.isNotEmpty()) append(" (${pos + 1}/${viewModel.timeline.size})")
                            append(" · ${formatSecShort(viewModel.currentFrameTimestampUs)}")
                        },
                        color = SprintColors.CameraInk,
                        style = SprintType.Caption.copy(fontSize = 11.sp),
                        maxLines = 1,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                            .testTag("currentFrameLabel"),
                    )
                    DarkGridButton(
                        label = "后一帧 ›",
                        onClick = viewModel::nextFrame,
                        tag = "nextFrameButton",
                        height = 40.dp,
                        modifier = Modifier.width(88.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineScrubber(viewModel: ReviewViewModel, modifier: Modifier = Modifier) {
    val frames = viewModel.timeline
    val startColor = SprintColors.GateStart
    val finishColor = SprintColors.GateFinish
    val tickColor = SprintColors.CameraHairline
    val cursorColor = Color.White

    fun seekToX(x: Float, width: Float) {
        if (frames.size < 2 || width <= 0f) return
        val fraction = (x / width).coerceIn(0f, 1f)
        viewModel.seekToPosition((fraction * (frames.size - 1)).roundToInt())
    }

    Box(
        modifier = modifier
            .testTag("reviewTimeline")
            .pointerInput(frames) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    seekToX(down.position.x, size.width.toFloat())
                    while (true) {
                        val event = awaitPointerEvent()
                        val active = event.changes.firstOrNull { it.pressed }
                        if (active == null) break
                        seekToX(active.position.x, size.width.toFloat())
                        active.consume()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val midY = h / 2f
            drawRoundRect(
                color = SprintColors.CameraSurfaceElevated,
                topLeft = Offset(0f, midY - 10.dp.toPx()),
                size = Size(w, 20.dp.toPx()),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
            )
            for (i in 0..20) {
                val x = w * i / 20f
                val tickH = if (i % 5 == 0) 16.dp.toPx() else 10.dp.toPx()
                drawLine(tickColor, Offset(x, midY - tickH / 2f), Offset(x, midY + tickH / 2f), strokeWidth = 1.dp.toPx())
            }
            val firstTs = frames.firstOrNull()?.timestampUs
            val lastTs = frames.lastOrNull()?.timestampUs
            if (firstTs != null && lastTs != null && lastTs > firstTs) {
                viewModel.startUs?.let { s ->
                    if (s in firstTs..lastTs) {
                        val x = w * ((s - firstTs).toFloat() / (lastTs - firstTs))
                        drawLine(startColor, Offset(x, 2.dp.toPx()), Offset(x, h - 2.dp.toPx()), strokeWidth = 3.dp.toPx())
                    }
                }
                viewModel.finishUs?.let { f ->
                    if (f in firstTs..lastTs) {
                        val x = w * ((f - firstTs).toFloat() / (lastTs - firstTs))
                        drawLine(finishColor, Offset(x, 2.dp.toPx()), Offset(x, h - 2.dp.toPx()), strokeWidth = 3.dp.toPx())
                    }
                }
            }
            val cursorX = if (frames.size > 1) {
                val pos = viewModel.currentFramePosition.coerceAtLeast(0)
                w * (pos.toFloat() / (frames.size - 1))
            } else {
                w / 2f
            }.coerceIn(10.dp.toPx(), (w - 10.dp.toPx()).coerceAtLeast(10.dp.toPx()))
            drawLine(cursorColor, Offset(cursorX, 4.dp.toPx()), Offset(cursorX, h - 4.dp.toPx()), strokeWidth = 2.dp.toPx())
            drawCircle(color = Color.White, radius = 11.dp.toPx(), center = Offset(cursorX, midY))
            drawCircle(color = SprintColors.Primary, radius = 8.dp.toPx(), center = Offset(cursorX, midY))
        }
    }
}

@Composable
fun FrameEvidenceOverlay(
    gates: GatePair?,
    hipPoint: Point? = null,
    hipTrail: List<Point> = emptyList(),
    showGateLabels: Boolean = true,
    showStartGate: Boolean = true,
    showFinishGate: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            isFakeBoldText = true
            setShadowLayer(5f, 0f, 0f, android.graphics.Color.BLACK)
        }
    }
    val trailColor = SprintColors.AccentTeal
    val hipStrokeColor = Color.White
    val hipFillColor = SprintColors.AccentCoral

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val gateStroke = 3.dp.toPx()

        gates?.let { pair ->
            if (showStartGate) {
                drawLine(
                    color = SprintColors.GateStart,
                    start = Offset(pair.start.a.x * w, pair.start.a.y * h),
                    end = Offset(pair.start.b.x * w, pair.start.b.y * h),
                    strokeWidth = gateStroke,
                )
                drawCircle(SprintColors.GateStart, 4.dp.toPx(), Offset(pair.start.a.x * w, pair.start.a.y * h))
            }
            if (showFinishGate) {
                drawLine(
                    color = SprintColors.GateFinish,
                    start = Offset(pair.finish.a.x * w, pair.finish.a.y * h),
                    end = Offset(pair.finish.b.x * w, pair.finish.b.y * h),
                    strokeWidth = gateStroke,
                )
                drawCircle(SprintColors.GateFinish, 4.dp.toPx(), Offset(pair.finish.a.x * w, pair.finish.a.y * h))
            }

            if (showGateLabels) {
                labelPaint.textSize = 12.sp.toPx()
                val nc = drawContext.canvas.nativeCanvas
                val topY = ((minOf(pair.start.a.y, pair.start.b.y)) * h + 18.dp.toPx()).coerceIn(20.dp.toPx(), h - 4f)
                if (showStartGate) {
                    val startLabelX = (((pair.start.a.x + pair.start.b.x) / 2f) * w).coerceIn(4f, (w - 44.dp.toPx()).coerceAtLeast(4f))
                    nc.drawText("起点", startLabelX, topY, labelPaint)
                }
                if (showFinishGate) {
                    val finishLabelX = (((pair.finish.a.x + pair.finish.b.x) / 2f) * w).coerceIn(4f, (w - 44.dp.toPx()).coerceAtLeast(4f))
                    nc.drawText("终点", finishLabelX, topY, labelPaint)
                }
            }
        }

        if (hipTrail.size >= 2) {
            val path = androidx.compose.ui.graphics.Path()
            hipTrail.forEachIndexed { index, p ->
                val x = p.x * w
                val y = p.y * h
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path = path, color = trailColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
        }
        hipPoint?.let { hip ->
            val center = Offset(hip.x * w, hip.y * h)
            drawCircle(hipStrokeColor, 8.dp.toPx(), center)
            drawCircle(hipFillColor, 5.dp.toPx(), center)
        }
    }
}

@Composable
private fun DarkGridButton(
    label: String,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    accentColor: Color? = null,
    height: Dp = if (primary) 48.dp else 44.dp,
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(SprintShapes.Sm)
            .background(
                when {
                    !enabled -> SprintColors.CameraSurfaceElevated
                    primary -> SprintColors.PrimaryCompact
                    else -> SprintColors.CameraSurfaceElevated
                },
            )
            .border(
                1.dp,
                when {
                    !enabled -> SprintColors.CameraHairline
                    primary -> SprintColors.PrimaryLip
                    accentColor != null -> accentColor
                    else -> SprintColors.CameraHairline
                },
                SprintShapes.Sm,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag)
            .semantics { role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) Color.White else SprintColors.CameraInkMuted,
            style = SprintType.Button.copy(fontSize = 12.sp),
            maxLines = 1,
            softWrap = false,
        )
    }
}

private fun formatSecShort(valueUs: Long?): String =
    valueUs?.let { String.format(Locale.US, "%.3f", it / 1_000_000.0) } ?: "--"

private fun formatDeltaShort(deltaUs: Long?): String {
    if (deltaUs == null) return "—"
    val sign = if (deltaUs > 0) "+" else ""
    return String.format(Locale.US, "%s%.3f", sign, deltaUs / 1_000_000.0)
}

private fun suggestionDeltaText(vm: ReviewViewModel): String {
    if (!vm.hasManualEdits) return "与自动建议一致（或未改动）"
    return "较建议 Δ起 ${formatDeltaShort(vm.startDeltaUs)} · Δ终 ${formatDeltaShort(vm.finishDeltaUs)}"
}

@Composable
fun ReviewDestination(
    viewModel: ReviewViewModel,
    gates: GatePair,
    videoPath: String?,
    hipSamples: List<PoseSample> = emptyList(),
    lowConfidence: Boolean = true,
    gatesVerified: Boolean = true,
    distanceMeters: Double? = null,
    onLoadTimeline: suspend () -> List<FrameTime> = { emptyList() },
    onConfirm: (startUs: Long, finishUs: Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(viewModel, distanceMeters) {
        if (distanceMeters != null) viewModel.updateDistanceMeters(distanceMeters)
    }
    val session = remember(videoPath) { videoPath?.let { ReviewFrameDecoderSession(it) } }

    val latestLoadTimeline by rememberUpdatedState(onLoadTimeline)
    LaunchedEffect(viewModel) {
        if (viewModel.timeline.isEmpty()) {
            val loaded = runCatching { withContext(Dispatchers.IO) { latestLoadTimeline() } }.getOrDefault(emptyList())
            if (loaded.isNotEmpty()) viewModel.updateTimeline(loaded)
        }
    }

    val binding = remember(viewModel) { ReviewFrameBindingState(viewModel.currentFrame) }
    val leaseHolder = remember(session) { SessionLeaseHolder() }
    var leaseTick by remember(session) { mutableStateOf(0) }

    LaunchedEffect(session, viewModel.currentFrame) {
        val target = viewModel.currentFrame
        val previous = leaseHolder.current
        binding.beginRequest(target)
        leaseHolder.current = null
        leaseTick++
        previous?.release()

        val next = if (session == null) null else try { session.leaseFrame(target) } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Throwable) { null }
        if (next == null) {
            binding.completeRequest(target, null, success = false)
        } else if (binding.completeRequest(next.frameIndex, next.timestampUs, success = true)) {
            leaseHolder.current = next
            leaseTick++
        } else {
            next.release()
        }
    }

    DisposableEffect(session) {
        onDispose {
            val current = leaseHolder.current
            leaseHolder.current = null
            current?.release()
            session?.close()
        }
    }

    val ready = binding.isFrameReady
    val shownBitmap = if (ready) { leaseTick; leaseHolder.current?.bitmap } else null
    val displayedForHip = if (ready) binding.displayedFrame else null
    val hipPoint = if (displayedForHip != null) {
        hipSamples.firstOrNull { it.timed.frameIndex == displayedForHip }?.timed?.point
    } else {
        null
    }
    val hipTrail = if (displayedForHip != null) {
        hipSamples.filter { it.timed.frameIndex <= displayedForHip }.takeLast(15).map { it.timed.point }
    } else {
        emptyList()
    }

    ReviewScreen(
        viewModel = viewModel,
        gates = gates,
        onConfirm = onConfirm,
        onBack = onBack,
        modifier = modifier,
        currentFrameBitmap = shownBitmap,
        hipPoint = hipPoint,
        hipTrail = hipTrail,
        lowConfidence = lowConfidence,
        gatesVerified = gatesVerified,
        hipOverlayAllowed = binding.shouldShowHipOverlay,
        frameBoundForActions = binding.canBindFrameActions,
        displayedTimestampUs = binding.displayedTimestampUs,
    )
}

private class SessionLeaseHolder {
    var current: LeasedFrame? = null
}
