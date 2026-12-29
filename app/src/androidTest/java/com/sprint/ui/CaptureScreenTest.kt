package com.sprint.ui

import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sprint.core.session.SessionState
import com.sprint.ui.capture.CameraPermissionState
import com.sprint.ui.capture.CapturePhase
import com.sprint.ui.capture.CaptureScreen
import com.sprint.ui.capture.CaptureViewModel
import com.sprint.ui.theme.SprintTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CaptureScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun captureSingleScreenPrimaryButtonAndDrawerPositionsStayFixed() {
        val vm = CaptureViewModel(prepSeconds = 60, windowSeconds = 60, testPreviewMode = true)
        composeRule.setContent {
            SprintTheme {
                CaptureScreen(
                    viewModel = vm,
                    timerEnabled = false,
                    useSurfacePreview = false,
                    voiceEnabled = false,
                )
            }
        }

        val primary = composeRule.onNodeWithTag("capturePrimaryButton").assertIsDisplayed()
        composeRule.onNodeWithTag("previewArea").assertIsDisplayed()
        val boundsBefore = primary.fetchSemanticsNode().boundsInRoot
        val previewBefore = composeRule.onNodeWithTag("previewArea").fetchSemanticsNode().boundsInRoot

        composeRule.onNodeWithTag("drawerToggle").performClick()
        composeRule.onNodeWithTag("sideDrawer").assertIsDisplayed()
        assertEquals(boundsBefore, primary.fetchSemanticsNode().boundsInRoot)
        assertEquals(previewBefore, composeRule.onNodeWithTag("previewArea").fetchSemanticsNode().boundsInRoot)

        composeRule.onNodeWithTag("closeDrawer").performClick()
        composeRule.onNodeWithTag("capturePrimaryButton").assertIsDisplayed()
        assertEquals(boundsBefore, composeRule.onNodeWithTag("capturePrimaryButton").fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun personCrossedInDrawerDoesNotStopRecording() {
        val vm = CaptureViewModel(prepSeconds = 5, windowSeconds = 30, testPreviewMode = true)
        repeat(5) { vm.tick() }
        assertEquals(SessionState.Recording, vm.sessionState.value)

        composeRule.setContent {
            SprintTheme {
                CaptureScreen(
                    viewModel = vm,
                    timerEnabled = false,
                    useSurfacePreview = false,
                    voiceEnabled = false,
                )
            }
        }

        composeRule.onNodeWithTag("recordingIndicator").assertIsDisplayed()
        composeRule.onNodeWithTag("capturePrimaryButton").assertIsEnabled()

        composeRule.onNodeWithTag("drawerToggle").performClick()
        composeRule.onNodeWithTag("simulatePersonCrossed").performScrollTo().performClick()
        composeRule.onNodeWithTag("simulatePersonCrossed").performClick()

        composeRule.runOnIdle {
            assertEquals(SessionState.Recording, vm.sessionState.value)
            assertEquals(CapturePhase.Recording, vm.uiState.value.phase)
            assertEquals(2, vm.uiState.value.personCrossingCount)
        }
        composeRule.onNodeWithTag("recordingIndicator").assertIsDisplayed()
        composeRule.onNodeWithTag("capturePrimaryButton").assertIsEnabled()

        composeRule.onNodeWithTag("closeDrawer").performClick()
        composeRule.onNodeWithTag("capturePrimaryButton").performClick()
        composeRule.runOnIdle {
            assertEquals(SessionState.ReadyToAnalyze, vm.sessionState.value)
        }
    }

    @Test
    fun permissionDeniedAndFpsDegradationShowExplicitStates() {
        val vm = CaptureViewModel(
            prepSeconds = 5,
            windowSeconds = 30,
            initialPermission = CameraPermissionState.Denied,
            fpsDegradationMessage = "请求 120 fps 不可用，已降级为 60 fps",
            testPreviewMode = true,
        )
        composeRule.setContent {
            SprintTheme {
                CaptureScreen(
                    viewModel = vm,
                    timerEnabled = false,
                    useSurfacePreview = false,
                    voiceEnabled = false,
                    onRequestPermission = {},
                )
            }
        }

        composeRule.onNodeWithTag("permissionDeniedBanner").assertIsDisplayed()
        composeRule.onNodeWithTag("requestPermissionButton").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("fpsDegradedBadge").assertIsDisplayed()
    }

    @Test
    fun manualShutterTogglesTwoStatesAndStartsCountdownThenStops() {
        val vm = CaptureViewModel(
            prepSeconds = 5,
            windowSeconds = 30,
            testPreviewMode = true,
            autoStartCountdown = false,
        )
        composeRule.setContent {
            SprintTheme {
                CaptureScreen(
                    viewModel = vm,
                    timerEnabled = false,
                    useSurfacePreview = false,
                    voiceEnabled = false,
                )
            }
        }

        composeRule.onNodeWithTag("capturePrimaryButton")
            .assertIsDisplayed()
            .assertContentDescriptionEquals("开始拍摄")
        composeRule.onAllNodesWithText("开始拍摄").assertCountEquals(0)

        composeRule.onNodeWithTag("capturePrimaryButton").performClick()
        composeRule.runOnIdle {
            assertEquals(CapturePhase.Preparing, vm.uiState.value.phase)
        }
        composeRule.onNodeWithTag("prepCountdown").assertIsDisplayed()
        composeRule.onNodeWithTag("capturePrimaryButton").assertContentDescriptionEquals("倒计时进行中")

        composeRule.runOnIdle { repeat(5) { vm.tick() } }
        composeRule.onNodeWithTag("recordingIndicator").assertIsDisplayed()
        composeRule.onNodeWithTag("capturePrimaryButton")
            .assertIsEnabled()
            .assertContentDescriptionEquals("结束拍摄")

        composeRule.onNodeWithTag("capturePrimaryButton").performClick()
        composeRule.runOnIdle {
            assertEquals(CapturePhase.ReadyToAnalyze, vm.uiState.value.phase)
        }
    }
}
