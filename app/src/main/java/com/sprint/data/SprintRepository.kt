package com.sprint.data

import com.sprint.core.measurement.ProtocolKey
import java.util.UUID

class SprintRepository(
    private val dao: RecordDao,
) {
    constructor(database: SprintDatabase) : this(database.recordDao())

    suspend fun createDraft(
        protocol: ProtocolKey,
        videoUri: String = "",
        configSnapshotJson: String = "{}",
        candidateCount: Int = 0,
        id: String = UUID.randomUUID().toString(),
        createdAtEpochMs: Long = System.currentTimeMillis(),
    ): RecordEntity {
        val draft = RecordEntity(
            id = id,
            status = RecordStatus.DRAFT,
            createdAtEpochMs = createdAtEpochMs,
            target = protocol.target.name,
            runUpCm = protocol.runUpCm,
            distanceMm = protocol.distanceMm,
            videoUri = videoUri,
            startUs = null,
            finishUs = null,
            speedMps = null,
            reviewed = false,
            candidateCount = candidateCount,
            configSnapshotJson = configSnapshotJson,
        )
        dao.insert(draft)
        return draft
    }

    suspend fun byId(id: String): RecordEntity? = dao.byId(id)

    suspend fun confirm(
        id: String,
        startUs: Long,
        finishUs: Long,
        speedMps: Double,
        reviewed: Boolean = true,
        candidateCount: Int = 1,
        videoUri: String? = null,
        configSnapshotJson: String? = null,
        confidence: Double? = null,
        autoStartUs: Long? = null,
        autoFinishUs: Long? = null,
        updatedAtEpochMs: Long = System.currentTimeMillis(),
    ): RecordEntity {
        require(startUs >= 0L) { "startUs must be >= 0" }
        require(finishUs > startUs) { "finishUs must be greater than startUs" }
        require(speedMps.isFinite() && speedMps > 0.0) { "speedMps must be finite and > 0" }
        val existing = requireNotNull(dao.byId(id)) { "Record not found: $id" }
        if (existing.status == RecordStatus.CONFIRMED) {
            return confirmIdempotentResult(
                existing,
                startUs,
                finishUs,
                speedMps,
                reviewed,
                candidateCount,
                videoUri,
                configSnapshotJson,
            )
        }
        val updated = dao.confirm(
            id = id,
            videoUri = videoUri ?: existing.videoUri,
            startUs = startUs,
            finishUs = finishUs,
            speedMps = speedMps,
            reviewed = reviewed,
            candidateCount = candidateCount,
            configSnapshotJson = configSnapshotJson ?: existing.configSnapshotJson,
            confidence = confidence,
            autoStartUs = autoStartUs,
            autoFinishUs = autoFinishUs,
            updatedAtEpochMs = updatedAtEpochMs,
        )
        if (updated != 1) {
            val current = requireNotNull(dao.byId(id)) { "Record not found: $id" }
            return confirmIdempotentResult(
                current,
                startUs,
                finishUs,
                speedMps,
                reviewed,
                candidateCount,
                videoUri,
                configSnapshotJson,
            )
        }
        return requireNotNull(dao.byId(id))
    }

    private fun confirmIdempotentResult(
        current: RecordEntity,
        startUs: Long,
        finishUs: Long,
        speedMps: Double,
        reviewed: Boolean,
        candidateCount: Int,
        videoUri: String?,
        configSnapshotJson: String?,
    ): RecordEntity {
        val matches = current.status == RecordStatus.CONFIRMED &&
            current.startUs == startUs &&
            current.finishUs == finishUs &&
            current.speedMps?.let { it.toBits() == speedMps.toBits() } == true &&
            current.reviewed == reviewed &&
            current.candidateCount == candidateCount &&
            (videoUri == null || videoUri == current.videoUri) &&
            (configSnapshotJson == null || configSnapshotJson == current.configSnapshotJson)
        check(matches) {
            "Record ${current.id} cannot be confirmed again: CONFIRMED records cannot be overwritten"
        }
        return current
    }

    suspend fun markIncomplete(id: String): RecordEntity {
        val existing = requireNotNull(dao.byId(id)) { "Record not found: $id" }
        if (existing.status == RecordStatus.CONFIRMED) return existing
        val updated = dao.markIncomplete(id)
        val current = requireNotNull(dao.byId(id)) { "Record not found: $id" }
        if (updated != 1 && current.status != RecordStatus.CONFIRMED) {
            error("Record $id could not be marked INCOMPLETE")
        }
        return current
    }

    suspend fun recentConfirmed(protocol: ProtocolKey, excludeId: String = ""): RecordEntity? =
        dao.recentConfirmed(
            target = protocol.target.name,
            runUpCm = protocol.runUpCm,
            distanceMm = protocol.distanceMm,
            excludeId = excludeId,
        )

    suspend fun updateDraftConfigSnapshot(id: String, configSnapshotJson: String): RecordEntity? {
        val existing = dao.byId(id) ?: return null
        if (existing.status != RecordStatus.CONFIRMED) {
            dao.updateDraftConfigSnapshot(id, configSnapshotJson)
        }
        return dao.byId(id)
    }

    suspend fun updateDraftMeasurementConfig(
        id: String,
        protocol: ProtocolKey,
        configSnapshotJson: String,
    ): RecordEntity? {
        dao.updateDraftMeasurementConfig(
            id = id,
            target = protocol.target.name,
            runUpCm = protocol.runUpCm,
            distanceMm = protocol.distanceMm,
            configSnapshotJson = configSnapshotJson,
        )
        val current = dao.byId(id) ?: return null
        if (current.id != id || current.status == RecordStatus.CONFIRMED) return null
        return current.takeIf {
            it.target == protocol.target.name &&
                it.runUpCm == protocol.runUpCm &&
                it.distanceMm == protocol.distanceMm &&
                it.configSnapshotJson == configSnapshotJson
        }
    }

    suspend fun deleteDraft(id: String): Boolean {
        val existing = dao.byId(id) ?: return false
        if (existing.status == RecordStatus.CONFIRMED) return false
        return dao.deleteUnconfirmed(id) > 0
    }

    suspend fun deleteConfirmedRecord(id: String): Boolean {
        val existing = dao.byId(id) ?: return false
        if (existing.status != RecordStatus.CONFIRMED) return false
        return dao.deleteConfirmedById(id) > 0
    }

    suspend fun reconfirmReviewed(
        id: String,
        startUs: Long,
        finishUs: Long,
        speedMps: Double,
        videoUri: String,
        configSnapshotJson: String,
        reviewed: Boolean = true,
        updatedAtEpochMs: Long = System.currentTimeMillis(),
    ): RecordEntity {
        require(startUs >= 0L) { "startUs must be >= 0" }
        require(finishUs > startUs) { "finishUs must be greater than startUs" }
        require(speedMps.isFinite() && speedMps > 0.0) { "speedMps must be finite and > 0" }
        require(videoUri.isNotBlank()) { "videoUri must not be blank" }
        val existing = requireNotNull(dao.byId(id)) { "Record not found: $id" }
        check(existing.status == RecordStatus.CONFIRMED) { "Record $id is not CONFIRMED; reconfirmReviewed only updates confirmed records" }
        val effectiveUpdatedAt = maxOf(updatedAtEpochMs, existing.updatedAtEpochMs + 1L)
        val updated = dao.reconfirmReviewed(
            id = id,
            startUs = startUs,
            finishUs = finishUs,
            speedMps = speedMps,
            reviewed = reviewed,
            videoUri = videoUri,
            configSnapshotJson = configSnapshotJson,
            updatedAtEpochMs = effectiveUpdatedAt,
        )
        check(updated == 1) { "Record $id could not be updated by reconfirmReviewed" }
        val current = requireNotNull(dao.byId(id)) { "Record not found after reconfirmReviewed: $id" }
        check(
            current.status == RecordStatus.CONFIRMED &&
                current.startUs == startUs &&
                current.finishUs == finishUs &&
                current.speedMps?.let { it.toBits() == speedMps.toBits() } == true &&
                current.videoUri == videoUri,
        ) { "Record $id reconfirmReviewed verification failed" }
        return current
    }

    suspend fun best(protocol: ProtocolKey): RecordEntity? = dao.bestConfirmed(
        target = protocol.target.name,
        runUpCm = protocol.runUpCm,
        distanceMm = protocol.distanceMm,
    )

    suspend fun history(protocol: ProtocolKey? = null): List<RecordEntity> = if (protocol == null) {
        dao.confirmedRecords()
    } else {
        dao.confirmedForProtocol(protocol.target.name, protocol.runUpCm, protocol.distanceMm)
    }

    suspend fun allRecords(): List<RecordEntity> = dao.allRecords()

    suspend fun markVideoDeleted(id: String, updatedAtEpochMs: Long = System.currentTimeMillis()): Boolean {
        val existing = dao.byId(id) ?: return false
        if (existing.status != RecordStatus.CONFIRMED) return false
        if (existing.videoDeleted) return true
        val updated = dao.markVideoDeleted(id, updatedAtEpochMs)
        return updated == 1 || dao.byId(id)?.videoDeleted == true
    }
}
