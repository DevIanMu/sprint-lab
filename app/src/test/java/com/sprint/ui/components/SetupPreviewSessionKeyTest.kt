package com.sprint.ui.components

import com.sprint.camera.CaptureConfig
import com.sprint.camera.VideoSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SetupPreviewSessionKeyTest {
    private val config = CaptureConfig(
        cameraId = "0",
        size = VideoSize(1920, 1080),
        fps = 60,
        stabilization = false,
    )

    @Test
    fun `unchanged config and surface identity reuse the camera session`() {
        assertEquals(
            setupPreviewSessionKey(config, surfaceIdentity = 42),
            setupPreviewSessionKey(config, surfaceIdentity = 42),
        )
    }

    @Test
    fun `config or surface replacement requires a new camera session`() {
        val original = setupPreviewSessionKey(config, surfaceIdentity = 42)

        assertNotEquals(original, setupPreviewSessionKey(config.copy(fps = 30), surfaceIdentity = 42))
        assertNotEquals(original, setupPreviewSessionKey(config, surfaceIdentity = 43))
    }
}
