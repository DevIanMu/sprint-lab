package com.sprint.ui.capture

import com.sprint.camera.RecordedVideo
import com.sprint.core.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureViewModelTest {
    private class FakeListener : CaptureSessionListener {
        var startCalls = 0
        val stopReasons = mutableListOf<CaptureFinishReason>()
        var startResult = true

        override fun onRecordingStartRequested(): Boolean {
            startCalls++
            return startResult
        }

        override fun onRecordingStopRequested(reason: CaptureFinishReason) {
            stopReasons += reason
        }
    }

    private class FakeDraftSaver : CaptureDraftSaver {
        val reasons = mutableListOf<CaptureFinishReason>()

        override suspend fun save(video: RecordedVideo, reason: CaptureFinishReason): SavedCaptureDraft {
            reasons += reason
            return SavedCaptureDraft("draft-1", video.file.absolutePath, "INCOMPLETE")
        }
    }

    @Test
    fun `countdown reaches zero starts recording once and voice prompts cover last 10 seconds`() {
        val listener = FakeListener()
        val vm = CaptureViewModel(prepSeconds = 12, windowSeconds = 20, listener = listener)

        repeat(2) { vm.tick() }
        assertEquals(SessionState.Preparing(10), vm.sessionState.value)
        assertEquals("10", vm.uiState.value.voiceCue)
        assertTrue(vm.uiState.value.voicePromptStatus.contains("10"))

        vm.tick()
        assertEquals(SessionState.Preparing(9), vm.sessionState.value)
        assertEquals("9", vm.uiState.value.voiceCue)

        repeat(9) { vm.tick() }
        assertEquals(SessionState.Recording, vm.sessionState.value)
        assertEquals(1, listener.startCalls)
        assertEquals(20, vm.uiState.value.windowRemainingSeconds)
        assertEquals(0, vm.uiState.value.elapsedRecordingSeconds)
        assertNotNull(vm.uiState.value.voiceCue)
    }

    @Test
    fun `person crossing never stops recording and updates notice`() {
        val listener = FakeListener()
        val vm = CaptureViewModel(prepSeconds = 5, windowSeconds = 30, listener = listener)
        repeat(5) { vm.tick() }
        assertEquals(SessionState.Recording, vm.sessionState.value)

        vm.tick()
        vm.tick()
        assertEquals(28, vm.uiState.value.windowRemainingSeconds)

        assertTrue(vm.onPersonCrossed())
        assertTrue(vm.onPersonCrossed())
        assertEquals(SessionState.Recording, vm.sessionState.value)
        assertEquals(CapturePhase.Recording, vm.uiState.value.phase)
        assertEquals(0, listener.stopReasons.size)
        assertEquals(28, vm.uiState.value.windowRemainingSeconds)
        assertEquals(2, vm.uiState.value.personCrossingCount)
        assertTrue(vm.uiState.value.statusMessage.contains("继续"))
        assertTrue(vm.uiState.value.statusMessage.contains("不提前"))
    }

    @Test
    fun `person crossed during preparing does not crash or alter countdown`() {
        val vm = CaptureViewModel(prepSeconds = 10, windowSeconds = 30)
        assertFalse(vm.onPersonCrossed())
        assertEquals(SessionState.Preparing(10), vm.sessionState.value)
    }

    @Test
    fun `manual stop transitions once and repeated calls are idempotent`() {
        val listener = FakeListener()
        val vm = CaptureViewModel(prepSeconds = 5, windowSeconds = 30, listener = listener)
        repeat(5) { vm.tick() }

        vm.stopManually()
        vm.stopManually()

        assertEquals(SessionState.ReadyToAnalyze, vm.sessionState.value)
        assertEquals(listOf(CaptureFinishReason.ManualStop), listener.stopReasons)
        assertEquals(CapturePhase.ReadyToAnalyze, vm.uiState.value.phase)
        assertEquals(CaptureFinishReason.ManualStop, vm.uiState.value.lastFinishReason)
    }

    @Test
    fun `window timeout finishes recording and marks timeout reason`() {
        val listener = FakeListener()
        val vm = CaptureViewModel(prepSeconds = 5, windowSeconds = 12, listener = listener)
        repeat(5) { vm.tick() }

        repeat(11) { vm.tick() }
        assertEquals(1, vm.uiState.value.windowRemainingSeconds)
        assertEquals(SessionState.Recording, vm.sessionState.value)

        vm.tick()
        assertEquals(SessionState.ReadyToAnalyze, vm.sessionState.value)
        assertEquals(listOf(CaptureFinishReason.WindowTimeout), listener.stopReasons)
        assertTrue(vm.uiState.value.statusMessage.contains("未完成草稿"))
    }

    @Test
    fun `denied permission or low storage blocks recording start with explicit state`() {
        val deniedListener = FakeListener()
        val denied = CaptureViewModel(
            prepSeconds = 5,
            windowSeconds = 30,
            listener = deniedListener,
            initialPermission = CameraPermissionState.Denied,
        )
        repeat(5) { denied.tick() }
        assertEquals(0, deniedListener.startCalls)
        assertEquals(CapturePhase.Blocked, denied.uiState.value.phase)
        assertEquals(CameraPermissionState.Denied, denied.uiState.value.cameraPermission)
        assertTrue(denied.uiState.value.statusMessage.contains("权限"))

        val storageListener = FakeListener()
        val lowStorage = CaptureViewModel(
            prepSeconds = 5,
            windowSeconds = 30,
            listener = storageListener,
            initialStorageSufficient = false,
            initialStorageMessage = "可用存储不足，请先清理旧视频",
        )
        repeat(5) { lowStorage.tick() }
        assertEquals(0, storageListener.startCalls)
        assertEquals(CapturePhase.Blocked, lowStorage.uiState.value.phase)
        assertFalse(lowStorage.uiState.value.storageSufficient)
    }

    @Test
    fun `countdown without recording backend is blocked instead of showing recording`() {
        val vm = CaptureViewModel(prepSeconds = 5, windowSeconds = 30)

        repeat(5) { vm.tick() }

        assertEquals(CapturePhase.Blocked, vm.uiState.value.phase)
        assertTrue(vm.uiState.value.statusMessage.contains("后端"))
        assertFalse(vm.uiState.value.statusMessage.contains("录像中"))
    }

    @Test
    fun `explicit test preview mode can run without recording backend`() {
        val vm = CaptureViewModel(prepSeconds = 5, windowSeconds = 30, testPreviewMode = true)

        repeat(5) { vm.tick() }

        assertEquals(CapturePhase.Recording, vm.uiState.value.phase)
        assertEquals(SessionState.Recording, vm.sessionState.value)
    }

    @Test
    fun `listener reattachment retains recording session and elapsed state`() {
        val firstListener = FakeListener()
        val vm = CaptureViewModel(prepSeconds = 5, windowSeconds = 30, listener = firstListener)
        repeat(5) { vm.tick() }
        repeat(3) { vm.tick() }

        vm.attachListener(null)
        vm.attachListener(FakeListener())
        vm.tick()

        assertEquals(SessionState.Recording, vm.sessionState.value)
        assertEquals(4, vm.uiState.value.elapsedRecordingSeconds)
        assertEquals(26, vm.uiState.value.windowRemainingSeconds)
        assertEquals(1, firstListener.startCalls)
    }

    @Test
    fun `configuration detach continues recording but real exit interrupts it`() {
        val listener = FakeListener()
        val vm = CaptureViewModel(prepSeconds = 5, windowSeconds = 30, listener = listener)
        repeat(5) { vm.tick() }

        vm.attachListener(null)
        vm.attachListener(listener)
        vm.tick()

        assertEquals(SessionState.Recording, vm.sessionState.value)
        assertTrue(listener.stopReasons.isEmpty())

        vm.closeBridgeOnExit()

        assertEquals(listOf(CaptureFinishReason.Interrupted), listener.stopReasons)
    }

    @Test
    fun `destroying active recording saves one interrupted draft`() {
        val listener = FakeListener()
        val saver = FakeDraftSaver()
        val vm = CaptureViewModel(
            prepSeconds = 5,
            windowSeconds = 30,
            listener = listener,
            draftSaver = saver,
            persistenceScope = CoroutineScope(Dispatchers.Unconfined),
        )
        repeat(5) { vm.tick() }
        val output = File.createTempFile("interrupted-capture", ".mp4").apply {
            writeText("video-bytes")
            deleteOnExit()
        }

        vm.interruptRecording()
        vm.onRecordingStopped(CaptureFinishReason.Interrupted, RecordedVideo(output, 1280, 720, 30), null)
        vm.onRecordingStopped(CaptureFinishReason.Interrupted, RecordedVideo(output, 1280, 720, 30), null)

        assertEquals(listOf(CaptureFinishReason.Interrupted), listener.stopReasons)
        assertEquals(listOf(CaptureFinishReason.Interrupted), saver.reasons)
        assertEquals("draft-1", vm.uiState.value.completion?.draftId)
        assertEquals(CapturePhase.ReadyToAnalyze, vm.uiState.value.phase)
    }

    @Test
    fun `successful draft completion points to finalized video`() {
        val original = File.createTempFile("original-success", ".mp4").apply { writeText("old") }
        val finalized = File.createTempFile("finalized-success", ".mp4").apply { writeText("video") }
        original.delete()
        val vm = CaptureViewModel(
            prepSeconds = 5,
            windowSeconds = 30,
            draftSaver = CaptureDraftSaver { _, _ ->
                SavedCaptureDraft("draft-final", finalized.absolutePath, "INCOMPLETE")
            },
            persistenceScope = CoroutineScope(Dispatchers.Unconfined),
        )

        vm.onRecordingStopped(
            CaptureFinishReason.Interrupted,
            RecordedVideo(original, 1280, 720, 30),
            null,
        )

        assertEquals(finalized.absolutePath, vm.uiState.value.completion?.videoPath)
        assertEquals(finalized.absoluteFile, vm.uiState.value.completion?.video?.file)
        finalized.deleteOnExit()
    }

    @Test
    fun `draft persistence failure exposes finalized recovery location`() {
        val original = File.createTempFile("original", ".mp4").apply { writeText("old") }
        val finalized = File.createTempFile("finalized", ".mp4").apply { writeText("video") }
        original.delete()
        val vm = CaptureViewModel(
            prepSeconds = 5,
            windowSeconds = 30,
            draftSaver = CaptureDraftSaver { _, _ ->
                throw CaptureDraftSaveException("draft-final", finalized.absolutePath, IllegalStateException("Room failed"))
            },
            persistenceScope = CoroutineScope(Dispatchers.Unconfined),
        )

        vm.onRecordingStopped(
            CaptureFinishReason.Interrupted,
            RecordedVideo(original, 1280, 720, 30),
            null,
        )

        assertNull("failed Room write must not look persisted", vm.uiState.value.completion?.draftId)
        assertEquals("draft-final", vm.uiState.value.completion?.recoveryDraftId)
        assertEquals(finalized.absolutePath, vm.uiState.value.completion?.videoPath)
        assertEquals(finalized.absoluteFile, vm.uiState.value.completion?.video?.file)
        original.deleteOnExit()
        finalized.deleteOnExit()
    }

    @Test
    fun `concurrent completion and state updates do not overwrite each other`() {
        val vm = CaptureViewModel(
            prepSeconds = 5,
            windowSeconds = 30,
            listener = FakeListener(),
            draftSaver = FakeDraftSaver(),
            persistenceScope = CoroutineScope(Dispatchers.Unconfined),
        )
        repeat(5) { vm.tick() }
        val output = File.createTempFile("concurrent", ".mp4").apply { writeText("video") }
        val workers = Executors.newFixedThreadPool(6)
        val ready = CountDownLatch(6)
        val start = CountDownLatch(1)
        val done = CountDownLatch(6)
        repeat(4) {
            workers.execute {
                ready.countDown()
                start.await()
                repeat(100) { vm.onPersonCrossed() }
                done.countDown()
            }
        }
        workers.execute {
            ready.countDown()
            start.await()
            repeat(100) { index -> vm.updateStorage(index % 2 == 0, "storage-$index") }
            done.countDown()
        }
        workers.execute {
            ready.countDown()
            start.await()
            vm.onRecordingStopped(
                CaptureFinishReason.Interrupted,
                RecordedVideo(output, 1280, 720, 30),
                null,
            )
            done.countDown()
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS))
        start.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
        workers.shutdownNow()

        assertEquals(400, vm.uiState.value.personCrossingCount)
        assertNotNull(vm.uiState.value.completion)
        assertNotNull(vm.uiState.value.storageMessage)
        output.deleteOnExit()
    }

    @Test
    fun `camera backend failure to start recording surfaces explicit blocked state`() {
        val listener = FakeListener().apply { startResult = false }
        val vm = CaptureViewModel(prepSeconds = 5, windowSeconds = 30, listener = listener)
        repeat(5) { vm.tick() }
        assertEquals(CapturePhase.Blocked, vm.uiState.value.phase)
        assertEquals(1, listener.startCalls)
        assertTrue(vm.uiState.value.statusMessage.contains("录像"))
    }

    @Test
    fun `manual shutter starts countdown without skipping then recording then stops`() {
        val listener = FakeListener()
        val vm = CaptureViewModel(
            prepSeconds = 5,
            windowSeconds = 30,
            listener = listener,
            autoStartCountdown = false,
        )

        assertEquals(CapturePhase.Idle, vm.uiState.value.phase)
        repeat(10) { vm.tick() }
        assertEquals(CapturePhase.Idle, vm.uiState.value.phase)
        assertEquals(5, vm.uiState.value.prepSecondsLeft)

        vm.onShutterClick()
        assertEquals(CapturePhase.Preparing, vm.uiState.value.phase)
        assertEquals(5, vm.uiState.value.prepSecondsLeft)

        vm.onShutterClick()
        assertEquals(CapturePhase.Preparing, vm.uiState.value.phase)
        assertEquals(0, listener.startCalls)

        repeat(5) { vm.tick() }
        assertEquals(CapturePhase.Recording, vm.uiState.value.phase)
        assertEquals(1, listener.startCalls)

        vm.onShutterClick()
        vm.onShutterClick()
        assertEquals(CapturePhase.ReadyToAnalyze, vm.uiState.value.phase)
        assertEquals(listOf(CaptureFinishReason.ManualStop), listener.stopReasons)
    }

    @Test
    fun `manual shutter from idle with denied permission blocks at countdown end`() {
        val listener = FakeListener()
        val vm = CaptureViewModel(
            prepSeconds = 3,
            windowSeconds = 30,
            listener = listener,
            initialPermission = CameraPermissionState.Denied,
            autoStartCountdown = false,
        )

        vm.onShutterClick()
        assertEquals(CapturePhase.Preparing, vm.uiState.value.phase)
        repeat(3) { vm.tick() }
        assertEquals(CapturePhase.Blocked, vm.uiState.value.phase)
        assertEquals(0, listener.startCalls)
    }
}
