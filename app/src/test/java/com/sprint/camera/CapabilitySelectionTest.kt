package com.sprint.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class CapabilitySelectionTest {

    private val capability = CameraCapability(
        id = "0",
        displayName = "后置镜头 0",
        focalLengthsMm = listOf(4.2f),
        sizes = listOf(VideoSize(1920, 1080), VideoSize(1280, 720)),
        normalFps = listOf(FpsRange(15, 30), FpsRange(30, 30), FpsRange(24, 60)),
        highSpeed = listOf(
            HighSpeedMode(VideoSize(1280, 720), FpsRange(120, 120)),
            HighSpeedMode(VideoSize(1280, 720), FpsRange(240, 240)),
            HighSpeedMode(VideoSize(1920, 1080), FpsRange(120, 120)),
        ),
    )

    @Test
    fun `fps at or above threshold is high speed`() {
        assertEquals(false, isHighSpeedCapture(60))
        assertEquals(true, isHighSpeedCapture(120))
        assertEquals(true, isHighSpeedCapture(240))
    }

    @Test
    fun `selectTargetFpsRange requires a fixed min equals max equals fps range`() {
        assertEquals(FpsRange(30, 30), capability.selectTargetFpsRange(30))
        assertThrowsIllegalArgument { capability.selectTargetFpsRange(45) }
    }

    @Test
    fun `variable fps ranges are rejected because they cannot guarantee the requested fps`() {
        val variableOnly = capability.copy(
            normalFps = listOf(FpsRange(24, 60)),
            highSpeed = listOf(HighSpeedMode(VideoSize(1280, 720), FpsRange(120, 240))),
        )

        assertThrowsIllegalArgument { variableOnly.selectTargetFpsRange(30) }
        assertThrowsIllegalArgument { variableOnly.selectTargetFpsRange(60) }
        assertThrowsIllegalArgument { variableOnly.selectHighSpeedMode(VideoSize(1280, 720), 120) }
        assertThrowsIllegalArgument { variableOnly.selectHighSpeedMode(VideoSize(1280, 720), 180) }
    }

    @Test
    fun `selectTargetFpsRange rejects unsupported and high speed fps`() {
        assertThrowsIllegalArgument { capability.selectTargetFpsRange(90) }
        assertThrowsIllegalArgument { capability.selectTargetFpsRange(120) }
        assertThrowsIllegalArgument { capability.selectTargetFpsRange(0) }
    }

    @Test
    fun `selectHighSpeedMode matches size and fps`() {
        assertEquals(
            HighSpeedMode(VideoSize(1280, 720), FpsRange(240, 240)),
            capability.selectHighSpeedMode(VideoSize(1280, 720), 240),
        )
        assertEquals(
            HighSpeedMode(VideoSize(1920, 1080), FpsRange(120, 120)),
            capability.selectHighSpeedMode(VideoSize(1920, 1080), 120),
        )
    }

    @Test
    fun `selectHighSpeedMode requires fixed min equals max equals fps and ignores variable modes`() {
        val withVariable = capability.copy(
            highSpeed = capability.highSpeed + HighSpeedMode(VideoSize(1920, 1080), FpsRange(120, 240)),
        )

        assertEquals(
            HighSpeedMode(VideoSize(1920, 1080), FpsRange(120, 120)),
            withVariable.selectHighSpeedMode(VideoSize(1920, 1080), 120),
        )
        assertThrowsIllegalArgument { withVariable.selectHighSpeedMode(VideoSize(1920, 1080), 180) }
    }

    @Test
    fun `selectHighSpeedMode rejects non high speed fps unknown size and unsupported combo`() {
        assertThrowsIllegalArgument { capability.selectHighSpeedMode(VideoSize(1280, 720), 60) }
        assertThrowsIllegalArgument { capability.selectHighSpeedMode(VideoSize(640, 480), 120) }
        assertThrowsIllegalArgument { capability.selectHighSpeedMode(VideoSize(1920, 1080), 240) }
    }

    @Test
    fun `fps between 60 and 120 stays on a normal session`() {
        val flexible = capability.copy(normalFps = listOf(FpsRange(30, 30), FpsRange(30, 90)))

        assertEquals(false, isHighSpeedCapture(90))
        assertThrowsIllegalArgument { flexible.selectTargetFpsRange(90) }
        assertThrowsIllegalArgument { flexible.selectHighSpeedMode(VideoSize(1280, 720), 90) }
        assertThrowsIllegalArgument { capability.selectTargetFpsRange(90) }
    }

    @Test
    fun `capture config and recorded video carry expected values`() {
        val config = CaptureConfig("0", VideoSize(1280, 720), 120, stabilization = false)
        assertEquals("0", config.cameraId)
        assertEquals(120, config.fps)
        assertEquals(false, config.stabilization)

        val file = java.io.File("clip.mp4")
        val recorded = RecordedVideo(file, 1280, 720, 120)
        assertEquals(1280, recorded.width)
        assertEquals(720, recorded.height)
        assertEquals(120, recorded.frameRate)
        assertEquals(file, recorded.file)
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            // Expected.
        }
    }
}
