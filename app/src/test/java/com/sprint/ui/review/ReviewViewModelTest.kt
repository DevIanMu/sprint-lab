package com.sprint.ui.review

import androidx.lifecycle.SavedStateHandle
import com.sprint.core.measurement.FrameTime
import com.sprint.core.measurement.SprintResult
import com.sprint.data.VideoStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReviewViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val timeline = listOf(
        FrameTime(0L, 1_000_000L),
        FrameTime(1L, 1_020_000L),
        FrameTime(2L, 1_040_000L),
        FrameTime(3L, 1_060_000L),
        FrameTime(4L, 1_080_000L),
        FrameTime(5L, 1_100_000L),
    )

    @Test
    fun `start and finish never invert order`() {
        val vm = ReviewViewModel(distanceM = 10.0, initialStartUs = 1_000_000L, initialFinishUs = 1_500_000L)

        vm.setStart(1_500_000L)
        assertEquals(1_000_000L, vm.startUs)

        vm.setStart(1_700_000L)
        assertEquals(1_000_000L, vm.startUs)

        vm.setStart(-5L)
        assertEquals(1_000_000L, vm.startUs)

        vm.setFinish(1_000_000L)
        assertEquals(1_500_000L, vm.finishUs)

        vm.setFinish(900_000L)
        assertEquals(1_500_000L, vm.finishUs)

        assertNotNull(vm.result)
    }

    @Test
    fun `result always uses SprintResult fromDistance and recomputes after frame edits`() {
        val vm = ReviewViewModel(distanceM = 20.0, timeline = timeline)
        assertNull(vm.result)

        vm.setCurrentFrame(0L, 1_000_000L)
        vm.setStartToCurrentFrame()
        assertNull(vm.result)

        vm.nextFrame()
        vm.nextFrame()
        assertEquals(2L, vm.currentFrame)
        assertEquals(1_040_000L, vm.currentFrameTimestampUs)
        vm.setFinishToCurrentFrame()

        val expected = SprintResult.fromDistance(20.0, 1_000_000L, 1_040_000L)
        assertEquals(expected, vm.result)
        assertFalse(vm.reviewed)

        vm.previousFrame()
        assertEquals(1L, vm.currentFrame)
        vm.setFinishToCurrentFrame()
        assertEquals(SprintResult.fromDistance(20.0, 1_000_000L, 1_020_000L), vm.result)
    }

    @Test
    fun `manual edit clears reviewed and confirmReview requires valid result`() {
        val vm = ReviewViewModel(
            distanceM = 10.0,
            initialStartUs = 1_000_000L,
            initialFinishUs = 1_500_000L,
            timeline = timeline,
            initiallyReviewed = true,
        )
        assertTrue(vm.reviewed)

        vm.seekToFrame(2L)
        vm.setStartToCurrentFrame()
        assertFalse(vm.reviewed)
        assertTrue(vm.hasManualEdits)
        assertEquals(40_000L, vm.startDeltaUs)
        assertNull(vm.finishDeltaUs)

        assertTrue(vm.confirmReview())
        assertTrue(vm.reviewed)

        val empty = ReviewViewModel(distanceM = 10.0)
        assertFalse(empty.confirmReview())
        assertFalse(empty.reviewed)
    }

    @Test
    fun `timeline seek and slow motion are deterministic`() {
        val vm = ReviewViewModel(distanceM = 10.0, timeline = timeline.reversed())
        assertEquals(listOf(0L, 1L, 2L, 3L, 4L, 5L), vm.timeline.map { it.frameIndex })

        vm.seekToPosition(4)
        assertEquals(4L, vm.currentFrame)
        assertEquals(1_080_000L, vm.currentFrameTimestampUs)

        vm.seekToPosition(99)
        assertEquals(5L, vm.currentFrame)
        vm.nextFrame()
        assertEquals(5L, vm.currentFrame)

        vm.seekToPosition(-2)
        assertEquals(0L, vm.currentFrame)
        vm.previousFrame()
        assertEquals(0L, vm.currentFrame)

        assertEquals(1.0f, vm.playbackSpeed, 0.0001f)
        vm.toggleSlowMotion()
        assertEquals(0.25f, vm.playbackSpeed, 0.0001f)
        vm.toggleSlowMotion()
        assertEquals(1.0f, vm.playbackSpeed, 0.0001f)
    }

    @Test
    fun `review distance updates with real config and persists across process restore`() {
        val handle = SavedStateHandle()
        val vm = ReviewViewModel(
            distanceM = 10.0,
            initialStartUs = 1_000_000L,
            initialFinishUs = 1_500_000L,
            timeline = timeline,
            savedStateHandle = handle,
        )
        assertEquals(SprintResult.fromDistance(10.0, 1_000_000L, 1_500_000L), vm.result)

        vm.updateDistanceMeters(25.0)
        assertEquals(25.0, vm.distanceM, 0.0)
        assertEquals(SprintResult.fromDistance(25.0, 1_000_000L, 1_500_000L), vm.result)

        val restored = ReviewViewModel(
            distanceM = 10.0,
            savedStateHandle = SavedStateHandle(
                mapOf(
                    "review.distanceM" to handle.get<Double>("review.distanceM"),
                    "review.startUs" to handle.get<Long>("review.startUs"),
                    "review.finishUs" to handle.get<Long>("review.finishUs"),
                ),
            ),
        )
        assertEquals(25.0, restored.distanceM, 0.0)
        assertEquals(SprintResult.fromDistance(25.0, 1_000_000L, 1_500_000L), restored.result)
    }

    @Test
    fun `low confidence policy gates saving until reviewed`() {
        assertTrue(ReviewPolicy.canSave(lowConfidence = false, reviewed = false))
        assertFalse(ReviewPolicy.canSave(lowConfidence = true, reviewed = false))
        assertTrue(ReviewPolicy.canSave(lowConfidence = true, reviewed = true))
    }

    @Test
    fun `saved state handle and video file survive process and rotation restore`() {
        val ownedDir = tempFolder.newFolder("videos")
        val store = VideoStore(ownedDir)
        val temp = tempFolder.newFile("capture-tmp.mp4").apply { writeText("unique-video-bytes") }
        val finalized = store.finalizeVideo("draft-rot-1", temp)
        val videoPath = finalized.absolutePath

        val handle = SavedStateHandle()
        val vm1 = ReviewViewModel(
            distanceM = 15.0,
            initialStartUs = 1_000_000L,
            initialFinishUs = 1_500_000L,
            initialCurrentFrameIndex = 1L,
            initialCurrentFrameTimestampUs = 1_010_000L,
            timeline = timeline,
            savedStateHandle = handle,
        )
        vm1.setCurrentFrame(3L, 1_060_000L)
        vm1.setStartToCurrentFrame()
        vm1.setCurrentFrame(4L, 1_080_000L)
        vm1.setFinishToCurrentFrame()
        assertTrue(vm1.confirmReview())

        val restoredHandle = SavedStateHandle(
            mapOf(
                "review.startUs" to handle.get<Long>("review.startUs"),
                "review.finishUs" to handle.get<Long>("review.finishUs"),
                "review.currentFrame" to handle.get<Long>("review.currentFrame"),
                "review.currentFrameUs" to handle.get<Long>("review.currentFrameUs"),
                "review.reviewed" to handle.get<Boolean>("review.reviewed"),
                "review.slowMotion" to handle.get<Boolean>("review.slowMotion"),
            ),
        )
        val vm2 = ReviewViewModel(
            distanceM = 15.0,
            initialStartUs = 999L,
            initialFinishUs = 2000L,
            timeline = timeline,
            savedStateHandle = restoredHandle,
        )

        assertEquals(1_060_000L, vm2.startUs)
        assertEquals(1_080_000L, vm2.finishUs)
        assertEquals(4L, vm2.currentFrame)
        assertEquals(1_080_000L, vm2.currentFrameTimestampUs)
        assertTrue(vm2.reviewed)
        assertEquals(vm1.result, vm2.result)
        assertTrue(finalized.isFile)
        assertEquals("unique-video-bytes", finalized.readText())
    }
}
