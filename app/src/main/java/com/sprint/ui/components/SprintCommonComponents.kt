package com.sprint.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintDimens
import com.sprint.ui.theme.SprintShapes
import com.sprint.ui.theme.SprintType
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

@Composable
fun SprintPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .height(SprintDimens.PrimaryButtonHeight)
            .background(
                if (enabled) SprintColors.PrimaryLip else SprintColors.FillSubtle,
                SprintShapes.Lg,
            )
            .padding(bottom = if (pressed) 0.dp else 4.dp)
            .defaultMinSize(minWidth = 120.dp),
        shape = SprintShapes.Lg,
        colors = ButtonDefaults.buttonColors(
            containerColor = SprintColors.Primary,
            contentColor = SprintColors.OnPrimary,
            disabledContainerColor = SprintColors.FillSubtle,
            disabledContentColor = SprintColors.InkMuted,
        ),
        elevation = null,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Text(text = text, style = SprintType.Button)
    }
}

@Composable
fun SprintSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    dark: Boolean = false,
    tag: String? = null,
) {
    val tagged = if (tag != null) modifier.testTag(tag) else modifier
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = tagged
            .height(SprintDimens.SecondaryButtonHeight)
            .defaultMinSize(minWidth = 48.dp, minHeight = SprintDimens.MinTouchTarget),
        shape = SprintShapes.Sm,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (dark) SprintColors.CameraSurfaceElevated else SprintColors.FillSubtle,
            contentColor = if (dark) SprintColors.CameraInk else SprintColors.Ink,
            disabledContainerColor = if (dark) SprintColors.CameraSurface else SprintColors.FillSubtle,
            disabledContentColor = if (dark) SprintColors.CameraInkMuted else SprintColors.InkMuted,
        ),
        border = BorderStroke(1.dp, if (dark) SprintColors.CameraHairline else SprintColors.HairlineSoft),
        elevation = null,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text = text, style = SprintType.Button, maxLines = 1)
    }
}

@Composable
fun SprintChoiceTile(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dark: Boolean = false,
) {
    val bg = when {
        selected && dark -> SprintColors.CameraSurfaceElevated
        selected -> SprintColors.TintMint
        dark -> SprintColors.CameraSurfaceElevated
        else -> SprintColors.SurfaceIdle
    }
    val borderColor = when {
        selected -> SprintColors.AccentSage
        dark -> SprintColors.CameraHairline
        else -> SprintColors.HairlineSoft
    }
    val textColor = if (dark) SprintColors.CameraInk else SprintColors.Ink
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .fillMaxWidth()
            .clip(SprintShapes.Md)
            .background(bg)
            .border(BorderStroke(1.dp, borderColor), SprintShapes.Md)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selected) {
            Text("✓", color = if (dark) SprintColors.AccentSage else SprintColors.TagSageInk, style = SprintType.Button)
        }
        Text(text = text, color = textColor, style = SprintType.BodyMedium)
    }
}

@Composable
fun SprintNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    tag: String,
    modifier: Modifier = Modifier,
    unit: String = "",
    dark: Boolean = false,
    decimal: Boolean = false,
    enabled: Boolean = true,
    signed: Boolean = false,
) {
    var localText by remember(value) { mutableStateOf(value) }
    val contentColor = if (dark) SprintColors.CameraInk else SprintColors.Ink
    val mutedColor = if (dark) SprintColors.CameraInkMuted else SprintColors.InkMuted
    val surfaceColor = if (dark) SprintColors.CameraSurfaceElevated else SprintColors.Surface
    val borderColor = if (dark) SprintColors.CameraHairline else SprintColors.Hairline

    OutlinedTextField(
        value = localText,
        onValueChange = { raw ->
            val allowed = raw.all { ch -> ch.isDigit() || (decimal && ch == '.') || (signed && ch == '-') }
            if (allowed) {
                localText = raw
                onValueChange(raw)
            }
        },
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = SprintDimens.InputMinHeight)
            .testTag(tag),
        label = { Text(text = label, fontSize = 13.sp) },
        suffix = if (unit.isNotEmpty()) {
            { Text(text = unit, color = mutedColor, style = SprintType.DataNumber) }
        } else {
            null
        },
        singleLine = true,
        textStyle = SprintType.TimerField.copy(color = contentColor, fontSize = 16.sp),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
        ),
        shape = SprintShapes.Sm,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = contentColor,
            unfocusedTextColor = contentColor,
            disabledTextColor = mutedColor,
            focusedContainerColor = surfaceColor,
            unfocusedContainerColor = surfaceColor,
            disabledContainerColor = surfaceColor,
            focusedBorderColor = SprintColors.Focus,
            unfocusedBorderColor = borderColor,
            disabledBorderColor = borderColor,
            focusedLabelColor = if (dark) SprintColors.AccentTeal else SprintColors.LinkBlue,
            unfocusedLabelColor = mutedColor,
            cursorColor = SprintColors.Primary,
        ),
    )
}

@Composable
fun ProtocolNoteBox(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(SprintShapes.Md)
            .background(SprintColors.CanvasPeach),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(64.dp)
                .background(SprintColors.PrimaryLip),
        )
        Text(
            text = text,
            color = SprintColors.Ink,
            style = SprintType.Caption,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
fun SprintBadge(
    text: String,
    background: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(background, SprintShapes.Xs)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(text = text, style = SprintType.Badge, color = contentColor)
    }
}

@Composable
fun SprintCardSurface(
    modifier: Modifier = Modifier,
    dark: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    androidx.compose.foundation.layout.Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(SprintShapes.Md)
            .background(if (dark) SprintColors.CameraSurface else SprintColors.Surface)
            .border(
                BorderStroke(1.dp, if (dark) SprintColors.CameraHairline else SprintColors.HairlineSoft),
                SprintShapes.Md,
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

fun formatClock(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    return "%02d:%02d".format(safe / 60, safe % 60)
}

fun formatTimingNumber(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else "%.1f".format(java.util.Locale.US, value)

@Composable
fun SprintMeasureText(
    value: String,
    unit: String,
    color: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = SprintType.Stat,
    unitStyle: TextStyle = SprintType.DataNumber,
) {
    val text = buildAnnotatedString {
        withStyle(style.toSpanStyle()) { append(value) }
        if (unit.isNotEmpty()) {
            append("\u00A0")
            withStyle(unitStyle.toSpanStyle()) { append(unit) }
        }
    }
    Text(
        text = text,
        color = color,
        style = style,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

fun formatFriendlyDateTime(
    epochMs: Long,
    nowMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val dateTime = Instant.ofEpochMilli(epochMs).atZone(zoneId)
    val nowDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
    val date = dateTime.toLocalDate()
    val time = String.format(Locale.US, "%02d:%02d", dateTime.hour, dateTime.minute)
    return when {
        date == nowDate -> "今天 $time"
        date.year == nowDate.year -> "${date.monthValue}月${date.dayOfMonth}日 $time"
        else -> "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
    }
}
