package com.sprint.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptureRequestPolicyTest {
    @Test
    fun `normal session preview and record both use locked config fps`() {
        assertEquals(60, normalSessionRequestFps(configuredFps = 60))
        assertEquals(30, normalSessionRequestFps(configuredFps = 30))
        assertEquals(15, normalSessionRequestFps(configuredFps = 15))
    }

    @Test
    fun `60 fps normal session uses record template for preview`() {
        assertEquals(CaptureSessionMode.NORMAL, captureSessionMode(configuredFps = 60))
        assertEquals(PreviewRequestTemplate.RECORD, previewRequestTemplate(configuredFps = 60))
    }

    @Test
    fun `30 fps normal session keeps preview template`() {
        assertEquals(CaptureSessionMode.NORMAL, captureSessionMode(configuredFps = 30))
        assertEquals(PreviewRequestTemplate.PREVIEW, previewRequestTemplate(configuredFps = 30))
    }

    @Test
    fun `120 fps keeps constrained high speed session and preview template`() {
        assertEquals(CaptureSessionMode.CONSTRAINED_HIGH_SPEED, captureSessionMode(configuredFps = 120))
        assertEquals(PreviewRequestTemplate.PREVIEW, previewRequestTemplate(configuredFps = 120))
    }

    @Test
    fun `sensor fps uses the mean adjacent timestamp interval`() {
        val fps = sensorFpsFromIntervals(
            totalIntervalNs = 59L * 16_666_667L,
            intervalCount = 59,
        )

        assertEquals(60.0, fps!!, 0.001)
    }

    @Test
    fun `sensor fps is unavailable without positive intervals`() {
        assertNull(sensorFpsFromIntervals(totalIntervalNs = 0L, intervalCount = 0))
        assertNull(sensorFpsFromIntervals(totalIntervalNs = -1L, intervalCount = 60))
    }
}
