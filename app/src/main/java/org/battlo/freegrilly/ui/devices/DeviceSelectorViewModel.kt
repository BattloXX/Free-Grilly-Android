package org.battlo.freegrilly.ui.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.ConnectResult
import org.battlo.freegrilly.data.DeviceConnector
import org.battlo.freegrilly.data.DeviceStore
import org.battlo.freegrilly.data.DiscoveredDevice
import org.battlo.freegrilly.data.KnownDevice
import org.battlo.freegrilly.data.NsdDiscovery
import javax.inject.Inject

@HiltViewModel
class DeviceSelectorViewModel @Inject constructor(
    private val deviceStore: DeviceStore,
    private val deviceConnector: DeviceConnector,
    private val nsdDiscovery: NsdDiscovery,
) : ViewModel() {
    val knownDevices = deviceStore.knownDevices
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val selectedUuid = deviceStore.selectedDeviceUuid
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _connectingUuid = MutableStateFlow<String?>(null)
    val connectingUuid = _connectingUuid.asStateFlow()

    private val _connectError = MutableStateFlow<ConnectResult?>(null)
    val connectError = _connectError.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning = _scanning.asStateFlow()
    private var scanTimeout: Job? = null
    private val lastScan = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val discoveredDevices = combine(scanning, nsdDiscovery.discoveredDevices, lastScan) { active, live, saved ->
        if (active) live else saved
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun switchToDevice(device: KnownDevice, onSuccess: () -> Unit) =
        connect(device.uuid, onSuccess) { deviceConnector.connect(device) }

    fun connectManualIp(ip: String, onSuccess: () -> Unit, rowKey: String = "manual") =
        connect(rowKey, onSuccess) { deviceConnector.connectByIp(ip) }

    private fun connect(key: String, onSuccess: () -> Unit, attempt: suspend () -> ConnectResult) {
        if (_connectingUuid.value != null) return
        _connectingUuid.value = key
        _connectError.value = null
        stopNetworkScan()
        viewModelScope.launch {
            val result = try {
                attempt()
            } finally {
                _connectingUuid.value = null
            }
            if (result.success) onSuccess() else _connectError.value =
                if (result.errorRes != null) result else ConnectResult(false, R.string.connection_failed)
        }
    }

    fun startNetworkScan() {
        if (_connectingUuid.value != null) return
        stopNetworkScan()
        lastScan.value = emptyList()
        _scanning.value = true
        scanTimeout = viewModelScope.launch {
            // A reconnect attempt uses the same discovery and would end this scan when it finishes.
            deviceConnector.cancelReconnect()
            nsdDiscovery.startDiscovery(includeOriginal = true, targetUuid = null)
            delay(30_000)
            stopNetworkScan()
        }
    }

    fun stopNetworkScan() {
        if (!_scanning.value) return
        scanTimeout?.cancel()
        scanTimeout = null
        lastScan.value = nsdDiscovery.discoveredDevices.value
        _scanning.value = false
        nsdDiscovery.stopDiscovery()
    }

    fun removeDevice(uuid: String) {
        viewModelScope.launch { deviceStore.removeDevice(uuid) }
    }

    fun dismissError() {
        _connectError.value = null
    }
}
