package com.sprint.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.data.DraftConfigSnapshot
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
import com.sprint.data.SiteTemplate
import com.sprint.data.StorageUsage
import com.sprint.data.defaultGatePair
import com.sprint.ui.history.HistoryDetailData
import com.sprint.ui.history.HistoryDetailMapper
import com.sprint.ui.history.HistoryDetailScreen
import com.sprint.ui.history.HistoryFilter
import com.sprint.ui.history.HistoryListResult
import com.sprint.ui.history.HistoryScreen
import com.sprint.ui.history.HistoryTrendResult
import com.sprint.ui.history.PbLookup
import com.sprint.ui.history.TrendMetric
import com.sprint.ui.history.TrendPoint
import com.sprint.ui.settings.StorageManagementScreen
import com.sprint.ui.setup.SiteLibraryScreen
import com.sprint.ui.theme.SprintTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)

    private fun row(id: String, speed: Double, runUpCm: Int = 3000, reviewed: Boolean = false): RecordEntity {
        val snap = DraftConfigSnapshotCodec.encode(
            DraftConfigSnapshot(
                siteId = "s1",
                prepSeconds = 50,
                windowSeconds = 60,
                fps = 120,
                reason = "ManualStop",
                gates = defaultGatePair(),
                siteName = "朝阳操场",
                decelMeters = 20.0,
                lensLabel = "主摄",
                videoWidth = 1920,
                videoHeight = 1080,
                actualFps = 119.8,
                qualityWarnings = listOf("光线偏暗"),
            ),
        )
        return RecordEntity(
            id = id,
            status = RecordStatus.CONFIRMED,
            createdAtEpochMs = 1_700_000_000_000L + speed.toLong() * 1000L,
            target = TestTarget.MaxSpeed.name,
            runUpCm = runUpCm,
            distanceMm = 10000,
            videoUri = "/nonexistent/$id.mp4",
            startUs = 1_000_000L,
            finishUs = 1_000_000L + (10.0 / speed * 1_000_000L).toLong(),
            speedMps = speed,
            reviewed = reviewed,
            candidateCount = 3,
            configSnapshotJson = snap,
            confidence = 0.86,
        )
    }

    @Test
    fun historyShowsPbReviewWarningsAndOnlySameProtocolTrend() {
        val older = row("r-old", 8.0)
        val newer = row("r-new", 9.0, reviewed = true)
        var openedId: String? = null
        var metric: TrendMetric? = null
        var selectedFilter: HistoryFilter? = null

        composeRule.setContent {
            SprintTheme {
                HistoryScreen(
                    result = HistoryListResult(
                        records = listOf(newer, older),
                        availableTargets = listOf(TestTarget.MaxSpeed),
                        availableRunUpsCm = listOf(3000),
                        availableDistancesMm = listOf(10000),
                        protocols = listOf(protocol),
                        pbByProtocol = mapOf(protocol to PbLookup(record = newer)),
                    ),
                    filter = HistoryFilter(),
                    trend = HistoryTrendResult(
                        protocol = protocol,
                        metric = TrendMetric.TIME,
                        points = listOf(
                            TrendPoint("r-old", older.createdAtEpochMs, 1.25),
                            TrendPoint("r-new", newer.createdAtEpochMs, 1.111),
                        ),
                    ),
                    trendProtocol = protocol,
                    trendMetric = TrendMetric.TIME,
                    onFilterChange = { selectedFilter = it },
                    onTrendProtocolChange = {},
                    onTrendMetricChange = { metric = it },
                    onOpenDetail = { openedId = it },
                    onRetry = {},
                    onTab = {},
                )
            }
        }

        composeRule.onNodeWithTag("historyRow_r-old").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("historyRow_r-new").assertIsDisplayed()
        composeRule.onNodeWithTag("historyPb_r-new").assertTextContains("PB", substring = true)
        composeRule.onNodeWithTag("historyReviewed_r-new").assertTextContains("人工复核", substring = true)
        composeRule.onNodeWithTag("historyWarning_r-old", true).assertTextContains("光线偏暗", substring = true)
        composeRule.onNodeWithTag("historyThumb_r-old", true).assertIsDisplayed()
        composeRule.onNodeWithTag("historyTrendSummary").assertTextContains("1.25", substring = true)
        composeRule.onNodeWithTag("historyTrendSpeed").performClick()
        composeRule.onNodeWithTag("historyFilterRunUp_2000").assertDoesNotExist()

        composeRule.runOnIdle { assertEquals(TrendMetric.SPEED, metric) }
        composeRule.onNodeWithTag("historyRow_r-old").performClick()
        composeRule.runOnIdle { assertEquals("r-old", openedId) }

        composeRule.onNodeWithTag("historyFilterTarget_GeneralFlying").assertDoesNotExist()
        composeRule.onNodeWithTag("historyFilterClear").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(HistoryFilter(), selectedFilter) }
    }

    @Test
    fun queryFailuresShowIncomparableNotEmptyHistory() {
        composeRule.setContent {
            SprintTheme {
                HistoryScreen(
                    result = HistoryListResult(
                        records = listOf(row("r1", 8.0)),
                        availableTargets = listOf(TestTarget.MaxSpeed),
                        availableRunUpsCm = listOf(3000),
                        availableDistancesMm = listOf(10000),
                        protocols = listOf(protocol),
                        pbByProtocol = mapOf(protocol to PbLookup(failed = true)),
                    ),
                    filter = HistoryFilter(),
                    trend = HistoryTrendResult(protocol, TrendMetric.SPEED, emptyList(), failed = true),
                    trendProtocol = protocol,
                    trendMetric = TrendMetric.SPEED,
                    onFilterChange = {},
                    onTrendProtocolChange = {},
                    onTrendMetricChange = {},
                    onOpenDetail = {},
                    onRetry = {},
                    onTab = {},
                )
            }
        }
        composeRule.onNodeWithTag("historyPb_r1").assertTextContains("不可比较", substring = true)
        composeRule.onNodeWithTag("historyTrendError").assertTextContains("不可比较", substring = true)
    }

    @Test
    fun detailShowsRealSnapshotEvidenceAndConfirmsVideoDeletion() {
        val base = row("detail", 8.0, reviewed = true).copy(
            startUs = 1_020_000L,
            finishUs = 2_270_000L,
            autoStartUs = 1_000_000L,
            autoFinishUs = 2_200_000L,
            confidence = 0.72,
            candidateCount = 5,
        )
        val detail = HistoryDetailMapper.from(base, videoAvailable = false)
        var deletedId: String? = null

        composeRule.setContent {
            SprintTheme {
                HistoryDetailScreen(
                    detail = detail,
                    onBack = {},
                    onDeleteVideoConfirmed = { deletedId = it },
                )
            }
        }

        composeRule.onNodeWithTag("historyDetailSite").performScrollTo().assertTextContains("朝阳操场", substring = true)
        composeRule.onNodeWithTag("historyDetailTimestamps").assertTextContains("1,020,000", substring = true)
        composeRule.onNodeWithTag("historyDetailCandidates").assertTextContains("5", substring = true)
        composeRule.onNodeWithTag("historyDetailLens").assertTextContains("主摄", substring = true)
        composeRule.onNodeWithTag("historyDetailLens").assertTextContains("119.8", substring = true)
        composeRule.onNodeWithTag("historyDetailConfidence").assertTextContains("72", substring = true)
        composeRule.onNodeWithTag("historyDetailManual").assertTextContains("20", substring = true)
        composeRule.onNodeWithTag("historyDetailWarnings").assertTextContains("光线偏暗", substring = true)
        composeRule.onNodeWithTag("historyDeleteVideoButton").performScrollTo().performClick()
        composeRule.onNodeWithTag("historyConfirmDeleteVideoButton").performClick()
        composeRule.runOnIdle { assertEquals("detail", deletedId) }
    }

    @Test
    fun storageBatchSelectionIsExplicitAndDraftsAreProtected() {
        val confirmed = row("formal", 9.0)
        val draft = row("draft", 8.0).copy(status = RecordStatus.DRAFT, speedMps = null, startUs = null, finishUs = null)
        val batches = mutableListOf<Set<String>>()
        var deletedDraft: String? = null

        composeRule.setContent {
            SprintTheme {
                StorageManagementScreen(
                    usage = StorageUsage(100_000L, 2, 60_000L, 40_000L, 0L, 1, 500_000L),
                    records = listOf(confirmed, draft),
                    loading = false,
                    errorMessage = null,
                    onBack = {},
                    onRefresh = {},
                    onBatchDeleteConfirmed = { batches += it },
                    onDeleteDraftConfirmed = { deletedDraft = it },
                )
            }
        }

        composeRule.onNodeWithTag("storageBatchDeleteButton").assertIsNotEnabled()
        composeRule.onNodeWithTag("storageSelect_draft").assertDoesNotExist()
        composeRule.onNodeWithTag("storageSelect_formal").performScrollTo().performClick()
        composeRule.onNodeWithTag("storageBatchDeleteButton").performScrollTo().performClick()
        composeRule.onNodeWithTag("storageConfirmBatchDeleteButton").performClick()
        assertEquals(listOf(setOf("formal")), batches)

        composeRule.onNodeWithTag("storageDeleteDraft_draft").performScrollTo().performClick()
        composeRule.onNodeWithTag("storageConfirmDeleteDraftButton").performClick()
        composeRule.runOnIdle { assertEquals("draft", deletedDraft) }
    }

    @Test
    fun sitesShowLastUsedAndConfirmCopyAndDelete() {
        val site = SiteTemplate(id = "site-a", name = "田径场A", lastUsedAtEpochMs = 1_700_000_000_000L)
        var copied: SiteTemplate? = null
        var deleted: SiteTemplate? = null

        composeRule.setContent {
            SprintTheme {
                SiteLibraryScreen(
                    templates = listOf(site),
                    selectedSiteId = site.id,
                    onNewSite = {},
                    onEditSite = {},
                    onReuseSite = {},
                    onCopySite = { copied = it },
                    onDeleteSite = { deleted = it },
                    onTab = {},
                )
            }
        }
        composeRule.onNodeWithTag("siteLastUsed_site-a").assertTextContains("最近使用", substring = true)
        composeRule.onNodeWithTag("siteCopy_site-a").performScrollTo().performClick()
        composeRule.onNodeWithTag("siteDelete_site-a").performScrollTo().performClick()
        composeRule.onNodeWithTag("siteConfirmDeleteButton").performClick()
        composeRule.runOnIdle {
            assertEquals("site-a", copied?.id)
            assertEquals("site-a", deleted?.id)
        }
    }
}
