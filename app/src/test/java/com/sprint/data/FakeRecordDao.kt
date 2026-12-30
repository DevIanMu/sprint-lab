package com.sprint.data

class FakeRecordDao : RecordDao {
    val rows = linkedMapOf<String, RecordEntity>()
    var failInsert: Throwable? = null
    var failConfirm: Throwable? = null
    var confirmCallCount = 0
    var insertCallCount = 0
    var failConfigUpdate = false
    var failByIdRead = false
    var failBestQuery = false
    var failBestQueryAfterConfirm = false
    var failRecentQuery = false
    var failHistoryQuery = false
    var failProtocolHistoryQuery = false
    var failAllRecordsQuery = false
    var failMarkVideoDeleted = false

    override suspend fun insert(entity: RecordEntity) {
        insertCallCount++
        failInsert?.let { throw it }
        check(entity.id !in rows) { "Duplicate primary key ${entity.id}" }
        rows[entity.id] = entity
    }

    override suspend fun byId(id: String): RecordEntity? {
        if (failByIdRead) throw IllegalStateException("room read failed")
        return rows[id]
    }

    override suspend fun bestConfirmed(target: String, runUpCm: Int, distanceMm: Int): RecordEntity? {
        if (failBestQuery) throw IllegalStateException("best query failed")
        return rows.values
            .filter {
                it.status == RecordStatus.CONFIRMED &&
                    it.target == target && it.runUpCm == runUpCm && it.distanceMm == distanceMm &&
                    it.speedMps != null
            }
            .sortedWith(
                compareByDescending<RecordEntity> { it.speedMps ?: 0.0 }
                    .thenBy { it.createdAtEpochMs },
            )
            .firstOrNull()
    }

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
        confirmCallCount++
        failConfirm?.let { throw it }
        val current = rows[id] ?: return 0
        if (current.status != RecordStatus.DRAFT && current.status != RecordStatus.INCOMPLETE) return 0
        if (failBestQueryAfterConfirm) failBestQuery = true
        rows[id] = current.copy(
            status = RecordStatus.CONFIRMED,
            videoUri = videoUri,
            startUs = startUs,
            finishUs = finishUs,
            speedMps = speedMps,
            reviewed = reviewed,
            candidateCount = candidateCount,
            configSnapshotJson = configSnapshotJson,
            confidence = confidence,
            autoStartUs = autoStartUs,
            autoFinishUs = autoFinishUs,
            updatedAtEpochMs = updatedAtEpochMs,
        )
        return 1
    }

    override suspend fun markIncomplete(id: String): Int {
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
    ): RecordEntity? {
        if (failRecentQuery) throw IllegalStateException("recent query failed")
        return rows.values
        .filter {
            it.status == RecordStatus.CONFIRMED &&
                it.target == target && it.runUpCm == runUpCm && it.distanceMm == distanceMm &&
                it.id != excludeId
        }
        .sortedWith(compareByDescending<RecordEntity> { it.createdAtEpochMs }.thenBy { it.id })
        .firstOrNull()
    }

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
        if (failConfigUpdate) return 0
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
        failConfirm?.let { throw it }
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

    override suspend fun confirmedRecords(): List<RecordEntity> {
        if (failHistoryQuery) throw IllegalStateException("history query failed")
        return rows.values
            .filter { it.status == RecordStatus.CONFIRMED }
            .sortedWith(compareByDescending<RecordEntity> { it.createdAtEpochMs }.thenBy { it.id })
    }

    override suspend fun confirmedForProtocol(target: String, runUpCm: Int, distanceMm: Int): List<RecordEntity> {
        if (failProtocolHistoryQuery) throw IllegalStateException("protocol history query failed")
        return rows.values
            .filter {
                it.status == RecordStatus.CONFIRMED &&
                    it.target == target && it.runUpCm == runUpCm && it.distanceMm == distanceMm
            }
            .sortedWith(compareByDescending<RecordEntity> { it.createdAtEpochMs }.thenBy { it.id })
    }

    override suspend fun allRecords(): List<RecordEntity> {
        if (failAllRecordsQuery) throw IllegalStateException("all records query failed")
        return rows.values.sortedWith(compareByDescending<RecordEntity> { it.createdAtEpochMs }.thenBy { it.id })
    }

    override suspend fun markVideoDeleted(id: String, updatedAtEpochMs: Long): Int {
        if (failMarkVideoDeleted) throw IllegalStateException("mark video deleted failed")
        val current = rows[id] ?: return 0
        if (current.status != RecordStatus.CONFIRMED) return 0
        rows[id] = current.copy(videoDeleted = true, updatedAtEpochMs = updatedAtEpochMs)
        return 1
    }
}
