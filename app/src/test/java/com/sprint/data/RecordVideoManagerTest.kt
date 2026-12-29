package com.sprint.data

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecordVideoManagerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)

    private fun makeOwnedVideo(store: VideoStore, id: String, content: String = "video-content"): File {
        val tmp = tempFolder.newFile("tmp-$id.mp4").apply { writeText(content) }
        return store.finalizeVideo(id, tmp)
    }

    private suspend fun seedConfirmed(repo: SprintRepository, id: String, video: File) {
        repo.createDraft(protocol, videoUri = video.absolutePath, id = id)
        repo.confirm(id, 1_000_000L, 2_000_000L, 10.0, reviewed = true)
    }

    @Test
    fun `single confirmed video delete requires confirmation keeps row and marks videoDeleted`() = runBlocking {
        val owned = tempFolder.newFolder("videos")
        val store = VideoStore(owned)
        val video = makeOwnedVideo(store, "v1", "12345678")
        val repo = SprintRepository(FakeRecordDao())
        seedConfirmed(repo, "v1", video)
        val manager = RecordVideoManager(repo, store)

        val unconfirmed = manager.deleteConfirmedVideo("v1", confirmed = false)
        assertEquals(0, unconfirmed.markedRecords)
        assertTrue(video.exists())
        assertFalse(repo.byId("v1")!!.videoDeleted)

        val deleted = manager.deleteConfirmedVideo("v1", confirmed = true)
        assertEquals(1, deleted.videosDeleted)
        assertEquals(1, deleted.markedRecords)
        assertFalse(video.exists())
        val row = repo.byId("v1")!!
        assertEquals(RecordStatus.CONFIRMED, row.status)
        assertTrue(row.videoDeleted)
        assertEquals(video.absolutePath, row.videoUri)
        assertTrue(row.updatedAtEpochMs >= row.createdAtEpochMs)

        val again = manager.deleteConfirmedVideo("v1", confirmed = true)
        assertEquals(0, again.videosDeleted)
        assertEquals(1, again.skippedAlreadyDeleted)
        assertNotNull(repo.byId("v1"))
    }

    @Test
    fun `batch deletes only selected confirmed managed videos and never draft unique copies`() = runBlocking {
        val owned = tempFolder.newFolder("videos-batch")
        val store = VideoStore(owned)
        val repo = SprintRepository(FakeRecordDao())

        val keepVideo = makeOwnedVideo(store, "keep")
        val dropVideo1 = makeOwnedVideo(store, "drop1")
        val dropVideo2 = makeOwnedVideo(store, "drop2")
        val draftVideo = makeOwnedVideo(store, "draft1")
        seedConfirmed(repo, "keep", keepVideo)
        seedConfirmed(repo, "drop1", dropVideo1)
        seedConfirmed(repo, "drop2", dropVideo2)
        repo.createDraft(protocol, videoUri = draftVideo.absolutePath, id = "draft1")

        val outsideDir = tempFolder.newFolder("outside")
        val outsideVideo = File(outsideDir, "outside.mp4").apply { writeText("outside-video") }
        repo.createDraft(protocol, videoUri = outsideVideo.absolutePath, id = "outside")
        repo.confirm("outside", 1_000_000L, 2_000_000L, 10.0)

        val manager = RecordVideoManager(repo, store, availableBytesProvider = { 999L })
        val usageBefore = manager.usage()
        assertEquals(4 * 13L, usageBefore.managedVideoBytes)
        assertEquals(3, usageBefore.formalDeletableCount)
        assertEquals(999L, usageBefore.availableBytes)

        val summary = manager.deleteConfirmedVideos(
            selectedIds = setOf("drop1", "draft1", "outside", "missing-id"),
            confirmed = true,
        )
        assertEquals(4, summary.selectedCount)
        assertEquals(1, summary.videosDeleted)
        assertEquals(1, summary.markedRecords)
        assertEquals(1, summary.skippedUnconfirmed)
        assertEquals(1, summary.skippedOutOfManagedDir)
        assertEquals(1, summary.skippedMissing)
        assertEquals(0, summary.failedCount)

        assertTrue(keepVideo.exists())
        assertFalse(dropVideo1.exists())
        assertTrue(dropVideo2.exists())
        assertTrue(draftVideo.exists())
        assertTrue(outsideVideo.exists())
        assertFalse(repo.byId("drop2")!!.videoDeleted)
        assertFalse(repo.byId("draft1")!!.videoDeleted)
        assertEquals(RecordStatus.DRAFT, repo.byId("draft1")!!.status)
        assertFalse(repo.byId("outside")!!.videoDeleted)
        assertTrue(repo.byId("drop1")!!.videoDeleted)
        assertEquals(RecordStatus.CONFIRMED, repo.byId("drop1")!!.status)

        val usageAfter = manager.usage()
        assertTrue(usageAfter.managedVideoBytes < usageBefore.managedVideoBytes)
        assertTrue(usageAfter.unconfirmedReferencedBytes > 0L)
    }

    @Test
    fun `video deletion refuses unconfirmed row even when explicitly targeted`() = runBlocking {
        val store = VideoStore(tempFolder.newFolder("videos-draft"))
        val video = makeOwnedVideo(store, "d-only")
        val repo = SprintRepository(FakeRecordDao())
        repo.createDraft(protocol, videoUri = video.absolutePath, id = "d-only")

        val summary = RecordVideoManager(repo, store).deleteConfirmedVideo("d-only", confirmed = true)
        assertEquals(1, summary.skippedUnconfirmed)
        assertEquals(0, summary.videosDeleted)
        assertTrue(video.isFile)
        assertFalse(repo.byId("d-only")!!.videoDeleted)
    }

    @Test
    fun `summary reports actual deleted file count when metadata write fails`() = runBlocking {
        val store = VideoStore(tempFolder.newFolder("videos-mark-fail"))
        val video = makeOwnedVideo(store, "mark-fail")
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        seedConfirmed(repo, "mark-fail", video)
        dao.failMarkVideoDeleted = true

        val summary = RecordVideoManager(repo, store).deleteConfirmedVideo("mark-fail", confirmed = true)
        assertFalse(video.exists())
        assertEquals(1, summary.videosDeleted)
        assertEquals(0, summary.markedRecords)
        assertEquals(1, summary.failedCount)
    }

    @Test
    fun `batch catches file deletion exception on first item and continues processing next`() = runBlocking {
        val owned = tempFolder.newFolder("videos-throw")
        val store = VideoStore(owned, deleteFile = { file ->
            if (file.name.startsWith("a-throw")) throw java.io.IOException("simulated delete failure")
            file.delete()
        })
        val repo = SprintRepository(FakeRecordDao())
        val first = makeOwnedVideo(store, "a-throw")
        val second = makeOwnedVideo(store, "b-ok")
        seedConfirmed(repo, "a-throw", first)
        seedConfirmed(repo, "b-ok", second)

        val summary = RecordVideoManager(repo, store).deleteConfirmedVideos(setOf("b-ok", "a-throw"), confirmed = true)

        assertEquals(2, summary.selectedCount)
        assertEquals(1, summary.failedCount)
        assertEquals(1, summary.videosDeleted)
        assertEquals(1, summary.markedRecords)
        assertTrue(first.exists())
        assertFalse(repo.byId("a-throw")!!.videoDeleted)
        assertFalse(second.exists())
        assertTrue(repo.byId("b-ok")!!.videoDeleted)
    }

    @Test
    fun `shared reference mixed batch result reports all nonzero categories only`() = runBlocking {
        val store = VideoStore(tempFolder.newFolder("videos-mixed"))
        val repo = SprintRepository(FakeRecordDao())
        val dropFile = makeOwnedVideo(store, "drop")
        val sharedFile = makeOwnedVideo(store, "shared-file")
        val alreadyFile = makeOwnedVideo(store, "already")
        seedConfirmed(repo, "drop", dropFile)
        seedConfirmed(repo, "shared1", sharedFile)
        seedConfirmed(repo, "other-ref", sharedFile)
        seedConfirmed(repo, "already", alreadyFile)
        assertTrue(repo.markVideoDeleted("already"))

        val summary = RecordVideoManager(repo, store).deleteConfirmedVideos(
            selectedIds = setOf("drop", "shared1", "already", "missing-row"),
            confirmed = true,
        )

        assertEquals(4, summary.selectedCount)
        assertEquals(1, summary.videosDeleted)
        assertEquals(1, summary.markedRecords)
        assertEquals(1, summary.skippedSharedReference)
        assertEquals(1, summary.skippedAlreadyDeleted)
        assertEquals(1, summary.skippedMissing)
        assertEquals(0, summary.skippedUnconfirmed)
        assertEquals(0, summary.skippedOutOfManagedDir)
        assertEquals(0, summary.failedCount)
        assertFalse(dropFile.exists())
        assertTrue(sharedFile.exists())

        val text = formatVideoDeleteSummary(summary)
        assertTrue(text, text.contains("新删文件 1"))
        assertTrue(text, text.contains("共享引用跳过 1"))
        assertTrue(text, text.contains("已删除跳过 1"))
        assertTrue(text, text.contains("记录不存在跳过 1"))
        assertFalse(text, text.contains("草稿/未确认跳过"))
        assertFalse(text, text.contains("目录外跳过"))
        assertFalse(text, text.contains("共享引用跳过 0"))
    }

    @Test
    fun `missing file only supplements videoDeleted and notice says backfill instead of new deletion`() = runBlocking {
        val store = VideoStore(tempFolder.newFolder("videos-missing"))
        val video = makeOwnedVideo(store, "already-gone")
        val repo = SprintRepository(FakeRecordDao())
        seedConfirmed(repo, "already-gone", video)
        assertTrue(video.delete())

        val summary = RecordVideoManager(repo, store).deleteConfirmedVideo("already-gone", confirmed = true)

        assertEquals(0, summary.videosDeleted)
        assertEquals(1, summary.markedRecords)
        assertEquals(1, summary.markedMissingFiles)
        assertEquals(0, summary.failedCount)
        assertTrue(repo.byId("already-gone")!!.videoDeleted)

        val detailNotice = formatVideoDeleteDetailNotice(summary)
        assertTrue(detailNotice, detailNotice.contains("补记删除状态"))
        assertFalse(detailNotice, detailNotice.contains("已删除受管原视频"))
        assertFalse(detailNotice, detailNotice.contains("新删"))
        assertTrue(formatVideoDeleteSummary(summary).contains("补记删除状态 1"))
    }
}
