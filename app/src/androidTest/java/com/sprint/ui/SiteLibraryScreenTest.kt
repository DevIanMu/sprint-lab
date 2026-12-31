package com.sprint.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sprint.data.SiteTemplate
import com.sprint.ui.setup.SiteLibraryScreen
import com.sprint.ui.theme.SprintTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SiteLibraryScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun sitesShowLastUsedAndConfirmCopyAndDelete() {
        val site = SiteTemplate(id = "site-a", name = "田径场A", distanceMeters = 10.0, lastUsedAtEpochMs = 1_700_000_000_000L)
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
        composeRule.onNodeWithTag("siteLastUsed_site-a").assertDoesNotExist()
        composeRule.onNodeWithTag("siteDetails_site-a").assertDoesNotExist()
        composeRule.onAllNodesWithText("助跑", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("田径场A · 10m").assertExists()

        composeRule.onNodeWithTag("siteDetailsToggle_site-a").performScrollTo().performClick()
        composeRule.onNodeWithTag("siteLastUsed_site-a").performScrollTo().assertTextContains("最近使用", substring = true)
        composeRule.onNodeWithTag("siteDetails_site-a").assertIsDisplayed()
        composeRule.onAllNodesWithText("助跑", substring = true).assertCountEquals(1)

        composeRule.onNodeWithTag("siteDetailsToggle_site-a").performScrollTo().performClick()
        composeRule.onNodeWithTag("siteLastUsed_site-a").assertDoesNotExist()

        composeRule.onNodeWithTag("siteMore_site-a").performScrollTo().performClick()
        composeRule.onNodeWithTag("siteCopy_site-a").performClick()
        composeRule.onNodeWithTag("siteCopy_site-a").assertDoesNotExist()

        composeRule.onNodeWithTag("siteMore_site-a").performScrollTo().performClick()
        composeRule.onNodeWithTag("siteDelete_site-a").performClick()
        composeRule.runOnIdle { assertNull(deleted) }
        composeRule.onNodeWithTag("siteCancelDeleteButton").performClick()
        composeRule.runOnIdle { assertNull(deleted) }

        composeRule.onNodeWithTag("siteMore_site-a").performScrollTo().performClick()
        composeRule.onNodeWithTag("siteDelete_site-a").performClick()
        composeRule.onNodeWithTag("siteConfirmDeleteButton").performClick()

        composeRule.runOnIdle {
            assertEquals("site-a", copied?.id)
            assertEquals("site-a", deleted?.id)
        }
    }

    @Test
    fun titlesDistinguishDistancesAndUseEditActionsWork() {
        val site5 = SiteTemplate(id = "site-5", name = "田径场A", distanceMeters = 5.0, runUpMeters = 30.0, fps = 60)
        val site10 = SiteTemplate(id = "site-10", name = "田径场A", distanceMeters = 10.0, runUpMeters = 30.0, fps = 60)
        var reused: SiteTemplate? = null
        var edited: SiteTemplate? = null
        var newClicked = false

        composeRule.setContent {
            SprintTheme {
                SiteLibraryScreen(
                    templates = listOf(site10, site5),
                    selectedSiteId = site5.id,
                    onNewSite = { newClicked = true },
                    onEditSite = { edited = it },
                    onReuseSite = { reused = it },
                    onCopySite = {},
                    onDeleteSite = {},
                    onTab = {},
                )
            }
        }

        composeRule.onNodeWithText("修改或删除模板，不影响已保存的历史成绩").assertExists()
        composeRule.onNodeWithText("田径场A · 5m").assertExists()
        composeRule.onNodeWithText("田径场A · 10m").assertExists()
        composeRule.onAllNodesWithContentDescription("田径场A更多操作").assertCountEquals(2)

        composeRule.onNodeWithTag("siteReuse_site-5").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals("site-5", reused?.id) }

        composeRule.onNodeWithTag("siteMore_site-10").performScrollTo().performClick()
        composeRule.onNodeWithTag("siteEdit_site-10").assertIsDisplayed()
        composeRule.onNodeWithTag("siteEdit_site-10").performClick()
        composeRule.onNodeWithTag("siteEdit_site-10").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals("site-10", edited?.id) }

        composeRule.onNodeWithTag("sitesNewButton").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(true, newClicked) }
    }

    @Test
    fun moreButtonsExposeDistinctNamesInContentDescription() {
        val siteA = SiteTemplate(id = "site-a", name = "田径场A")
        val siteB = SiteTemplate(id = "site-b", name = "东操场")

        composeRule.setContent {
            SprintTheme {
                SiteLibraryScreen(
                    templates = listOf(siteA, siteB),
                    selectedSiteId = null,
                    onNewSite = {},
                    onEditSite = {},
                    onReuseSite = {},
                    onCopySite = {},
                    onDeleteSite = {},
                    onTab = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription("田径场A更多操作").assertExists()
        composeRule.onNodeWithContentDescription("东操场更多操作").assertExists()
        composeRule.onNodeWithTag("siteMore_site-a").assertExists()
        composeRule.onNodeWithTag("siteMore_site-b").assertExists()
    }

    @Test
    fun emptyStateShowsCreateEntryWithoutSiteCardsOrMenus() {
        var newClicked = false

        composeRule.setContent {
            SprintTheme {
                SiteLibraryScreen(
                    templates = emptyList(),
                    selectedSiteId = null,
                    onNewSite = { newClicked = true },
                    onEditSite = {},
                    onReuseSite = {},
                    onCopySite = {},
                    onDeleteSite = {},
                    onTab = {},
                )
            }
        }

        composeRule.onNodeWithText("暂无保存的场地模板，可新建并完成首次标定。").assertExists()
        composeRule.onAllNodesWithText("使用").assertCountEquals(0)
        composeRule.onNodeWithTag("siteMore_site-a").assertDoesNotExist()
        composeRule.onNodeWithTag("sitesNewButton").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(true, newClicked) }
    }
}
