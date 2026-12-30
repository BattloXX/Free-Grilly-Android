package org.battlo.freegrilly.ui.probedetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.Capabilities
import org.battlo.freegrilly.data.supports
import org.battlo.freegrilly.data.DeviceStore
import org.battlo.freegrilly.ui.UserMessages
import org.battlo.freegrilly.data.GrillyRepository
import org.battlo.freegrilly.data.GrillyUiState
import org.battlo.freegrilly.data.device.model.CookStep
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.data.device.model.ProbePatch
import org.battlo.freegrilly.data.history.TempSample
import org.battlo.freegrilly.domain.AlarmController
import javax.inject.Inject

/** Selectable graph time window. `durationMs == null` = whole cook (auto-fit). */
enum class HistoryWindow(val durationMs: Long?) {
    M30(30 * 60_000L),
    H1(60 * 60_000L),
    H6(6 * 60 * 60_000L),
    ALL(null),
}

@HiltViewModel
class ProbeDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: GrillyRepository,
    private val deviceStore: DeviceStore,
    alarmController: AlarmController,
    private val userMessages: UserMessages,
) : ViewModel() {

    private val probeId: Int = savedStateHandle["probeId"] ?: 1

    val unacknowledgedAlarm = alarmController.unacknowledged
        .map { it[probeId] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val features = repository.features
    val timers = repository.timers
    val deviceUnit = repository.statusFlow.map { state ->
        when (state) {
            is GrillyUiState.Connected -> state.status.temperatureUnit
            is GrillyUiState.Demo -> state.status?.temperatureUnit
            else -> null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun loadCookingConfig(): Probe? = repository.getProbe(probeId)

    suspend fun saveCookingConfig(steps: List<CookStep>?, restMinutes: Int?): Boolean =
        if (steps == null && restMinutes == null) true
        else repository.updateCookingConfig(ProbePatch(probeId, steps = steps, restMinutes = restMinutes)).isSuccess

    val grillOnline = repository.statusFlow
        .map { it is GrillyUiState.Connected || it is GrillyUiState.Demo }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val liveProbe = repository.statusFlow
        .map { state ->
            val status = when (state) {
                is GrillyUiState.Connected -> state.status
                is GrillyUiState.Demo -> state.status
                else -> null
            }
            status?.probes?.find { it.resolvedId == probeId }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val configuredProbe = MutableStateFlow<Probe?>(null)
    val probe: StateFlow<Probe?> = combine(liveProbe, configuredProbe) { live, configured ->
        if (live == null) configured
        else if (live.connected) live.copy(calibrationOffsetC = configured?.calibrationOffsetC ?: live.calibrationOffsetC)
        else live.copy(
            name = live.name.ifBlank { configured?.name.orEmpty() },
            targetTemperatureC = live.targetTemperatureC ?: configured?.targetTemperatureC,
            minimumTemperatureC = live.minimumTemperatureC ?: configured?.minimumTemperatureC,
            calibrationOffsetC = configured?.calibrationOffsetC ?: live.calibrationOffsetC,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch { configuredProbe.value = repository.getProbe(probeId) }
    }

    private val windowState = MutableStateFlow(HistoryWindow.ALL)
    val window: StateFlow<HistoryWindow> = windowState.asStateFlow()
    fun setWindow(w: HistoryWindow) { windowState.value = w }

    /** Time-stamped, window-filtered samples for the chart. */
    val samples: StateFlow<List<TempSample>> =
        combine(repository.observeSamples(probeId), windowState) { all, w ->
            if (w.durationMs == null || all.isEmpty()) {
                all
            } else {
                val cutoff = all.last().tsMs - w.durationMs
                all.filter { it.tsMs >= cutoff }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val unit: StateFlow<String> = deviceStore.temperatureUnit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "celcius")

    val supportsEta = combine(repository.capabilitiesFlow, repository.isDemo) { flags, demo ->
        demo || flags.supports(Capabilities.ETA)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val supportsClearHistory: StateFlow<Boolean> = repository.features
        .map { it.clearHistory }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val supportsCalibration: StateFlow<Boolean> = repository.features
        .map { it.calibration }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun muteAlarm() = viewModelScope.launch {
        repository.muteAlarm(probeId).onFailure { userMessages.show(R.string.error_mute_alarm) }
    }

    fun clearHistory() = viewModelScope.launch {
        repository.clearHistory(probeId).onFailure { userMessages.show(R.string.error_clear_history) }
    }

    /** Takes both alarm limits in Celsius. The adapter converts them to the device unit. */
    suspend fun setAlarm(targetC: Float, minimumC: Float): Boolean =
        repository.patchProbe(ProbePatch(probeId, targetTemperatureC = targetC, minimumTemperatureC = minimumC))
            .onSuccess { updateConfiguredProbe { it.copy(targetTemperatureC = targetC, minimumTemperatureC = minimumC) } }
            .isSuccess

    /** Rename the probe; everything else (type, target, calibration) is preserved. */
    suspend fun setName(name: String): Boolean =
        repository.patchProbe(ProbePatch(probeId, name = name.trim()))
            .onSuccess { updateConfiguredProbe { it.copy(name = name.trim()) } }
            .isSuccess

    private fun updateConfiguredProbe(update: (Probe) -> Probe) {
        configuredProbe.update { update(it ?: Probe(id = probeId)) }
    }

    /** The firmware accepts this value in Celsius even if the app displays Fahrenheit. */
    fun setCalibrationOffset(offsetC: Float) {
        viewModelScope.launch {
            repository.patchProbe(ProbePatch(probeId, calibrationOffsetC = offsetC)).onSuccess {
                configuredProbe.value = (configuredProbe.value ?: Probe(id = probeId))
                    .copy(calibrationOffsetC = offsetC)
            }.onFailure { userMessages.show(R.string.error_save_calibration) }
        }
    }
}
