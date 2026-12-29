package com.sprint.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SprintThemeTest {
    @Test
    fun `color tokens match visual specification exactly`() {
        assertEquals(Color(0xFFE34432), SprintColors.Primary)
        assertEquals(Color(0xFFD63A27), SprintColors.PrimaryCompact)
        assertEquals(Color(0xFFFFB399), SprintColors.PrimaryLip)
        assertEquals(Color(0xFF78A271), SprintColors.AccentSage)
        assertEquals(Color(0xFFEE6449), SprintColors.AccentCoral)
        assertEquals(Color(0xFFFEFDFC), SprintColors.Canvas)
        assertEquals(Color(0xFFFFF6F0), SprintColors.CanvasPeach)
        assertEquals(Color(0xFF151312), SprintColors.CameraCanvas)
        assertEquals(Color(0xFF25221E), SprintColors.CameraSurface)
        assertEquals(Color(0xFF302B27), SprintColors.CameraSurfaceElevated)
        assertEquals(Color(0xFF78A271), SprintColors.GateStart)
        assertEquals(Color(0xFFEE6449), SprintColors.GateFinish)
        assertEquals(Color(0xFF0F66AE), SprintColors.Focus)
    }

    @Test
    fun `theme scheme uses sprint tokens and touch target is at least 44dp`() {
        assertEquals(SprintColors.Primary, SprintLightColors.primary)
        assertEquals(SprintColors.Canvas, SprintLightColors.background)
        assertEquals(SprintColors.CameraCanvas, SprintDarkColors.background)
        assertTrue(SprintDimens.MinTouchTarget >= 44.dp)
        assertEquals(68.dp, SprintDimens.ActionBarHeight)
    }

    @Test
    fun `numeric typography uses tabular numbers tnum`() {
        val featureSettings = listOf(
            SprintType.StatXl,
            SprintType.StatLg,
            SprintType.Stat,
            SprintType.DataNumber,
            SprintType.TimerField,
        ).mapNotNull { it.fontFeatureSettings }

        assertEquals(5, featureSettings.size)
        assertTrue(featureSettings.all { it.contains("tnum") })
    }
}
