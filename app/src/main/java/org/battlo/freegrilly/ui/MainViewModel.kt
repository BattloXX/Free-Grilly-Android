package org.battlo.freegrilly.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.battlo.freegrilly.data.AppTheme
import org.battlo.freegrilly.data.DeviceConnector
import org.battlo.freegrilly.data.DeviceStore
import org.battlo.freegrilly.data.GrillyRepository
import org.battlo.freegrilly.data.update.FirmwareUpdateCoordinator
import org.battlo.freegrilly.service.MonitoringController
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val deviceStore: DeviceStore,
    private val deviceConnector: DeviceConnector,
    private val repository: GrillyRepository,
    private val monitoringController: MonitoringController,
    val userMessages: UserMessages,
    val firmwareUpdates: FirmwareUpdateCoordinator,
) : ViewModel() {

    // Resolve the start destination once so selection changes keep the current navigation graph.
    private val _startDestination = MutableStateFlow<String?>(null)
    val startDestination: StateFlow<String?> = _startDestination.asStateFlow()

    val appTheme = deviceStore.appTheme.stateIn(viewModelScope, SharingStarted.Eagerly, AppTheme.DARK)

    private var checkedAtLaunch = false

    init {
        viewModelScope.launch {
            try {
                val uuid = deviceStore.selectedDeviceUuid.first()
                if (deviceStore.isDemoMode.first() || uuid == "demo") {
                    deviceConnector.enterDemo(persist = false)
                    _startDestination.value = "dashboard"
                } else {
                    val device = deviceStore.knownDevices.first().firstOrNull { it.uuid == uuid }
                    _startDestination.value = if (device != null) "dashboard" else "device_selector"
                    if (device != null) deviceConnector.reconnect(device, restoreOnLaunch = true)
                }
            } finally {
                checkedAtLaunch = true
            }
        }
    }

    fun onAppOpened() {
        if (!checkedAtLaunch) return
        viewModelScope.launch { monitoringController.startOnAppOpen(allowFirstStart = false) }
    }

    override fun onCleared() {
        // The app was closed. Only background monitoring may keep polling the grill.
        if (!monitoringController.isRunning.value) repository.stopPolling()
    }
}
