package com.sprint.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object RecordStatus {
    const val DRAFT = "DRAFT"
    const val CONFIRMED = "CONFIRMED"
    const val INCOMPLETE = "INCOMPLETE"
}

@Entity(tableName = "records")
data class RecordEntity(
    @PrimaryKey val id: String,
    val status: String,
    val createdAtEpochMs: Long,
    val target: String,
    val runUpCm: Int,
    val distanceMm: Int,
    val videoUri: String,
    val startUs: Long?,
    val finishUs: Long?,
    val speedMps: Double?,
    val reviewed: Boolean,
    val candidateCount: Int,
    val configSnapshotJson: String,
    @ColumnInfo(defaultValue = "0") val videoDeleted: Boolean = false,
    @ColumnInfo(defaultValue = "0") val updatedAtEpochMs: Long = 0L,
    val confidence: Double? = null,
    val autoStartUs: Long? = null,
    val autoFinishUs: Long? = null,
)

@Dao
interface RecordDao {
    @Insert
    suspend fun insert(entity: RecordEntity)

    @Query("SELECT * FROM records WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): RecordEntity?

    @Query(
        """
        SELECT * FROM records
        WHERE status = 'CONFIRMED'
          AND target = :target
          AND runUpCm = :runUpCm
          AND distanceMm = :distanceMm
          AND speedMps IS NOT NULL
        ORDER BY speedMps DESC, createdAtEpochMs ASC
        LIMIT 1
        """,
    )
    suspend fun bestConfirmed(target: String, runUpCm: Int, distanceMm: Int): RecordEntity?

    @Query(
        """
        UPDATE records
        SET status = 'CONFIRMED',
            videoUri = :videoUri,
            startUs = :startUs,
            finishUs = :finishUs,
            speedMps = :speedMps,
            reviewed = :reviewed,
            candidateCount = :candidateCount,
            configSnapshotJson = :configSnapshotJson,
            updatedAtEpochMs = :updatedAtEpochMs,
            confidence = :confidence,
            autoStartUs = :autoStartUs,
            autoFinishUs = :autoFinishUs
        WHERE id = :id
          AND status IN ('DRAFT', 'INCOMPLETE')
        """,
    )
    suspend fun confirm(
        id: String,
        videoUri: String,
        startUs: Long,
        finishUs: Long,
        speedMps: Double,
        reviewed: Boolean,
        candidateCount: Int,
        configSnapshotJson: String,
        confidence: Double? = null,
        autoStartUs: Long? = null,
        autoFinishUs: Long? = null,
        updatedAtEpochMs: Long = 0L,
    ): Int

    @Query("SELECT * FROM records WHERE status = 'CONFIRMED' ORDER BY createdAtEpochMs DESC, id ASC")
    suspend fun confirmedRecords(): List<RecordEntity>

    @Query(
        """
        SELECT * FROM records
        WHERE status = 'CONFIRMED'
          AND target = :target
          AND runUpCm = :runUpCm
          AND distanceMm = :distanceMm
        ORDER BY createdAtEpochMs DESC, id ASC
        """,
    )
    suspend fun confirmedForProtocol(target: String, runUpCm: Int, distanceMm: Int): List<RecordEntity>

    @Query("SELECT * FROM records ORDER BY createdAtEpochMs DESC, id ASC")
    suspend fun allRecords(): List<RecordEntity>

    @Query("UPDATE records SET videoDeleted = 1, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :id AND status = 'CONFIRMED'")
    suspend fun markVideoDeleted(id: String, updatedAtEpochMs: Long): Int

    @Query("UPDATE records SET status = 'INCOMPLETE' WHERE id = :id AND status != 'CONFIRMED'")
    suspend fun markIncomplete(id: String): Int

    @Query(
        """
        SELECT * FROM records
        WHERE status = 'CONFIRMED'
          AND target = :target
          AND runUpCm = :runUpCm
          AND distanceMm = :distanceMm
          AND id != :excludeId
        ORDER BY createdAtEpochMs DESC, id ASC
        LIMIT 1
        """,
    )
    suspend fun recentConfirmed(target: String, runUpCm: Int, distanceMm: Int, excludeId: String): RecordEntity?

    @Query("UPDATE records SET target = :target, runUpCm = :runUpCm, distanceMm = :distanceMm, configSnapshotJson = :configSnapshotJson WHERE id = :id AND status != 'CONFIRMED'")
    suspend fun updateDraftMeasurementConfig(id: String, target: String, runUpCm: Int, distanceMm: Int, configSnapshotJson: String): Int

    @Query("UPDATE records SET configSnapshotJson = :configSnapshotJson WHERE id = :id AND status != 'CONFIRMED'")
    suspend fun updateDraftConfigSnapshot(id: String, configSnapshotJson: String): Int

    @Query("DELETE FROM records WHERE id = :id AND status != 'CONFIRMED'")
    suspend fun deleteUnconfirmed(id: String): Int

    @Query("DELETE FROM records WHERE id = :id AND status = 'CONFIRMED'")
    suspend fun deleteConfirmedById(id: String): Int

    @Query(
        """
        UPDATE records
        SET startUs = :startUs,
            finishUs = :finishUs,
            speedMps = :speedMps,
            reviewed = :reviewed,
            videoUri = :videoUri,
            videoDeleted = 0,
            configSnapshotJson = :configSnapshotJson,
            updatedAtEpochMs = :updatedAtEpochMs
        WHERE id = :id AND status = 'CONFIRMED'
        """,
    )
    suspend fun reconfirmReviewed(
        id: String,
        startUs: Long,
        finishUs: Long,
        speedMps: Double,
        reviewed: Boolean,
        videoUri: String,
        configSnapshotJson: String,
        updatedAtEpochMs: Long,
    ): Int

    @Query("SELECT COUNT(*) FROM records")
    suspend fun count(): Int
}

@Database(entities = [RecordEntity::class], version = 2, exportSchema = false)
abstract class SprintDatabase : RoomDatabase() {
    abstract fun recordDao(): RecordDao

    companion object {
        const val DATABASE_NAME = "sprint.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE records ADD COLUMN videoDeleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE records ADD COLUMN updatedAtEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE records ADD COLUMN confidence REAL")
                db.execSQL("ALTER TABLE records ADD COLUMN autoStartUs INTEGER")
                db.execSQL("ALTER TABLE records ADD COLUMN autoFinishUs INTEGER")
            }
        }

        fun create(context: Context, name: String = DATABASE_NAME): SprintDatabase =
            Room.databaseBuilder(context.applicationContext, SprintDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
