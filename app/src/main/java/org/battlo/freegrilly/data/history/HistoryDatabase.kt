package org.battlo.freegrilly.data.history

import androidx.room.Database
import androidx.room.migration.Migration
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Separate from FoodDatabase on purpose: keeps temperature history independent of the
 * food library so neither schema's migrations can endanger the other's data.
 */
@Database(
    entities = [CookSessionEntity::class, TempSampleEntity::class, SessionProbeEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun historyDao(): HistoryDao

    companion object {
        const val ADD_FIRMWARE_SESSION_ID =
            "ALTER TABLE cook_sessions ADD COLUMN firmwareSessionId TEXT"
        const val CREATE_FIRMWARE_SESSION_INDEX =
            "CREATE INDEX IF NOT EXISTS index_cook_sessions_deviceId_firmwareSessionId " +
                "ON cook_sessions (deviceId, firmwareSessionId)"

        internal val migration2To3Sql = listOf(
            "ALTER TABLE cook_sessions ADD COLUMN title TEXT",
            "ALTER TABLE cook_sessions ADD COLUMN note TEXT",
            """
            CREATE TABLE session_probes (
                sessionId INTEGER NOT NULL, probeId INTEGER NOT NULL, name TEXT NOT NULL,
                targetC REAL, minimumC REAL, PRIMARY KEY (sessionId, probeId),
                FOREIGN KEY (sessionId) REFERENCES cook_sessions (id) ON DELETE CASCADE
            )
            """.trimIndent(),
        )

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                migration2To3Sql.forEach { db.execSQL(it) }
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(ADD_FIRMWARE_SESSION_ID)
                db.execSQL(CREATE_FIRMWARE_SESSION_INDEX)
            }
        }
    }
}
