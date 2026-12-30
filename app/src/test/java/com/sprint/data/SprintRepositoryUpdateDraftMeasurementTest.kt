package com.sprint.data

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SprintRepositoryUpdateDraftMeasurementTest {
    private val initialProtocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 5000)
    private val updatedProtocol = ProtocolKey(TestTarget.GeneralFlying, 2550, 7500)

    @Test
    fun `draft protocol columns and snapshot json update together`() = runBlocking {
        val dao = FakeRecordDao()
        val repository = SprintRepository(dao)
        val draft = repository.createDraft(initialProtocol, id = "draft", configSnapshotJson = "old")

        val updated = repository.updateDraftMeasurementConfig(draft.id, updatedProtocol, "new-json")

        assertEquals(RecordStatus.DRAFT, updated?.status)
        assertUpdated(updated)
        assertUpdated(dao.rows[draft.id])
    }

    @Test
    fun `incomplete protocol columns and snapshot json update together`() = runBlocking {
        val dao = FakeRecordDao()
        val repository = SprintRepository(dao)
        val draft = repository.createDraft(initialProtocol, id = "incomplete")
        repository.markIncomplete(draft.id)

        val updated = repository.updateDraftMeasurementConfig(draft.id, updatedProtocol, "new-json")

        assertEquals(RecordStatus.INCOMPLETE, updated?.status)
        assertUpdated(updated)
        assertUpdated(dao.rows[draft.id])
    }

    @Test
    fun `confirmed record and missing id return null without modification`() = runBlocking {
        val dao = FakeRecordDao()
        val repository = SprintRepository(dao)
        val draft = repository.createDraft(initialProtocol, id = "confirmed", configSnapshotJson = "original")
        val confirmed = repository.confirm(draft.id, startUs = 1L, finishUs = 2L, speedMps = 5.0)

        assertNull(repository.updateDraftMeasurementConfig(draft.id, updatedProtocol, "new-json"))
        assertEquals(confirmed, dao.rows[draft.id])
        assertNull(repository.updateDraftMeasurementConfig("missing", updatedProtocol, "new-json"))
    }

    private fun assertUpdated(record: RecordEntity?) {
        assertEquals(updatedProtocol.target.name, record?.target)
        assertEquals(updatedProtocol.runUpCm, record?.runUpCm)
        assertEquals(updatedProtocol.distanceMm, record?.distanceMm)
        assertEquals("new-json", record?.configSnapshotJson)
    }
}
