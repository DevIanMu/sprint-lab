package com.sprint.camera

import android.os.Handler
import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SprintCameraControllerStateTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val capability = CameraCapability(
        id = "0",
        displayName = "后置镜头 0",
        focalLengthsMm = listOf(4.2f),
        sizes = listOf(VideoSize(1280, 720)),
        normalFps = listOf(FpsRange(30, 30)),
        highSpeed = emptyList(),
    )

    private fun newController(
        recorder: FakeRecorder = FakeRecorder(),
        channel: FakeChannel = FakeChannel(),
        channelFactory: FakeChannelFactory = FakeChannelFactory(channel),
    ): Triple<SprintCameraController, FakeRecorder, FakeChannelFactory> {
        val controller = SprintCameraController(
            cameraManager = null,
            capabilities = listOf(capability),
            recorderFactory = { recorder },
            channelFactory = channelFactory,
        )
        return Triple(controller, recorder, channelFactory)
    }

    private fun config(output: File) = CaptureConfig("0", VideoSize(1280, 720), 30, stabilization = false)

    @Suppress("UNCHECKED_CAST")
    private fun <T> uncheckedNull(): T = null as T

    private suspend fun SprintCameraController.prepareWith(output: File) {
        prepare(config(output), uncheckedNull(), output)
    }

    @Test
    fun `close is idempotent without camera hardware`() {
        val (controller) = newController()

        controller.close()
        controller.close()

        assertTrue(controller.isClosed)
    }

    @Test
    fun `prepare with unknown camera rolls back to idle`() {
        val (controller) = newController()
        val output = tempFolder.newFile("unknown.mp4")
        val badConfig = CaptureConfig("no-such-camera", VideoSize(640, 480), 30, stabilization = false)

        try {
            runBlocking { controller.prepare(badConfig, uncheckedNull(), output) }
            fail("Expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("Unknown cameraId"))
        }

        // Rollback means a second attempt fails the same way, not with a stuck PREPARING state.
        try {
            runBlocking { controller.prepare(badConfig, uncheckedNull(), output) }
            fail("Expected IllegalArgumentException on retry")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("Unknown cameraId"))
        } finally {
            controller.close()
        }
    }

    @Test
    fun `prepare failure in session factory rolls back and retry succeeds`() {
        val (controller, _, factory) = newController(channelFactory = FakeChannelFactory(FakeChannel(), failTimes = 1))
        val output = tempFolder.newFile("retry.mp4")

        try {
            runBlocking { controller.prepareWith(output) }
            fail("Expected session open to fail once")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("session"))
        }

        runBlocking { controller.prepareWith(output) }
        controller.startRecording()
        val recorded = controller.stopRecording()
        assertTrue(recorded.file.length() > 0)
        controller.close()
    }

    @Test
    fun `stop failure keeps diagnostic file and releases resources`() {
        val (controller, recorder, factory) = newController()
        recorder.stopThrows = true
        val output = tempFolder.newFile("stop-fails.mp4")

        runBlocking { controller.prepareWith(output) }
        controller.startRecording()
        assertTrue("Recording should have produced bytes", output.length() > 0)
        try {
            controller.stopRecording()
            fail("Expected IllegalStateException from failed stop")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("kept"))
        }

        assertTrue("Diagnostic file must be preserved", output.isFile)
        assertEquals("video-bytes", output.readText())
        assertTrue(recorder.released)
        assertTrue(factory.channel.closed)
        controller.close()
        assertTrue(controller.isClosed)
    }

    @Test
    fun `stop with empty output throws after releasing resources`() {
        val (controller, recorder, factory) = newController()
        recorder.writeOnStart = false
        val output = tempFolder.newFile("empty-output.mp4")

        runBlocking { controller.prepareWith(output) }
        controller.startRecording()
        try {
            controller.stopRecording()
            fail("Expected IllegalStateException for empty output")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("no output bytes"))
        }

        assertTrue(recorder.released)
        assertTrue(factory.channel.closed)
        controller.close()
    }

    @Test
    fun `start failure moves to stopped state with clear error and close still works`() {
        val (controller, recorder, factory) = newController()
        recorder.startThrows = true
        val output = tempFolder.newFile("start-fails.mp4")

        runBlocking { controller.prepareWith(output) }
        try {
            controller.startRecording()
            fail("Expected IllegalStateException from failed start")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("startRecording failed"))
        }

        assertTrue("Channel must be closed after failed start", factory.channel.closed)
        assertTrue(recorder.released)
        try {
            controller.stopRecording()
            fail("stopRecording must reject after failed start")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("requires recording state"))
        }
        controller.close()
        controller.close()
        assertTrue(controller.isClosed)
    }

    @Test
    fun `start failure from channel exception after recorder started cleans up and stops`() {
        val channel = FakeChannel()
        channel.startFailure = Exception("camera access boom")
        val (controller, recorder, factory) = newController(channelFactory = FakeChannelFactory(channel))
        val output = tempFolder.newFile("start-channel-fails.mp4")

        runBlocking { controller.prepareWith(output) }
        try {
            controller.startRecording()
            fail("Expected IllegalStateException from failed start")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("startRecording failed"))
        }

        assertTrue("Recorder that already started must be stopped and released", recorder.stopCalled)
        assertTrue(recorder.released)
        assertTrue("Channel must be closed after failed start", factory.channel.closed)
        try {
            controller.stopRecording()
            fail("stopRecording must reject after failed start")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("requires recording state, was STOPPED"))
        }
        controller.close()
        assertTrue(controller.isClosed)
    }

    @Test
    fun `close during blocked prepare returns immediately and prepare cleans up after unblock`() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val entered = java.util.concurrent.CountDownLatch(1)
        val factory = FakeChannelFactory(FakeChannel(), entered = entered, gate = gate)
        val (controller, recorder, _) = newController(channelFactory = factory)
        val output = tempFolder.newFile("blocked-prepare.mp4")

        var prepareError: Throwable? = null
        val prepareThread = Thread {
            try {
                runBlocking { controller.prepareWith(output) }
            } catch (throwable: Throwable) {
                prepareError = throwable
            }
        }.apply { start() }

        assertTrue("prepare did not reach session open", entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
        val closeReturned = java.util.concurrent.CountDownLatch(1)
        val closerThread = Thread {
            controller.close()
            closeReturned.countDown()
        }.apply { start() }

        // close must not wait for the suspended prepare.
        assertTrue(
            "close must return while prepare is still blocked",
            closeReturned.await(2, java.util.concurrent.TimeUnit.SECONDS),
        )

        gate.countDown()
        prepareThread.join(5000)
        closerThread.join(5000)

        assertFalse("prepare must finish once unblocked", prepareThread.isAlive)
        assertFalse("close must finish", closerThread.isAlive)
        assertTrue(controller.isClosed)
        assertTrue("Pending recorder must be released by prepare cleanup", recorder.released)
        val error = prepareError
        assertTrue(
            "prepare must fail because controller closed, was $error",
            error is IllegalStateException && error.message!!.contains("closed during prepare"),
        )
    }

    @Test
    fun `prepare and close on a shared single thread do not deadlock`() {
        val dispatcher = kotlinx.coroutines.newSingleThreadContext("controller-test")
        val scope = kotlinx.coroutines.CoroutineScope(dispatcher)
        try {
            val entered = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.atomic.AtomicBoolean(false)
            val factory = FakeChannelFactory(
                FakeChannel(),
                entered = entered,
                suspendUntilReleased = release,
            )
            val (controller, recorder) = newController(channelFactory = factory)
            val output = tempFolder.newFile("single-thread.mp4")

            val prepareDeferred = scope.async {
                try {
                    controller.prepareWith(output)
                    null
                } catch (throwable: Throwable) {
                    throwable
                }
            }
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))

            // close runs on the same single thread that the suspended prepare occupies; a
            // blocking close would deadlock here and time out.
            val closeDeferred = scope.async { controller.close() }
            val closed = kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(5_000) { closeDeferred.await() }
            }
            assertTrue("close deadlocked on the shared single thread", closed != null)

            release.set(true)
            val error = kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(5_000) { prepareDeferred.await() }
            }
            assertTrue("prepare did not finish after release", error != null)
            assertTrue(
                "prepare must fail because controller closed, was $error",
                error is IllegalStateException && error.message!!.contains("closed during prepare"),
            )
            assertTrue(recorder.released)
            assertTrue(controller.isClosed)
        } finally {
            scope.cancel()
            dispatcher.close()
        }
    }

    @Test
    fun `preview repeats before recording and switches exclusively to recording targets`() {
        val (controller, recorder, factory) = newController()
        val output = tempFolder.newFile("preview-lifecycle.mp4")

        runBlocking { controller.prepareWith(output) }
        controller.startPreview()
        controller.startPreview()

        assertEquals(1, factory.channel.previewStartCount)
        assertEquals(0, factory.channel.recordingStartCount)
        assertFalse(recorder.started)
        assertTrue(factory.channel.previewRepeating)

        controller.startRecording()

        assertEquals(1, factory.channel.recordingStartCount)
        assertFalse(factory.channel.previewRepeating)
        assertTrue(factory.channel.recordingRepeating)
        assertEquals(1, factory.channel.concurrentRepeatingPeak)

        controller.stopRecording()
        assertFalse(factory.channel.recordingRepeating)
        controller.close()
    }

    @Test
    fun `close stops an active preview before releasing the channel`() {
        val (controller, _, factory) = newController()
        val output = tempFolder.newFile("preview-close.mp4")

        runBlocking { controller.prepareWith(output) }
        controller.startPreview()
        controller.close()

        assertEquals(1, factory.channel.stopRepeatingCount)
        assertTrue(factory.channel.closed)
    }

    @Test
    fun `close during blocked preview update defers handler quit and cleans both channels`() {
        val first = FakeChannel()
        val second = FakeChannel()
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val factory = BlockingUpdateFactory(first, second, entered, release)
        val recorder = FakeRecorder()
        val controller = SprintCameraController(
            cameraManager = null,
            capabilities = listOf(capability),
            recorderFactory = { recorder },
            channelFactory = factory,
        )
        val output = tempFolder.newFile("close-during-preview-update.mp4")
        runBlocking { controller.prepareWith(output) }

        var updateError: Throwable? = null
        val updateThread = Thread {
            try {
                runBlocking { controller.updatePreview(uncheckedNull()) }
            } catch (throwable: Throwable) {
                updateError = throwable
            }
        }.apply { start() }
        assertTrue("updatePreview did not reach second session open", entered.await(5, java.util.concurrent.TimeUnit.SECONDS))

        val closeReturned = java.util.concurrent.CountDownLatch(1)
        val closeThread = Thread {
            controller.close()
            closeReturned.countDown()
        }.apply { start() }

        assertTrue("close deadlocked during preview update", closeReturned.await(2, java.util.concurrent.TimeUnit.SECONDS))
        assertFalse("handler quit must wait for updatePreview cleanup", handlerQuit(controller))
        release.countDown()
        updateThread.join(5000)
        closeThread.join(5000)

        assertFalse(updateThread.isAlive)
        assertTrue(controller.isClosed)
        assertTrue(handlerQuit(controller))
        assertTrue(first.closed)
        assertTrue("pending second channel must be closed", second.closed)
        assertTrue(recorder.released)
        assertTrue(updateError is IllegalStateException)
    }

    private fun handlerQuit(controller: SprintCameraController): Boolean =
        SprintCameraController::class.java.getDeclaredField("handlerQuit").run {
            isAccessible = true
            getBoolean(controller)
        }

    @Test
    fun `happy path records and returns metadata`() {
        val (controller, _, factory) = newController()
        val output = tempFolder.newFile("happy.mp4")

        runBlocking { controller.prepareWith(output) }
        controller.startRecording()

        assertTrue(factory.channel.repeatingStarted)

        val recorded = controller.stopRecording()
        assertEquals(1280, recorded.width)
        assertEquals(720, recorded.height)
        assertEquals(30, recorded.frameRate)
        assertEquals(output.absoluteFile, recorded.file)
        assertTrue(recorded.file.length() > 0)
        assertFalse(controller.isClosed)
        controller.close()
    }

    private class FakeRecorder : SprintRecorder {
        var startThrows = false
        var stopThrows = false
        var writeOnStart = true
        var released = false
        var stopCalled = false
        lateinit var output: File

        override val surface: Surface? = null

        override fun configure(config: CaptureConfig, output: File) {
            this.output = output
        }

        var started = false

        override fun start() {
            if (startThrows) throw RuntimeException("start boom")
            started = true
            if (writeOnStart) output.writeText("video-bytes")
        }

        override fun stop() {
            stopCalled = true
            if (stopThrows) throw RuntimeException("stop boom")
        }

        override fun reset() = Unit

        override fun release() {
            released = true
        }
    }

    private class FakeChannel : CaptureChannel {
        var closed = false
        var repeatingStarted = false
        var previewRepeating = false
        var recordingRepeating = false
        var previewStartCount = 0
        var recordingStartCount = 0
        var stopRepeatingCount = 0
        var concurrentRepeatingPeak = 0
        var startFailure: Exception? = null

        override fun startPreviewRepeating(handlerProvider: () -> Handler) {
            previewStartCount++
            previewRepeating = true
            updateConcurrentPeak()
        }

        override fun startRepeating(handlerProvider: () -> Handler) {
            startFailure?.let { throw it }
            repeatingStarted = true
            recordingStartCount++
            recordingRepeating = true
            updateConcurrentPeak()
        }

        override fun stopRepeating() {
            stopRepeatingCount++
            previewRepeating = false
            recordingRepeating = false
        }

        override fun close() {
            closed = true
        }

        private fun updateConcurrentPeak() {
            val active = listOf(previewRepeating, recordingRepeating).count { it }
            concurrentRepeatingPeak = maxOf(concurrentRepeatingPeak, active)
        }
    }

    private class BlockingUpdateFactory(
        private val first: FakeChannel,
        private val second: FakeChannel,
        private val entered: java.util.concurrent.CountDownLatch,
        private val release: java.util.concurrent.CountDownLatch,
    ) : CaptureChannelFactory {
        private var opens = 0

        override suspend fun open(
            config: CaptureConfig,
            capability: CameraCapability,
            cameraManager: android.hardware.camera2.CameraManager?,
            preview: Surface?,
            recorderSurface: Surface?,
            handlerProvider: () -> Handler,
        ): CaptureChannel {
            opens++
            if (opens == 1) return first
            entered.countDown()
            release.await()
            return second
        }
    }

    private class FakeChannelFactory(
        val channel: FakeChannel,
        var failTimes: Int = 0,
        private val entered: java.util.concurrent.CountDownLatch? = null,
        private val gate: java.util.concurrent.CountDownLatch? = null,
        private val suspendUntilReleased: java.util.concurrent.atomic.AtomicBoolean? = null,
    ) : CaptureChannelFactory {
        var openCount = 0

        override suspend fun open(
            config: CaptureConfig,
            capability: CameraCapability,
            cameraManager: android.hardware.camera2.CameraManager?,
            preview: Surface?,
            recorderSurface: Surface?,
            handlerProvider: () -> Handler,
        ): CaptureChannel {
            openCount++
            entered?.countDown()
            // Suspends (instead of blocking the thread) so a single-threaded caller can
            // interleave close() while this open is still pending.
            suspendUntilReleased?.let { flag -> while (!flag.get()) kotlinx.coroutines.delay(10) }
            gate?.await()
            if (openCount <= failTimes) throw IllegalStateException("session configure failed (test)")
            return channel
        }
    }
}
