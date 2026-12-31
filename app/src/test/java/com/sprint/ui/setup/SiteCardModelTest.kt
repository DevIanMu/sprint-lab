package com.sprint.ui.setup

import com.sprint.core.measurement.TestTarget
import com.sprint.data.DEFAULT_CAPTURE_FPS
import com.sprint.data.RunningDirection
import com.sprint.data.SiteTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteCardModelTest {
    @Test
    fun defaultFpsIs120ForNewTemplateAndNewSetupViewModel() {
        assertEquals(120, DEFAULT_CAPTURE_FPS)
        assertEquals(120, SiteTemplate(id = "t1", name = "默认").fps)
        assertEquals(120, SiteSetupViewModel().uiState.value.requestedFps)
        val saved60 = SiteTemplate(id = "t2", name = "旧模板", fps = 60)
        assertEquals(60, SiteSetupViewModel(initialTemplate = saved60).uiState.value.requestedFps)
    }

    @Test
    fun siteCardTitleOnlyHasNameAndSegmentLengthWhileDetailsKeepParameters() {
        val template = SiteTemplate(
            id = "s1",
            name = "极限速度",
            target = TestTarget.MaxSpeed,
            runUpMeters = 30.0,
            distanceMeters = 10.0,
            decelMeters = 20.0,
            fps = 120,
            direction = RunningDirection.RightToLeft,
        )
        val title = siteCardTitle(template)
        assertEquals("极限速度 · 10m", title)
        assertFalse(title.contains("助跑"))
        assertFalse(title.contains("减速"))
        assertFalse(title.contains("fps"))

        val lines = siteDetailLines(template)
        assertTrue(lines.joinToString("\n").contains("助跑30m"))
        assertTrue(lines.joinToString("\n").contains("减速20m"))
        assertTrue(lines.joinToString("\n").contains("120fps"))
        assertTrue(lines.joinToString("\n").contains("右→左"))
    }
}
