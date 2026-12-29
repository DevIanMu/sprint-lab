package com.sprint.ui

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.SprintResult
import com.sprint.core.measurement.TestTarget
import com.sprint.ui.result.ResultScreen
import com.sprint.ui.result.ResultScreenState
import com.sprint.ui.theme.SprintTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ResultScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)

    private fun state(
        lowConfidence: Boolean = false,
        reviewed: Boolean = false,
        saveError: String? = null,
        delta: Double? = -0.024,
        gatesVerified: Boolean = true,
    ) = ResultScreenState(
        draftId = "draft-res-1",
        videoPath = "/videos/draft-res-1.mp4",
        startUs = 1_000_000L,
        finishUs = 2_126_000L,
        result = SprintResult.fromDistance(10.0, 1_000_000L, 2_126_000L),
        protocol = protocol,
        runUpMeters = 30.0,
        distanceMeters = 10.0,
        reviewed = reviewed,
        lowConfidence = lowConfidence,
        candidateCount = 2,
        recentRecordSeconds = 1.150,
        recentDeltaSeconds = delta,
        bestBeforeSpeedMps = 8.695,
        saveError = saveError,
        gatesVerified = gatesVerified,
    )

    @Test
    fun showsRealSegmentTimeSpeedProtocolRecentDeltaAndEvidenceActions() {
        var played = 0
        var reviewedClicks = 0
        var retests = 0
        var deletes = 0
        composeRule.setContent {
            SprintTheme {
                ResultScreen(
                    state = state(),
                    onSave = {},
                    onOpenReview = { reviewedClicks++ },
                    onRetest = { retests++ },
                    onDeleteDraft = { deletes++ },
                    onPlayClip = { played++ },
                    onBack = {},
                    onGoHome = {},
                )
            }
        }

        composeRule.onNodeWithTag("resultSegmentTime").assertTextContains("1.126", substring = true)
        composeRule.onNodeWithTag("resultSpeed").assertTextContains("m/s", substring = true)
        composeRule.onNodeWithTag("resultProtocol").assertTextContains("30", substring = true)
        composeRule.onNodeWithTag("resultRecentDiff").assertTextContains("0.024", substring = true)
        composeRule.onNodeWithTag("resultPbStatus").assertIsDisplayed()
        composeRule.onNodeWithTag("startFrameCard").assertIsDisplayed()
        composeRule.onNodeWithTag("finishFrameCard").assertIsDisplayed()
        composeRule.onNodeWithTag("saveResultButton").assertIsDisplayed().assertIsEnabled()

        composeRule.onNodeWithTag("playClipButton").performScrollTo().performClick()
        composeRule.onNodeWithTag("openReviewButton").performScrollTo().performClick()
        composeRule.onNodeWithTag("retestButton").performScrollTo().performClick()
        composeRule.onNodeWithTag("deleteDraftButton").performScrollTo().performClick()
        assertEquals(1, played)
        assertEquals(1, reviewedClicks)
        assertEquals(1, retests)
        assertEquals(1, deletes)
    }

    @Test
    fun lowConfidenceUnreviewedBlocksSaveAndShowsReviewWarning() {
        var openReview = 0
        composeRule.setContent {
            SprintTheme {
                ResultScreen(
                    state = state(lowConfidence = true, reviewed = false),
                    onSave = {},
                    onOpenReview = { openReview++ },
                    onRetest = {},
                    onDeleteDraft = {},
                    onPlayClip = {},
                    onBack = {},
                    onGoHome = {},
                )
            }
        }

        composeRule.onNodeWithTag("lowConfidenceReviewWarning").assertIsDisplayed()
        composeRule.onNodeWithTag("saveResultButton").assertIsNotEnabled()
        composeRule.onNodeWithTag("openReviewButton").performScrollTo().performClick()
        assertEquals(1, openReview)
    }

    @Test
    fun unverifiedGatesBlockSaveEvenWhenHighConfidenceAndReviewedTrue() {
        var saves = 0
        composeRule.setContent {
            SprintTheme {
                ResultScreen(
                    state = state(lowConfidence = false, reviewed = true, gatesVerified = false),
                    onSave = { saves++ },
                    onOpenReview = {},
                    onRetest = {},
                    onDeleteDraft = {},
                    onPlayClip = {},
                    onBack = {},
                    onGoHome = {},
                )
            }
        }

        composeRule.onNodeWithTag("unverifiedGatesWarning").assertIsDisplayed()
        composeRule.onNodeWithTag("saveResultButton").assertIsNotEnabled()
        runCatching { composeRule.onNodeWithTag("saveResultButton").performClick() }
        assertEquals(0, saves)
    }

    @Test
    fun pbAndRecentQueryFailureShowNotComparableInsteadOfNoHistoryOrPbClaim() {
        val failedState = state(gatesVerified = true).copy(pbQueryFailed = true, recentQueryFailed = true)
        composeRule.setContent {
            SprintTheme {
                ResultScreen(
                    state = failedState,
                    onSave = {},
                    onOpenReview = {},
                    onRetest = {},
                    onDeleteDraft = {},
                    onPlayClip = {},
                    onBack = {},
                    onGoHome = {},
                )
            }
        }

        composeRule.onNodeWithTag("resultPbStatus").assertIsDisplayed().assertTextContains("不可比较", substring = true)
        composeRule.onNodeWithTag("resultPbStatus").assert(hasText("刷新", substring = true).not())
        composeRule.onNodeWithTag("resultRecentDiff").assertTextContains("不可比较", substring = true)
    }

    @Test
    fun saveFailureDisplaysExplicitErrorAndKeepsSaveRetryAvailable() {
        var saves = 0
        composeRule.setContent {
            SprintTheme {
                ResultScreen(
                    state = state(saveError = "保存失败：SQLite 写入异常。原视频已保留，可重试保存"),
                    onSave = { saves++ },
                    onOpenReview = {},
                    onRetest = {},
                    onDeleteDraft = {},
                    onPlayClip = {},
                    onBack = {},
                    onGoHome = {},
                )
            }
        }

        composeRule.onNodeWithTag("saveErrorText").assertIsDisplayed().assertTextContains("保留", substring = true)
        composeRule.onNodeWithTag("saveResultButton").assertIsEnabled()
        composeRule.onNodeWithTag("saveResultButton").performClick()
        assertEquals(1, saves)
    }
}
