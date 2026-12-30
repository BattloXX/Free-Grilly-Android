package org.battlo.freegrilly.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.AppTheme
import org.battlo.freegrilly.data.Capabilities
import org.battlo.freegrilly.data.DeviceConnector
import org.battlo.freegrilly.ui.UserMessages
import org.battlo.freegrilly.data.DeviceStore
import org.battlo.freegrilly.data.GrillyRepository
import org.battlo.freegrilly.data.hasFlag
import org.battlo.freegrilly.domain.AlarmController
import org.battlo.freegrilly.domain.CookingNoticeKind
import org.battlo.freegrilly.data.GrillyUiState
import org.battlo.freegrilly.service.MonitoringController
import org.battlo.freegrilly.util.LocaleHelper
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val deviceStore: DeviceStore,
    private val monitoringController: MonitoringController,
    private val repository: GrillyRepository,
    private val deviceConnector: DeviceConnector,
    private val alarmController: AlarmController,
    private val userMessages: UserMessages,
) : ViewModel() {

    val appTheme = deviceStore.appTheme.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppTheme.DARK)

    fun setTheme(theme: AppTheme) = viewModelScope.launch {
        runCatching { deviceStore.setAppTheme(theme) }.onFailure {
            if (it is CancellationException) throw it
            userMessages.show(R.string.error_save_theme)
        }
    }

    val unit: StateFlow<String> = deviceStore.temperatureUnit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "celcius")

    val backgroundMonitoring: StateFlow<Boolean> = deviceStore.backgroundMonitoring
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setBackgroundMonitoring(enabled: Boolean) = viewModelScope.launch {
        deviceStore.setBackgroundMonitoring(enabled)
        if (!enabled) {
            monitoringController.stop()
            alarmController.acknowledge(null)
        } else if (!repository.isDemo.value) {
            monitoringController.start()
        }
    }

    val language: StateFlow<String> = deviceStore.appLanguage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "system")

    val isDemoMode = repository.isDemo
    val disabledCookingNotices = deviceStore.disabledCookingNotices
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    val supportedCookingNotices = combine(repository.statusFlow, repository.capabilitiesFlow) { state, flags ->
        val reading = when (state) {
            is GrillyUiState.Connected -> state
            is GrillyUiState.Disconnected -> state.lastReading
            is GrillyUiState.Loading -> state.retryReading?.lastReading
            is GrillyUiState.Demo -> null
        }
        CookingNoticeKind.entries.filter { kind ->
            when (kind) {
                CookingNoticeKind.AUTO_OFF -> Capabilities.AUTO_OFF in flags
                CookingNoticeKind.STALLED -> reading?.status?.probes?.any { it.stalled != null } == true
                CookingNoticeKind.LID_OPEN -> reading?.status?.probes?.any { it.lidOpenSupported } == true
                else -> true
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setCookingNotice(kind: CookingNoticeKind, enabled: Boolean) = viewModelScope.launch {
        runCatching { deviceStore.setCookingNoticeEnabled(kind, enabled) }.onFailure {
            if (it is CancellationException) throw it
            userMessages.show(R.string.notice_settings_failed)
        }
    }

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
    private val _savingPower = MutableStateFlow(false)
    val savingPower = _savingPower.asStateFlow()

    fun loadPowerSavingState() {
        viewModelScope.launch {
            // Default to false (toggle becomes enabled) even if the read fails or the device
            // omits the field, so the user can always operate the switch.
            val settings = repository.getDeviceSettings()
            _powerSaving.value = settings?.powerSaving ?: false
        }
    }

    fun setPowerSaving(enabled: Boolean) {
        val previous = _powerSaving.value ?: return
        if (_savingPower.value) return
        _savingPower.value = true
        _powerSaving.value = enabled
        viewModelScope.launch {
            var saved = false
            try {
                saved = repository.updateSettings(powerSaving = enabled).isSuccess
                if (!saved) userMessages.show(R.string.error_power_saving)
            } finally {
                if (!saved) _powerSaving.value = previous
                _savingPower.value = false
            }
        }
    }

    fun setUnit(unit: String) = viewModelScope.launch {
        repository.changeTemperatureUnit(unit).onFailure {
            userMessages.show(R.string.settings_unit_change_failed)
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

    fun exitDemoMode(onSuccess: () -> Unit) = viewModelScope.launch {
        deviceConnector.exitDemo()
        onSuccess()
    }
}
