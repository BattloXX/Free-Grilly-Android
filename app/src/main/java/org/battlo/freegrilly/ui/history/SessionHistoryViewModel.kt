package org.battlo.freegrilly.ui.history

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.DeviceStore
import org.battlo.freegrilly.data.GrillyRepository
import org.battlo.freegrilly.data.history.MeasurementSummary
import org.battlo.freegrilly.data.history.TempSample
import org.battlo.freegrilly.data.history.summarizeSamples
import org.battlo.freegrilly.data.history.writeSessionCsv
import org.battlo.freegrilly.domain.TempUtils
import org.battlo.freegrilly.ui.UserMessages
import java.io.File
import java.util.Locale
import javax.inject.Inject

internal data class ProbeSeries(
    val probeId: Int,
    val samples: List<TempSample>,
    val measurements: MeasurementSummary,
)

@HiltViewModel
class SessionHistoryViewModel @Inject constructor(
    private val repository: GrillyRepository,
    deviceStore: DeviceStore,
    private val userMessages: UserMessages,
) : ViewModel() {

    val sessions = repository.observeSessions()
        .catch {
            if (it is CancellationException) throw it
            userMessages.show(R.string.error_load_sessions)
            emit(emptyList())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val unit = deviceStore.temperatureUnit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val deviceNames = deviceStore.knownDevices
        .map { devices -> devices.associate { it.uuid to it.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val activeSessionId = repository.sessionIdFlow
    val isDemo = repository.isDemo

    internal fun observeCharts(sessionId: Long): Flow<List<ProbeSeries>> =
        repository.observeSessionSamples(sessionId)
            .map { samples ->
                samples.groupBy { it.probeId }.toSortedMap().map { (id, readings) ->
                    val points = readings.map { TempSample(it.tsMs, it.tempCx10 / 10f) }
                    ProbeSeries(id, points, summarizeSamples(readings))
                }
            }.flowOn(Dispatchers.Default)
            .catch {
                if (it is CancellationException) throw it
                userMessages.show(R.string.error_load_sessions)
                emit(emptyList())
            }

    suspend fun editSession(id: Long, title: String, note: String) =
        repository.editSession(id, title, note)
            .onFailure { userMessages.show(R.string.error_save_session) }.isSuccess

    suspend fun deleteSession(id: Long) =
        repository.deleteSession(id)
            .onFailure { userMessages.show(R.string.error_delete_session) }.isSuccess

    internal suspend fun createCsv(context: Context, id: Long, unit: String, locale: Locale): File {
        val (samples, probes) = repository.exportSession(id)
        val probeNames = probes.associate { it.probeId to it.name }
        val headers = listOf(
            context.getString(R.string.csv_time),
            context.getString(R.string.csv_probe),
            context.getString(R.string.csv_temperature, TempUtils.unitSymbol(unit)),
        )
        return withContext(Dispatchers.IO) {
            val directory = File(context.cacheDir, "session_exports")
            check(directory.isDirectory || directory.mkdirs())
            // The receiving app has long read these copies.
            val outdated = System.currentTimeMillis() - 24 * 60 * 60_000L
            directory.listFiles()?.filter { it.lastModified() < outdated }?.forEach { it.delete() }
            val file = File.createTempFile("session-$id-", ".csv", directory)
            try {
                file.bufferedWriter(Charsets.UTF_8).use { writer ->
                    writeSessionCsv(writer, headers, samples, unit, locale) { probeId ->
                        probeNames[probeId]?.takeIf { it.isNotBlank() }
                            ?: context.getString(R.string.probe_slot, probeId)
                    }
                }
                file
            } catch (e: Exception) {
                file.delete()
                throw e
            }
        }
    }

    fun showShareError() = userMessages.show(R.string.error_share_session)
}
