package org.battlo.freegrilly.data

import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.battlo.freegrilly.data.device.GrillyDeviceApiHolder
import org.battlo.freegrilly.data.device.model.GrillState
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.data.device.model.ProbePatch
import org.battlo.freegrilly.data.device.model.DeviceSettings
import org.battlo.freegrilly.data.history.CookSessionEntity
import org.battlo.freegrilly.data.history.HistoryDao
import org.battlo.freegrilly.data.history.SessionAction
import org.battlo.freegrilly.data.history.decideSession
import org.battlo.freegrilly.data.history.mergeHistorySeries
import org.battlo.freegrilly.data.history.TempSample
import org.battlo.freegrilly.data.history.TempSampleEntity
import org.battlo.freegrilly.di.ApplicationScope
import org.battlo.freegrilly.domain.AlarmController
import org.battlo.freegrilly.service.MonitoringController
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class GrillyRepository @Inject constructor(
    private val deviceApiHolder: GrillyDeviceApiHolder,
    private val alarmController: AlarmController,
    private val historyDao: HistoryDao,
    private val deviceStore: DeviceStore,
    private val monitoringController: MonitoringController,
    @ApplicationScope private val scope: CoroutineScope,
) {
    suspend fun selectedDeviceUuid(): String? = deviceStore.selectedDeviceUuid.first()
    private val TAG = "GrillyRepository"

    // RAM buffer feeds the compact dashboard sparkline (recent live values).
    private val historyBuffers = mutableMapOf<Int, ArrayDeque<Float>>()
    private val bufferCapacity = 600

    // Durable history (Room): one sample per connected probe every PERSIST_INTERVAL_MS, tied
    // to a cook session. Decoupled from the 1-s poll to bound DB growth and write load.
    private val sessionMutex = Mutex()
    @Volatile private var currentSessionId: Long? = null
    @Volatile private var currentFirmwareSessionId: String? = null
    private val _sessionIdFlow = MutableStateFlow<Long?>(null)
    val sessionIdFlow: StateFlow<Long?> = _sessionIdFlow.asStateFlow()
    @Volatile private var lastPersistMs = 0L
    private val PERSIST_INTERVAL_MS = 10_000L
    // Resume the previous session (= same cook) instead of starting a new one if its last
    // sample is recent — so a cook survives app restarts and device reboots.
    private val SESSION_RESUME_GAP_MS = 60 * 60_000L

    // The grill runs a single-threaded web server: when several phones poll the same device at
    // once, an occasional request loses the race and times out even though the device is fine.
    // Tolerate a few consecutive misses before showing "Disconnected" so a second device doesn't
    // make the dashboard flicker offline. At the 1-s poll cadence this is a ~few-second grace.
    private val MAX_POLL_FAILURES = 4

    // Populated from /api/info after connecting. Empty = unknown (original firmware).
    private val _capabilitiesFlow = MutableStateFlow<Set<String>>(emptySet())
    val capabilitiesFlow: StateFlow<Set<String>> = _capabilitiesFlow.asStateFlow()
    private val _features = MutableStateFlow(DeviceFeatures())
    val features: StateFlow<DeviceFeatures> = _features.asStateFlow()

    var activeCapabilities: Set<String> = emptySet()
        private set

    fun setCapabilities(caps: List<String>) {
        activeCapabilities = Capabilities.normalize(caps)
        _capabilitiesFlow.value = activeCapabilities
        _features.value = DeviceFeatures.from(activeCapabilities)
    }

    private val _statusFlow = MutableStateFlow<GrillyUiState>(GrillyUiState.Loading)
    val statusFlow: StateFlow<GrillyUiState> = _statusFlow.asStateFlow()

    private var pollingJob: Job? = null

    @Synchronized
    fun startPolling() {
        if (_statusFlow.value is GrillyUiState.Demo || deviceApiHolder.api === deviceApiHolder.demo) return
        startPolling(demo = false)
    }

    private fun startPolling(demo: Boolean) {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            Log.d(TAG, "Starting polling loop")
            var consecutiveFailures = 0
            val pollContext = currentCoroutineContext()
            while (isActive) {
                try {
                    val status = if (demo) deviceApiHolder.demo.status() else deviceApiHolder.api.status()
                    consecutiveFailures = 0
                    if (!demo) appendAndPersist(status)
                    synchronized(this@GrillyRepository) {
                        pollContext.ensureActive()
                        alarmController.onReading(status.probes, status.temperatureUnit, demo)
                        _statusFlow.value = if (demo) GrillyUiState.Demo(status) else GrillyUiState.Connected(
                            status = status,
                            history = synchronized(historyBuffers) { historyBuffers.mapValues { it.value.toList() } },
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A single miss is expected under multi-device contention — only flip to
                    // Disconnected after several consecutive failures (see MAX_POLL_FAILURES).
                    consecutiveFailures++
                    synchronized(this@GrillyRepository) {
                        pollContext.ensureActive()
                        if (!demo && consecutiveFailures >= MAX_POLL_FAILURES) {
                            _statusFlow.value = GrillyUiState.Disconnected
                        }
                    }
                }
                delay(if (monitoringController.appVisible) 1_000 else 5_000)
            }
        }
    }

    @Synchronized
    fun stopPolling(clearAlarms: Boolean = true) {
        pollingJob?.cancel()
        pollingJob = null
        if (clearAlarms) alarmController.clearAll()
        // Clear the in-memory session pointer so the next start re-evaluates resume-vs-new
        // (after a process restart this is null anyway). Session rows are kept.
        currentSessionId = null
        currentFirmwareSessionId = null
        _sessionIdFlow.value = null
    }

    @Synchronized
    fun setDemoMode() {
        if (_statusFlow.value !is GrillyUiState.Demo) {
            stopPolling()
            alarmController.clearMonitoringNotices()
            deviceApiHolder.selectDemo()
            _statusFlow.value = GrillyUiState.Demo()
        }
        startPolling(demo = true)
    }

    @Synchronized
    fun onBackgroundMonitoringStopped() {
        if (_statusFlow.value is GrillyUiState.Demo) return
        // The dashboard still reads the probes while visible. An alarm nobody has confirmed must
        // outlive the monitoring, which also ends by itself.
        if (!monitoringController.appVisible) stopPolling(clearAlarms = false)
    }

    /** Show the "connecting" spinner while a manual reconnect is in flight. */
    @Synchronized
    fun setReconnecting() {
        _statusFlow.value = GrillyUiState.Loading
    }

    /**
     * Open the current cook session, resuming the previous one if its last sample is recent
     * (so a cook continues across app restarts / device reboots), otherwise creating a new one.
     * Returns (sessionId, isNew).
     */
    private suspend fun ensureSession(firmwareSessionId: String? = null): Pair<Long, Boolean> = sessionMutex.withLock {
        val sessionId = currentSessionId
        val previousFirmwareSessionId = currentFirmwareSessionId
        if (sessionId != null && previousFirmwareSessionId == firmwareSessionId) {
            return@withLock sessionId to false
        }
        val deviceId = runCatching { deviceStore.selectedDeviceUuid.first() }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: "default"
        val now = System.currentTimeMillis()
        val latest = runCatching { historyDao.latestSession(deviceId) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        val resume = latest != null &&
            (runCatching { historyDao.lastSampleTs(latest.id) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                ?.let { now - it < SESSION_RESUME_GAP_MS } ?: false)
        val existingFirmware = firmwareSessionId?.let {
            runCatching { historyDao.latestFirmwareSession(deviceId, it) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        }
        val decision = decideSession(
            sessionId, previousFirmwareSessionId, firmwareSessionId,
            existingFirmware?.id, resume,
        )
        if (decision.closeCurrent) sessionId?.let { runCatching { historyDao.closeSession(it, now) }.onFailure { if (it is CancellationException) throw it } }
        val id = when (decision.action) {
            SessionAction.KEEP_CURRENT -> sessionId ?: -1L
            SessionAction.RESUME_EXISTING -> (existingFirmware ?: latest)?.id ?: -1L
            SessionAction.CREATE_NEW -> runCatching {
                historyDao.insertSession(CookSessionEntity(
                    deviceId = deviceId, firmwareSessionId = firmwareSessionId, startedAt = now,
                ))
            }.onFailure { if (it is CancellationException) throw it }.getOrDefault(-1L)
        }
        currentSessionId = id
        // A missing optional field must not erase a previously seen firmware id: if it returns
        // on a later poll we still need to detect a true id transition.
        if (firmwareSessionId != null) currentFirmwareSessionId = firmwareSessionId
        _sessionIdFlow.value = id.takeIf { it >= 0 }
        id to (decision.action == SessionAction.CREATE_NEW)
    }

    suspend fun seedHistory() {
        try {
            // Obtain an optional firmware cook id before assigning imported samples. Current
            // firmware does not expose it, so this safely falls back to the legacy policy.
            val status = runCatching { deviceApiHolder.api.status() }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            val (sessionId, isNew) = ensureSession(status?.cookSessionId)

            if (!activeCapabilities.supports(Capabilities.HISTORY)) return
            val series = runCatching { deviceApiHolder.api.history() }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: return
            synchronized(historyBuffers) {
                series.filter { it.tier == org.battlo.freegrilly.data.device.model.HistoryTier.FINE }.forEach { item ->
                    val buffer = historyBuffers.getOrPut(item.probeId) { ArrayDeque(bufferCapacity) }
                    buffer.clear()
                    item.points.forEach { point -> if (buffer.size >= bufferCapacity) buffer.removeFirst(); buffer.addLast(point.temperatureC) }
                }
            }
            // Free-Grilly reconstructs timestamps relative to the request time, so importing an
            // existing session would create shifted duplicates. Grilly+ has stable tier timestamps.
            if (sessionId < 0 || (!isNew && !deviceApiHolder.api.supportsHistoryGapFill)) return
            // On a resumed cook only fill the gap after the last stored sample: tier timestamps are
            // derived from request time, so re-importing older points would add jittered near-duplicates.
            val gapStart = if (isNew) Long.MIN_VALUE
                else runCatching { historyDao.lastSampleTs(sessionId) }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: Long.MIN_VALUE
            val samples = mergeHistorySeries(series).filter { (_, point) -> point.timestampMs > gapStart }.map { (probeId, point) ->
                TempSampleEntity(
                    sessionId = sessionId,
                    probeId = probeId,
                    tsMs = point.timestampMs,
                    tempCx10 = (point.temperatureC * 10).roundToInt(),
                )
            }
            if (samples.isNotEmpty()) runCatching { historyDao.insertSamples(samples) }.onFailure { if (it is CancellationException) throw it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not seed history", e)
        }
    }

    private suspend fun appendAndPersist(status: GrillState) {
        val now = System.currentTimeMillis()
        // Evaluate on every live poll so a future firmware cook-id transition cannot append
        // samples to the previous cook while waiting for the persistence interval.
        ensureSession(status.cookSessionId)

        // RAM (every update) for the live cards.
        synchronized(historyBuffers) {
            status.probes.filter { it.connected }.forEach { probe ->
                val buf = historyBuffers.getOrPut(probe.resolvedId) { ArrayDeque(bufferCapacity) }
                if (buf.size >= bufferCapacity) buf.removeFirst()
                buf.addLast(probe.resolvedTemperature)
            }
        }

        // Room (throttled) for the durable detail / whole-cook view.
        if (now - lastPersistMs >= PERSIST_INTERVAL_MS) {
            lastPersistMs = now
            val sid = currentSessionId ?: ensureSession(status.cookSessionId).first
            if (sid >= 0) {
                val samples = status.probes.filter { it.connected }.map {
                    TempSampleEntity(
                        sessionId = sid,
                        probeId = it.resolvedId,
                        tsMs = now,
                        tempCx10 = (it.resolvedTemperature * 10f).roundToInt(),
                    )
                }
                if (samples.isNotEmpty()) runCatching { historyDao.insertSamples(samples) }
            }
        }
    }

    fun getHistoryForProbe(probeId: Int): List<Float> =
        synchronized(historyBuffers) { historyBuffers[probeId]?.toList() ?: emptyList() }

    /** Live, time-stamped samples for the current session's probe (whole session). */
    fun observeSamples(probeId: Int): Flow<List<TempSample>> =
        sessionIdFlow.flatMapLatest { sid ->
            if (sid == null) flowOf(emptyList())
            else historyDao.observeSamples(sid, probeId, 0L)
                .map { list -> list.map { TempSample(it.tsMs, it.tempCx10 / 10f) } }
        }

    fun observeSessions() = historyDao.observeSessions()

    suspend fun sessionProbeIds(sessionId: Long): List<Int> =
        runCatching { historyDao.probeIdsForSession(sessionId) }.getOrDefault(emptyList())

    suspend fun sessionSamples(sessionId: Long, probeId: Int): List<TempSample> =
        runCatching { historyDao.samplesForProbe(sessionId, probeId) }.getOrDefault(emptyList())
            .map { TempSample(it.tsMs, it.tempCx10 / 10f) }

    suspend fun muteAlarm(probeId: Int? = null): Result<Unit> = runCatching {
        alarmController.acknowledge(probeId)
        if (_statusFlow.value !is GrillyUiState.Demo) {
            check(
                activeCapabilities.supports(Capabilities.ALARM_MUTE) ||
                    (probeId != null && activeCapabilities.hasFlag(Capabilities.ALARM_PROBE_MUTE))
            )
            deviceApiHolder.api.muteAlarm(probeId)
        }
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun patchProbe(patch: ProbePatch): Result<Unit> = runCatching { deviceApiHolder.api.updateProbe(patch) }
        .onFailure { if (it is CancellationException) throw it }

    /** Reads the probe configuration endpoint, including calibration offset when supported. */
    suspend fun getProbe(probeId: Int): Probe? =
        runCatching { deviceApiHolder.api.probes().firstOrNull { it.id == probeId } }
            .onFailure { if (it is CancellationException) throw it }.getOrNull()

    private val unitChangeMutex = Mutex()

    suspend fun changeTemperatureUnit(unit: String): Result<Unit> = runCatching {
        unitChangeMutex.withLock {
            if (deviceStore.isDemoMode.first()) {
                deviceStore.setTemperatureUnit(unit)
            } else {
                deviceApiHolder.api.changeTemperatureUnit(unit)
                // Persist a completed device change even if the settings screen closes.
                withContext(NonCancellable) { deviceStore.setTemperatureUnit(unit) }
            }
            currentCoroutineContext().ensureActive()
        }
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun updateSettings(
        grillName: String? = null,
        backlightTimeout: Int? = null,
        screenTimeout: Int? = null,
        /** §8 — Power-saving; only sent when non-null (device must have [Capabilities.POWER_SAVING]). */
        powerSaving: Boolean? = null,
    ): Result<Unit> = runCatching {
        deviceApiHolder.api.updateSettings(DeviceSettings(grillName, backlightTimeoutMinutes = backlightTimeout, screenTimeoutMinutes = screenTimeout, powerSaving = powerSaving))
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun getDeviceInfo() = runCatching { deviceApiHolder.api.info() }.getOrNull()

    suspend fun getDeviceSettings() = runCatching { deviceApiHolder.api.settings() }.getOrNull()

    suspend fun clearHistory(probeId: Int): Result<Unit> = runCatching {
        check(activeCapabilities.hasFlag(Capabilities.CLEAR_HISTORY))
        deviceApiHolder.api.clearHistory(probeId)
    }

}
