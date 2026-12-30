package com.sprint.ui

import com.sprint.data.SiteTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShootingOrientationTest {
    private val site = SiteTemplate(id = "site-1", name = "测试场地")

    @Test
    fun setupConfirmCaptureAndReviewDefaultToLandscape() {
        val landscapeDestinations = listOf(
            SprintDestination.Setup(),
            SprintDestination.Setup(siteId = site.id),
            SprintDestination.Confirm(site),
            SprintDestination.Capture(site),
            SprintDestination.ImportSetup(draftId = "draft-1", videoPath = "/videos/a.mp4"),
            SprintDestination.Review(
                draftId = "draft-1",
                videoPath = "/videos/a.mp4",
                startUs = 1_000_000L,
                finishUs = 1_200_000L,
            ),
        )

        landscapeDestinations.forEach { dest ->
            assertTrue("Expected landscape for $dest", isLandscapeShootingDestination(dest))
        }
    }

    @Test
    fun informationAnalysisAndResultPagesAreNotLandscape() {
        val portraitOrUnspecifiedDestinations = listOf(
            SprintDestination.Home(),
            SprintDestination.Sites(),
            SprintDestination.History(),
            SprintDestination.HistoryDetail(recordId = "rec-1"),
            SprintDestination.Storage(),
            SprintDestination.Settings(),
            SprintDestination.Diagnostics(),
            SprintDestination.Analysis(draftId = "draft-1", videoPath = "/videos/a.mp4"),
            SprintDestination.Result(
                draftId = "draft-1",
                videoPath = "/videos/a.mp4",
                startUs = 1_000_000L,
                finishUs = 1_200_000L,
                reviewed = true,
                lowConfidence = false,
                candidateCount = 2,
            ),
        )

        portraitOrUnspecifiedDestinations.forEach { dest ->
            assertFalse("Expected non-landscape for $dest", isLandscapeShootingDestination(dest))
        }
    }

    @Test
    fun shootingDestinationsMapToSensorLandscapePolicy() {
        val destinations = listOf(
            SprintDestination.Setup(),
            SprintDestination.Confirm(site),
            SprintDestination.Capture(site),
            SprintDestination.ImportSetup(draftId = "draft-1", videoPath = "/videos/a.mp4"),
            SprintDestination.Review(null, null, null, null),
        )

        destinations.forEach { destination ->
            assertEquals(ScreenOrientationPolicy.SensorLandscape, screenOrientationPolicy(destination))
        }
    }

    @Test
    fun informationAnalysisResultAndStorageMapToPortraitPolicy() {
        val destinations = listOf(
            SprintDestination.Home(),
            SprintDestination.Sites(),
            SprintDestination.History(),
            SprintDestination.HistoryDetail("record-1"),
            SprintDestination.Storage(),
            SprintDestination.Settings(),
            SprintDestination.Diagnostics(),
            SprintDestination.Analysis("draft-1", "/videos/draft-1.mp4"),
            SprintDestination.Result("draft-1", "/videos/draft-1.mp4", 1L, 2L, true, false, 1),
        )

        destinations.forEach { destination ->
            assertEquals(ScreenOrientationPolicy.Portrait, screenOrientationPolicy(destination))
        }
    }

    @Test
    fun classificationDependsOnDestinationTypeRatherThanPayload() {
        assertTrue(isLandscapeShootingDestination(SprintDestination.Confirm(site, entryId = "fixed-entry")))
        assertFalse(isLandscapeShootingDestination(SprintDestination.HistoryDetail(recordId = "setup-confirm", entryId = "fixed-entry")))
        assertTrue(
            isLandscapeShootingDestination(
                SprintDestination.Review(
                    draftId = null,
                    videoPath = null,
                    startUs = null,
                    finishUs = null,
                    lowConfidence = false,
                    candidateCount = 0,
                ),
            ),
        )
    }
}
