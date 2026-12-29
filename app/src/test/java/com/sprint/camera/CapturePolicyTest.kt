package com.sprint.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturePolicyTest {
    private val capability = CameraCapability(
        id = "0",
        displayName = "后置镜头 0",
        focalLengthsMm = listOf(6.0f),
        sizes = listOf(VideoSize(1920, 1080), VideoSize(1280, 720)),
        normalFps = listOf(FpsRange(30, 30), FpsRange(60, 60)),
        highSpeed = emptyList(),
    )

    @Test
    fun `exact fixed fps is not degraded`() {
        val result = resolveCaptureConfig(capability, requestedFps = 60)
        assertNotNull(result.config)
        assertEquals(60, result.config!!.fps)
        assertFalse(result.degraded)
    }

    @Test
    fun `unavailable high speed fps degrades to fixed normal fps and explains result`() {
        val result = resolveCaptureConfig(capability, requestedFps = 120)
        assertNotNull(result.config)
        assertEquals(60, result.config!!.fps)
        assertTrue(result.degraded)
        assertNotNull(result.message)
        assertTrue(result.message!!.contains("120"))
        assertTrue(result.message!!.contains("60"))
    }

    @Test
    fun `high speed mode used when exact fixed range exists`() {
        val hs = capability.copy(
            highSpeed = listOf(
                HighSpeedMode(VideoSize(1920, 1080), FpsRange(120, 120)),
            ),
        )
        val result = resolveCaptureConfig(hs, requestedFps = 120)
        assertEquals(120, result.config!!.fps)
        assertFalse(result.degraded)
    }

    @Test
    fun `storage check flags insufficient space with cleanup message`() {
        val small = VideoSize(1920, 1080)
        val low = assessStorage(
            availableBytes = 50L * 1024 * 1024,
            size = small,
            fps = 60,
            windowSeconds = 60,
        )
        assertFalse(low.isSufficient)
        assertTrue(low.message!!.contains("清理"))

        val plenty = assessStorage(
            availableBytes = 5L * 1024 * 1024 * 1024,
            size = small,
            fps = 60,
            windowSeconds = 60,
        )
        assertTrue(plenty.isSufficient)
    }
}
