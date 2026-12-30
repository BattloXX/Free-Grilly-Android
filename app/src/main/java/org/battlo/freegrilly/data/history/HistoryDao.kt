package org.battlo.freegrilly.data.history

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

internal const val SESSION_SUMMARIES_SQL = """
    SELECT cook_sessions.*, firstMs, lastMs, maxCx10
    FROM cook_sessions
    LEFT JOIN (
        SELECT sessionId, MIN(tsMs) AS firstMs, MAX(tsMs) AS lastMs, MAX(tempCx10) AS maxCx10
        FROM temp_samples GROUP BY sessionId
    ) AS measurements ON measurements.sessionId = cook_sessions.id
    ORDER BY startedAt DESC, id DESC
"""

@Dao
interface HistoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSamples(samples: List<TempSampleEntity>)

    @Insert
    suspend fun insertSession(session: CookSessionEntity): Long

    @Query("SELECT * FROM cook_sessions WHERE deviceId = :deviceId ORDER BY startedAt DESC LIMIT 1")
    suspend fun latestSession(deviceId: String): CookSessionEntity?

    @Query("SELECT * FROM cook_sessions WHERE deviceId = :deviceId AND firmwareSessionId = :firmwareSessionId ORDER BY startedAt DESC LIMIT 1")
    suspend fun latestFirmwareSession(deviceId: String, firmwareSessionId: String): CookSessionEntity?

    @Query("UPDATE cook_sessions SET endedAt = :endedAt WHERE id = :sessionId")
    suspend fun closeSession(sessionId: Long, endedAt: Long)

    @Query("SELECT MAX(tsMs) FROM temp_samples WHERE sessionId = :sessionId")
    suspend fun lastSampleTs(sessionId: Long): Long?

    @Query("SELECT COUNT(*) FROM temp_samples WHERE sessionId = :sessionId")
    suspend fun sampleCount(sessionId: Long): Int

    /** Live stream for the probe-detail chart (whole session; window filtered client-side). */
    @Query("SELECT * FROM temp_samples WHERE sessionId = :sessionId AND probeId = :probeId AND tsMs >= :fromTs ORDER BY tsMs ASC")
    fun observeSamples(sessionId: Long, probeId: Int, fromTs: Long): Flow<List<TempSampleEntity>>

    @Query("SELECT * FROM temp_samples WHERE sessionId = :sessionId ORDER BY tsMs, probeId")
    fun observeSessionSamples(sessionId: Long): Flow<List<TempSampleEntity>>

    @Query("SELECT * FROM temp_samples WHERE sessionId = :sessionId ORDER BY tsMs, probeId")
    suspend fun sessionSamples(sessionId: Long): List<TempSampleEntity>

    @Transaction
    @Query(SESSION_SUMMARIES_SQL)
    fun observeSessions(): Flow<List<SessionSummary>>

    @Query("SELECT * FROM session_probes WHERE sessionId = :sessionId ORDER BY probeId")
    suspend fun sessionProbes(sessionId: Long): List<SessionProbeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun writeSessionProbes(probes: List<SessionProbeEntity>)

    @Query("UPDATE cook_sessions SET deviceName = :name WHERE id = :sessionId AND deviceName != :name")
    suspend fun updateDeviceName(sessionId: Long, name: String)

    @Transaction
    suspend fun recordSessionMetadata(sessionId: Long, deviceName: String?, probes: List<SessionProbeEntity>) {
        if (deviceName != null) updateDeviceName(sessionId, deviceName)
        if (probes.isNotEmpty()) {
            val changed = changedSessionProbes(sessionProbes(sessionId), probes)
            if (changed.isNotEmpty()) writeSessionProbes(changed)
        }
    }

    @Query("UPDATE cook_sessions SET title = :title, note = :note WHERE id = :sessionId")
    suspend fun editSession(sessionId: Long, title: String?, note: String?): Int

    @Query("DELETE FROM cook_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long): Int

    @Transaction
    suspend fun exportSession(sessionId: Long): Pair<List<TempSampleEntity>, List<SessionProbeEntity>> =
        sessionSamples(sessionId) to sessionProbes(sessionId)

    @Query("DELETE FROM temp_samples WHERE sessionId = :sessionId AND probeId = :probeId")
    suspend fun deleteProbeSamples(sessionId: Long, probeId: Int)

    /** Retention: drop cooks older than the cutoff (samples cascade-delete). */
    @Query("DELETE FROM cook_sessions WHERE startedAt < :cutoff")
    suspend fun deleteSessionsBefore(cutoff: Long)
}
