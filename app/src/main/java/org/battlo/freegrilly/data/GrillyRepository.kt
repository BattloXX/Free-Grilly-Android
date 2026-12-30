package org.battlo.freegrilly.data

import android.os.SystemClock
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
import org.battlo.freegrilly.data.history.SessionProbeEntity
import org.battlo.freegrilly.data.history.canDeleteSession
import org.battlo.freegrilly.data.history.decideSession
import org.battlo.freegrilly.data.history.mergeHistorySeries
import org.battlo.freegrilly.data.history.TempSample
import org.battlo.freegrilly.data.history.TempSampleEntity
import org.battlo.freegrilly.di.ApplicationScope
import org.battlo.freegrilly.domain.AlarmController
import org.battlo.freegrilly.domain.CookingNoticeKind
import org.battlo.freegrilly.domain.MAX_TIMERS
import org.battlo.freegrilly.domain.TrackedTimer
import org.battlo.freegrilly.service.CookingNotifications
import org.battlo.freegrilly.service.MonitoringController
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class GrillyRepository @Inject constructor(
    private val deviceApiHolder: GrillyDeviceApiHolder,
    private val alarmController: AlarmController,
    private val cookingNotifications: CookingNotifications,
    private val historyDao: HistoryDao,
    private val deviceStore: DeviceStore,
    private val monitoringController: MonitoringController,
    @ApplicationScope private val scope: CoroutineScope,
) {
    suspend fun selectedDeviceUuid(): String? = deviceStore.selectedDeviceUuid.first()
    private val TAG = "GrillyRepository"

    // RAM buffer feeds the compact dashboard sparkline (recent live values).
    private val historyBuffers = mutableMapOf<Int, ArrayDeque<Float>>()
    private val progressStarts = mutableMapOf<Int, Float>()
    private val bufferCapacity = 600
    private val demoSamples = MutableStateFlow<Map<Int, List<TempSample>>>(emptyMap())

    // Durable history (Room): one sample per connected probe every PERSIST_INTERVAL_MS, tied
    // to a cook session. Decoupled from the 1-s poll to bound DB growth and write load.
    private val sessionMutex = Mutex()
    @Volatile private var currentSessionId: Long? = null
    @Volatile private var currentFirmwareSessionId: String? = null
    private val _sessionIdFlow = MutableStateFlow<Long?>(null)
    val sessionIdFlow: StateFlow<Long?> = _sessionIdFlow.asStateFlow()
    @Volatile private var lastPersistMs = 0L

    private data class RecordedMetadata(
        val sessionId: Long,
        val deviceName: String?,
        val probes: List<SessionProbeEntity>,
    )

    // Accessed under pollMutex, like the durable sample writes.
    private var recordedMetadata: RecordedMetadata? = null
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
    val timers = cookingNotifications.display

    var activeCapabilities: Set<String> = emptySet()
        private set

    fun setCapabilities(caps: List<String>) {
        activeCapabilities = Capabilities.normalize(caps)
        _capabilitiesFlow.value = activeCapabilities
        _features.value = DeviceFeatures.from(activeCapabilities)
    }

    private val _statusFlow = MutableStateFlow<GrillyUiState>(GrillyUiState.Loading())
    val statusFlow: StateFlow<GrillyUiState> = _statusFlow.asStateFlow()

    private val pollMutex = Mutex()
    val firmwareTransfer = MutableStateFlow(false)

    internal suspend fun <T> betweenPolls(request: suspend () -> T): T = pollMutex.withLock { request() }

    private var pollingJob: Job? = null
    private var pollingPaused = true
    private var activeDeviceUuid: String? = null
    private var lastReading: GrillyUiState.Connected? = null
    private var seedOnNextPoll = false
    private val _isDemo = MutableStateFlow(false)
    val isDemo: StateFlow<Boolean> = _isDemo.asStateFlow()

    @Synchronized
    fun startPolling() {
        if (pollingPaused || pollingJob?.isActive == true) return
        val demo = isDemo.value
        val deviceUuid = activeDeviceUuid
        val adapter = deviceApiHolder.api
        pollingJob = scope.launch {
            Log.d(TAG, "Starting polling loop")
            val disabledNotices = MutableStateFlow(emptySet<CookingNoticeKind>())
            if (!demo) {
                disabledNotices.value = deviceStore.disabledCookingNotices.first()
                launch { deviceStore.disabledCookingNotices.collect { disabledNotices.value = it } }
            }
            launch {
                timers.map { it.running.isNotEmpty() }.distinctUntilChanged().collectLatest { hasTimers ->
                    if (!hasTimers) return@collectLatest
                    val tickerContext = currentCoroutineContext()
                    while (isActive) {
                        delay(1_000)
                        synchronized(this@GrillyRepository) {
                            tickerContext.ensureActive()
                            cookingNotifications.tick()
                        }
                    }
                }
            }
            var consecutiveFailures = 0
            val pollContext = currentCoroutineContext()
            while (isActive) {
                pollMutex.withLock {
                    try {
                        if (seedOnNextPoll && deviceUuid != null) {
                            seedHistory(deviceUuid)
                            seedOnNextPoll = false
                        }
                        val status = pollDevice(adapter, demo) { reading ->
                            synchronized(this@GrillyRepository) {
                                pollContext.ensureActive()
                                cookingNotifications.onReading(reading, activeCapabilities, disabledNotices.value)
                            }
                            appendAndPersist(checkNotNull(deviceUuid), reading)
                        }
                        val readingAtMs = System.currentTimeMillis()
                        val readingElapsedMs = SystemClock.elapsedRealtime()
                        consecutiveFailures = 0
                        synchronized(this@GrillyRepository) {
                            pollContext.ensureActive()
                            alarmController.onReading(status.probes, status.temperatureUnit, demo)
                            if (demo) cookingNotifications.onReading(status, activeCapabilities, emptySet())
                            val starts = synchronized(historyBuffers) {
                                progressStarts.keys.retainAll(status.probes.filter { it.connected }.map { it.id }.toSet())
                                status.probes.forEach { probe ->
                                    val temperature = probe.temperatureC
                                    if (probe.connected && temperature != null && temperature.isFinite()) {
                                        progressStarts.getOrPut(probe.id) { temperature }
                                    }
                                }
                                progressStarts.toMap()
                            }
                            _statusFlow.value = if (demo) {
                                val samples = demoSamples.value.toMutableMap()
                                status.probes.forEach { probe ->
                                    val value = probe.temperatureC
                                    if (probe.connected && value != null && value.isFinite()) {
                                        samples[probe.id] = samples[probe.id].orEmpty().takeLast(bufferCapacity - 1) +
                                            TempSample(readingAtMs, value)
                                    }
                                }
                                demoSamples.value = samples
                                GrillyUiState.Demo(status, readingAtMs, starts, readingElapsedMs)
                            } else {
                                GrillyUiState.Connected(
                                    status = status,
                                    deviceUuid = checkNotNull(deviceUuid),
                                    history = synchronized(historyBuffers) { historyBuffers.mapValues { it.value.toList() } },
                                    readingAtMs = readingAtMs,
                                    progressStarts = starts,
                                    readingElapsedMs = readingElapsedMs,
                                ).also { lastReading = it }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        consecutiveFailures++
                        synchronized(this@GrillyRepository) {
                            pollContext.ensureActive()
                            if (!demo && consecutiveFailures >= MAX_POLL_FAILURES) {
                                _statusFlow.value = GrillyUiState.Disconnected(lastReading)
                            }
                        }
                    }
                }
                delay(if (monitoringController.appVisible) 1_000 else 5_000)
            }
        }
    }

    @Synchronized
    fun stopPolling() = cancelPolling()

    private fun cancelPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    suspend fun pauseForConnectionChange(
        clearAlarms: Boolean,
        resetHistory: Boolean,
        keepDisconnectedReading: Boolean = false,
    ) {
        synchronized(this) {
            pollingPaused = true
            cancelPolling()
            val offline = _statusFlow.value as? GrillyUiState.Disconnected
            _statusFlow.value = GrillyUiState.Loading(offline?.takeIf { keepDisconnectedReading })
        }
        // Wait for any in-flight database write before the selected device or host can change.
        pollMutex.withLock {
            if (clearAlarms) {
                alarmController.clearAll()
                alarmController.clearMonitoringNotices()
            }
            if (resetHistory) {
                synchronized(historyBuffers) {
                    historyBuffers.clear()
                    progressStarts.clear()
                }
                demoSamples.value = emptyMap()
                lastPersistMs = 0L
                recordedMetadata = null
                currentSessionId = null
                currentFirmwareSessionId = null
                _sessionIdFlow.value = null
            }
        }
    }

    @Synchronized
    fun resumeConnection(
        demo: Boolean,
        deviceUuid: String? = null,
        seedHistory: Boolean = false,
        unreachable: Boolean = false,
    ) {
        val poll = demo || deviceUuid != null
        val sameDevice = !demo && deviceUuid != null && activeDeviceUuid == deviceUuid
        val retryReading = (_statusFlow.value as? GrillyUiState.Loading)?.retryReading?.takeIf { sameDevice }
        if (!sameDevice && (!demo || !isDemo.value)) {
            lastReading = null
            cookingNotifications.selectDevice(if (demo) "demo" else deviceUuid, demo)
        }
        activeDeviceUuid = deviceUuid
        _isDemo.value = demo
        _statusFlow.value = if (demo) GrillyUiState.Demo()
            else if (poll && !unreachable) GrillyUiState.Loading(retryReading)
            else GrillyUiState.Disconnected(lastReading)
        seedOnNextPoll = seedHistory && !demo
        pollingPaused = !poll
        if (poll) startPolling()
    }

    @Synchronized
    fun setDemoMode() {
        deviceApiHolder.selectDemo()
        setCapabilities(deviceApiHolder.api.capabilities.toList())
        resumeConnection(demo = true)
    }

    @Synchronized
    fun onBackgroundMonitoringStopped() {
        // Unconfirmed alarms survive a pause in background polling.
        if (!isDemo.value && !monitoringController.appVisible) cancelPolling()
    }

    /**
     * Open the current cook session, resuming the previous one if its last sample is recent
     * (so a cook continues across app restarts / device reboots), otherwise creating a new one.
     * Returns (sessionId, isNew).
     */
    private suspend fun ensureSession(
        deviceId: String,
        firmwareSessionId: String?,
        deviceName: String,
    ): Pair<Long, Boolean> = sessionMutex.withLock {
        val sessionId = currentSessionId
        val previousFirmwareSessionId = currentFirmwareSessionId
        if (sessionId != null && previousFirmwareSessionId == firmwareSessionId) {
            return@withLock sessionId to false
        }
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
                    deviceId = deviceId, deviceName = deviceName, firmwareSessionId = firmwareSessionId, startedAt = now,
                ))
            }.onFailure { if (it is CancellationException) throw it }.getOrDefault(-1L)
        }
        if (sessionId != id) {
            lastPersistMs = 0L
            if (sessionId != null) synchronized(historyBuffers) { progressStarts.clear() }
        }
        currentSessionId = id.takeIf { it >= 0 }
        // A missing optional field must not erase a previously seen firmware id: if it returns
        // on a later poll we still need to detect a true id transition.
        if (firmwareSessionId != null) currentFirmwareSessionId = firmwareSessionId
        _sessionIdFlow.value = id.takeIf { it >= 0 }
        id to (decision.action == SessionAction.CREATE_NEW)
    }

    private suspend fun seedHistory(deviceUuid: String) {
        try {
            // Obtain an optional firmware cook id before assigning imported samples. Current
            // firmware does not expose it, so this safely falls back to the legacy policy.
            val status = runCatching { deviceApiHolder.api.status() }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            val (sessionId, isNew) = ensureSession(deviceUuid, status?.cookSessionId, status?.name.orEmpty())

            if (!activeCapabilities.supports(Capabilities.HISTORY)) return
            val series = runCatching { deviceApiHolder.api.history() }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: return
            synchronized(historyBuffers) {
                series.groupBy { it.probeId }.forEach { (probeId, tiers) ->
                    val first = tiers.flatMap { it.points }.minByOrNull { it.timestampMs }
                    first?.temperatureC?.takeIf { it.isFinite() }?.let { progressStarts.putIfAbsent(probeId, it) }
                }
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

    private suspend fun appendAndPersist(deviceUuid: String, status: GrillState) {
        val now = System.currentTimeMillis()
        // Evaluate on every live poll so a future firmware cook-id transition cannot append
        // samples to the previous cook while waiting for the persistence interval.
        val (sid, _) = ensureSession(deviceUuid, status.cookSessionId, status.name)

        // RAM (every update) for the live cards.
        synchronized(historyBuffers) {
            status.probes.filter { it.connected }.forEach { probe ->
                val buf = historyBuffers.getOrPut(probe.resolvedId) { ArrayDeque(bufferCapacity) }
                if (buf.size >= bufferCapacity) buf.removeFirst()
                buf.addLast(probe.resolvedTemperature)
            }
        }

        if (sid < 0) return
        val probes = status.probes.filter { it.connected }
        val metadata = RecordedMetadata(
            sid,
            status.name.takeIf { it.isNotBlank() },
            probes.map { probe ->
                SessionProbeEntity(
                    sid, probe.id, probe.name,
                    probe.targetTemperatureC?.takeIf { it.isFinite() },
                    probe.minimumTemperatureC?.takeIf { it.isFinite() },
                )
            }.sortedBy { it.probeId },
        )
        if (metadata != recordedMetadata) {
            runCatching { historyDao.recordSessionMetadata(sid, metadata.deviceName, metadata.probes) }
                .onSuccess { recordedMetadata = metadata }
                .onFailure {
                    if (it is CancellationException) throw it
                    Log.w(TAG, "Could not record session metadata", it)
                }
        }

        // Room (throttled) for the durable detail / whole-cook view.
        if (now - lastPersistMs >= PERSIST_INTERVAL_MS) {
            lastPersistMs = now
            val samples = probes.mapNotNull { probe ->
                val temperature = probe.temperatureC?.takeIf { it.isFinite() } ?: return@mapNotNull null
                TempSampleEntity(
                    sessionId = sid,
                    probeId = probe.id,
                    tsMs = now,
                    tempCx10 = (temperature * 10f).roundToInt(),
                )
            }
            if (samples.isNotEmpty()) runCatching { historyDao.insertSamples(samples) }.onFailure { if (it is CancellationException) throw it }
        }
    }

    fun getHistoryForProbe(probeId: Int): List<Float> =
        synchronized(historyBuffers) { historyBuffers[probeId]?.toList() ?: emptyList() }

    /** Live, time-stamped samples for the current session's probe (whole session). */
    fun observeSamples(probeId: Int): Flow<List<TempSample>> =
        isDemo.flatMapLatest { demo ->
            if (demo) demoSamples.map { it[probeId].orEmpty() }
            else sessionIdFlow.flatMapLatest { sid ->
                if (sid == null) flowOf(emptyList())
                else historyDao.observeSamples(sid, probeId, 0L)
                    .map { list -> list.map { TempSample(it.tsMs, it.tempCx10 / 10f) } }
            }
        }

    fun observeSessions() = historyDao.observeSessions()

    fun observeSessionSamples(sessionId: Long) = historyDao.observeSessionSamples(sessionId)

    suspend fun exportSession(sessionId: Long) = historyDao.exportSession(sessionId)

    suspend fun editSession(sessionId: Long, title: String, note: String): Result<Unit> = runCatching {
        pollMutex.withLock {
            check(!isDemo.value)
            check(historyDao.editSession(
                sessionId, title.trim().ifBlank { null }, note.trim().ifBlank { null },
            ) == 1)
        }
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun deleteSession(sessionId: Long): Result<Unit> = runCatching {
        pollMutex.withLock {
            check(canDeleteSession(sessionId, currentSessionId, isDemo.value))
            check(historyDao.deleteSession(sessionId) == 1)
        }
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun muteAlarm(probeId: Int? = null): Result<Unit> = runCatching {
        alarmController.acknowledge(probeId)
        if (!isDemo.value) {
            check(
                activeCapabilities.supports(Capabilities.ALARM_MUTE) ||
                    (probeId != null && activeCapabilities.hasFlag(Capabilities.ALARM_PROBE_MUTE))
            )
            deviceApiHolder.api.muteAlarm(probeId)
        }
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun startTimer(name: String, minutes: Int): Result<Unit> = runCatching {
        betweenPolls {
            check(!pollingPaused && Capabilities.TIMERS in activeCapabilities)
            val api = deviceApiHolder.api
            cookingNotifications.updateTimers(api.status())
            check(timers.value.occupiedSlots < MAX_TIMERS)
            cookingNotifications.onTimerStarted(api.startTimer(name, minutes))
        }
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun cancelTimer(timer: TrackedTimer): Result<Unit> = runCatching {
        betweenPolls {
            check(!pollingPaused && Capabilities.TIMERS in activeCapabilities)
            val api = deviceApiHolder.api
            cookingNotifications.updateTimers(api.status())
            val current = timers.value.running.first { it.token == timer.token }
            api.cancelTimer(current.timer.id)
            cookingNotifications.onTimerCancelled(timer.token)
        }
    }.onFailure { if (it is CancellationException) throw it }

    fun acknowledgeTimer(token: Int) = cookingNotifications.acknowledge(token)

    suspend fun updateCookingConfig(patch: ProbePatch): Result<Unit> = runCatching {
        betweenPolls {
            check(!pollingPaused)
            deviceApiHolder.api.updateProbe(patch)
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
            if (isDemo.value) {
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

    suspend fun getDeviceInfo() = runCatching { deviceApiHolder.api.info() }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    suspend fun getDeviceSettings() = runCatching { deviceApiHolder.api.settings() }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    suspend fun clearHistory(probeId: Int): Result<Unit> = runCatching {
        pollMutex.withLock {
            check(!isDemo.value && activeCapabilities.hasFlag(Capabilities.CLEAR_HISTORY))
            deviceApiHolder.api.clearHistory(probeId)
            withContext(NonCancellable) {
                synchronized(historyBuffers) {
                    progressStarts -= probeId
                    historyBuffers -= probeId
                }
                currentSessionId?.let { historyDao.deleteProbeSamples(it, probeId) }
            }
            currentCoroutineContext().ensureActive()
        }
    }.onFailure { if (it is CancellationException) throw it }

}
