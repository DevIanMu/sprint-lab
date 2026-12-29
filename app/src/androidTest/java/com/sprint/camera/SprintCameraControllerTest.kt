package com.sprint.camera

import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraManager
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SprintCameraControllerTest {

    @Test
    fun closeIsIdempotentAndDoesNotRequireCamera() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cameraManager = context.getSystemService(CameraManager::class.java)
            ?: throw IllegalStateException("CameraManager unavailable")
        val controller = SprintCameraController(cameraManager, emptyList())

        controller.close()
        controller.close()

        assertTrue(controller.isClosed)
    }

    @Test
    fun prepareRejectsUnknownCameraBeforeTouchingHardware() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cameraManager = context.getSystemService(CameraManager::class.java)
            ?: throw IllegalStateException("CameraManager unavailable")
        val controller = SprintCameraController(cameraManager, emptyList())
        val output = File(context.cacheDir, "reject-test.mp4")

        try {
            runBlocking {
                controller.prepare(
                    CaptureConfig("no-such-camera", VideoSize(640, 480), 30, stabilization = false),
                    previewSurface(640, 480),
                    output,
                )
            }
            fail("Expected IllegalArgumentException for unknown cameraId")
        } catch (expected: IllegalArgumentException) {
            // Expected.
        } finally {
            controller.close()
        }
    }

    @Test
    fun startAndStopRecordingRequirePreparedAndRecordingStates() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cameraManager = context.getSystemService(CameraManager::class.java)
            ?: throw IllegalStateException("CameraManager unavailable")
        val controller = SprintCameraController(cameraManager, emptyList())

        try {
            assertThrowsIllegalState { controller.startRecording() }
            assertThrowsIllegalState { controller.stopRecording() }
        } finally {
            controller.close()
        }
    }

    @Test
    fun recordsNonEmptyVideoWithNormalSession() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val capabilities = Camera2Probe(context).probe()
        val back = capabilities.firstOrNull { it.displayName.startsWith("后置") && it.sizes.isNotEmpty() }
        assumeTrue("Device has no back camera with video sizes", back != null)
        val camera = back!!
        val fixedFps = camera.normalFps.filter { it.min == it.max }.map { it.max }
        assumeTrue("Back camera has a fixed AE range", fixedFps.isNotEmpty())
        val fps = fixedFps.last().coerceAtMost(60)
        val size = camera.sizes.first()
        assumeTrue("Back camera supports <=60fps", fps > 0)

        val output = File(context.cacheDir, "controller-normal-${System.currentTimeMillis()}.mp4")
        val controller = SprintCameraController(context)
        try {
            val preview = previewSurface(size.width, size.height)
            runBlocking {
                controller.prepare(
                    CaptureConfig(camera.id, size, fps, stabilization = false),
                    preview,
                    output,
                )
            }
            controller.startPreview()
            Thread.sleep(300)
            controller.startRecording()
            Thread.sleep(1500)
            val recorded = controller.stopRecording()

            assertEquals(size.width, recorded.width)
            assertEquals(size.height, recorded.height)
            assertEquals(fps, recorded.frameRate)
            assertTrue("Recorded file must be non-empty", recorded.file.isFile && recorded.file.length() > 0)
            recorded.file.delete()
        } finally {
            controller.close()
        }
    }

    @Test
    fun highSpeedPrepareRejectsSizeOutsideEnumeratedModes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val capabilities = Camera2Probe(context).probe()
        val back = capabilities.firstOrNull { it.displayName.startsWith("后置") }
        assumeTrue("Device has no back camera", back != null)
        val camera = back!!
        assumeTrue("Device has high-speed modes", camera.highSpeed.isNotEmpty())
        val mode = camera.highSpeed.first()
        val unsupported = VideoSize(mode.size.width - 16, mode.size.height - 16)

        val controller = SprintCameraController(context)
        val output = File(context.cacheDir, "high-speed-reject.mp4")
        try {
            runBlocking {
                controller.prepare(
                    CaptureConfig(camera.id, unsupported, mode.range.max, stabilization = false),
                    previewSurface(unsupported.width, unsupported.height),
                    output,
                )
            }
            fail("Expected IllegalArgumentException for unsupported high-speed size")
        } catch (expected: IllegalArgumentException) {
            // Expected.
        } finally {
            controller.close()
        }
    }

    private fun previewSurface(width: Int, height: Int): Surface {
        val surfaceTexture = SurfaceTexture(0)
        surfaceTexture.setDefaultBufferSize(width, height)
        return Surface(surfaceTexture)
    }

    private fun assertThrowsIllegalState(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalStateException")
        } catch (expected: IllegalStateException) {
            // Expected.
        }
    }
}
