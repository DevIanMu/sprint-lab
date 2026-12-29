package com.sprint.data

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SprintDraftSafetyTest {
    private val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 20000)

    @Test
    fun `repository confirm idempotent only for identical payload and never marks confirmed incomplete`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        repo.createDraft(protocol, videoUri = "v.mp4", id = "d1")

        val first = repo.confirm("d1", 1_000_000L, 2_000_000L, 10.0, reviewed = true, candidateCount = 2, videoUri = "v.mp4")
        val again = repo.confirm("d1", 1_000_000L, 2_000_000L, 10.0, reviewed = true, candidateCount = 2, videoUri = "v.mp4")

        assertEquals(first, again)
        assertEquals(1, dao.confirmCallCount)

        val wrong = runCatching {
            repo.confirm("d1", 1_000_000L, 2_100_000L, 9.5, reviewed = true, candidateCount = 2, videoUri = "v.mp4")
        }.exceptionOrNull()
        assertTrue(wrong is IllegalStateException)
        assertEquals(2_000_000L, repo.byId("d1")?.finishUs)

        val incomplete = repo.markIncomplete("d1")
        assertEquals(RecordStatus.CONFIRMED, incomplete.status)
        assertEquals(RecordStatus.CONFIRMED, repo.byId("d1")?.status)
    }

    @Test
    fun `recentConfirmed excludes current draft and deleteDraft never deletes confirmed`() = runBlocking {
        val dao = FakeRecordDao()
        val repo = SprintRepository(dao)
        repo.createDraft(protocol, id = "older", createdAtEpochMs = 10L)
        repo.confirm("older", 0L, 2_000_000L, 10.0, reviewed = true, candidateCount = 1)
        repo.createDraft(protocol, id = "newer", createdAtEpochMs = 20L)
        repo.confirm("newer", 0L, 1_900_000L, 10.5, reviewed = true, candidateCount = 1)

        val recentForSelf = repo.recentConfirmed(protocol, excludeId = "newer")
        assertEquals("older", recentForSelf?.id)
        assertEquals("newer", repo.recentConfirmed(protocol)?.id)

        assertFalse(repo.deleteDraft("newer"))
        assertNotNull(repo.byId("newer"))

        repo.createDraft(protocol, id = "pending")
        assertTrue(repo.deleteDraft("pending"))
        assertNull(repo.byId("pending"))
    }
}
