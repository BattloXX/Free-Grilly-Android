package org.battlo.freegrilly.ui.dashboard

import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.GrillyUiState
import org.battlo.freegrilly.data.device.model.GrillState
import org.battlo.freegrilly.domain.connectedProbes
import org.battlo.freegrilly.domain.readingAgeMinutes
import org.battlo.freegrilly.ui.components.AlarmBanner
import org.battlo.freegrilly.data.update.FirmwareUpdateCoordinator
import org.battlo.freegrilly.ui.components.AlarmNotificationWarning
import org.battlo.freegrilly.ui.components.BatteryBadge
import org.battlo.freegrilly.ui.components.ButtonIcon
import org.battlo.freegrilly.ui.components.IconBadge
import org.battlo.freegrilly.ui.components.IconLabel
import org.battlo.freegrilly.ui.components.ProbeCard
import org.battlo.freegrilly.ui.theme.GrillyDimens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    firmwareUpdates: FirmwareUpdateCoordinator,
    onNavigateToSettings: () -> Unit,
    onProbeClick: (Int) -> Unit,
    onNavigateToOnboarding: () -> Unit,
    onNavigateToDeviceSelector: (() -> Unit)? = null,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.resumePolling() }

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val unit by viewModel.unit.collectAsStateWithLifecycle()
    val supportsEta by viewModel.supportsEta.collectAsStateWithLifecycle()
    val alarms by viewModel.unacknowledgedAlarms.collectAsStateWithLifecycle()
    val timers by viewModel.timers.collectAsStateWithLifecycle()
    val features by viewModel.features.collectAsStateWithLifecycle()
    val firmware by firmwareUpdates.dashboardOffer.collectAsStateWithLifecycle(initialValue = null)
    val demo = state as? GrillyUiState.Demo
    val retry = (state as? GrillyUiState.Loading)?.retryReading
    val offline = state as? GrillyUiState.Disconnected ?: retry
    val reading = state as? GrillyUiState.Connected ?: offline?.lastReading
    val status = reading?.status ?: demo?.status
    val probes = status?.probes.orEmpty()
    val connected = connectedProbes(probes, alarms.keys)
    val free = probes.filterNot { it.connected }.sortedBy { it.id }
    val clock = DateFormat.getTimeFormat(LocalContext.current)

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 300.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (offline != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                DisconnectedBanner(
                    lastSeenAtMs = offline.lastSeenAtMs,
                    reconnecting = retry != null,
                    onReconnect = { viewModel.reconnect() },
                    onSwitchDevice = onNavigateToDeviceSelector ?: onNavigateToOnboarding,
                )
            }
        }
        if (demo == null) {
            item(span = { GridItemSpan(maxLineSpan) }) { AlarmNotificationWarning() }
        }
        if (offline == null && status != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                DashboardHeader(status, demo != null, onNavigateToDeviceSelector)
            }
        }
        // Also without a connection: the phone may still be ringing and needs a confirmation.
        items(alarms.values.toList(), key = { "alarm-${it.probeId}" }, span = { GridItemSpan(maxLineSpan) }) { alarm ->
            AlarmBanner(alarm, unit = unit, onMute = { viewModel.muteAlarm(alarm.probeId) })
        }
        items(timers.finished, key = { "timer-alarm-${it.token}" }, span = { GridItemSpan(maxLineSpan) }) { timer ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconLabel(
                        stringResource(R.string.timer_finished, timer.timer.name),
                        R.drawable.ic_alarm,
                        modifier = Modifier.weight(1f),
                        style = LocalTextStyle.current,
                    )
                    TextButton(onClick = { viewModel.acknowledgeTimer(timer.token) }) {
                        ButtonIcon(R.drawable.ic_check)
                        Text(stringResource(R.string.alarm_action_acknowledge))
                    }
                }
            }
        }
        // Running timers belong at the top; without any, the button waits below the probes.
        if (features.timers && timers.running.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                TimerSection(timers, probes, status != null && offline == null, viewModel::startTimer, viewModel::cancelTimer)
            }
        }
        firmware?.takeIf { reading?.deviceUuid == it.uuid && offline == null }?.let { offer ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        IconLabel(
                            stringResource(R.string.firmware_available, offer.info.version),
                            R.drawable.ic_download,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        FlowRow {
                            TextButton(onClick = onNavigateToSettings) { Text(stringResource(R.string.firmware_view)) }
                            TextButton(onClick = { firmwareUpdates.dismissOffer(offer) }) {
                                Text(stringResource(R.string.firmware_later))
                            }
                        }
                    }
                }
            }
        }
        if (status == null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (offline == null) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.connecting))
                        if (onNavigateToDeviceSelector != null) {
                            OutlinedButton(onClick = onNavigateToDeviceSelector) {
                                ButtonIcon(R.drawable.ic_plug_connected)
                                Text(stringResource(R.string.connect_existing_device))
                            }
                        }
                    } else {
                        OutlinedButton(onClick = onNavigateToOnboarding) {
                            ButtonIcon(R.drawable.ic_plus)
                            Text(stringResource(R.string.add_device))
                        }
                    }
                    TextButton(onClick = { viewModel.enableDemoMode() }) {
                        ButtonIcon(R.drawable.ic_player_play)
                        Text(stringResource(R.string.use_demo_mode))
                    }
                }
            }
        } else {
            if (connected.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    IconLabel(
                        stringResource(if (offline == null) R.string.dashboard_no_probes else R.string.monitor_no_probes),
                        R.drawable.ic_thermometer,
                        style = LocalTextStyle.current,
                    )
                }
            }
            items(connected, key = { it.id }) { probe ->
                ProbeCard(
                    probe = probe,
                    unit = unit,
                    historyData = reading?.history?.get(probe.id).orEmpty(),
                    firstTemperatureC = (reading?.progressStarts ?: demo?.progressStarts)?.get(probe.id),
                    unacknowledgedAlarm = probe.id in alarms,
                    stale = offline != null,
                    etaEnabled = supportsEta || demo != null,
                    stepsEnabled = features.steps,
                    readingAtMs = reading?.readingAtMs ?: demo?.readingAtMs ?: 0L,
                    clock = clock,
                    onClick = { onProbeClick(probe.id) },
                )
            }
            if (features.timers && timers.running.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    TimerSection(timers, probes, offline == null, viewModel::startTimer, viewModel::cancelTimer)
                }
            }
            if (free.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    FlowRow(verticalArrangement = Arrangement.Center) {
                        Text(
                            stringResource(R.string.dashboard_free_slots),
                            Modifier.align(Alignment.CenterVertically),
                        )
                        free.forEachIndexed { index, probe ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (index > 0) Text("·", Modifier.clearAndSetSemantics {})
                                val description = stringResource(R.string.probe_slot, probe.id)
                                TextButton(
                                    onClick = { onProbeClick(probe.id) },
                                    enabled = offline == null,
                                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                        .semantics { contentDescription = description },
                                    contentPadding = PaddingValues(horizontal = 4.dp),
                                ) { Text(probe.id.toString(), Modifier.clearAndSetSemantics {}) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DisconnectedBanner(
    lastSeenAtMs: Long?,
    reconnecting: Boolean,
    onReconnect: () -> Unit,
    onSwitchDevice: () -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lastSeenAtMs) {
        while (lastSeenAtMs != null) {
            now = System.currentTimeMillis()
            val elapsed = (now - lastSeenAtMs).coerceAtLeast(0L)
            delay(60_000L - elapsed % 60_000L)
        }
    }
    val age = lastSeenAtMs?.let { readingAgeMinutes(it, now) }
    val ageLabel = when (age) {
        null -> null
        0 -> stringResource(R.string.reading_age_just_now)
        else -> pluralStringResource(R.plurals.reading_age_minutes, age, age)
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            IconLabel(
                if (ageLabel == null) stringResource(R.string.dashboard_offline)
                else stringResource(R.string.dashboard_offline_with_age, ageLabel),
                R.drawable.ic_plug_connected_x,
                style = MaterialTheme.typography.titleMedium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onReconnect, enabled = !reconnecting) {
                    ButtonIcon(R.drawable.ic_refresh)
                    Text(stringResource(if (reconnecting) R.string.connecting else R.string.reconnect))
                }
                OutlinedButton(onClick = onSwitchDevice) {
                    ButtonIcon(R.drawable.ic_switch_horizontal)
                    Text(stringResource(R.string.switch_device))
                }
            }
        }
    }
}

@Composable
private fun DashboardHeader(status: GrillState, demo: Boolean, onSwitchDevice: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBadge(R.drawable.ic_grill)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (demo) stringResource(R.string.dashboard_demo_title) else status.name,
                style = MaterialTheme.typography.titleMedium,
            )
            status.batteryPercentage?.let {
                BatteryBadge(it, status.batteryCharging == true, status.wifiSignalDbm)
            }
        }
        if (onSwitchDevice != null) {
            IconButton(onClick = onSwitchDevice, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                Icon(
                    painterResource(R.drawable.ic_switch_horizontal),
                    contentDescription = stringResource(R.string.switch_device),
                    modifier = Modifier.size(GrillyDimens.iconMd),
                )
            }
        }
    }
}
