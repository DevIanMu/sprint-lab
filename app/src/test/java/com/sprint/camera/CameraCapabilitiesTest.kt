package com.sprint.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraCapabilitiesTest {
    @Test
    fun `high speed label uses advertised size and frame rate`() {
        val mode = HighSpeedMode(VideoSize(1280, 720), FpsRange(120, 120))

        assertEquals("1280×720 @ 120 fps", mode.label)
    }

    @Test
    fun `zero lower fps from HAL does not invalidate diagnostic range`() {
        val range = FpsRange(0, 60)

        assertEquals(0, range.min)
        assertEquals(60, range.max)
    }

    @Test
    fun `capability summary keeps normal and high speed modes separate`() {
        val capability = CameraCapability(
            id = "0",
            displayName = "后置镜头 0",
            focalLengthsMm = listOf(6.2f),
            sizes = listOf(VideoSize(1920, 1080)),
            normalFps = listOf(FpsRange(30, 60)),
            highSpeed = listOf(HighSpeedMode(VideoSize(1280, 720), FpsRange(120, 120))),
        )

        assertEquals(1, capability.normalFps.size)
        assertEquals(1, capability.highSpeed.size)
        assertEquals("0", capability.id)
    }
}
