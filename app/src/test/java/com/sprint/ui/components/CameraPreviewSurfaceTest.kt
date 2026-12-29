package com.sprint.ui.components

import com.sprint.camera.CaptureConfig
import com.sprint.camera.VideoSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraPreviewSurfaceTest {
    private val size = VideoSize(1920, 1080)

    @Test
    fun `configured fps uses capture sized preview buffer`() {
        assertEquals(size, previewBufferSize(config(fps = 60)))
        assertEquals(size, previewBufferSize(config(fps = 120)))
        assertEquals(size, previewBufferSize(config(fps = 240)))
        assertNull(previewBufferSize(null))
    }

    private fun config(fps: Int) = CaptureConfig(
        cameraId = "0",
        size = size,
        fps = fps,
        stabilization = false,
    )
}
