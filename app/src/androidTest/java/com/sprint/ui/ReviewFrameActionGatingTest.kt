package com.sprint.ui

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sprint.core.measurement.FrameTime
import com.sprint.data.defaultGatePair
import com.sprint.ui.review.ReviewScreen
import com.sprint.ui.review.ReviewViewModel
import com.sprint.ui.theme.SprintTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReviewFrameActionGatingTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var bitmap: Bitmap? = null

    @After
    fun tearDown() {
        bitmap?.let { if (!it.isRecycled) it.recycle() }
        bitmap = null
    }

    @Test
    fun startAndFinishActionsRequireFrameAlignedAndUseDisplayedTimestamp() {
        val bmp = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).also { bitmap = it }
        val displayedStartPts = 2_222_000L
        val displayedFinishPts = 2_500_000L
        var displayedPts by mutableStateOf(displayedStartPts)
        val vm = ReviewViewModel(
            distanceM = 5.0,
            initialStartUs = 1_000_000L,
            initialFinishUs = 3_000_000L,
            initialCurrentFrameIndex = 4L,
            initialCurrentFrameTimestampUs = 9_999_000L,
            timeline = listOf(FrameTime(4L, 9_999_000L)),
        )
        var bound by mutableStateOf(false)

        composeRule.setContent {
            SprintTheme(darkTheme = true) {
                ReviewScreen(
                    viewModel = vm,
                    gates = defaultGatePair(),
                    onConfirm = { _, _ -> },
                    onBack = {},
                    currentFrameBitmap = bmp,
                    frameBoundForActions = bound,
                    displayedTimestampUs = if (bound) displayedPts else null,
                )
            }
        }

        composeRule.onNodeWithTag("setStartButton").assertIsDisplayed().assertIsNotEnabled()
        composeRule.onNodeWithTag("setFinishButton").assertIsNotEnabled()
        composeRule.runOnIdle {
            assertEquals(1_000_000L, vm.startUs)
            assertEquals(3_000_000L, vm.finishUs)
        }

        composeRule.runOnIdle { bound = true }
        composeRule.onNodeWithTag("setStartButton").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(displayedStartPts, vm.startUs) }

        composeRule.runOnIdle { displayedPts = displayedFinishPts }
        composeRule.onNodeWithTag("setFinishButton").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(displayedFinishPts, vm.finishUs) }
    }
}
