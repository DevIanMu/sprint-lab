package com.sprint.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sprint.data.RunningDirection
import com.sprint.data.SiteTemplate
import com.sprint.ui.setup.SiteSetupScreen
import com.sprint.ui.setup.SiteSetupViewModel
import com.sprint.ui.setup.StaticPreviewMeta
import com.sprint.ui.theme.SprintTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImportVideoSetupScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var bitmap: Bitmap? = null

    private val site = SiteTemplate(
        id = "site-import",
        name = "标准跑道",
        distanceMeters = 5.0,
        direction = RunningDirection.LeftToRight,
        referenceImagePath = null,
    )

    private val meta = StaticPreviewMeta(
        displayName = "video_20261226_123003.mp4",
        createdAtText = "2026-12-26 12:30:44（文件头创建时间）",
        fpsText = "30.0fps",
        resolutionAndDurationText = "1920×1080 · 时长 38.7s · 整段分析",
    )

    @After
    fun tearDown() {
        bitmap?.let { if (!it.isRecycled) it.recycle() }
        bitmap = null
    }

    @Test
    fun staticFirstFrameDefaultsToFiveMetersAndReusesSetupControls() {
        val frame = testFrame()
        val vm = SiteSetupViewModel(initialTemplate = site)
        var saved: SiteTemplate? = null

        composeRule.setContent {
            SprintTheme {
                SiteSetupScreen(
                    viewModel = vm,
                    onDone = { saved = it },
                    onCancel = {},
                    useSurfacePreview = false,
                    staticPreviewFrame = frame,
                    staticPreviewMeta = meta,
                )
            }
        }

        composeRule.onNodeWithTag("startGate").assertIsDisplayed()
        composeRule.onNodeWithTag("finishGate").assertIsDisplayed()
        composeRule.onNodeWithTag("permissionDeniedBanner").assertDoesNotExist()

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val previewNode = composeRule.onNodeWithTag("previewArea").assertIsDisplayed()
        val previewBounds = previewNode.fetchSemanticsNode().boundsInRoot
        assertEquals(rootBounds.width, previewBounds.width, 1f)
        assertEquals(rootBounds.height, previewBounds.height, 1f)

        val buttonBefore = composeRule.onNodeWithTag("setupPrimaryButton")
            .assertIsDisplayed()
            .assertIsEnabled()
            .fetchSemanticsNode().boundsInRoot

        composeRule.onNodeWithTag("drawerToggle").performClick()
        composeRule.onNodeWithTag("sideDrawer").assertIsDisplayed()
        composeRule.onNodeWithTag("importVideoInfoCard").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("importVideoCreatedAtText")
            .performScrollTo()
            .assertTextContains("2026-12-26 12:30:44", substring = true)
        composeRule.onNodeWithTag("importVideoFpsText").assertTextContains("30.0fps", substring = true)
        composeRule.onNodeWithTag("segmentDistance")
            .performScrollTo()
            .assertTextContains("5")
        composeRule.onNodeWithTag("toggleDirection").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("cycleLensButton").assertDoesNotExist()
        composeRule.onNodeWithTag("sessionPrep").assertDoesNotExist()
        composeRule.onNodeWithTag("siteNameField").assertDoesNotExist()

        val buttonDuring = composeRule.onNodeWithTag("setupPrimaryButton").fetchSemanticsNode().boundsInRoot
        assertEquals(buttonBefore, buttonDuring)

        composeRule.onNodeWithTag("closeDrawer").performClick()
        composeRule.onNodeWithTag("setupPrimaryButton").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { saved != null }

        composeRule.runOnIdle {
            assertEquals(5.0, saved!!.distanceMeters, 0.0001)
            assertEquals(site.id, saved!!.id)
        }
    }

    @Test
    fun staticFirstFrameProtocolEditAndExternalErrorAreVisible() {
        val frame = testFrame()
        val vm = SiteSetupViewModel(initialTemplate = site)

        composeRule.setContent {
            SprintTheme {
                SiteSetupScreen(
                    viewModel = vm,
                    onDone = {},
                    onCancel = {},
                    useSurfacePreview = false,
                    staticPreviewFrame = frame,
                    staticPreviewMeta = meta,
                    externalErrorMessage = "门线快照与数据库同步不一致，未启动分析",
                )
            }
        }

        composeRule.onNodeWithTag("importGateSaveError")
            .assertIsDisplayed()
            .assertTextContains("同步不一致", substring = true)

        composeRule.onNodeWithTag("drawerToggle").performClick()
        composeRule.onNodeWithTag("segmentDistance")
            .performScrollTo()
            .performTextReplacement("8")
        composeRule.runOnIdle {
            assertEquals(8.0, vm.uiState.value.distanceMeters, 0.0001)
        }
        composeRule.onNodeWithTag("closeDrawer").performClick()
        composeRule.onNodeWithTag("importGateSaveError").assertIsDisplayed()
    }

    private fun testFrame(): Bitmap =
        bitmap ?: Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888).also { bitmap = it }
}
