package com.sprint.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SprintDatabaseMigrationTest {
    @Test
    fun migrationFrom1To2PreservesRowsAndAddsVideoDeletedMetadata() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "migration-${UUID.randomUUID()}.db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                """
                CREATE TABLE records (
                    id TEXT NOT NULL PRIMARY KEY,
                    status TEXT NOT NULL,
                    createdAtEpochMs INTEGER NOT NULL,
                    target TEXT NOT NULL,
                    runUpCm INTEGER NOT NULL,
                    distanceMm INTEGER NOT NULL,
                    videoUri TEXT NOT NULL,
                    startUs INTEGER,
                    finishUs INTEGER,
                    speedMps REAL,
                    reviewed INTEGER NOT NULL,
                    candidateCount INTEGER NOT NULL,
                    configSnapshotJson TEXT NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "INSERT INTO records VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any>("legacy", "CONFIRMED", 123L, "MaxSpeed", 3000, 10000, "/v/legacy.mp4", 0L, 1250000L, 8.0, 1, 1, "{}"),
            )
            db.version = 1
        }

        val room = Room.databaseBuilder(context, SprintDatabase::class.java, name)
            .addMigrations(SprintDatabase.MIGRATION_1_2)
            .build()
        try {
            val rows = room.recordDao().confirmedRecords()
            assertEquals(1, rows.size)
            assertEquals("legacy", rows.single().id)
            assertFalse(rows.single().videoDeleted)
            assertEquals(0L, rows.single().updatedAtEpochMs)
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }
}
