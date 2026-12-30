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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.AppTheme
import org.battlo.freegrilly.domain.CookingNoticeKind
import org.battlo.freegrilly.service.titleResource
import org.battlo.freegrilly.ui.components.AlarmNotificationWarning
import org.battlo.freegrilly.ui.components.ButtonIcon
import org.battlo.freegrilly.ui.components.CompactHeader
import org.battlo.freegrilly.ui.components.IconLabel
import org.battlo.freegrilly.ui.components.LinkRow
import org.battlo.freegrilly.ui.components.SectionHeader
import org.battlo.freegrilly.ui.components.SwitchRow
import org.battlo.freegrilly.ui.theme.GrillyDimens
import org.battlo.freegrilly.ui.update.DeviceOtaSection
import org.battlo.freegrilly.ui.update.UpdateSection
import org.battlo.freegrilly.ui.update.UpdateViewModel

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun SettingsScreen(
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
        CompactHeader(stringResource(R.string.nav_settings))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionHeader(stringResource(R.string.settings_unit), R.drawable.ic_temperature)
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

            SectionHeader(stringResource(R.string.settings_language), R.drawable.ic_language)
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

            SectionHeader(stringResource(R.string.settings_theme), R.drawable.ic_palette)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTheme.entries.forEach { option ->
                    val label = when (option) {
                        AppTheme.SYSTEM -> R.string.lang_system
                        AppTheme.LIGHT -> R.string.theme_light
                        AppTheme.DARK -> R.string.theme_dark
                    }
                    val icon = when (option) {
                        AppTheme.SYSTEM -> R.drawable.ic_device_mobile
                        AppTheme.LIGHT -> R.drawable.ic_sun
                        AppTheme.DARK -> R.drawable.ic_moon
                    }
                    FilterChip(
                        selected = theme == option,
                        onClick = { viewModel.setTheme(option) },
                        label = { Text(stringResource(label)) },
                        leadingIcon = {
                            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(GrillyDimens.iconSm))
                        },
                    )
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.settings_device), R.drawable.ic_grill)

            if (isDemoMode) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.demo_mode_active))
                        Button(onClick = { viewModel.exitDemoMode(onExitDemo) }) {
                            ButtonIcon(R.drawable.ic_door_exit)
                            Text(stringResource(R.string.exit_demo_mode))
                        }
                    }
                }
            } else {
                SwitchRow(
                    title = stringResource(R.string.settings_background_monitoring),
                    checked = backgroundMonitoring,
                    onCheckedChange = { viewModel.setBackgroundMonitoring(it) },
                    icon = R.drawable.ic_access_point,
                    description = stringResource(R.string.settings_background_monitoring_desc),
                )
                Text(
                    stringResource(R.string.settings_phone_alarms_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (backgroundMonitoring) BatteryOptimizationWarning()
                AlarmNotificationWarning()
                LinkRow(
                    title = stringResource(R.string.settings_device_status),
                    onClick = onNavigateToStatus,
                    icon = R.drawable.ic_info_circle,
                )
                // Connect to a Grilly already on the Wi-Fi (mDNS scan / manual IP) — the
                // DeviceSelector handles both. This is the path for adopting an existing device
                // without going through AP re-provisioning.
                LinkRow(
                    title = stringResource(R.string.connect_existing_device),
                    onClick = onNavigateToDeviceSelector,
                    icon = R.drawable.ic_switch_horizontal,
                )
                LinkRow(
                    title = stringResource(R.string.add_new_device),
                    onClick = onNavigateToOnboarding,
                    icon = R.drawable.ic_plus,
                )
            }

            if (!isDemoMode) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionHeader(stringResource(R.string.cooking_notices), R.drawable.ic_bell)
                supportedNotices.forEach { kind ->
                    SwitchRow(
                        title = stringResource(kind.titleResource()),
                        checked = kind !in disabledNotices,
                        onCheckedChange = { viewModel.setCookingNotice(kind, it) },
                        icon = cookingNoticeIcon(kind),
                    )
                }
            }

            // §8 — Power-saving (only visible when device declares power_saving capability)
            if (supportsPowerSaving) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionHeader(stringResource(R.string.settings_power_saving), R.drawable.ic_leaf)
                SwitchRow(
                    title = stringResource(R.string.power_saving_label),
                    checked = powerSaving ?: false,
                    onCheckedChange = { viewModel.setPowerSaving(it) },
                    icon = R.drawable.ic_wifi,
                    description = stringResource(R.string.power_saving_desc),
                    enabled = powerSaving != null && !savingPower,
                )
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

private fun cookingNoticeIcon(kind: CookingNoticeKind): Int = when (kind) {
    CookingNoticeKind.ALMOST_READY -> R.drawable.ic_bell
    CookingNoticeKind.STALLED -> R.drawable.ic_chart_line
    CookingNoticeKind.LID_OPEN -> R.drawable.ic_flame
    CookingNoticeKind.BATTERY -> R.drawable.ic_battery_1
    CookingNoticeKind.AUTO_OFF -> R.drawable.ic_clock
    CookingNoticeKind.UNPLUGGED -> R.drawable.ic_plug_connected_x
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
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconLabel(
                    text = stringResource(R.string.monitor_battery_optimization_hint),
                    icon = R.drawable.ic_alert_triangle,
                    style = MaterialTheme.typography.bodyMedium,
                )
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
