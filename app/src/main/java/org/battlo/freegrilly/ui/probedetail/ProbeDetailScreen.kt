package org.battlo.freegrilly.ui.probedetail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.domain.AlarmMode
import org.battlo.freegrilly.domain.EtaFormatter
import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.TempUtils
import org.battlo.freegrilly.ui.components.AlarmBanner
import org.battlo.freegrilly.ui.components.CompactHeader
import org.battlo.freegrilly.ui.components.ProbeRangeState
import org.battlo.freegrilly.ui.components.TimeSeriesChart
import org.battlo.freegrilly.ui.theme.LocalGrillyColors
import kotlin.math.roundToInt

@Composable
fun ProbeDetailScreen(
    probeId: Int,
    onBack: () -> Unit,
    onOpenLibrary: (Int) -> Unit,
    viewModel: ProbeDetailViewModel = hiltViewModel(),
) {
    val probe by viewModel.probe.collectAsStateWithLifecycle()
    val alarm by viewModel.unacknowledgedAlarm.collectAsStateWithLifecycle()
    val samples by viewModel.samples.collectAsStateWithLifecycle()
    val window by viewModel.window.collectAsStateWithLifecycle()
    val unit by viewModel.unit.collectAsStateWithLifecycle()
    val supportsClearHistory by viewModel.supportsClearHistory.collectAsStateWithLifecycle()
    val supportsCalibration by viewModel.supportsCalibration.collectAsStateWithLifecycle()
    val colors = LocalGrillyColors.current
    var alarmDraftProbe by remember { mutableStateOf<Probe?>(null) }
    var showRenameDialog by remember { mutableStateOf(false) }
    val saveScope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        CompactHeader(
            title = probe?.name ?: "Sonde $probeId",
            onBack = onBack,
            actions = {
                IconButton(onClick = { showRenameDialog = true }) {
                    Icon(
                        Icons.Default.DriveFileRenameOutline,
                        contentDescription = stringResource(R.string.rename_probe),
                    )
                }
            },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            alarm?.let { AlarmBanner(it, unit = unit, onMute = { viewModel.muteAlarm() }) }
            probe?.let { p ->
                val mode = ProbeAlarm.mode(p)
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(
                        Modifier.padding(24.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            TempUtils.format(p.resolvedTemperature, unit, 1),
                            fontSize = 64.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (p.alarm) colors.criticalRed else colors.emberOrange,
                        )
                        ProbeAlarm.label(p, unit)?.let { label ->
                            Text(
                                label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (mode == AlarmMode.RANGE) {
                            ProbeRangeState(p, MaterialTheme.typography.bodyLarge)
                        }
                        if (mode == AlarmMode.TARGET && (p.etaSeconds ?: -1) >= 0) {
                            Text(
                                EtaFormatter.format(requireNotNull(p.etaSeconds)),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.successGreen,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                if (samples.size > 2) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Column(Modifier.padding(16.dp)) {
                            Text(stringResource(R.string.temperature_history), style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HistoryWindow.entries.forEach { w ->
                                    FilterChip(
                                        selected = window == w,
                                        onClick = { viewModel.setWindow(w) },
                                        label = { Text(stringResource(windowLabel(w))) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            TimeSeriesChart(
                                data = samples,
                                targetTemp = p.targetTemperatureC,
                                minimumTemp = p.minimumTemperatureC,
                                color = if (p.alarm) colors.criticalRed else colors.emberOrange,
                                modifier = Modifier.fillMaxWidth().height(180.dp),
                                strokeWidth = 2f,
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { alarmDraftProbe = p }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Edit, null)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.edit_alarm))
                    }
                    Button(onClick = { onOpenLibrary(probeId) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.MenuBook, null)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.assign_food))
                    }
                }

                if (supportsCalibration) {
                    CalibrationCard(
                        offsetC = p.calibrationOffsetC ?: 0f,
                        unit = unit,
                        onSave = viewModel::setCalibrationOffset,
                    )
                }
                if (supportsClearHistory) {
                    TextButton(onClick = { viewModel.clearHistory() }) {
                        Text(stringResource(R.string.clear_history))
                    }
                }
            } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }

    alarmDraftProbe?.let { draft ->
        var saving by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        ProbeAlarmDialog(
            probe = draft,
            unit = unit,
            saving = saving,
            failed = failed,
            onDismiss = { if (!saving) alarmDraftProbe = null },
            onSave = { targetC, minimumC ->
                if (!saving) {
                    saving = true
                    failed = false
                    saveScope.launch {
                        try {
                            if (viewModel.setAlarm(targetC, minimumC)) alarmDraftProbe = null
                            else failed = true
                        } finally {
                            saving = false
                        }
                    }
                }
            },
        )
    }

    if (showRenameDialog) {
        var nameInput by remember { mutableStateOf(probe?.name ?: "") }
        var saving by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!saving) showRenameDialog = false },
            title = { Text(stringResource(R.string.rename_probe)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it; failed = false },
                        label = { Text(stringResource(R.string.probe_name)) },
                        singleLine = true,
                        enabled = !saving,
                    )
                    if (failed) {
                        Text(stringResource(R.string.error_save_name), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!saving) {
                            saving = true
                            failed = false
                            saveScope.launch {
                                try {
                                    if (viewModel.setName(nameInput)) showRenameDialog = false
                                    else failed = true
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    },
                    enabled = nameInput.isNotBlank() && !saving,
                ) {
                    if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }, enabled = !saving) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProbeAlarmDialog(
    probe: Probe,
    unit: String,
    saving: Boolean,
    failed: Boolean,
    onDismiss: () -> Unit,
    onSave: (targetC: Float, minimumC: Float) -> Unit,
) {
    val initialMode = ProbeAlarm.mode(probe)
    var mode by remember { mutableStateOf(if (initialMode == AlarmMode.OFF) AlarmMode.TARGET else initialMode) }
    var targetInput by remember(unit) {
        mutableStateOf(if (initialMode == AlarmMode.OFF) "" else TempUtils.formatInput(probe.resolvedTargetTemperature, unit))
    }
    var minimumInput by remember(unit) {
        mutableStateOf(if (initialMode == AlarmMode.RANGE) TempUtils.formatInput(probe.resolvedMinimumTemperature, unit) else "")
    }
    val targetC = ProbeAlarm.parseInput(targetInput, unit)
    val minimumC = ProbeAlarm.parseInput(minimumInput, unit)
    val valid = ProbeAlarm.isValid(mode, targetC, minimumC)
    val symbol = TempUtils.unitSymbol(unit)
    val bounds = ProbeAlarm.inputBounds(unit)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_alarm)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AlarmMode.entries.forEach { option ->
                        val label = when (option) {
                            AlarmMode.OFF -> R.string.alarm_mode_off
                            AlarmMode.TARGET -> R.string.alarm_mode_target
                            AlarmMode.RANGE -> R.string.alarm_mode_range
                        }
                        FilterChip(
                            selected = mode == option,
                            enabled = !saving,
                            onClick = {
                                if (option == AlarmMode.RANGE && minimumInput.isBlank()) {
                                    minimumInput = ProbeAlarm.suggestedMinimumInput(targetC, unit)
                                }
                                mode = option
                            },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
                if (mode == AlarmMode.RANGE) {
                    OutlinedTextField(
                        enabled = !saving,
                        value = minimumInput,
                        onValueChange = { minimumInput = it },
                        label = { Text(stringResource(R.string.minimum_temperature_label, symbol)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                if (mode != AlarmMode.OFF) {
                    val label = if (mode == AlarmMode.RANGE) R.string.maximum_temperature_label
                        else R.string.target_temperature_label
                    OutlinedTextField(
                        enabled = !saving,
                        value = targetInput,
                        onValueChange = { targetInput = it },
                        label = { Text(stringResource(label, symbol)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    if (!valid) {
                        val error = if (mode == AlarmMode.RANGE) R.string.alarm_range_invalid
                            else R.string.alarm_target_invalid
                        Text(
                            stringResource(error, bounds.first, bounds.last, symbol),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (failed) {
                    Text(stringResource(R.string.error_save_alarm), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (mode) {
                        AlarmMode.OFF -> onSave(0f, 0f)
                        AlarmMode.TARGET -> onSave(requireNotNull(targetC), 0f)
                        AlarmMode.RANGE -> onSave(requireNotNull(targetC), requireNotNull(minimumC))
                    }
                },
                enabled = valid && !saving,
            ) {
                if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun CalibrationCard(
    offsetC: Float,
    unit: String,
    onSave: (Float) -> Unit,
) {
    var draftOffsetC by remember(offsetC) { mutableFloatStateOf(offsetC) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.probe_calibration),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                stringResource(R.string.probe_calibration_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OutlinedButton(onClick = { draftOffsetC -= 0.1f }) {
                    Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.probe_calibration_decrease))
                }
                Text(
                    TempUtils.formatOffset(draftOffsetC, unit),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedButton(onClick = { draftOffsetC += 0.1f }) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.probe_calibration_increase))
                }
            }
            Button(
                onClick = { onSave((draftOffsetC * 10).roundToInt() / 10f) },
                enabled = kotlin.math.abs(draftOffsetC - offsetC) >= 0.05f,
                modifier = Modifier.align(Alignment.End),
            ) { Text(stringResource(R.string.save)) }
        }
    }
}

private fun windowLabel(w: HistoryWindow): Int = when (w) {
    HistoryWindow.M30 -> R.string.window_30min
    HistoryWindow.H1 -> R.string.window_1h
    HistoryWindow.H6 -> R.string.window_6h
    HistoryWindow.ALL -> R.string.window_all
}
