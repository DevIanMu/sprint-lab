package com.sprint.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SprintRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databaseNames = mutableListOf<String>()

    @After
    fun tearDown() {
        databaseNames.forEach(context::deleteDatabase)
    }

    @Test
    fun draftDoesNotAffectPbUntilConfirmed() = runBlocking {
        val db = newDatabase()
        val repository = SprintRepository(db)
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 20000)

        val draft = repository.createDraft(
            protocol = protocol,
            videoUri = "file:///cache/draft-1.mp4",
            configSnapshotJson = "{\"prepSeconds\":60}",
        )

        assertEquals(RecordStatus.DRAFT, draft.status)
        assertNull(draft.speedMps)
        assertEquals(RecordStatus.DRAFT, repository.byId(draft.id)?.status)
        assertNull(repository.best(protocol))

        val confirmed = repository.confirm(
            id = draft.id,
            startUs = 1_000_000L,
            finishUs = 2_500_000L,
            speedMps = 13.333333,
            reviewed = true,
            candidateCount = 3,
            videoUri = "file:///videos/${draft.id}.mp4",
        )

        assertEquals(draft.id, confirmed.id)
        assertEquals(draft.createdAtEpochMs, confirmed.createdAtEpochMs)
        assertEquals(RecordStatus.CONFIRMED, confirmed.status)
        assertEquals(draft.id, repository.byId(draft.id)?.id)
        assertEquals(draft.id, repository.best(protocol)?.id)
        assertEquals(1, db.recordDao().count())
    }

    @Test
    fun pbIsIsolatedByTargetRunUpAndDistance() = runBlocking {
        val db = newDatabase()
        val repository = SprintRepository(db)
        val base = ProtocolKey(TestTarget.GeneralFlying, 3000, 20000)

        val baseDraft = repository.createDraft(base)
        repository.confirm(baseDraft.id, 1_000_000L, 3_000_000L, speedMps = 10.0)

        val differentRunUp = repository.createDraft(base.copy(runUpCm = 4000))
        repository.confirm(differentRunUp.id, 1_000_000L, 2_500_000L, speedMps = 12.0)

        val differentDistance = repository.createDraft(base.copy(distanceMm = 30000))
        repository.confirm(differentDistance.id, 1_000_000L, 2_727_273L, speedMps = 11.0)

        val differentTarget = repository.createDraft(base.copy(target = TestTarget.MaxSpeed))
        repository.confirm(differentTarget.id, 1_000_000L, 2_000_000L, speedMps = 14.0)

        assertEquals(10.0, repository.best(base)?.speedMps ?: 0.0, 0.000001)
        assertEquals(12.0, repository.best(base.copy(runUpCm = 4000))?.speedMps ?: 0.0, 0.000001)
        assertEquals(11.0, repository.best(base.copy(distanceMm = 30000))?.speedMps ?: 0.0, 0.000001)
        assertEquals(14.0, repository.best(base.copy(target = TestTarget.MaxSpeed))?.speedMps ?: 0.0, 0.000001)

        val fasterDraft = repository.createDraft(base)
        repository.confirm(fasterDraft.id, 1_000_000L, 2_900_000L, speedMps = 10.5)
        assertEquals(fasterDraft.id, repository.best(base)?.id)
    }

    @Test
    fun draftSurvivesDatabaseAndRepositoryRebuild() = runBlocking {
        val name = "sprint-test-${UUID.randomUUID()}.db"
        databaseNames.add(name)
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 2000, 15000)

        val firstDb = SprintDatabase.create(context, name)
        val draft = SprintRepository(firstDb).createDraft(protocol, videoUri = "file:///cache/a.mp4")
        firstDb.close()

        val secondDb = SprintDatabase.create(context, name)
        try {
            val rebuiltRepository = SprintRepository(secondDb)
            val loaded = rebuiltRepository.byId(draft.id)
            assertNotNull(loaded)
            assertEquals(RecordStatus.DRAFT, loaded?.status)
            assertEquals(protocol.target.name, loaded?.target)
            assertEquals(protocol.runUpCm, loaded?.runUpCm)
            assertEquals(protocol.distanceMm, loaded?.distanceMm)
            assertEquals("file:///cache/a.mp4", loaded?.videoUri)
            assertNull(rebuiltRepository.best(protocol))
        } finally {
            secondDb.close()
        }
    }

    @Test
    fun incompleteRecordDoesNotAffectPb() = runBlocking {
        val db = newDatabase()
        val repository = SprintRepository(db)
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 0, 10000)

        val draft = repository.createDraft(protocol)
        repository.markIncomplete(draft.id)

        assertEquals(RecordStatus.INCOMPLETE, repository.byId(draft.id)?.status)
        assertNull(repository.best(protocol))
        assertTrue(repository.confirm(draft.id, 1_000_000L, 2_000_000L, 9.5).let {
            it.status == RecordStatus.CONFIRMED && repository.best(protocol)?.id == draft.id
        })
    }

    @Test
    fun confirmedRecordCannotBeConfirmedAgain() = runBlocking {
        val db = newDatabase()
        val repository = SprintRepository(db)
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 20000)

        val draft = repository.createDraft(
            protocol = protocol,
            videoUri = "file:///draft.mp4",
            configSnapshotJson = "draft-config",
        )
        val first = repository.confirm(
            id = draft.id,
            startUs = 1_000_000L,
            finishUs = 3_000_000L,
            speedMps = 10.0,
            videoUri = "file:///first.mp4",
            configSnapshotJson = "first-config",
        )

        val error = runCatching {
            repository.confirm(
                id = draft.id,
                startUs = 1_000_000L,
                finishUs = 2_000_000L,
                speedMps = 20.0,
                videoUri = "file:///second.mp4",
                configSnapshotJson = "second-config",
            )
        }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        val stored = repository.byId(draft.id)!!
        assertEquals(RecordStatus.CONFIRMED, stored.status)
        assertEquals(first.speedMps!!, stored.speedMps!!, 0.000001)
        assertEquals(first.videoUri, stored.videoUri)
        assertEquals(first.configSnapshotJson, stored.configSnapshotJson)
        assertEquals(draft.id, repository.best(protocol)?.id)
        assertEquals(10.0, repository.best(protocol)?.speedMps ?: 0.0, 0.000001)
    }

    @Test
    fun confirmRejectsInvalidTimestampsAndNonFiniteSpeed() = runBlocking {
        val db = newDatabase()
        val repository = SprintRepository(db)
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 20000)

        val invalidArgs = listOf(
            longArrayOf(-1L, 100L),
            longArrayOf(100L, 100L),
            longArrayOf(100L, 99L),
        )
        invalidArgs.forEach { (startUs, finishUs) ->
            try {
                repository.confirm(newDraft(repository, protocol).id, startUs, finishUs, 10.0)
                fail("Expected IllegalArgumentException for startUs=$startUs, finishUs=$finishUs")
            } catch (expected: IllegalArgumentException) {
                // Expected.
            }
        }

        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0.0, -5.0).forEach { speed ->
            val draft = newDraft(repository, protocol)
            try {
                repository.confirm(draft.id, 1L, 2L, speed)
                fail("Expected IllegalArgumentException for speedMps=$speed")
            } catch (expected: IllegalArgumentException) {
                assertEquals(RecordStatus.DRAFT, repository.byId(draft.id)?.status)
            }
        }
    }

    @Test
    fun pbTieBreaksByEarliestCreatedAtEpochMs() = runBlocking {
        val db = newDatabase()
        val repository = SprintRepository(db)
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 20000)

        val laterDraft = repository.createDraft(protocol, createdAtEpochMs = 2_000L)
        repository.confirm(laterDraft.id, 1_000_000L, 3_000_000L, speedMps = 10.0)

        val earlierDraft = repository.createDraft(protocol, createdAtEpochMs = 1_000L)
        repository.confirm(earlierDraft.id, 1_000_000L, 3_000_000L, speedMps = 10.0)

        assertEquals(earlierDraft.id, repository.best(protocol)?.id)
    }

    @Test
    fun reconfirmReviewedUpdatesOnlyConfirmedRowAndClearsVideoDeleted() = runBlocking {
        val db = newDatabase()
        val repository = SprintRepository(db)
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 5000)
        val rowA = repository.createDraft(protocol, videoUri = "/videos/a.mp4", createdAtEpochMs = 1000L)
        repository.confirm(
            id = rowA.id,
            startUs = 1_000_000L,
            finishUs = 1_500_000L,
            speedMps = 10.0,
            autoStartUs = 990_000L,
            autoFinishUs = 1_490_000L,
            updatedAtEpochMs = 10L,
        )
        repository.markVideoDeleted(rowA.id, updatedAtEpochMs = 20L)
        val draftB = repository.createDraft(protocol, videoUri = "/videos/b.mp4", id = "draft-b")

        val updated = repository.reconfirmReviewed(
            id = rowA.id,
            startUs = 1_100_000L,
            finishUs = 1_650_000L,
            speedMps = 5000.0 / 550_000L,
            videoUri = "/videos/a.mp4",
            configSnapshotJson = "{\"rev\":2}",
            updatedAtEpochMs = 25L,
        )
        assertEquals(rowA.id, updated.id)
        assertEquals(1000L, updated.createdAtEpochMs)
        assertEquals(1_100_000L, updated.startUs)
        assertEquals(1_650_000L, updated.finishUs)
        assertEquals(990_000L, updated.autoStartUs)
        assertTrue(updated.reviewed)
        assertTrue(!updated.videoDeleted)
        assertEquals(25L, updated.updatedAtEpochMs)
        assertEquals(RecordStatus.DRAFT, repository.byId(draftB.id)?.status)

        val failedDraft = runCatching {
            repository.reconfirmReviewed(draftB.id, 1L, 2L, 5.0, "/videos/b.mp4", "{}")
        }.isFailure
        assertTrue(failedDraft)
    }

    @Test
    fun deleteConfirmedRecordDeletesOnlyConfirmedRow() = runBlocking {
        val db = newDatabase()
        val repository = SprintRepository(db)
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 5000)
        val confirmed = repository.createDraft(protocol, videoUri = "/videos/keep.mp4", id = "conf-1")
        repository.confirm(confirmed.id, 1_000_000L, 2_000_000L, speedMps = 5.0)
        val draft = repository.createDraft(protocol, videoUri = "/videos/keep2.mp4", id = "draft-2")

        assertTrue(!repository.deleteConfirmedRecord(draft.id))
        assertTrue(repository.byId(draft.id) != null)
        assertTrue(repository.deleteConfirmedRecord(confirmed.id))
        assertNull(repository.byId(confirmed.id))
        assertNull(repository.best(protocol))
    }

    private suspend fun newDraft(
        repository: SprintRepository,
        protocol: ProtocolKey,
    ): RecordEntity = repository.createDraft(protocol)

    private fun newDatabase(): SprintDatabase {
        val name = "sprint-test-${UUID.randomUUID()}.db"
        databaseNames.add(name)
        return SprintDatabase.create(context, name)
    }
}
