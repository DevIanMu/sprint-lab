package com.sprint.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sprint.core.measurement.FrameTime
import com.sprint.data.defaultGatePair
import com.sprint.ui.review.ReviewScreen
import com.sprint.ui.review.ReviewViewModel
import com.sprint.ui.theme.SprintTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReviewScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val timeline = (0L until 10L).map { index ->
        FrameTime(frameIndex = index, timestampUs = 1_000_000L + index * 20_000L)
    }

    @Test
    fun fixedSingleScreenGridShowsVideoResultTimelineAndButtonsWithoutPageScroll() {
        val vm = ReviewViewModel(
            distanceM = 10.0,
            initialStartUs = 1_000_000L,
            initialFinishUs = 1_180_000L,
            initialCurrentFrameIndex = 3L,
            initialCurrentFrameTimestampUs = 1_060_000L,
            timeline = timeline,
        )
        composeRule.setContent {
            SprintTheme(darkTheme = true) {
                ReviewScreen(
                    viewModel = vm,
                    gates = defaultGatePair(),
                    onConfirm = { _, _ -> },
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("reviewVideoArea").assertIsDisplayed()
        composeRule.onNodeWithTag("reviewLiveTime").assertIsDisplayed()
        composeRule.onNodeWithTag("reviewLiveSpeed").assertIsDisplayed()
        composeRule.onNodeWithTag("setStartButton").assertIsDisplayed()
        composeRule.onNodeWithTag("setFinishButton").assertIsDisplayed()
        composeRule.onNodeWithTag("slowMotionToggle").assertIsDisplayed()
        composeRule.onNodeWithTag("prevFrameButton").assertIsDisplayed()
        composeRule.onNodeWithTag("nextFrameButton").assertIsDisplayed()
        composeRule.onNodeWithTag("reviewTimeline").assertIsDisplayed()
        composeRule.onNodeWithTag("confirmReviewButton").assertIsDisplayed().assertIsEnabled()

        val rootNode = composeRule.onNodeWithTag("reviewScreen").fetchSemanticsNode()
        assertFalse(rootNode.config.contains(SemanticsProperties.VerticalScrollAxisRange))
        assertFalse(rootNode.config.contains(SemanticsProperties.HorizontalScrollAxisRange))

        val videoBounds = composeRule.onNodeWithTag("reviewVideoArea").fetchSemanticsNode().boundsInRoot
        val confirmBounds = composeRule.onNodeWithTag("confirmReviewButton").fetchSemanticsNode().boundsInRoot
        assertTrue(videoBounds.top < confirmBounds.bottom && confirmBounds.top < videoBounds.bottom)
        assertTrue(videoBounds.height > 0f && confirmBounds.height > 0f)
    }

    @Test
    fun frameStepAndSetStartFinishRecomputeImmediatelyAndConfirmMarksReviewed() {
        val vm = ReviewViewModel(
            distanceM = 10.0,
            initialStartUs = 1_000_000L,
            initialFinishUs = 1_100_000L,
            initialCurrentFrameIndex = 1L,
            initialCurrentFrameTimestampUs = 1_020_000L,
            timeline = timeline,
        )
        var confirmedBounds: Pair<Long, Long>? = null
        composeRule.setContent {
            SprintTheme(darkTheme = true) {
                ReviewScreen(
                    viewModel = vm,
                    gates = defaultGatePair(),
                    onConfirm = { s, f -> confirmedBounds = s to f },
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("reviewLiveTime").assertTextContains("0.100", substring = true)
        composeRule.onNodeWithTag("nextFrameButton").performClick()
        assertEquals(2L, vm.currentFrame)
        composeRule.onNodeWithTag("setStartButton").performClick()
        assertEquals(1_040_000L, vm.startUs)
        composeRule.onNodeWithTag("reviewLiveTime").assertTextContains("0.060", substring = true)
        assertFalse(vm.reviewed)

        composeRule.onNodeWithTag("prevFrameButton").performClick()
        composeRule.onNodeWithTag("prevFrameButton").performClick()
        assertEquals(0L, vm.currentFrame)
        composeRule.onNodeWithTag("setStartButton").performClick()
        assertEquals(1_000_000L, vm.startUs)

        composeRule.onNodeWithTag("confirmReviewButton").performClick()
        assertTrue(vm.reviewed)
        assertEquals(1_000_000L to 1_100_000L, confirmedBounds)
    }

    @Test
    fun setStartFinishDisabledWhenDisplayedFrameNotBoundAndUsesBoundFrameTimestamp() {
        val vm = ReviewViewModel(
            distanceM = 10.0,
            initialStartUs = null,
            initialFinishUs = 1_200_000L,
            initialCurrentFrameIndex = 2L,
            initialCurrentFrameTimestampUs = 1_040_000L,
            timeline = timeline,
        )
        var allowBinding by mutableStateOf(false)
        composeRule.setContent {
            SprintTheme(darkTheme = true) {
                ReviewScreen(
                    viewModel = vm,
                    gates = defaultGatePair(),
                    onConfirm = { _, _ -> },
                    onBack = {},
                    frameBoundForActions = allowBinding,
                    hipOverlayAllowed = allowBinding,
                    displayedTimestampUs = if (allowBinding) 1_020_000L else null,
                )
            }
        }

        composeRule.onNodeWithTag("setStartButton").assertIsNotEnabled()
        runCatching { composeRule.onNodeWithTag("setStartButton").performClick() }
        assertNull(vm.startUs)

        allowBinding = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("setStartButton").assertIsEnabled()
        composeRule.onNodeWithTag("setStartButton").performClick()
        assertEquals(1_020_000L, vm.startUs)
    }

    @Test
    fun timelineScrubberIsLiftedOffBottomGestureZoneAndDraggable() {
        val vm = ReviewViewModel(
            distanceM = 10.0,
            initialStartUs = 1_000_000L,
            initialFinishUs = 1_180_000L,
            initialCurrentFrameIndex = 2L,
            initialCurrentFrameTimestampUs = 1_040_000L,
            timeline = timeline,
        )
        composeRule.setContent {
            SprintTheme(darkTheme = true) {
                ReviewScreen(
                    viewModel = vm,
                    gates = defaultGatePair(),
                    onConfirm = { _, _ -> },
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("reviewTimeline").assertIsDisplayed()
        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val timelineBounds = composeRule.onNodeWithTag("reviewTimeline").fetchSemanticsNode().boundsInRoot
        val minBottomGapPx = with(composeRule.density) { 56.dp.toPx() }
        val minHeightPx = with(composeRule.density) { 43.dp.toPx() }
        assertTrue("timeline must stay clear of bottom system gesture area", rootBounds.bottom - timelineBounds.bottom >= minBottomGapPx)
        assertTrue("timeline touch target must be tall enough", timelineBounds.height >= minHeightPx)

        val trackW = timelineBounds.width
        val trackMidY = timelineBounds.height / 2f
        composeRule.onNodeWithTag("reviewTimeline").performTouchInput {
            down(Offset(trackW * 0.15f, trackMidY))
            moveTo(Offset(trackW * 0.5f, trackMidY - 6f))
            moveTo(Offset(trackW * 0.8f, trackMidY - 10f))
            up()
        }
        composeRule.runOnIdle {
            assertEquals(7, vm.currentFramePosition)
            assertEquals(1_140_000L, vm.currentFrameTimestampUs)
        }
    }

    @Test
    fun guardsAgainstInvertedBoundsAndTogglesSlowMotion() {
        val vm = ReviewViewModel(
            distanceM = 10.0,
            initialStartUs = null,
            initialFinishUs = null,
            timeline = timeline,
        )
        composeRule.setContent {
            SprintTheme(darkTheme = true) {
                ReviewScreen(
                    viewModel = vm,
                    gates = defaultGatePair(),
                    onConfirm = { _, _ -> },
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("confirmReviewButton").assertIsNotEnabled()
        composeRule.onNodeWithTag("slowMotionToggle").performClick()
        assertEquals(0.25f, vm.playbackSpeed)

        vm.setFinish(1_020_000L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nextFrameButton").performClick()
        composeRule.onNodeWithTag("nextFrameButton").performClick()
        composeRule.onNodeWithTag("setStartButton").performClick()
        assertNull(vm.startUs)
    }
}
