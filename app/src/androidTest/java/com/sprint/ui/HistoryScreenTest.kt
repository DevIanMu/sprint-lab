package com.sprint.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.data.DraftConfigSnapshot
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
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

    private fun row(
        id: String,
        speed: Double,
        runUpCm: Int = 3000,
        reviewed: Boolean = false,
        qualityWarnings: List<String> = listOf("光线偏暗"),
    ): RecordEntity {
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
                qualityWarnings = qualityWarnings,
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

    private fun listResult(
        records: List<RecordEntity>,
        protocols: List<ProtocolKey> = listOf(protocol),
        failed: Boolean = false,
    ): HistoryListResult = HistoryListResult(
        records = records,
        availableTargets = listOf(TestTarget.MaxSpeed),
        availableRunUpsCm = listOf(3000),
        availableDistancesMm = listOf(10000),
        protocols = protocols,
        pbByProtocol = emptyMap(),
        failed = failed,
    )

    private fun setHistoryScreen(
        result: HistoryListResult?,
        filter: HistoryFilter = HistoryFilter(),
        trend: HistoryTrendResult? = null,
        trendProtocol: ProtocolKey? = protocol,
        trendMetric: TrendMetric = TrendMetric.SPEED,
        onFilterChange: (HistoryFilter) -> Unit = {},
        onTrendProtocolChange: (ProtocolKey) -> Unit = {},
        onOpenDetail: (String) -> Unit = {},
        onRetry: () -> Unit = {},
    ) {
        composeRule.setContent {
            SprintTheme {
                HistoryScreen(
                    result = result,
                    filter = filter,
                    trend = trend,
                    trendProtocol = trendProtocol,
                    trendMetric = trendMetric,
                    onFilterChange = onFilterChange,
                    onTrendProtocolChange = onTrendProtocolChange,
                    onOpenDetail = onOpenDetail,
                    onRetry = onRetry,
                    onTab = {},
                )
            }
        }
    }

    @Test
    fun historyShowsSpeedCardsBeforeTrendAndCollapsibleFilters() {
        val older = row("r-old", 8.0)
        val newer = row("r-new", 9.0, reviewed = true)
        var openedId: String? = null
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
                    filter = HistoryFilter(target = TestTarget.MaxSpeed, runUpCm = 3000),
                    trend = HistoryTrendResult(
                        protocol = protocol,
                        metric = TrendMetric.SPEED,
                        points = listOf(
                            TrendPoint("r0", 1L, 7.5),
                            TrendPoint("r-old", older.createdAtEpochMs, 8.0),
                            TrendPoint("r-new", newer.createdAtEpochMs, 9.0),
                        ),
                    ),
                    trendProtocol = protocol,
                    trendMetric = TrendMetric.SPEED,
                    onFilterChange = { selectedFilter = it },
                    onTrendProtocolChange = {},
                    onOpenDetail = { openedId = it },
                    onRetry = {},
                    onTab = {},
                )
            }
        }

        composeRule.onNodeWithTag("historyTitle").assertTextContains("记录", substring = true)
        composeRule.onNodeWithTag("historyFilterClear").assertDoesNotExist()
        composeRule.onNodeWithTag("historyFilterRunUp_3000").assertDoesNotExist()
        composeRule.onNodeWithTag("historyFilterSummary").assertTextContains("助跑 30m", substring = true)
        composeRule.onNodeWithTag("historyFilterSummary").assertTextContains("2", substring = true)

        composeRule.onNodeWithTag("historySpeed_r-new", true).assertIsDisplayed().assertTextContains("9.00", substring = true)
        composeRule.onNodeWithTag("historyRow_r-new").assertTextContains("1.11s", substring = true)
        composeRule.onNodeWithTag("historyRow_r-new").assertTextContains("朝阳操场", substring = true)
        composeRule.onNodeWithTag("historyProtocol_r-new", true).assertTextContains("助跑 30m", substring = true)
        composeRule.onNodeWithTag("historyProtocol_r-new", true).assertTextContains("分段 10m", substring = true)
        composeRule.onNodeWithTag("historyPb_r-new").assertTextContains("PB", substring = true)
        composeRule.onNodeWithTag("historyReviewed_r-new").assertTextContains("人工已确认", substring = true)
        composeRule.onNodeWithTag("historyWarning_r-new", true)
            .assertTextContains("质量提示：光线偏暗", substring = true)
        composeRule.onNodeWithTag("historyWarning_r-old", true).assertTextContains("光线偏暗", substring = true)
        composeRule.onNodeWithTag("historyThumb_r-old", true).assertIsDisplayed()

        val rowTop = composeRule.onNodeWithTag("historyRow_r-new", true).fetchSemanticsNode().boundsInRoot.top
        val trendTop = composeRule.onNodeWithTag("historyTrendProtocolLabel", true).fetchSemanticsNode().boundsInRoot.top
        assertTrue(rowTop < trendTop)
        composeRule.onNodeWithTag("historyTrendProtocolLabel").assertTextContains("助跑 30m", substring = true)
        composeRule.onNodeWithTag("historyTrendProtocolLabel").assertTextContains("分段 10m", substring = true)
        composeRule.onNodeWithTag("historyTrendTime").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendSpeed").assertDoesNotExist()

        composeRule.onNodeWithTag("historyFilterToggle").performScrollTo().performClick()
        composeRule.onNodeWithTag("historyFilterRunUp_3000").performScrollTo().assertIsDisplayed().assertTextContains("30m", substring = true)
        composeRule.onNodeWithTag("historyFilterDistance_10000").performScrollTo().assertTextContains("10m", substring = true)
        composeRule.onNodeWithTag("historyFilterClear").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(HistoryFilter(), selectedFilter) }

        composeRule.onNodeWithTag("historyFilterToggle").performScrollTo().performClick()
        composeRule.onNodeWithTag("historyFilterRunUp_3000").assertDoesNotExist()

        composeRule.onNodeWithTag("historyRow_r-old").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals("r-old", openedId) }
    }

    @Test
    fun trendWithTwoPointsShowsNoticeInsteadOfChart() {
        composeRule.setContent {
            SprintTheme {
                HistoryScreen(
                    result = HistoryListResult(
                        records = listOf(row("r1", 8.0), row("r2", 9.0)),
                        availableTargets = listOf(TestTarget.MaxSpeed),
                        availableRunUpsCm = listOf(3000),
                        availableDistancesMm = listOf(10000),
                        protocols = listOf(protocol),
                        pbByProtocol = emptyMap(),
                    ),
                    filter = HistoryFilter(),
                    trend = HistoryTrendResult(
                        protocol = protocol,
                        metric = TrendMetric.SPEED,
                        points = listOf(TrendPoint("r1", 1L, 8.0), TrendPoint("r2", 2L, 9.0)),
                    ),
                    trendProtocol = protocol,
                    trendMetric = TrendMetric.SPEED,
                    onFilterChange = {},
                    onTrendProtocolChange = {},
                    onOpenDetail = {},
                    onRetry = {},
                    onTab = {},
                )
            }
        }
        composeRule.onNodeWithTag("historyTrendChart").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendSummary").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendError").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendNotice")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("再完成 1 条同条件有效记录后显示趋势", substring = true)
    }

    @Test
    fun rowWarningsSeparateRecognitionIncompleteFromFactualAndVideoDeletedBadge() {
        val dimReviewed = row("r-dim", 8.2, reviewed = true, qualityWarnings = listOf("光线偏暗"))
        val mixedReviewed = row(
            "r-mix",
            8.3,
            reviewed = true,
            qualityWarnings = listOf("未找到完整候选", "末端有短时遮挡"),
        )
        val lowConfReviewed = row("r-low", 8.4, reviewed = true, qualityWarnings = listOf("低置信度分流警告")).copy(
            confidence = 0.6,
        )
        val deletedOnly = row("r-del", 8.4, reviewed = true, qualityWarnings = emptyList()).copy(videoDeleted = true)
        val clean = row("r-clean", 8.6, qualityWarnings = emptyList())
        val records = listOf(clean, deletedOnly, lowConfReviewed, mixedReviewed, dimReviewed)
        setHistoryScreen(
            result = listResult(records),
            trend = HistoryTrendResult(protocol, TrendMetric.SPEED, emptyList(), failed = true),
            trendProtocol = protocol,
        )

        composeRule.onNodeWithTag("historyWarning_r-dim", true).performScrollTo()
            .assertTextContains("质量提示：光线偏暗", substring = true)
            .assert(hasText("自动识别不完整", substring = true).not())

        composeRule.onNodeWithTag("historyWarning_r-mix", true).performScrollTo()
            .assertTextContains("自动识别不完整，结果经人工确认", substring = true)
            .assertTextContains("末端有短时遮挡", substring = true)

        composeRule.onNodeWithTag("historyWarning_r-low", true).performScrollTo()
            .assertTextContains("自动识别不完整，结果经人工确认", substring = true)

        composeRule.onNodeWithTag("historyVideoDeleted_r-del", true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("historyWarning_r-del", true).assertDoesNotExist()
        composeRule.onNodeWithTag("historyRow_r-del")
            .assert(hasText("自动识别不完整", substring = true).not())
            .assert(hasText("质量警告：", substring = true).not())
            .assert(hasText("质量提示：", substring = true).not())

        composeRule.onNodeWithTag("historyNoWarning_r-clean", true).performScrollTo().assertIsDisplayed()
            .assert(hasText("候选", substring = true).not())
    }

    @Test
    fun trendProtocolPillsDistinguishTargetsAndPassProtocolIdentity() {
        val maxProtocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
        val generalProtocol = ProtocolKey(TestTarget.GeneralFlying, 3000, 10000)
        val generalRecord = row("g1", 9.2).copy(target = TestTarget.GeneralFlying.name)
        val points = listOf(TrendPoint("r1", 1L, 8.0), TrendPoint("r2", 2L, 8.5), TrendPoint("r3", 3L, 9.0))
        var selectedProtocol by mutableStateOf<ProtocolKey?>(null)
        setHistoryScreen(
            result = listResult(listOf(generalRecord, row("r1", 8.0)), protocols = listOf(maxProtocol, generalProtocol)),
            trend = HistoryTrendResult(maxProtocol, TrendMetric.SPEED, points),
            trendProtocol = maxProtocol,
            onTrendProtocolChange = { selectedProtocol = it },
        )

        composeRule.onNodeWithTag("historyTrendSummary").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("historyTrendProtocolLabel").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("historyTrendProtocol_${maxProtocol.target.name}_3000_10000")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("最高速度分段", substring = true)
        composeRule.onNodeWithTag("historyTrendProtocol_GeneralFlying_3000_10000")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("普通行进间", substring = true)
            .performClick()

        composeRule.runOnIdle { assertEquals(generalProtocol, selectedProtocol) }
    }

    @Test
    fun mismatchedTrendProtocolShowsLoadingNotStaleChart() {
        val staleProtocol = protocol.copy(runUpCm = 2000)
        setHistoryScreen(
            result = listResult(listOf(row("r1", 8.0))),
            trend = HistoryTrendResult(
                staleProtocol,
                TrendMetric.SPEED,
                listOf(TrendPoint("r1", 1L, 8.0), TrendPoint("r2", 2L, 9.0), TrendPoint("r3", 3L, 10.0)),
            ),
            trendProtocol = protocol,
        )
        composeRule.onNodeWithTag("historyTrendLoading").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("historyTrendChart").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendSummary").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendNotice").assertDoesNotExist()
    }

    @Test
    fun mismatchedTrendMetricShowsLoadingNotStaleChart() {
        setHistoryScreen(
            result = listResult(listOf(row("r1", 8.0))),
            trend = HistoryTrendResult(
                protocol,
                TrendMetric.TIME,
                listOf(TrendPoint("r1", 1L, 1.25), TrendPoint("r2", 2L, 1.11), TrendPoint("r3", 3L, 1.0)),
            ),
            trendProtocol = protocol,
            trendMetric = TrendMetric.SPEED,
        )
        composeRule.onNodeWithTag("historyTrendLoading").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("historyTrendChart").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendSummary").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendNotice").assertDoesNotExist()
    }

    @Test
    fun trendWithThreePointsShowsChartAndSummary() {
        composeRule.setContent {
            SprintTheme {
                HistoryScreen(
                    result = HistoryListResult(
                        records = listOf(row("r1", 8.0), row("r2", 9.0), row("r3", 10.0)),
                        availableTargets = listOf(TestTarget.MaxSpeed),
                        availableRunUpsCm = listOf(3000),
                        availableDistancesMm = listOf(10000),
                        protocols = listOf(protocol),
                        pbByProtocol = emptyMap(),
                    ),
                    filter = HistoryFilter(),
                    trend = HistoryTrendResult(
                        protocol = protocol,
                        metric = TrendMetric.SPEED,
                        points = listOf(TrendPoint("r1", 1L, 8.0), TrendPoint("r2", 2L, 9.0), TrendPoint("r3", 3L, 10.0)),
                    ),
                    trendProtocol = protocol,
                    trendMetric = TrendMetric.SPEED,
                    onFilterChange = {},
                    onTrendProtocolChange = {},
                    onOpenDetail = {},
                    onRetry = {},
                    onTab = {},
                )
            }
        }
        composeRule.onNodeWithTag("historyTrendNotice").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendChart").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("historyTrendSummary").assertTextContains("共 3 条", substring = true)
        composeRule.onNodeWithTag("historyTrendSummary").assertTextContains("m/s", substring = true)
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
                    trend = HistoryTrendResult(
                        protocol,
                        TrendMetric.SPEED,
                        listOf(TrendPoint("r1", 1L, 8.0), TrendPoint("r2", 2L, 9.0), TrendPoint("r3", 3L, 10.0)),
                        failed = true,
                    ),
                    trendProtocol = protocol,
                    trendMetric = TrendMetric.SPEED,
                    onFilterChange = {},
                    onTrendProtocolChange = {},
                    onOpenDetail = {},
                    onRetry = {},
                    onTab = {},
                )
            }
        }
        composeRule.onNodeWithTag("historyPb_r1").assertTextContains("不可比较", substring = true)
        composeRule.onNodeWithTag("historyTrendError")
            .performScrollTo()
            .assertTextContains("不可比较", substring = true)
        composeRule.onNodeWithTag("historyTrendNotice").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendChart").assertDoesNotExist()
    }

    @Test
    fun trendEmptyHistoryShowsNoProtocolInsteadOfLoading() {
        setHistoryScreen(
            result = listResult(emptyList(), protocols = emptyList()),
            trend = null,
            trendProtocol = null,
        )
        composeRule.onNodeWithTag("historyTrendNoProtocol")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("当前筛选条件下暂无可比较协议", substring = true)
        composeRule.onNodeWithTag("historyTrendLoading").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendError").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendNotice").assertDoesNotExist()
    }

    @Test
    fun trendFilteredEmptyShowsNoProtocolInsteadOfLoading() {
        setHistoryScreen(
            result = listResult(emptyList(), protocols = emptyList()),
            filter = HistoryFilter(distanceMm = 20000),
            trend = null,
            trendProtocol = null,
        )
        composeRule.onNodeWithTag("historyFilterSummary").assertTextContains("分段 20m", substring = true)
        composeRule.onNodeWithTag("historyTrendNoProtocol")
            .performScrollTo()
            .assertTextContains("当前筛选条件下暂无可比较协议", substring = true)
        composeRule.onNodeWithTag("historyTrendLoading").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendError").assertDoesNotExist()
    }

    @Test
    fun trendLoadingOnlyWhileTrendQueryInFlight() {
        setHistoryScreen(
            result = listResult(listOf(row("r1", 8.0))),
            trend = null,
            trendProtocol = protocol,
        )
        composeRule.onNodeWithTag("historyTrendLoading")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("趋势读取中", substring = true)
        composeRule.onNodeWithTag("historyTrendNoProtocol").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendNotice").assertDoesNotExist()
    }

    @Test
    fun listFailureShowsTrendIncomparableAndRetryWorks() {
        var retries = 0
        setHistoryScreen(
            result = listResult(emptyList(), protocols = emptyList(), failed = true),
            trend = null,
            trendProtocol = null,
            onRetry = { retries++ },
        )
        composeRule.onNodeWithTag("historyListError").performScrollTo().assertTextContains("不可比较", substring = true)
        composeRule.onNodeWithTag("historyRetryButton").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(1, retries) }
        composeRule.onNodeWithTag("historyTrendError").performScrollTo().assertTextContains("不可比较", substring = true)
        composeRule.onNodeWithTag("historyTrendLoading").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendNoProtocol").assertDoesNotExist()
    }

    @Test
    fun trendZeroAndOnePointsShowMatchingNotices() {
        setHistoryScreen(
            result = listResult(listOf(row("r1", 8.0))),
            trend = HistoryTrendResult(protocol, TrendMetric.SPEED, emptyList(), failed = false),
            trendProtocol = protocol,
        )
        composeRule.onNodeWithTag("historyTrendNotice")
            .performScrollTo()
            .assertTextContains("再完成 3 条同条件有效记录后显示趋势", substring = true)
        composeRule.onNodeWithTag("historyTrendChart").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendSummary").assertDoesNotExist()
    }

    @Test
    fun trendWithOnePointShowsNoticeWithTwoRemaining() {
        setHistoryScreen(
            result = listResult(listOf(row("r1", 8.0))),
            trend = HistoryTrendResult(protocol, TrendMetric.SPEED, listOf(TrendPoint("r1", 1L, 8.0)), failed = false),
            trendProtocol = protocol,
        )
        composeRule.onNodeWithTag("historyTrendNotice")
            .performScrollTo()
            .assertTextContains("再完成 2 条同条件有效记录后显示趋势", substring = true)
        composeRule.onNodeWithTag("historyTrendChart").assertDoesNotExist()
    }

    @Test
    fun trendFailedWithFewerThanThreePointsShowsErrorNotNotice() {
        setHistoryScreen(
            result = listResult(listOf(row("r1", 8.0))),
            trend = HistoryTrendResult(protocol, TrendMetric.SPEED, listOf(TrendPoint("r1", 1L, 8.0)), failed = true),
            trendProtocol = protocol,
        )
        composeRule.onNodeWithTag("historyTrendError").performScrollTo().assertTextContains("不可比较", substring = true)
        composeRule.onNodeWithTag("historyTrendNotice").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendChart").assertDoesNotExist()
        composeRule.onNodeWithTag("historyTrendLoading").assertDoesNotExist()
    }

    @Test
    fun detailShowsUnreviewedCopyForUnreviewedRecord() {
        val base = row("detail-un", 8.0, reviewed = false).copy(
            autoStartUs = 1_000_000L,
            autoFinishUs = 2_200_000L,
            candidateCount = 5,
        )
        val detail = HistoryDetailMapper.from(base, videoAvailable = false)
        composeRule.setContent {
            SprintTheme {
                HistoryDetailScreen(detail = detail, onBack = {}, onDeleteVideoConfirmed = {})
            }
        }
        composeRule.onNodeWithTag("historyDetailManual").performScrollTo()
            .assertTextContains("未经人工复核", substring = true)
            .assert(hasText("人工已确认", substring = true).not())
        composeRule.onNodeWithTag("historyDetailCandidates").assertTextContains("5", substring = true)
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
        composeRule.onNodeWithTag("historyDetailTimestamps").assertTextContains("2,270,000", substring = true)
        composeRule.onNodeWithTag("historyDetailTimestamps").assertTextContains("1,000,000", substring = true)
        composeRule.onNodeWithTag("historyDetailTimestamps").assertTextContains("2,200,000", substring = true)
        composeRule.onNodeWithTag("historyDetailCandidates").assertTextContains("5", substring = true)
        composeRule.onNodeWithTag("historyDetailLens").assertTextContains("主摄", substring = true)
        composeRule.onNodeWithTag("historyDetailLens").assertTextContains("119.8", substring = true)
        composeRule.onNodeWithTag("historyDetailConfidence").assertTextContains("72", substring = true)
        composeRule.onNodeWithTag("historyDetailManual").assertTextContains("人工已确认", substring = true)
        composeRule.onNodeWithTag("historyDetailManual").assertTextContains("+20.0 ms", substring = true)
        composeRule.onNodeWithTag("historyDetailManual").assertTextContains("+70.0 ms", substring = true)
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
    fun detailDeleteRecordConfirmsCancelAndConfirmWithoutTouchingVideo() {
        val base = row("manage-del", 8.0, reviewed = true)
        val detail = HistoryDetailMapper.from(base, videoAvailable = true)
        var deletedId: String? = null

        composeRule.setContent {
            SprintTheme {
                HistoryDetailScreen(
                    detail = detail,
                    onBack = {},
                    onDeleteVideoConfirmed = {},
                    onDeleteRecord = { deletedId = it },
                )
            }
        }

        composeRule.onNodeWithTag("historyDeleteRecordButton").performScrollTo().performClick()
        composeRule.onNodeWithTag("historyDeleteRecordDialog").assertIsDisplayed()
        composeRule.onNodeWithText("原视频文件保留在设备中", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("historyCancelDeleteRecordButton").performClick()
        composeRule.runOnIdle { assertEquals(null, deletedId) }
        composeRule.onNodeWithTag("historyDeleteRecordDialog").assertDoesNotExist()

        composeRule.onNodeWithTag("historyDeleteRecordButton").performScrollTo().performClick()
        composeRule.onNodeWithTag("historyConfirmDeleteRecordButton").performClick()
        composeRule.runOnIdle { assertEquals("manage-del", deletedId) }
    }

    @Test
    fun detailReReviewEnabledOnlyWithAvailableVerifiedGatesAndVideo() {
        val enabledRecord = row("re-ok", 8.0, reviewed = true)
        var currentDetail by mutableStateOf(HistoryDetailMapper.from(enabledRecord, videoAvailable = true))
        var reReviewId: String? = null
        composeRule.setContent {
            SprintTheme {
                HistoryDetailScreen(
                    detail = currentDetail,
                    onBack = {},
                    onDeleteVideoConfirmed = {},
                    onReReview = { reReviewId = it },
                )
            }
        }
        composeRule.onNodeWithTag("historyReReviewButton").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals("re-ok", reReviewId) }

        composeRule.runOnIdle {
            currentDetail = HistoryDetailMapper.from(enabledRecord.copy(videoDeleted = true))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("historyReReviewButton").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("historyReReviewDisabledHint").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun historyListCardsDoNotContainDeleteOrReReviewButtons() {
        setHistoryScreen(
            result = listResult(listOf(row("r1", 8.0), row("r2", 9.0))),
        )
        composeRule.onNodeWithTag("historyRow_r1").assertIsDisplayed()
        composeRule.onNodeWithTag("historyDeleteRecordButton").assertDoesNotExist()
        composeRule.onNodeWithTag("historyReReviewButton").assertDoesNotExist()
        composeRule.onNodeWithTag("historyDeleteRecordButton_r1").assertDoesNotExist()
    }
}
