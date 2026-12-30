package com.sprint.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DraftMeasurementConfigUpdateDaoTest {
    private lateinit var database: SprintDatabase
    private lateinit var repository: SprintRepository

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
    fun updateDraftMeasurementConfigSyncsProtocolColumnsAndRespectsConfirmed() = runBlocking {
        val createdAt = 1_760_000_000_000L
        val draft = repository.createDraft(
            protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 5000),
            createdAtEpochMs = createdAt,
        )
        repository.markIncomplete(draft.id)

        val newProtocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 8000)
        val updated = repository.updateDraftMeasurementConfig(draft.id, newProtocol, """{"distanceMm":8000}""")
        assertNotNull(updated)
        assertEquals(8000, updated!!.distanceMm)
        assertEquals(createdAt, updated.createdAtEpochMs)
        assertEquals(RecordStatus.INCOMPLETE, updated.status)

        repository.confirm(draft.id, 1_000_000L, 1_500_000L, speedMps = 16.0, reviewed = true)
        val afterConfirm = repository.updateDraftMeasurementConfig(
            draft.id,
            ProtocolKey(TestTarget.MaxSpeed, 3000, 10000),
            """{"distanceMm":10000}""",
        )
        assertNull(afterConfirm)
        val unchanged = repository.byId(draft.id)!!
        assertEquals(8000, unchanged.distanceMm)
        assertEquals(RecordStatus.CONFIRMED, unchanged.status)
        assertEquals(createdAt, unchanged.createdAtEpochMs)
        Unit
    }
}
