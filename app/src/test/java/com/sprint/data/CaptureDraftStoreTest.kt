package com.sprint.data

import com.sprint.camera.RecordedVideo
import com.sprint.core.measurement.TimingConfig
import com.sprint.ui.capture.CaptureDraftSaveException
import com.sprint.ui.capture.CaptureFinishReason
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CaptureDraftStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `interrupted video is finalized and recoverable as incomplete draft`() = runBlocking {
        val dao = InMemoryRecordDao()
        val repository = SprintRepository(dao)
        val videoStore = VideoStore(tempFolder.newFolder("videos"))
        val store = CaptureDraftStore(
            site = SiteTemplate(id = "site-1", name = "测试场地"),
            timing = TimingConfig(prepSeconds = 5, windowSeconds = 30),
            repository = repository,
            videoStore = videoStore,
            idFactory = { "capture-1" },
        )
        val temp = tempFolder.newFile("temporary.mp4").apply { writeText("video-bytes") }

        val saved = store.save(
            video = RecordedVideo(temp, width = 1280, height = 720, frameRate = 30),
            reason = CaptureFinishReason.Interrupted,
        )

        val draft = repository.byId("capture-1")
        assertEquals(RecordStatus.INCOMPLETE, saved.status)
        assertEquals(RecordStatus.INCOMPLETE, draft?.status)
        assertEquals(saved.videoPath, draft?.videoUri)
        assertTrue(java.io.File(saved.videoPath).readText() == "video-bytes")
        assertFalse(temp.exists())
        assertTrue(draft?.configSnapshotJson?.contains("Interrupted") == true)
    }

    @Test
    fun `insert failure reports finalized path and draft id for recovery`() = runBlocking {
        val dao = InMemoryRecordDao().apply { failInsert = true }
        val temp = tempFolder.newFile("insert-failure.mp4").apply { writeText("video-bytes") }
        val store = newStore(dao, "insert-failure")

        val failure = runCatching {
            store.save(RecordedVideo(temp, 1280, 720, 30), CaptureFinishReason.Interrupted)
        }.exceptionOrNull()

        assertTrue(failure is CaptureDraftSaveException)
        failure as CaptureDraftSaveException
        assertEquals("insert-failure", failure.draftId)
        assertTrue(java.io.File(failure.videoPath).isFile)
        assertEquals("video-bytes", java.io.File(failure.videoPath).readText())
        assertFalse(temp.exists())
    }

    @Test
    fun `mark incomplete failure keeps draft and finalized video recoverable`() = runBlocking {
        val dao = InMemoryRecordDao().apply { failMarkIncomplete = true }
        val temp = tempFolder.newFile("mark-failure.mp4").apply { writeText("video-bytes") }
        val repository = SprintRepository(dao)
        val store = newStore(dao, "mark-failure")

        val failure = runCatching {
            store.save(RecordedVideo(temp, 1280, 720, 30), CaptureFinishReason.Interrupted)
        }.exceptionOrNull()

        assertTrue(failure is CaptureDraftSaveException)
        failure as CaptureDraftSaveException
        assertEquals("mark-failure", failure.draftId)
        assertTrue(java.io.File(failure.videoPath).isFile)
        assertEquals(failure.videoPath, repository.byId("mark-failure")?.videoUri)
        assertEquals(RecordStatus.DRAFT, repository.byId("mark-failure")?.status)
    }

    private fun newStore(dao: RecordDao, id: String): CaptureDraftStore = CaptureDraftStore(
        site = SiteTemplate(id = "site-1", name = "测试场地"),
        timing = TimingConfig(prepSeconds = 5, windowSeconds = 30),
        repository = SprintRepository(dao),
        videoStore = VideoStore(tempFolder.newFolder("videos-$id")),
        idFactory = { id },
    )

    private class InMemoryRecordDao : RecordDao {
        var failInsert = false
        var failMarkIncomplete = false
        private val rows = mutableMapOf<String, RecordEntity>()

        override suspend fun insert(entity: RecordEntity) {
            if (failInsert) throw IllegalStateException("insert failed")
            rows[entity.id] = entity
        }

        override suspend fun byId(id: String): RecordEntity? = rows[id]

        override suspend fun bestConfirmed(
            target: String,
            runUpCm: Int,
            distanceMm: Int,
        ): RecordEntity? = null

        override suspend fun confirm(
            id: String,
            videoUri: String,
            startUs: Long,
            finishUs: Long,
            speedMps: Double,
            reviewed: Boolean,
            candidateCount: Int,
            configSnapshotJson: String,
            confidence: Double?,
            autoStartUs: Long?,
            autoFinishUs: Long?,
            updatedAtEpochMs: Long,
        ): Int = 0

        override suspend fun markIncomplete(id: String): Int {
            if (failMarkIncomplete) throw IllegalStateException("mark incomplete failed")
            val current = rows[id] ?: return 0
            if (current.status == RecordStatus.CONFIRMED) return 0
            rows[id] = current.copy(status = RecordStatus.INCOMPLETE)
            return 1
        }

        override suspend fun recentConfirmed(
            target: String,
            runUpCm: Int,
            distanceMm: Int,
            excludeId: String,
        ): RecordEntity? = rows.values
            .filter {
                it.status == RecordStatus.CONFIRMED &&
                    it.target == target &&
                    it.runUpCm == runUpCm &&
                    it.distanceMm == distanceMm &&
                    it.id != excludeId
            }
            .sortedWith(compareByDescending<RecordEntity> { it.createdAtEpochMs }.thenBy { it.id })
            .firstOrNull()

        override suspend fun updateDraftMeasurementConfig(
            id: String,
            target: String,
            runUpCm: Int,
            distanceMm: Int,
            configSnapshotJson: String,
        ): Int {
            val current = rows[id] ?: return 0
            if (current.status == RecordStatus.CONFIRMED) return 0
            rows[id] = current.copy(
                target = target,
                runUpCm = runUpCm,
                distanceMm = distanceMm,
                configSnapshotJson = configSnapshotJson,
            )
            return 1
        }

        override suspend fun updateDraftConfigSnapshot(id: String, configSnapshotJson: String): Int {
            val current = rows[id] ?: return 0
            if (current.status == RecordStatus.CONFIRMED) return 0
            rows[id] = current.copy(configSnapshotJson = configSnapshotJson)
            return 1
        }

        override suspend fun deleteUnconfirmed(id: String): Int {
            val current = rows[id] ?: return 0
            if (current.status == RecordStatus.CONFIRMED) return 0
            rows.remove(id)
            return 1
        }

        override suspend fun deleteConfirmedById(id: String): Int {
            val current = rows[id] ?: return 0
            if (current.status != RecordStatus.CONFIRMED) return 0
            rows.remove(id)
            return 1
        }

        override suspend fun reconfirmReviewed(
            id: String,
            startUs: Long,
            finishUs: Long,
            speedMps: Double,
            reviewed: Boolean,
            videoUri: String,
            configSnapshotJson: String,
            updatedAtEpochMs: Long,
        ): Int {
            val current = rows[id] ?: return 0
            if (current.status != RecordStatus.CONFIRMED) return 0
            rows[id] = current.copy(
                startUs = startUs,
                finishUs = finishUs,
                speedMps = speedMps,
                reviewed = reviewed,
                videoUri = videoUri,
                videoDeleted = false,
                configSnapshotJson = configSnapshotJson,
                updatedAtEpochMs = updatedAtEpochMs,
            )
            return 1
        }

        override suspend fun count(): Int = rows.size
        override suspend fun confirmedRecords(): List<RecordEntity> = rows.values.filter { it.status == RecordStatus.CONFIRMED }
        override suspend fun confirmedForProtocol(target: String, runUpCm: Int, distanceMm: Int): List<RecordEntity> =
            rows.values.filter { it.status == RecordStatus.CONFIRMED && it.target == target && it.runUpCm == runUpCm && it.distanceMm == distanceMm }
        override suspend fun allRecords(): List<RecordEntity> = rows.values.toList()
        override suspend fun markVideoDeleted(id: String, updatedAtEpochMs: Long): Int = 0
    }
}
