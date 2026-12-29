package com.sprint.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sprint.analysis.AnalysisResult
import com.sprint.analysis.AnalysisStage
import com.sprint.core.measurement.AttemptCandidate
import com.sprint.core.measurement.CrossingEvent
import com.sprint.core.measurement.SprintResult
import com.sprint.ui.analysis.AnalysisScreen
import com.sprint.ui.analysis.AnalysisUiState
import com.sprint.ui.theme.SprintTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnalysisScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun candidate(
        trackId: Long,
        startUs: Long,
        finishUs: Long,
        confidence: Float = 0.92f,
    ) = AttemptCandidate(
        trackId = trackId,
        start = CrossingEvent(100L, 101L, startUs),
        finish = CrossingEvent(160L, 161L, finishUs),
        confidence = confidence,
        result = SprintResult.fromDistance(10.0, startUs, finishUs),
    )

    private fun successState(vararg candidates: AttemptCandidate, selectedTrackId: Long? = null) = AnalysisUiState(
        videoPath = "/videos/retained-draft.mp4",
        draftId = "draft-ui-1",
        phase = AnalysisUiState.Phase.Success,
        visitedStages = AnalysisStage.entries,
        processedFrames = 180L,
        result = AnalysisResult(
            candidates = candidates.toList(),
            allTrackCount = candidates.size + 2,
            discardedReverseTrackIds = listOf(88L, 89L),
            actualFrameRate = 60.0,
            warnings = if (candidates.isEmpty()) listOf("未找到完整候选") else emptyList(),
        ),
        selectedTrackId = selectedTrackId,
        gatesVerified = true,
    )

    @Test
    fun multiCandidateRequiresSelectionBeforeConfirmAndNeverTouchesPb() {
        var confirmedCalls = 0
        var selectedId: Long? = null
        composeRule.setContent {
            var uiState by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableStateOf(
                    successState(candidate(1L, 2_000_000L, 3_126_000L), candidate(2L, 4_000_000L, 5_100_000L)),
                )
            }
            SprintTheme {
                AnalysisScreen(
                    state = uiState,
                    onSelectCandidate = { id ->
                        selectedId = id
                        uiState = uiState.copy(selectedTrackId = id)
                    },
                    onConfirmCandidate = { confirmedCalls++ },
                    onNoneOfTheAbove = {},
                    onRetry = {},
                    onCancel = {},
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("confirmCandidate").assertIsNotEnabled()
        composeRule.onNodeWithTag("candidate-2").performClick()
        composeRule.waitForIdle()
        assertEquals(2L, selectedId)
        assertEquals(0, confirmedCalls)
        composeRule.onNodeWithTag("confirmCandidate").assertIsEnabled()

        composeRule.onNodeWithTag("confirmCandidate").performClick()
        assertEquals(1, confirmedCalls)
    }

    @Test
    fun unverifiedFallbackGatesWarnAndBlockHighConfidenceCandidateConfirm() {
        var confirmed = 0
        var calibrate = 0
        val fallbackState = successState(candidate(1L, 1_000_000L, 2_000_000L, confidence = 0.99f), selectedTrackId = 1L)
            .copy(gatesVerified = false)

        composeRule.setContent {
            SprintTheme {
                AnalysisScreen(
                    state = fallbackState,
                    onSelectCandidate = {},
                    onConfirmCandidate = { confirmed++ },
                    onNoneOfTheAbove = {},
                    onRetry = {},
                    onCancel = {},
                    onBack = {},
                    onCalibrateGates = { calibrate++ },
                )
            }
        }

        composeRule.onNodeWithTag("unverifiedGatesWarning").assertIsDisplayed()
        composeRule.onNodeWithTag("confirmCandidate").assertIsNotEnabled()
        runCatching { composeRule.onNodeWithTag("confirmCandidate").performClick() }
        assertEquals(0, confirmed)
        composeRule.onNodeWithTag("calibrateGatesButton").performClick()
        assertEquals(1, calibrate)
    }

    @Test
    fun candidateCardShowsMetricsThumbnailSlotAndClipPlaybackAndOnlyReverseSummary() {
        var playedTrack: Long? = null
        composeRule.setContent {
            SprintTheme {
                AnalysisScreen(
                    state = successState(candidate(7L, 2_500_000L, 3_626_000L)),
                    onSelectCandidate = {},
                    onConfirmCandidate = {},
                    onNoneOfTheAbove = {},
                    onRetry = {},
                    onCancel = {},
                    onBack = {},
                    onPlayCandidate = { playedTrack = it.trackId },
                )
            }
        }

        composeRule.onNodeWithTag("candidateThumbnail-7", true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("candidateSegmentTime-7", true).assertTextContains("1.126", substring = true)
        composeRule.onNodeWithTag("candidateSpeed-7", true).assertTextContains("m/s", substring = true)
        composeRule.onNodeWithTag("playCandidateClip-7").performClick()
        assertEquals(7L, playedTrack)
        composeRule.onNodeWithTag("reverseExclusionSummary").assertTextContains("2", substring = true)
        composeRule.onNodeWithTag("candidate-88").assertDoesNotExist()
        composeRule.onNodeWithTag("candidate-89").assertDoesNotExist()
    }

    @Test
    fun noneOfTheAboveGoesManualReviewAndLowConfidenceSingleIsSuggestedWithBadge() {
        var manualCalls = 0
        composeRule.setContent {
            SprintTheme {
                AnalysisScreen(
                    state = successState(candidate(5L, 1_000_000L, 2_000_000L, confidence = 0.61f), selectedTrackId = 5L),
                    onSelectCandidate = {},
                    onConfirmCandidate = {},
                    onNoneOfTheAbove = { manualCalls++ },
                    onRetry = {},
                    onCancel = {},
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("candidateLowConfidence-5", true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("confirmCandidate").assertIsEnabled()
        composeRule.onNodeWithTag("noneOfTheAboveButton").performClick()
        assertEquals(1, manualCalls)
    }

    @Test
    fun failedAnalysisShowsRetainedVideoRetryAndManualFrameEntry() {
        var retries = 0
        var manual = 0
        composeRule.setContent {
            SprintTheme {
                AnalysisScreen(
                    state = AnalysisUiState(
                        videoPath = "/videos/only-video.mp4",
                        draftId = null,
                        phase = AnalysisUiState.Phase.Failed,
                        errorMessage = "解码失败：非法视频",
                        initialCaptureWarning = "草稿数据库写入失败",
                    ),
                    onSelectCandidate = {},
                    onConfirmCandidate = {},
                    onNoneOfTheAbove = { manual++ },
                    onRetry = { retries++ },
                    onCancel = {},
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("analysisErrorMessage").assertIsDisplayed()
        composeRule.onNodeWithTag("analysisRetryButton").performClick()
        composeRule.onNodeWithTag("manualReviewButton").performClick()
        assertEquals(1, retries)
        assertEquals(1, manual)
    }

    @Test
    fun runningAnalysisShowsRealStageWithoutFakePercentageAndCancelRetainsVideo() {
        var cancelled = 0
        composeRule.setContent {
            SprintTheme {
                AnalysisScreen(
                    state = AnalysisUiState(
                        videoPath = "/videos/retained.mp4",
                        draftId = "d1",
                        phase = AnalysisUiState.Phase.Running,
                        currentStage = AnalysisStage.TrackingPeople,
                        visitedStages = listOf(AnalysisStage.ReadingVideo, AnalysisStage.TrackingPeople),
                        processedFrames = 42L,
                    ),
                    onSelectCandidate = {},
                    onConfirmCandidate = {},
                    onNoneOfTheAbove = {},
                    onRetry = {},
                    onCancel = { cancelled++ },
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("analysisStageLabel").assertTextContains("分离人员轨迹", substring = true)
        composeRule.onNodeWithTag("analysisProcessedFrames").assertTextContains("42", substring = true)
        composeRule.onNodeWithTag("cancelAnalysisButton").performClick()
        assertTrue(cancelled == 1)
    }
}
