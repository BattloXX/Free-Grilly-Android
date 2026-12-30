package org.battlo.freegrilly.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.battlo.freegrilly.data.*
import org.battlo.freegrilly.data.api.DeviceHost
import org.battlo.freegrilly.data.api.GrillyApiService
import org.battlo.freegrilly.data.device.GrillyDeviceApiHolder
import org.battlo.freegrilly.data.device.model.DeviceSettings as NeutralDeviceSettings
import org.battlo.freegrilly.data.device.model.DeviceIdentity
import org.battlo.freegrilly.data.api.models.WifiNetwork
import org.battlo.freegrilly.R
import javax.inject.Inject

sealed interface OnboardingStep {
    object ApConnect : OnboardingStep
    data class WifiScan(val firmware: DeviceIdentity) : OnboardingStep
    data class Credentials(val networks: List<WifiNetwork>, val firmware: DeviceIdentity) : OnboardingStep
    object Provisioning : OnboardingStep
    object Discovery : OnboardingStep
    object DiscoveryFailed : OnboardingStep
    object Complete : OnboardingStep
}

data class WifiSetupInput(
    val ssid: String = "",
    val password: String = "",
    val openNetwork: Boolean = false,
    val grillName: String = "",
    val unit: String = "celcius",
) {
    val submittedPassword: String get() = if (openNetwork) "" else password
    val isValid: Boolean get() = isValidWifiSsid(ssid) &&
        isValidWifiPassword(submittedPassword, openNetwork)
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val api: GrillyApiService,
    private val nsdDiscovery: NsdDiscovery,
    private val deviceApiHolder: GrillyDeviceApiHolder,
    private val deviceConnector: DeviceConnector,
) : ViewModel() {

    private val _step = MutableStateFlow<OnboardingStep>(OnboardingStep.ApConnect)
    val step: StateFlow<OnboardingStep> = _step.asStateFlow()

    private val _error = MutableStateFlow<Int?>(null)
    val error: StateFlow<Int?> = _error.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    private val _input = MutableStateFlow(WifiSetupInput())
    val input: StateFlow<WifiSetupInput> = _input.asStateFlow()

    private val _manualHost = MutableStateFlow("")
    val manualHost: StateFlow<String> = _manualHost.asStateFlow()
    private var setupDeviceUuid = ""

    fun onApConnected() = runSetup {
        val identity = deviceConnector.withSetupDevice(SETUP_AP_HOST) {
            val info = api.getInfo()
            deviceApiHolder.selectForFirmware(info.firmware)
            deviceApiHolder.api.info()
        }
        setupDeviceUuid = identity.uuid
        scanWifi(identity)
    }

    private suspend fun scanWifi(identity: DeviceIdentity) {
        _step.value = OnboardingStep.WifiScan(identity)
        repeat(15) { attempt ->
            val networks = deviceConnector.withSetupDevice(SETUP_AP_HOST) {
                deviceApiHolder.selectForFirmware(identity.firmwareName)
                deviceApiHolder.api.wifiScan().filter { it.ssid.isNotEmpty() }.map {
                    WifiNetwork(it.ssid, it.rssi ?: 0, it.encryption.orEmpty())
                }
            }
            if (networks.isNotEmpty() || attempt == 14) {
                val first = networks.firstOrNull()
                if (first != null && _input.value.ssid.isEmpty()) selectNetwork(first)
                _step.value = OnboardingStep.Credentials(networks, identity)
                return
            }
            delay(1_000)
        }
    }

    fun selectNetwork(network: WifiNetwork) {
        _input.update {
            it.copy(ssid = network.ssid, openNetwork = isOpenWifi(network.resolvedEncryption))
        }
    }

    fun updateInput(input: WifiSetupInput) { _input.value = input }

    fun updateManualHost(host: String) { _manualHost.value = host }

    fun rescanWifi() {
        val step = _step.value as? OnboardingStep.Credentials ?: return
        runSetup { scanWifi(step.firmware) }
    }

    fun onCredentialsSubmitted(defaultGrillName: String) {
        val step = _step.value as? OnboardingStep.Credentials ?: return
        val input = _input.value
        if (!input.isValid) return
        runSetup {
            _step.value = OnboardingStep.Provisioning
            try {
                deviceConnector.withSetupDevice(SETUP_AP_HOST) {
                    deviceApiHolder.selectForFirmware(step.firmware.firmwareName)
                    deviceApiHolder.api.updateSettings(
                        NeutralDeviceSettings(
                            grillName = input.grillName.ifBlank { defaultGrillName },
                            wifiSsid = input.ssid,
                            wifiPassword = input.submittedPassword,
                            temperatureUnit = input.unit,
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _step.value = step
                _error.value = R.string.onboarding_save_wifi_failed
                return@runSetup
            }
            _input.update { it.copy(password = "") }
            discoverDevice()
        }
    }

    fun retryDiscovery() = runSetup { discoverDevice() }

    fun connectManually() {
        val host = DeviceHost.normalize(_manualHost.value) ?: return
        runSetup {
            val result = deviceConnector.connectByIp(host, setupDeviceUuid.takeIf { it.isNotBlank() })
            if (result.success) _step.value = OnboardingStep.Complete
            else _error.value = R.string.onboarding_manual_connection_failed
        }
    }

    private suspend fun discoverDevice() {
        _step.value = OnboardingStep.Discovery
        val expectedUuid = setupDeviceUuid
        if (expectedUuid.isNotBlank()) {
            repeat(OnboardingDiscoveryPolicy.ATTEMPTS) { attempt ->
                nsdDiscovery.startDiscovery(includeOriginal = true, targetUuid = expectedUuid)
                val found = try {
                    withTimeoutOrNull(OnboardingDiscoveryPolicy.DISCOVERY_WINDOW_MS) {
                        nsdDiscovery.state.filterIsInstance<DiscoveryState.Found>().first()
                    }
                } finally {
                    nsdDiscovery.stopDiscovery()
                }
                if (found != null && deviceConnector.connectByIp(found.ip, expectedUuid).success) {
                    _step.value = OnboardingStep.Complete
                    return
                }
                if (OnboardingDiscoveryPolicy.shouldRetry(attempt)) delay(OnboardingDiscoveryPolicy.BETWEEN_ATTEMPTS_MS)
            }
        }
        _step.value = OnboardingStep.DiscoveryFailed
    }

    private fun runSetup(action: suspend () -> Unit) {
        if (_isLoading.value) return
        _isLoading.value = true
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val step = _step.value
                if (step is OnboardingStep.WifiScan) {
                    _step.value = OnboardingStep.Credentials(emptyList(), step.firmware)
                    _error.value = R.string.onboarding_scan_failed
                } else if (step is OnboardingStep.Discovery || step is OnboardingStep.DiscoveryFailed) {
                    _step.value = OnboardingStep.DiscoveryFailed
                    _error.value = R.string.onboarding_error_device_not_found
                } else {
                    _error.value = R.string.onboarding_ap_failed
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun clearError() { _error.value = null }

    fun skipToDemo() = runSetup {
        deviceConnector.enterDemo()
        _step.value = OnboardingStep.Complete
    }

    companion object {
        private const val SETUP_AP_HOST = "192.168.200.10"
    }
}
