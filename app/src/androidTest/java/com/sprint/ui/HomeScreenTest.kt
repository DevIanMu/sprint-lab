package com.sprint.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sprint.data.RecordDao
import com.sprint.data.RecordEntity
import com.sprint.data.RunningDirection
import com.sprint.data.SiteTemplate
import com.sprint.data.SprintDatabase
import com.sprint.data.SprintRepository
import com.sprint.ui.components.formatFriendlyDateTime
import com.sprint.ui.theme.SprintTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: SprintDatabase
    private lateinit var repository: SprintRepository

    private val site = SiteTemplate(
        id = "site-1",
        name = "朝阳操场",
        runUpMeters = 30.0,
        distanceMeters = 10.0,
        decelMeters = 20.0,
        fps = 120,
        direction = RunningDirection.RightToLeft,
    )

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, SprintDatabase::class.java).build()
        repository = SprintRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun existingSiteShowsSinglePrimaryFlowAndChangeSite() {
        var startedSiteId: String? = null
        var settingsOpened = false
        var lastTab: SprintDestination? = null

        composeRule.setContent {
            SprintTheme {
                HomeScreen(
                    selectedTemplate = site,
                    sprintRepo = repository,
                    onStartTest = { startedSiteId = it.id },
                    onCreateSite = {},
                    onOpenSettings = { settingsOpened = true },
                    onTab = { lastTab = it },
                )
            }
        }

        composeRule.onNodeWithTag("homeTitle").assertIsDisplayed().assertTextContains("测速")
        composeRule.onNodeWithText("朝阳操场 · 10m 分段").assertIsDisplayed()
        composeRule.onNodeWithText("助跑 30m · 减速 20m").assertDoesNotExist()
        composeRule.onNodeWithText("120fps", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("1920×1080").assertDoesNotExist()
        composeRule.onNodeWithText("右→左", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag("homeDiagnosticsButton").assertDoesNotExist()
        composeRule.onNodeWithTag("homeEditSiteButton").assertDoesNotExist()
        composeRule.onNodeWithTag("homeNewSiteButton").assertDoesNotExist()
        composeRule.onNodeWithText("SprintLab").assertDoesNotExist()
        composeRule.onNodeWithText("Camera2", substring = true).assertDoesNotExist()

        composeRule.onNodeWithTag("homePrimaryCta").performClick()
        assertEquals(site.id, startedSiteId)

        composeRule.onNodeWithTag("homeChangeSiteButton").performScrollTo().performClick()
        assertTrue(lastTab is SprintDestination.Sites)

        composeRule.onNodeWithTag("homeSettingsButton").performClick()
        assertTrue(settingsOpened)
    }

    @Test
    fun emptySiteStateOffersCreateAndCalibrate() {
        var createClicked = false
        composeRule.setContent {
            SprintTheme {
                HomeScreen(
                    selectedTemplate = null,
                    sprintRepo = repository,
                    onStartTest = {},
                    onCreateSite = { createClicked = true },
                    onOpenSettings = {},
                    onTab = {},
                )
            }
        }

        composeRule.onNodeWithText("创建一次场地标定并保存参考构图与门线后，之后每次测速可直接从首页开始。", substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("homePrimaryCta")
            .assertIsDisplayed()
            .assertTextContains("创建场地并标定")
            .performClick()
        assertTrue(createClicked)
        composeRule.onNodeWithTag("homePbSummary").assertDoesNotExist()
        composeRule.onNodeWithTag("homeChangeSiteButton").assertDoesNotExist()
    }

    @Test
    fun validConfirmedPbShowsSpeedTimeReviewedAndFriendlyDate() = runBlocking {
        val draft = repository.createDraft(
            protocol = site.protocolKey,
            videoUri = "file:///videos/pb.mp4",
            createdAtEpochMs = System.currentTimeMillis(),
        )
        val confirmed = repository.confirm(
            id = draft.id,
            startUs = 1_000_000L,
            finishUs = 2_250_000L,
            speedMps = 8.0,
            reviewed = true,
        )

        setHomeContent(site)
        waitForPbText("8.00")
        composeRule.onNodeWithTag("homePbSummary").assertTextContains("同条件最佳", substring = true)
        composeRule.onNodeWithTag("homePbSummary").assertTextContains("8.00", substring = true)
        composeRule.onNodeWithTag("homePbDetails", true).assertTextContains("1.25s", substring = true)
        composeRule.onNodeWithTag("homePbDetails", true).assert(hasText("人工已确认", substring = true).not())
        composeRule.onNodeWithTag("homePbDetails", true)
            .assertTextContains(formatFriendlyDateTime(confirmed.createdAtEpochMs), substring = true)
        composeRule.onNodeWithTag("homeLatestSummary").assertTextContains("上次测试", substring = true)

        val ctaBounds = composeRule.onNodeWithTag("homePrimaryCta").fetchSemanticsNode().boundsInRoot
        val pbBottom = composeRule.onNodeWithTag("homePbSummary").fetchSemanticsNode().boundsInRoot.bottom
        val tabTop = composeRule.onNodeWithTag("navTab_home").fetchSemanticsNode().boundsInRoot.top
        assertTrue(pbBottom < ctaBounds.top)
        assertTrue(ctaBounds.bottom <= tabTop + 1f)
        composeRule.onNodeWithTag("homePrimaryCta").assertIsDisplayed().performClick()
        Unit
    }

    @Test
    fun confirmedUnreviewedPbOmitsReviewedLabel() = runBlocking {
        val draft = repository.createDraft(protocol = site.protocolKey)
        repository.confirm(
            id = draft.id,
            startUs = 1_000_000L,
            finishUs = 2_000_000L,
            speedMps = 10.0,
            reviewed = false,
        )

        setHomeContent(site)
        waitForPbText("10.00")
        composeRule.onNodeWithTag("homePbDetails", true).assert(hasText("人工已确认", substring = true).not())
        composeRule.onNodeWithTag("homeLatestSummary").assertIsDisplayed()
        Unit
    }

    @Test
    fun unconfirmedDraftDoesNotProducePb() = runBlocking {
        repository.createDraft(protocol = site.protocolKey, videoUri = "file:///videos/draft.mp4")

        setHomeContent(site)
        waitForPbText("完成第一次有效测试后，在这里查看最佳成绩")
    }

    @Test
    fun loadingPbStateShowsLoadingSummary() {
        composeRule.setContent {
            SprintTheme {
                HomePbSection(state = null, distanceMeters = site.distanceMeters)
            }
        }

        composeRule.onNodeWithTag("homePbSummary")
            .assertIsDisplayed()
            .assertTextContains("PB 读取中…", substring = true)
    }

    @Test
    fun failedPbQueryShowsFailureAndStartTestStillWorks() {
        var startedSiteId: String? = null
        val failingDao = object : RecordDao by database.recordDao() {
            override suspend fun bestConfirmed(
                target: String,
                runUpCm: Int,
                distanceMm: Int,
            ): RecordEntity? = throw IllegalStateException("Injected PB query failure")
        }
        val failingRepository = SprintRepository(failingDao)

        composeRule.setContent {
            SprintTheme {
                HomeScreen(
                    selectedTemplate = site,
                    sprintRepo = failingRepository,
                    onStartTest = { startedSiteId = it.id },
                    onCreateSite = {},
                    onOpenSettings = {},
                    onTab = {},
                )
            }
        }

        waitForPbText("PB 查询异常，暂不可比较")
        composeRule.onNodeWithTag("homePrimaryCta").assertIsDisplayed().performClick()
        assertEquals(site.id, startedSiteId)
    }

    @Test
    fun switchingSitesReloadsPbInsteadOfKeepingPreviousSitePb() = runBlocking {
        val secondSite = site.copy(id = "site-2", name = "北操场", distanceMeters = 20.0)
        val thirdSite = site.copy(id = "site-3", name = "西操场", distanceMeters = 30.0)

        val firstDraft = repository.createDraft(protocol = site.protocolKey)
        repository.confirm(firstDraft.id, 1_000_000L, 2_250_000L, speedMps = 8.0, reviewed = true)
        val secondDraft = repository.createDraft(protocol = secondSite.protocolKey)
        repository.confirm(secondDraft.id, 1_000_000L, 3_000_000L, speedMps = 10.0, reviewed = false)

        var currentSite by mutableStateOf(site)
        composeRule.setContent {
            SprintTheme {
                HomeScreen(
                    selectedTemplate = currentSite,
                    sprintRepo = repository,
                    onStartTest = {},
                    onCreateSite = {},
                    onOpenSettings = {},
                    onTab = {},
                )
            }
        }

        waitForPbText("8.00")
        composeRule.runOnIdle { currentSite = secondSite }
        waitForPbText("10.00")
        composeRule.onNodeWithTag("homePbSummary").assert(hasText("8.00", substring = true).not())

        composeRule.runOnIdle { currentSite = thirdSite }
        waitForPbText("完成第一次有效测试后，在这里查看最佳成绩")
        composeRule.onNodeWithTag("homePbSummary").assert(hasText("10.00", substring = true).not())
        Unit
    }

    @Test
    fun importVideoButtonOffersSecondaryEntryInBothSiteStates() {
        var importClicks = 0
        var currentSite by mutableStateOf<SiteTemplate?>(site)
        composeRule.setContent {
            SprintTheme {
                HomeScreen(
                    selectedTemplate = currentSite,
                    sprintRepo = repository,
                    onStartTest = {},
                    onCreateSite = {},
                    onOpenSettings = {},
                    onTab = {},
                    onImportVideo = { importClicks++ },
                )
            }
        }

        composeRule.onNodeWithTag("homeImportVideoButton")
            .assertIsDisplayed()
            .assertTextContains("导入视频")
            .performClick()
        composeRule.runOnIdle { assertEquals(1, importClicks) }
        composeRule.onNodeWithTag("homePrimaryCta").assertTextContains("开始测试")
        composeRule.onNodeWithTag("homeImportStatus").assertDoesNotExist()

        composeRule.runOnIdle { currentSite = null }
        composeRule.onNodeWithTag("homeImportVideoButton")
            .assertIsDisplayed()
            .performClick()
        composeRule.runOnIdle { assertEquals(2, importClicks) }
        composeRule.onNodeWithTag("homeChangeSiteButton").assertDoesNotExist()
    }

    private fun setHomeContent(selected: SiteTemplate?) {
        composeRule.setContent {
            SprintTheme {
                HomeScreen(
                    selectedTemplate = selected,
                    sprintRepo = repository,
                    onStartTest = {},
                    onCreateSite = {},
                    onOpenSettings = {},
                    onTab = {},
                )
            }
        }
    }

    private fun waitForPbText(expected: String) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(expected, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("homePbSummary").assertTextContains(expected, substring = true)
    }
}
