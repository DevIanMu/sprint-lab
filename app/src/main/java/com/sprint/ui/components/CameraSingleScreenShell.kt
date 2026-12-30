package com.sprint.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import android.view.WindowManager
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintDimens
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType

@Composable
fun CameraSingleScreenShell(
    workspaceTag: String,
    drawerTitle: String,
    drawerOpen: Boolean,
    onDrawerOpenChange: (Boolean) -> Unit,
    previewContent: @Composable (Modifier) -> Unit,
    drawerContent: @Composable ColumnScope.() -> Unit,
    rightAction: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    topMeta: String = "",
    onBack: (() -> Unit)? = null,
    backTag: String = "cameraBack",
    topStatus: @Composable BoxScope.() -> Unit = {},
    overlayContent: @Composable BoxScope.() -> Unit = {},
    bottomControlContent: (@Composable BoxScope.() -> Unit)? = null,
) {
    ImmersiveCameraEffect()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(SprintColors.CameraCanvas)
            .testTag(workspaceTag),
    ) {
        val drawerWidth = if (maxWidth * 0.88f < SprintDimens.DrawerWidth) maxWidth * 0.88f else SprintDimens.DrawerWidth

        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("previewArea"),
        ) {
            previewContent(Modifier.fillMaxSize())
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 14.dp, top = 12.dp)
                .widthIn(max = maxWidth * 0.42f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                CameraGlyphIconButton(
                    glyph = CameraGlyph.Back,
                    onClick = onBack,
                    tag = backTag,
                    contentDescription = "返回",
                )
            }
            CameraGlyphIconButton(
                glyph = CameraGlyph.Tune,
                onClick = { onDrawerOpenChange(true) },
                tag = "drawerToggle",
                contentDescription = "打开参数抽屉",
            )
            if (topMeta.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(SprintShapes.Full)
                        .background(Color(0x99151312))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = topMeta,
                        color = SprintColors.CameraInk,
                        style = SprintType.Badge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                .widthIn(max = maxWidth * 0.40f),
            contentAlignment = Alignment.TopCenter,
            content = topStatus,
        )

        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            rightAction()
        }

        bottomControlContent?.let { content ->
            Box(modifier = Modifier.fillMaxSize()) {
                content()
            }
        }

        if (drawerOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = drawerWidth)
                    .background(Color(0x9E0A0908))
                    .testTag("drawerScrim")
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) { onDrawerOpenChange(false) },
            )
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .width(drawerWidth)
                    .fillMaxHeight()
                    .background(SprintColors.CameraSurface.copy(alpha = 0.96f))
                    .border(BorderStroke(1.dp, SprintColors.CameraHairline), RoundedCornerShape(0.dp))
                    .testTag("sideDrawer"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .padding(start = 16.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = drawerTitle,
                        color = SprintColors.CameraInk,
                        style = SprintType.HeadingSm,
                        modifier = Modifier.weight(1f),
                    )
                    CameraGlyphIconButton(
                        glyph = CameraGlyph.Close,
                        onClick = { onDrawerOpenChange(false) },
                        tag = "closeDrawer",
                        contentDescription = "关闭抽屉",
                        darkSurface = true,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(1.dp)
                        .background(SprintColors.CameraHairline),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .testTag("sideDrawerScroll")
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = drawerContent,
                )
            }
        }

        overlayContent()
    }
}

@Composable
fun CameraShutterButton(
    isRecording: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .size(80.dp)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            }
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(2.dp)) {
            val alpha = if (enabled) 1f else 0.45f
            drawCircle(
                color = Color.White.copy(alpha = alpha * 0.96f),
                style = Stroke(width = 4.dp.toPx()),
            )
            val innerRadius = (size.minDimension / 2f) * 0.78f
            if (isRecording) {
                val side = innerRadius * 1.45f
                drawRoundRect(
                    color = SprintColors.Primary.copy(alpha = alpha),
                    topLeft = Offset((size.width - side) / 2f, (size.height - side) / 2f),
                    size = Size(side, side),
                    cornerRadius = CornerRadius(9.dp.toPx(), 9.dp.toPx()),
                )
            } else {
                drawCircle(
                    color = SprintColors.Primary.copy(alpha = alpha),
                    radius = innerRadius,
                )
            }
        }
    }
}

