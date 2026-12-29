package com.sprint.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaRecorderEncodingParametersTest {
    @Test
    fun `recorder encoding preserves configured size fps and derived bitrate`() {
        val parameters = mediaRecorderEncodingParameters(
            CaptureConfig(
                cameraId = "0",
                size = VideoSize(1920, 1080),
                fps = 60,
                stabilization = false,
            ),
        )

        assertEquals(1920, parameters.width)
        assertEquals(1080, parameters.height)
        assertEquals(60, parameters.frameRate)
        assertEquals(24_883_200, parameters.bitRate)
    }

    @Test
    fun `recorder bitrate has an eight megabit floor`() {
        val parameters = mediaRecorderEncodingParameters(
            CaptureConfig(
                cameraId = "0",
                size = VideoSize(640, 480),
                fps = 30,
                stabilization = false,
            ),
        )

        assertEquals(8_000_000, parameters.bitRate)
    }
}
