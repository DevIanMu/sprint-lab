package com.sprint.ui

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import com.sprint.data.DraftConfigSnapshot
import com.sprint.data.DraftConfigSnapshotCodec
import com.sprint.data.DraftMeasurementConfigStore
import com.sprint.data.RecordEntity
import com.sprint.data.RecordStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SprintNavHostTest {
    @Test
    fun `database failure message distinguishes retained video from persisted draft`() {
        val failure = analysisDraftStatusMessage(
            draftId = null,
            recoveryDraftId = "recovery-1",
            videoPath = "/videos/recovery-1.mp4",
            errorMessage = "Room insert failed",
        )

        assertTrue(failure.contains("视频已保留，但草稿数据库写入失败"))
        assertTrue(failure.contains("尚未写入数据库"))
        assertFalse(failure.contains("已写入本地草稿 ID"))

        val success = analysisDraftStatusMessage(
            draftId = "draft-1",
            recoveryDraftId = null,
            videoPath = "/videos/draft-1.mp4",
            errorMessage = null,
        )
        assertTrue(success.contains("已写入本地草稿 ID：draft-1"))
    }

    @Test
    fun `preferred video path prefers existing captured file over missing draft uri`() {
        val tmp = java.nio.file.Files.createTempFile("sprint-nav-video", ".mp4").toFile()
        try {
            tmp.writeText("video")
            assertEquals(tmp.absolutePath, preferredDraftVideoPath("/nonexistent/draft.mp4", tmp.absolutePath))
        } finally {
            tmp.delete()
        }
        assertEquals("/missing/video.mp4", preferredDraftVideoPath(null, "/missing/video.mp4"))
        assertEquals("/db/video.mp4", preferredDraftVideoPath("/db/video.mp4", null))
    }

    @Test
    fun `draft analysis destination keeps video and newest snapshot site`() {
        fun snapshot(siteId: String, revision: Long): String = DraftConfigSnapshotCodec.encode(
            DraftConfigSnapshot(
                siteId = siteId,
                prepSeconds = 10,
                windowSeconds = 25,
                fps = 60,
                reason = "ManualStop",
                updatedAtEpochMs = revision,
            ),
        )
        val draft = RecordEntity(
            id = "draft-1",
            status = RecordStatus.INCOMPLETE,
            createdAtEpochMs = 1L,
            target = "MaxSpeed",
            runUpCm = 3000,
            distanceMm = 5000,
            videoUri = "/videos/draft-1.mp4",
            startUs = null,
            finishUs = null,
            speedMps = null,
            reviewed = false,
            candidateCount = 0,
            configSnapshotJson = snapshot("db-site", 10L),
        )
        val store = object : DraftMeasurementConfigStore {
            override fun read(id: String): String? = snapshot("sidecar-site", 20L).takeIf { id == draft.id }
            override fun write(id: String, json: String): Boolean = true
        }

        val destination = analysisDestinationForDraft(draft, store)

        assertEquals(draft.id, destination.draftId)
        assertEquals(draft.videoUri, destination.videoPath)
        assertEquals("sidecar-site", destination.siteId)
        assertEquals(null, destination.recoveryDraftId)
        assertEquals(null, destination.errorMessage)
    }

    @Test
    fun `resolveTrendProtocol keeps non-first selection while loading and refreshing`() {
        val first = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
        val selected = ProtocolKey(TestTarget.MaxSpeed, 3000, 20000)
        val available = listOf(first, selected)

        assertEquals(selected, resolveTrendProtocol(selected, null))
        assertEquals(selected, resolveTrendProtocol(selected, available))
        assertEquals(first, resolveTrendProtocol(null, available))
        assertNull(resolveTrendProtocol(null, null))
    }

    @Test
    fun `resolveTrendProtocol falls back only when selected protocol disappears`() {
        val first = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
        val second = ProtocolKey(TestTarget.MaxSpeed, 3000, 20000)
        val removed = ProtocolKey(TestTarget.GeneralFlying, 3000, 10000)

        assertEquals(first, resolveTrendProtocol(removed, listOf(first, second)))
        assertNull(resolveTrendProtocol(removed, emptyList()))
        assertEquals(removed, resolveTrendProtocol(removed, null))
    }

    @Test
    fun `history detail and storage destinations roundtrip navigation state`() {
        val destinations = listOf(
            SprintDestination.HistoryDetail(recordId = "rec|中文/1", entryId = "hd-entry"),
            SprintDestination.Storage(entryId = "storage-entry"),
            SprintDestination.ImportSetup(
                draftId = "draft|导入/1",
                videoPath = "/data/user/0/com.sprint/files/videos/中文 视频.mp4",
                siteId = "场地|A",
                entryId = "import-entry",
            ),
            SprintDestination.ImportSetup(
                draftId = "draft-2",
                videoPath = "/videos/b.mp4",
                siteId = null,
                entryId = "import-null-site",
            ),
        )
        destinations.forEach { original ->
            assertEquals(original, decodeDestination(encodeDestination(original)))
        }
    }

    @Test
    fun `review re-review fields roundtrip and legacy encoding decodes to nulls`() {
        val original = SprintDestination.Review(
            draftId = "rec-1",
            videoPath = "/videos/rec-1.mp4",
            startUs = 1_000_000L,
            finishUs = 1_500_000L,
            currentFrame = 5L,
            currentFrameUs = 166_667L,
            lowConfidence = false,
            reReviewRecordId = "rec-1",
            reReviewStagedVideoPath = "/staging/import_x.mp4",
            entryId = "rev-entry",
        )
        assertEquals(original, decodeDestination(encodeDestination(original)))

        val plain = original.copy(reReviewRecordId = null, reReviewStagedVideoPath = null)
        val encodedPlain = encodeDestination(plain)
        val legacy = encodedPlain.substringBeforeLast('|').substringBeforeLast('|')
        assertEquals(plain, decodeDestination(legacy))
        assertNull((decodeDestination(legacy) as? SprintDestination.Review)?.reReviewRecordId)
    }
}
