package org.battlo.freegrilly.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.battlo.freegrilly.R
import org.battlo.freegrilly.service.titleResource
import org.battlo.freegrilly.data.AppTheme
import org.battlo.freegrilly.ui.components.AlarmNotificationWarning
import org.battlo.freegrilly.ui.components.CompactHeader
import org.battlo.freegrilly.ui.update.DeviceOtaSection
import org.battlo.freegrilly.ui.update.UpdateSection
import org.battlo.freegrilly.ui.update.UpdateViewModel

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun SettingsScreen(
    onBack: () -> Unit,
    onNavigateToOnboarding: () -> Unit,
    onExitDemo: () -> Unit,
    onNavigateToStatus: () -> Unit = {},
    onNavigateToDeviceSelector: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
    updateViewModel: UpdateViewModel = hiltViewModel(),
) {
    val theme by viewModel.appTheme.collectAsStateWithLifecycle()
    val unit by viewModel.unit.collectAsStateWithLifecycle()
    val backgroundMonitoring by viewModel.backgroundMonitoring.collectAsStateWithLifecycle()
    val language by viewModel.language.collectAsStateWithLifecycle()
    val isDemoMode by viewModel.isDemoMode.collectAsStateWithLifecycle()
    val disabledNotices by viewModel.disabledCookingNotices.collectAsStateWithLifecycle()
    val supportedNotices by viewModel.supportedCookingNotices.collectAsStateWithLifecycle()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val supportsPowerSaving by viewModel.supportsPowerSaving.collectAsStateWithLifecycle()
    val powerSaving by viewModel.powerSaving.collectAsStateWithLifecycle()
    val savingPower by viewModel.savingPower.collectAsStateWithLifecycle()

    // Load current power-saving state from device when screen enters composition
    LaunchedEffect(supportsPowerSaving) {
        if (supportsPowerSaving) viewModel.loadPowerSavingState()
    }

    Column(Modifier.fillMaxSize()) {
        CompactHeader(stringResource(R.string.nav_settings), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.settings_unit),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = unit == "celcius",
                    onClick = { viewModel.setUnit("celcius") },
                    label = { Text(stringResource(R.string.unit_celsius)) },
                )
                FilterChip(
                    selected = unit == "fahrenheit",
                    onClick = { viewModel.setUnit("fahrenheit") },
                    label = { Text(stringResource(R.string.unit_fahrenheit)) },
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.settings_language),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // MainActivity is an AppCompatActivity, so AppCompat recreates it automatically
                // once setApplicationLocales() is called — no manual recreate() needed here.
                FilterChip(
                    selected = language == "system",
                    onClick = { viewModel.setLanguage("system") },
                    label = { Text(stringResource(R.string.lang_system)) },
                )
                FilterChip(
                    selected = language == "de",
                    onClick = { viewModel.setLanguage("de") },
                    label = { Text(stringResource(R.string.lang_german)) },
                )
                FilterChip(
                    selected = language == "en",
                    onClick = { viewModel.setLanguage("en") },
                    label = { Text(stringResource(R.string.lang_english)) },
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.settings_theme),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTheme.entries.forEach { option ->
                    val label = when (option) {
                        AppTheme.SYSTEM -> R.string.lang_system
                        AppTheme.LIGHT -> R.string.theme_light
                        AppTheme.DARK -> R.string.theme_dark
                    }
                    FilterChip(
                        selected = theme == option,
                        onClick = { viewModel.setTheme(option) },
                        label = { Text(stringResource(label)) },
                    )
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.settings_device),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )

            if (isDemoMode) {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.demo_mode_active))
                        Button(onClick = { viewModel.exitDemoMode(onExitDemo) }) {
                            Text(stringResource(R.string.exit_demo_mode))
                        }
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_background_monitoring))
                        Text(
                            stringResource(R.string.settings_background_monitoring_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = backgroundMonitoring,
                        onCheckedChange = { viewModel.setBackgroundMonitoring(it) },
                    )
                }
                Text(
                    stringResource(R.string.settings_phone_alarms_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (backgroundMonitoring) BatteryOptimizationWarning()
                AlarmNotificationWarning()
                OutlinedButton(
                    onClick = onNavigateToStatus,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.settings_device_status)) }
                // Connect to a Grilly already on the Wi-Fi (mDNS scan / manual IP) — the
                // DeviceSelector handles both. This is the path for adopting an existing device
                // without going through AP re-provisioning.
                OutlinedButton(
                    onClick = onNavigateToDeviceSelector,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.connect_existing_device)) }
                OutlinedButton(
                    onClick = onNavigateToOnboarding,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.add_new_device)) }
            }

            if (!isDemoMode) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    stringResource(R.string.cooking_notices),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                supportedNotices.forEach { kind ->
                    val label = stringResource(kind.titleResource())
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f))
                        Switch(
                            checked = kind !in disabledNotices,
                            onCheckedChange = { viewModel.setCookingNotice(kind, it) },
                            modifier = Modifier.semantics { contentDescription = label },
                        )
                    }
                }
            }

            // §8 — Power-saving (only visible when device declares power_saving capability)
            if (supportsPowerSaving) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    stringResource(R.string.settings_power_saving),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.power_saving_label),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            stringResource(R.string.power_saving_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = powerSaving ?: false,
                        onCheckedChange = { viewModel.setPowerSaving(it) },
                        enabled = powerSaving != null && !savingPower,
                    )
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            UpdateSection(
                state = updateState,
                currentVersion = updateViewModel.currentVersion,
                onCheckUpdate = { updateViewModel.checkForUpdate() },
                onDownload = {
                    val info = (updateState as? org.battlo.freegrilly.ui.update.UpdateState.Available)?.info
                    if (info != null) updateViewModel.startDownload(info)
                },
                onInstall = { downloadId -> updateViewModel.installUpdate(downloadId) },
                onDismiss = { updateViewModel.dismissError() },
            )

            // §8 — Device OTA firmware update (only visible when device declares ota capability)
            DeviceOtaSection()
        }
    }
}


@Composable
private fun BatteryOptimizationWarning() {
    val context = LocalContext.current
    val powerManager = remember(context) { context.getSystemService(PowerManager::class.java) }
    var optimized by remember(context) {
        mutableStateOf(powerManager?.isIgnoringBatteryOptimizations(context.packageName) == false)
    }
    var settingsUnavailable by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        optimized = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == false
    }
    if (optimized) {
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.monitor_battery_optimization_hint))
                OutlinedButton(onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    } catch (_: ActivityNotFoundException) {
                        settingsUnavailable = true
                    }
                }) { Text(stringResource(R.string.monitor_battery_optimization_settings)) }
                if (settingsUnavailable) Text(stringResource(R.string.system_settings_unavailable))
            }
        }
    }
}
