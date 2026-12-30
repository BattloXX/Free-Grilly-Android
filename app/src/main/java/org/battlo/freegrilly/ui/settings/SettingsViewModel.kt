package org.battlo.freegrilly.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.battlo.freegrilly.data.Capabilities
import org.battlo.freegrilly.data.DeviceStore
import org.battlo.freegrilly.data.GrillyRepository
import org.battlo.freegrilly.domain.AlarmController
import org.battlo.freegrilly.data.hasFlag
import org.battlo.freegrilly.service.MonitoringController
import org.battlo.freegrilly.util.LocaleHelper
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val deviceStore: DeviceStore,
    private val monitoringController: MonitoringController,
    private val repository: GrillyRepository,
    private val alarmController: AlarmController,
) : ViewModel() {

    val unit: StateFlow<String> = deviceStore.temperatureUnit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "celcius")

    private val _unitChangeFailed = MutableStateFlow(false)
    val unitChangeFailed: StateFlow<Boolean> = _unitChangeFailed.asStateFlow()

    val backgroundMonitoring: StateFlow<Boolean> = deviceStore.backgroundMonitoring
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setBackgroundMonitoring(enabled: Boolean) = viewModelScope.launch {
        deviceStore.setBackgroundMonitoring(enabled)
        if (!enabled) {
            monitoringController.stop()
            alarmController.acknowledge(null)
        } else if (!deviceStore.isDemoMode.first()) {
            monitoringController.start()
        }
    }

    val language: StateFlow<String> = deviceStore.appLanguage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "system")

    val isDemoMode: StateFlow<Boolean> = deviceStore.isDemoMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // §8 — capabilities exposure for gating extension-point UI
    val capabilities: StateFlow<Set<String>> = repository.capabilitiesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** True only when the connected device explicitly declares the power_saving capability. */
    val supportsPowerSaving: StateFlow<Boolean> = capabilities
        .map { it.hasFlag(Capabilities.POWER_SAVING) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // §8 — Power-saving state (null = loading/unknown, requires supportsPowerSaving == true)
    private val _powerSaving = MutableStateFlow<Boolean?>(null)
    val powerSaving: StateFlow<Boolean?> = _powerSaving.asStateFlow()

    fun loadPowerSavingState() {
        viewModelScope.launch {
            // Default to false (toggle becomes enabled) even if the read fails or the device
            // omits the field, so the user can always operate the switch.
            val settings = runCatching { repository.getDeviceSettings() }.getOrNull()
            _powerSaving.value = settings?.powerSaving ?: false
        }
    }

    fun setPowerSaving(enabled: Boolean) {
        viewModelScope.launch {
            _powerSaving.value = enabled
            repository.updateSettings(powerSaving = enabled)
        }
    }

    fun setUnit(unit: String) {
        viewModelScope.launch {
            _unitChangeFailed.value = false
            _unitChangeFailed.value = repository.changeTemperatureUnit(unit).isFailure
        }
    }

    fun setLanguage(lang: String) {
        // Actually change the running app's locale (this used to only persist the preference —
        // nothing ever applied it, so picking a language had no visible effect). The UI layer
        // still needs to recreate the current activity for the new strings to show immediately
        // on API < 33 (MainActivity is a plain ComponentActivity, not AppCompatActivity, so
        // AppCompat can't auto-recreate it the way it would for an AppCompatActivity).
        LocaleHelper.applyLanguage(lang)
        viewModelScope.launch { deviceStore.setAppLanguage(lang) }
    }

    fun exitDemoMode() = viewModelScope.launch {
        repository.stopPolling()
        deviceStore.setDemoMode(false)
    }
}
