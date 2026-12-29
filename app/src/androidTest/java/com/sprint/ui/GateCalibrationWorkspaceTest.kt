package com.sprint.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sprint.core.measurement.Gate
import com.sprint.core.measurement.GatePair
import com.sprint.core.measurement.Point
import com.sprint.core.measurement.TestTarget
import com.sprint.data.SiteTemplate
import com.sprint.data.resolveDraftMeasurement
import com.sprint.ui.analysis.GateCalibrationWorkspace
import com.sprint.ui.theme.SprintTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GateCalibrationWorkspaceTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun baseResolved() = requireNotNull(
        resolveDraftMeasurement(
            draft = null,
            templates = listOf(SiteTemplate(id = "s-calib", name = "场地", distanceMeters = 12.0, runUpMeters = 25.0)),
            fallbackSite = null,
            siteIdHint = "s-calib",
        ),
    )

    @Test
    fun saveDisabledBeforeRealFrameDecoded() {
        composeRule.setContent {
            SprintTheme(darkTheme = true) {
                GateCalibrationWorkspace(
                    videoPath = "/nonexistent-video-file.mp4",
                    initialResolved = baseResolved(),
                    saving = false,
                    errorMessage = null,
                    onSaveCalibration = { _, _ -> },
                    onCancel = {},
                )
            }
        }

        composeRule.onNodeWithTag("saveGateCalibrationButton").assertIsNotEnabled()
        composeRule.onNodeWithTag("gateCalibrationValidationError").assertIsDisplayed()
    }

    @Test
    fun saveEnabledWithDecodedFrameAndValidGatesAndPassesFrameLoadedFlag() {
        var savedFrameLoaded = false
        var saveCalls = 0
        val bitmap = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)

        composeRule.setContent {
            SprintTheme(darkTheme = true) {
                GateCalibrationWorkspace(
                    videoPath = null,
                    initialResolved = baseResolved(),
                    saving = false,
                    errorMessage = null,
                    onSaveCalibration = { _, loaded -> savedFrameLoaded = loaded; saveCalls++ },
                    onCancel = {},
                    previewFrameBitmap = bitmap,
                )
            }
        }

        composeRule.onNodeWithTag("saveGateCalibrationButton").assertIsEnabled()
        composeRule.onNodeWithTag("saveGateCalibrationButton").performClick()
        assertEquals(1, saveCalls)
        assertTrue(savedFrameLoaded)
    }

    @Test
    fun overlappingOrWrongDirectionGatesKeepSaveDisabledEvenWithDecodedFrame() {
        val invalidGates = GatePair(
            start = Gate(Point(0.60f, 0.85f), Point(0.60f, 0.15f)),
            finish = Gate(Point(0.40f, 0.85f), Point(0.40f, 0.15f)),
        )
        val invalidResolved = baseResolved().copy(gates = invalidGates)
        val bitmap = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)

        composeRule.setContent {
            SprintTheme(darkTheme = true) {
                GateCalibrationWorkspace(
                    videoPath = null,
                    initialResolved = invalidResolved,
                    saving = false,
                    errorMessage = null,
                    onSaveCalibration = { _, _ -> },
                    onCancel = {},
                    previewFrameBitmap = bitmap,
                )
            }
        }

        composeRule.onNodeWithTag("saveGateCalibrationButton").assertIsNotEnabled()
        composeRule.onNodeWithTag("gateCalibrationValidationError").assertIsDisplayed()
    }
}
