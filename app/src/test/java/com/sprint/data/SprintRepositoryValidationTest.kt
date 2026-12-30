package com.sprint.data

import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SprintRepositoryValidationTest {
    private val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 20000)

    @Test
    fun `confirm rejects negative startUs and non increasing finishUs`() = runBlocking {
        val dao = InMemoryRecordDao()
        val repository = SprintRepository(dao)
        val draft = repository.createDraft(protocol)

        listOf(-1L to 100L, 100L to 100L, 100L to 50L).forEach { (startUs, finishUs) ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { repository.confirm(draft.id, startUs, finishUs, 10.0) }
            }
            assertEquals(RecordStatus.DRAFT, repository.byId(draft.id)?.status)
        }
    }

    @Test
    fun `confirm rejects NaN infinite zero and negative speed`() = runBlocking {
        val dao = InMemoryRecordDao()
        val repository = SprintRepository(dao)
        val draft = repository.createDraft(protocol)

        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0.0, -0.1).forEach { speed ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { repository.confirm(draft.id, 1L, 2L, speed) }
            }
            assertEquals(RecordStatus.DRAFT, repository.byId(draft.id)?.status)
        }
    }

    private class InMemoryRecordDao : RecordDao {
        private val rows = mutableMapOf<String, RecordEntity>()

        override suspend fun insert(entity: RecordEntity) {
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
        ): Int {
            val current = rows[id] ?: return 0
            rows[id] = current.copy(
                status = RecordStatus.CONFIRMED,
                videoUri = videoUri,
                startUs = startUs,
                finishUs = finishUs,
                speedMps = speedMps,
                reviewed = reviewed,
                candidateCount = candidateCount,
                configSnapshotJson = configSnapshotJson,
            )
            return 1
        }

        override suspend fun markIncomplete(id: String): Int = 0

        override suspend fun recentConfirmed(
            target: String,
            runUpCm: Int,
            distanceMm: Int,
            excludeId: String,
        ): RecordEntity? = null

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

        override suspend fun updateDraftConfigSnapshot(id: String, configSnapshotJson: String): Int = 0

        override suspend fun deleteUnconfirmed(id: String): Int = 0
        override suspend fun deleteConfirmedById(id: String): Int = 0
        override suspend fun reconfirmReviewed(
            id: String,
            startUs: Long,
            finishUs: Long,
            speedMps: Double,
            reviewed: Boolean,
            videoUri: String,
            configSnapshotJson: String,
            updatedAtEpochMs: Long,
        ): Int = 0

        override suspend fun count(): Int = rows.size
        override suspend fun confirmedRecords(): List<RecordEntity> = rows.values.filter { it.status == RecordStatus.CONFIRMED }
        override suspend fun confirmedForProtocol(target: String, runUpCm: Int, distanceMm: Int): List<RecordEntity> =
            rows.values.filter { it.status == RecordStatus.CONFIRMED && it.target == target && it.runUpCm == runUpCm && it.distanceMm == distanceMm }
        override suspend fun allRecords(): List<RecordEntity> = rows.values.toList()
        override suspend fun markVideoDeleted(id: String, updatedAtEpochMs: Long): Int = 0
    }
}
