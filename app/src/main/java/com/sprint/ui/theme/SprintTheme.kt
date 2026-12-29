package com.sprint.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object SprintColors {
    val Primary = Color(0xFFE34432)
    val PrimaryCompact = Color(0xFFD63A27)
    val OnPrimary = Color(0xFFFFFFFF)
    val PrimaryLip = Color(0xFFFFB399)
    val LinkBlue = Color(0xFF0F66AE)
    val AccentCoral = Color(0xFFEE6449)
    val AccentSage = Color(0xFF78A271)
    val AccentTeal = Color(0xFF6B9FA0)
    val AccentOrange = Color(0xFFE87600)
    val TagOrange = Color(0xFFFDF0E4)
    val TagSage = Color(0xFFF0F6DF)
    val TagSageInk = Color(0xFF4C7A45)
    val Canvas = Color(0xFFFEFDFC)
    val CanvasPeach = Color(0xFFFFF6F0)
    val Surface = Color(0xFFFFFFFF)
    val TintMint = Color(0xFFEBF5F0)
    val TintPeach = Color(0xFFFFEFE5)
    val TintButter = Color(0xFFFFF5DB)
    val SurfaceIdle = Color(0xFFF9F7F6)
    val FillSubtle = Color(0xFFF0EFEF)
    val Hairline = Color(0xFFD8D7D6)
    val HairlineSoft = Color(0xFFE4E4E4)
    val Ink = Color(0xFF25221E)
    val InkMuted = Color(0xFF6F6C69)
    val CameraCanvas = Color(0xFF151312)
    val CameraSurface = Color(0xFF25221E)
    val CameraSurfaceElevated = Color(0xFF302B27)
    val CameraInk = Color(0xFFFFFFFF)
    val CameraInkMuted = Color(0xFFC9C4BF)
    val CameraHairline = Color(0xFF4A4440)
    val GateStart = Color(0xFF78A271)
    val GateFinish = Color(0xFFEE6449)
    val Focus = Color(0xFF0F66AE)
}

val SprintLightColors: ColorScheme = lightColorScheme(
    primary = SprintColors.Primary,
    onPrimary = SprintColors.OnPrimary,
    primaryContainer = SprintColors.TintPeach,
    onPrimaryContainer = SprintColors.Ink,
    secondary = SprintColors.AccentSage,
    onSecondary = SprintColors.OnPrimary,
    secondaryContainer = SprintColors.TagSage,
    onSecondaryContainer = SprintColors.TagSageInk,
    tertiary = SprintColors.AccentTeal,
    onTertiary = SprintColors.OnPrimary,
    background = SprintColors.Canvas,
    onBackground = SprintColors.Ink,
    surface = SprintColors.Surface,
    onSurface = SprintColors.Ink,
    surfaceVariant = SprintColors.SurfaceIdle,
    onSurfaceVariant = SprintColors.InkMuted,
    outline = SprintColors.Hairline,
    outlineVariant = SprintColors.HairlineSoft,
    error = SprintColors.PrimaryCompact,
    onError = SprintColors.OnPrimary,
)

val SprintDarkColors: ColorScheme = darkColorScheme(
    primary = SprintColors.Primary,
    onPrimary = SprintColors.OnPrimary,
    primaryContainer = SprintColors.PrimaryCompact,
    onPrimaryContainer = SprintColors.OnPrimary,
    secondary = SprintColors.AccentSage,
    onSecondary = SprintColors.OnPrimary,
    secondaryContainer = SprintColors.CameraSurfaceElevated,
    onSecondaryContainer = SprintColors.CameraInk,
    tertiary = SprintColors.AccentCoral,
    background = SprintColors.CameraCanvas,
    onBackground = SprintColors.CameraInk,
    surface = SprintColors.CameraSurface,
    onSurface = SprintColors.CameraInk,
    surfaceVariant = SprintColors.CameraSurfaceElevated,
    onSurfaceVariant = SprintColors.CameraInkMuted,
    outline = SprintColors.CameraHairline,
    outlineVariant = SprintColors.CameraHairline,
    error = SprintColors.PrimaryCompact,
    onError = SprintColors.OnPrimary,
)

private const val TabularNumbers = "tnum"

object SprintType {
    val Display = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp,
    )
    val HeadingLg = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 30.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val HeadingMd = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val HeadingSm = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 19.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val StatXl = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 48.sp,
        lineHeight = 52.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.6).sp,
        fontFeatureSettings = TabularNumbers,
    )
    val StatLg = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = TabularNumbers,
    )
    val Stat = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = TabularNumbers,
    )
    val Lead = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 18.sp,
        lineHeight = 29.sp,
        fontWeight = FontWeight.Normal,
    )
    val ProtocolNote = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = 17.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Normal,
        fontStyle = FontStyle.Italic,
    )
    val Button = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val BodyLg = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 17.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Normal,
    )
    val Body = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 25.6.sp,
        fontWeight = FontWeight.Normal,
    )
    val BodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 15.5.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Medium,
    )
    val DataNumber = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 15.5.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = TabularNumbers,
    )
    val TimerField = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = TabularNumbers,
    )
    val Kicker = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
    )
    val Caption = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
    )
    val Badge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

object SprintDimens {
    val MinTouchTarget = 44.dp
    val PrimaryButtonHeight = 52.dp
    val SecondaryButtonHeight = 44.dp
    val InputMinHeight = 48.dp
    val ActionBarHeight = 68.dp
    val DrawerWidth = 330.dp
    val CardCorner = 12.dp
    val ButtonCorner = 15.dp
}

object SprintShapes {
    val Xs = RoundedCornerShape(6.dp)
    val Sm = RoundedCornerShape(8.dp)
    val Md = RoundedCornerShape(12.dp)
    val Lg = RoundedCornerShape(15.dp)
    val Full = RoundedCornerShape(9999.dp)
}

private val SprintMaterialTypography = Typography(
    displayLarge = SprintType.Display,
    headlineLarge = SprintType.HeadingLg,
    headlineMedium = SprintType.HeadingLg,
    headlineSmall = SprintType.HeadingMd,
    titleLarge = SprintType.HeadingSm,
    titleMedium = SprintType.BodyMedium,
    bodyLarge = SprintType.BodyLg,
    bodyMedium = SprintType.Body,
    bodySmall = SprintType.Caption,
    labelLarge = SprintType.Button,
    labelMedium = SprintType.DataNumber,
    labelSmall = SprintType.Badge,
)

@Composable
fun SprintTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) SprintDarkColors else SprintLightColors,
        typography = SprintMaterialTypography,
        shapes = androidx.compose.material3.Shapes(
            extraSmall = SprintShapes.Xs,
            small = SprintShapes.Sm,
            medium = SprintShapes.Md,
            large = SprintShapes.Lg,
        ),
        content = content,
    )
}
