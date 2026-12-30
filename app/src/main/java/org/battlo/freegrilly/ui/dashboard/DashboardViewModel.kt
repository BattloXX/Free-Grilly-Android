package org.battlo.freegrilly.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.battlo.freegrilly.data.Capabilities
import org.battlo.freegrilly.data.supports
import org.battlo.freegrilly.data.DeviceConnector
import org.battlo.freegrilly.data.DeviceStore
import org.battlo.freegrilly.data.GrillyRepository
import org.battlo.freegrilly.data.GrillyUiState
import org.battlo.freegrilly.domain.AlarmController
import org.battlo.freegrilly.domain.TrackedTimer
import org.battlo.freegrilly.R
import org.battlo.freegrilly.ui.UserMessages
import javax.inject.Inject

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val repository: GrillyRepository,
    private val deviceStore: DeviceStore,
    private val userMessages: UserMessages,
    private val deviceConnector: DeviceConnector,
    alarmController: AlarmController,
) : ViewModel() {

    val unacknowledgedAlarms = alarmController.unacknowledged

    val timers = repository.timers
    val features = repository.features

    suspend fun startTimer(name: String, minutes: Int): Boolean = repository.startTimer(name, minutes).isSuccess
    suspend fun cancelTimer(timer: TrackedTimer): Boolean = repository.cancelTimer(timer).isSuccess
    fun acknowledgeTimer(token: Int) = repository.acknowledgeTimer(token)

    val uiState: StateFlow<GrillyUiState> = repository.statusFlow
    val supportsEta = repository.capabilitiesFlow.map { it.supports(Capabilities.ETA) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val unit: StateFlow<String> = deviceStore.temperatureUnit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "celcius")

    fun muteAlarm(probeId: Int) = viewModelScope.launch {
        repository.muteAlarm(probeId).onFailure { userMessages.show(R.string.error_mute_alarm) }
    }

    fun reconnect() = viewModelScope.launch {
        val uuid = deviceStore.selectedDeviceUuid.first()
        deviceStore.knownDevices.first().firstOrNull { it.uuid == uuid }?.let {
            deviceConnector.reconnect(it)
        }
    }

    fun enableDemoMode() = viewModelScope.launch { deviceConnector.enterDemo() }

    fun resumePolling() = repository.startPolling()
}
