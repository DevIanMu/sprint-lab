package com.sprint.data

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RecordDeleteAndReconfirmTest {
    private val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 5000)

    @Test
    fun `deleteConfirmedRecord removes only target row and keeps video and sidecar files intact`() = runBlocking {
        val dir = Files.createTempDirectory("sprint-del-test").toFile()
        try {
            val videoFile = File(dir, "shared-video.mp4").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
            val sidecar = File(dir, "rec-a.json").apply { writeText("{\"keep\":true}") }
            val sidecarBytes = sidecar.readBytes()

            val dao = FakeRecordDao()
            val repo = SprintRepository(dao)
            val a = repo.createDraft(protocol, videoUri = videoFile.absolutePath, id = "rec-a", createdAtEpochMs = 1000L)
            repo.confirm(a.id, 1_000_000L, 1_500_000L, speedMps = 10.0)
            val b = repo.createDraft(protocol, videoUri = videoFile.absolutePath, id = "rec-b", createdAtEpochMs = 2000L)
            repo.confirm(b.id, 1_000_000L, 1_600_000L, speedMps = 9.375)

            assertTrue(repo.deleteConfirmedRecord(a.id))
            assertNull(repo.byId(a.id))
            assertEquals(b.id, repo.byId(b.id)?.id)
            assertEquals(b.id, repo.best(protocol)?.id)
            assertEquals(listOf(b.id), repo.history().map { it.id })
            assertTrue(videoFile.isFile)
            assertEquals(listOf<Byte>(1, 2, 3, 4, 5), videoFile.readBytes().toList())
            assertTrue(sidecar.isFile)
            assertTrue(sidecar.readBytes().contentEquals(sidecarBytes))

            assertFalse(repo.deleteConfirmedRecord("missing"))
            val draft = repo.createDraft(protocol, id = "draft-1")
            assertFalse(repo.deleteConfirmedRecord(draft.id))
            assertEquals(draft.id, repo.byId(draft.id)?.id)
            assertTrue(repo.deleteConfirmedRecord(b.id))
            assertTrue(videoFile.isFile)
            assertNull(repo.best(protocol))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `reconfirmReviewed updates timing speed and videoDeleted while preserving identity protocol and auto suggestions`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val created = repo.createDraft(
            protocol = protocol,
            videoUri = "/managed/old.mp4",
            configSnapshotJson = "{\"old\":1}",
            createdAtEpochMs = 123_456_789L,
        )
        repo.confirm(
            id = created.id,
            startUs = 2_000_000L,
            finishUs = 2_500_000L,
            speedMps = 10.0,
            reviewed = true,
            candidateCount = 2,
            configSnapshotJson = "{\"old\":2}",
            autoStartUs = 1_990_000L,
            autoFinishUs = 2_490_000L,
            updatedAtEpochMs = 5_000L,
        )
        assertTrue(repo.markVideoDeleted(created.id, updatedAtEpochMs = 6_000L))
        assertTrue(repo.byId(created.id)!!.videoDeleted)

        val updated = repo.reconfirmReviewed(
            id = created.id,
            startUs = 2_100_000L,
            finishUs = 2_700_000L,
            speedMps = 10.0 / 0.6,
            videoUri = "/managed/new.mp4",
            configSnapshotJson = "{\"old\":2,\"rev\":1}",
            updatedAtEpochMs = 5_500L,
        )

        assertEquals(created.id, updated.id)
        assertEquals(RecordStatus.CONFIRMED, updated.status)
        assertEquals(created.createdAtEpochMs, updated.createdAtEpochMs)
        assertEquals(protocol.target.name, updated.target)
        assertEquals(protocol.runUpCm, updated.runUpCm)
        assertEquals(protocol.distanceMm, updated.distanceMm)
        assertEquals(2_100_000L, updated.startUs)
        assertEquals(2_700_000L, updated.finishUs)
        assertTrue(updated.reviewed)
        assertFalse(updated.videoDeleted)
        assertEquals("/managed/new.mp4", updated.videoUri)
        assertEquals("{\"old\":2,\"rev\":1}", updated.configSnapshotJson)
        assertEquals(1_990_000L, updated.autoStartUs)
        assertEquals(2_490_000L, updated.autoFinishUs)
        assertEquals(2, updated.candidateCount)
        assertEquals(6_001L, updated.updatedAtEpochMs)
    }

    @Test
    fun `reconfirmReviewed rejects non confirmed rows and invalid args without writing`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val draft = repo.createDraft(protocol, videoUri = "/v/a.mp4")
        try {
            repo.reconfirmReviewed(draft.id, 1L, 2L, 10.0, "/v/a.mp4", "{}")
            fail("Expected IllegalStateException for draft row")
        } catch (_: IllegalStateException) {
        }
        assertEquals(RecordStatus.DRAFT, repo.byId(draft.id)?.status)

        val confirmed = repo.createDraft(protocol, videoUri = "/v/b.mp4", id = "c1")
        repo.confirm(confirmed.id, 1_000_000L, 2_000_000L, speedMps = 5.0, updatedAtEpochMs = 100L)
        val before = repo.byId(confirmed.id)

        listOf(
            Triple(-1L, 10L, 5.0),
            Triple(10L, 10L, 5.0),
            Triple(20L, 10L, 5.0),
            Triple(1L, 2L, Double.NaN),
            Triple(1L, 2L, 0.0),
        ).forEach { (s, f, sp) ->
            try {
                repo.reconfirmReviewed(confirmed.id, s, f, sp, "/v/b.mp4", "{}")
                fail("Expected IllegalArgumentException for $s/$f/$sp")
            } catch (_: IllegalArgumentException) {
            }
            assertEquals(before, repo.byId(confirmed.id))
        }
    }

    @Test
    fun `reconfirmReviewed recomputes PB ownership dynamically`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        val a = repo.createDraft(protocol, id = "a")
        repo.confirm(a.id, 1_000_000L, 1_500_000L, speedMps = 10.0)
        val b = repo.createDraft(protocol, id = "b")
        repo.confirm(b.id, 1_000_000L, 1_400_000L, speedMps = 12.5)
        assertEquals(b.id, repo.best(protocol)?.id)

        repo.reconfirmReviewed(a.id, 1_000_000L, 1_250_000L, speedMps = 20.0, videoUri = "/v/a.mp4", configSnapshotJson = "{}")
        assertEquals(a.id, repo.best(protocol)?.id)

        repo.reconfirmReviewed(a.id, 1_000_000L, 2_000_000L, speedMps = 2.5, videoUri = "/v/a.mp4", configSnapshotJson = "{}")
        assertEquals(b.id, repo.best(protocol)?.id)
    }
}