@Composable
fun CameraConfirmCircleButton(
    onClick: () -> Unit,
    contentDescription: String,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onDisabledClick: (() -> Unit)? = null,
) {
    Box(
        modifier = modifier
            .size(72.dp)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            }
            .clip(CircleShape)
            .background(SprintColors.Primary.copy(alpha = if (enabled) 1f else 0.42f), CircleShape)
            .border(3.dp, Color.White.copy(alpha = if (enabled) 0.92f else 0.4f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .pointerInput(enabled, onDisabledClick) {
                if (!enabled && onDisabledClick != null) {
                    detectTapGestures { onDisabledClick() }
                }
            }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(30.dp)) {
            val stroke = Stroke(width = 3.2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            val color = Color.White.copy(alpha = if (enabled) 1f else 0.6f)
            drawLine(color, Offset(size.width * 0.18f, size.height * 0.52f), Offset(size.width * 0.42f, size.height * 0.76f), stroke.width, cap = stroke.cap)
            drawLine(color, Offset(size.width * 0.42f, size.height * 0.76f), Offset(size.width * 0.84f, size.height * 0.26f), stroke.width, cap = stroke.cap)
        }
    }
}

private enum class CameraGlyph { Back, Tune, Close }

@Composable
private fun CameraGlyphIconButton(
    glyph: CameraGlyph,
    onClick: () -> Unit,
    tag: String,
    contentDescription: String,
    darkSurface: Boolean = false,
) {
    Box(
        modifier = Modifier
            .size(SprintDimens.MinTouchTarget)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            }
            .clip(CircleShape)
            .background(if (darkSurface) SprintColors.CameraSurfaceElevated else Color(0x99151312), CircleShape)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(22.dp)) {
            val stroke = Stroke(width = 2.2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            val color = Color.White
            when (glyph) {
                CameraGlyph.Back -> {
                    drawLine(color, Offset(size.width * 0.62f, size.height * 0.18f), Offset(size.width * 0.30f, size.height * 0.50f), stroke.width, cap = stroke.cap)
                    drawLine(color, Offset(size.width * 0.30f, size.height * 0.50f), Offset(size.width * 0.62f, size.height * 0.82f), stroke.width, cap = stroke.cap)
                }
                CameraGlyph.Tune -> {
                    val rows = listOf(0.24f to 0.38f, 0.50f to 0.68f, 0.76f to 0.46f)
                    rows.forEach { (yFrac, knobFrac) ->
                        val y = size.height * yFrac
                        drawLine(color.copy(alpha = 0.85f), Offset(size.width * 0.12f, y), Offset(size.width * 0.88f, y), stroke.width, cap = stroke.cap)
                        drawCircle(color, radius = 3.4.dp.toPx(), center = Offset(size.width * knobFrac, y))
                    }
                }
                CameraGlyph.Close -> {
                    drawLine(color, Offset(size.width * 0.22f, size.height * 0.22f), Offset(size.width * 0.78f, size.height * 0.78f), stroke.width, cap = stroke.cap)
                    drawLine(color, Offset(size.width * 0.78f, size.height * 0.22f), Offset(size.width * 0.22f, size.height * 0.78f), stroke.width, cap = stroke.cap)
                }
            }
        }
    }
}

@Composable
fun CameraDrawerSectionTitle(text: String) {
    Text(
        text = text,
        color = SprintColors.CameraInkMuted,
        style = SprintType.Kicker.copy(fontSize = 12.sp),
        modifier = Modifier.padding(top = 4.dp, start = 2.dp),
    )
}

@Composable
fun CameraDrawerCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(SprintShapes.Md)
            .background(SprintColors.CameraSurfaceElevated.copy(alpha = 0.72f))
            .border(BorderStroke(1.dp, SprintColors.CameraHairline.copy(alpha = 0.7f)), SprintShapes.Md)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
internal fun ImmersiveCameraEffect(allowCutout: Boolean = true) {
    val context = LocalContext.current
    val activity = context.findActivityOrNull()
    DisposableEffect(activity, allowCutout) {
        val window = activity?.window
        if (window == null) {
            onDispose { }
        } else {
            val previousStatusBarColor = window.statusBarColor
            val previousNavBarColor = window.navigationBarColor
            val previousCutoutMode = window.attributes.layoutInDisplayCutoutMode
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            val previousLightStatusBars = controller.isAppearanceLightStatusBars
            runCatching {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.statusBarColor = AndroidColor.TRANSPARENT
                window.navigationBarColor = AndroidColor.TRANSPARENT
                if (allowCutout) {
                    val lp = window.attributes
                    lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    window.attributes = lp
                }
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                runCatching {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                    controller.isAppearanceLightStatusBars = previousLightStatusBars
                    WindowCompat.setDecorFitsSystemWindows(window, true)
                    window.statusBarColor = previousStatusBarColor
                    window.navigationBarColor = previousNavBarColor
                    val lp = window.attributes
                    lp.layoutInDisplayCutoutMode = previousCutoutMode
                    window.attributes = lp
                }
            }
        }
    }
}

private tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

@Composable
fun VideoAspectFrame(
    width: Int,
    height: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val aspect = if (height > 0) width.toFloat() / height.toFloat() else 16f / 9f
        val safeAspect = aspect.coerceIn(0.5f, 2.4f)
        val childWidth = if (maxWidth / maxHeight > safeAspect) maxHeight * safeAspect else maxWidth
        val childHeight = if (maxWidth / maxHeight > safeAspect) maxHeight else maxWidth / safeAspect
        Box(
            modifier = Modifier
                .width(childWidth)
                .height(childHeight),
        ) {
            content()
        }
    }
}
