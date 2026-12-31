package com.sprint.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sprint.core.measurement.TestTarget
import com.sprint.data.RunningDirection
import com.sprint.ui.setup.SiteSetupScreen
import com.sprint.ui.setup.SiteSetupViewModel
import com.sprint.ui.setup.TemplateConfirmScreen
import com.sprint.ui.theme.SprintTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SiteSetupScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun prepAndWindowAreEditableAtAllLevels() {
        val vm = SiteSetupViewModel()
        composeRule.setContent {
            SprintTheme {
                SiteSetupScreen(
                    viewModel = vm,
                    onDone = {},
                    onCancel = {},
                    useSurfacePreview = false,
                )
            }
        }

        composeRule.onNodeWithTag("drawerToggle").performClick()
        composeRule.onNodeWithTag("globalPrep").performScrollTo().performTextReplacement("75")
        composeRule.onNodeWithTag("globalWindow").performScrollTo().performTextReplacement("45")
        composeRule.onNodeWithTag("sitePrep").performScrollTo().performTextReplacement("50")
        composeRule.onNodeWithTag("siteWindow").performScrollTo().performTextReplacement("80")
        composeRule.onNodeWithTag("sessionPrep").performScrollTo().performTextReplacement("90")
        composeRule.onNodeWithTag("sessionWindow").performScrollTo().performTextReplacement("100")

        composeRule.runOnIdle {
            assertEquals(75, vm.globalTiming.value.prepSeconds)
            assertEquals(45, vm.globalTiming.value.windowSeconds)
            assertEquals(50, vm.siteTiming.value.prepSeconds)
            assertEquals(80, vm.siteTiming.value.windowSeconds)
            assertEquals(90, vm.sessionTiming.value.prepSeconds)
            assertEquals(100, vm.sessionTiming.value.windowSeconds)
            assertEquals(90, vm.effectiveTiming.value.prepSeconds)
            assertEquals(100, vm.effectiveTiming.value.windowSeconds)
        }
    }

    @Test
    fun gateDirectionDragOrNumericNudgeAndTargetFieldsWork() {
        val vm = SiteSetupViewModel()
        composeRule.setContent {
            SprintTheme {
                SiteSetupScreen(
                    viewModel = vm,
                    onDone = {},
                    onCancel = {},
                    useSurfacePreview = false,
                )
            }
        }

        composeRule.onNodeWithTag("startGate").assertIsDisplayed()
        composeRule.onNodeWithTag("finishGate").assertIsDisplayed()

        composeRule.onNodeWithTag("drawerToggle").performClick()
        composeRule.onNodeWithTag("targetMaxSpeed").performScrollTo().performClick()
        composeRule.runOnIdle {
            assertEquals(TestTarget.MaxSpeed, vm.uiState.value.target)
        }

        composeRule.onNodeWithTag("toggleDirection").performScrollTo().performClick()
        composeRule.runOnIdle {
            assertEquals(RunningDirection.RightToLeft, vm.uiState.value.direction)
        }

        composeRule.onNodeWithTag("startGateXField").performScrollTo().performTextReplacement("28")
        composeRule.runOnIdle {
            val startGate = vm.uiState.value.gates.start
            assertEquals(0.28f, (startGate.a.x + startGate.b.x) / 2f, 0.0001f)
        }

        composeRule.onNodeWithTag("closeDrawer").performClick()
        composeRule.onNodeWithTag("startGate").assertIsDisplayed()
        composeRule.onNodeWithTag("finishGate").assertIsDisplayed()
    }

    @Test
    fun templateConfirmIsFullScreenAndPrimaryButtonPositionSurvivesDrawerToggle() {
        val vm = SiteSetupViewModel()
        composeRule.setContent {
            SprintTheme {
                TemplateConfirmScreen(
                    viewModel = vm,
                    onConfirm = {},
                    onBack = {},
                    useSurfacePreview = false,
                )
            }
        }

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val previewNode = composeRule.onNodeWithTag("previewArea").assertIsDisplayed()
        val primaryNode = composeRule.onNodeWithTag("confirmPrimaryButton").assertIsDisplayed().assertIsEnabled()
        val previewBoundsBefore = previewNode.fetchSemanticsNode().boundsInRoot
        val buttonBoundsBefore = primaryNode.fetchSemanticsNode().boundsInRoot
        assertEquals(rootBounds.width, previewBoundsBefore.width, 1f)
        assertEquals(rootBounds.height, previewBoundsBefore.height, 1f)

        composeRule.onNodeWithTag("drawerToggle").performClick()
        composeRule.onNodeWithTag("sideDrawer").assertIsDisplayed()
        composeRule.onNodeWithTag("sessionPrep").performScrollTo().assertIsDisplayed()

        val buttonBoundsDuringDrawer = composeRule
            .onNodeWithTag("confirmPrimaryButton")
            .fetchSemanticsNode().boundsInRoot
        assertEquals(buttonBoundsBefore, buttonBoundsDuringDrawer)
        assertEquals(previewBoundsBefore, previewNode.fetchSemanticsNode().boundsInRoot)

        composeRule.onNodeWithTag("closeDrawer").performClick()
        composeRule.onNodeWithTag("confirmPrimaryButton").assertIsDisplayed()
        assertEquals(buttonBoundsBefore, composeRule.onNodeWithTag("confirmPrimaryButton").fetchSemanticsNode().boundsInRoot)

        composeRule.onNodeWithTag("drawerToggle").performClick()
        composeRule.onNodeWithTag("drawerScrim").performClick()
        assertTrue(composeRule.onAllNodesWithTag("sideDrawer").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun setupFpsSelectorShowsSingleCheckmarkAndHalHintFor60() {
        val vm = SiteSetupViewModel()
        composeRule.setContent {
            SprintTheme {
                SiteSetupScreen(
                    viewModel = vm,
                    onDone = {},
                    onCancel = {},
                    useSurfacePreview = false,
                )
            }
        }

        composeRule.onNodeWithTag("drawerToggle").performClick()
        composeRule.onNodeWithTag("setupFps120").performScrollTo().assertTextEquals("✓", "120")
        composeRule.onNodeWithTag("fpsSixtyHalHint").assertDoesNotExist()

        composeRule.onNodeWithTag("setupFps60").performScrollTo().performClick()
        composeRule.onNodeWithTag("setupFps60").assertTextEquals("✓", "60")
        composeRule.onNodeWithTag("fpsSixtyHalHint").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("setupFps30").performScrollTo().performClick()
        composeRule.onNodeWithTag("setupFps30").assertTextEquals("✓", "30")
        composeRule.onNodeWithTag("fpsSixtyHalHint").assertDoesNotExist()
    }

    @Test
    fun confirmFpsSelectorShowsSingleCheckmark() {
        val vm = SiteSetupViewModel()
        composeRule.setContent {
            SprintTheme {
                TemplateConfirmScreen(
                    viewModel = vm,
                    onConfirm = {},
                    onBack = {},
                    useSurfacePreview = false,
                )
            }
        }

        composeRule.onNodeWithTag("drawerToggle").performClick()
        composeRule.onNodeWithTag("confirmFps60").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirmFps60").assertTextEquals("✓", "60")
        composeRule.onNodeWithTag("confirmFps120").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirmFps120").assertTextEquals("✓", "120")
        composeRule.onNodeWithTag("confirmFps60").assertTextEquals("60")
    }
}
