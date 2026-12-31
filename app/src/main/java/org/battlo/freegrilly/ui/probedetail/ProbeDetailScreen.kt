package org.battlo.freegrilly.ui.probedetail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.domain.customProbeName
import org.battlo.freegrilly.domain.AlarmMode
import org.battlo.freegrilly.domain.ProbeStatus
import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.probeRangePresets
import org.battlo.freegrilly.domain.probeTargetPresets
import org.battlo.freegrilly.domain.stepProbeTemperature
import org.battlo.freegrilly.domain.TempUtils
import org.battlo.freegrilly.ui.components.AlarmBanner
import org.battlo.freegrilly.ui.components.ButtonIcon
import org.battlo.freegrilly.ui.components.CompactHeader
import org.battlo.freegrilly.ui.components.IconLabel
import org.battlo.freegrilly.ui.components.TimerCountdown
import org.battlo.freegrilly.ui.components.probeStatusIcon
import org.battlo.freegrilly.ui.components.probeStatusLabel
import org.battlo.freegrilly.ui.components.remainingTime
import org.battlo.freegrilly.ui.theme.GrillyDimens
import org.battlo.freegrilly.ui.theme.LocalGrillyColors
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProbeDetailScreen(
    probeId: Int,
    onBack: () -> Unit,
    onOpenLibrary: (Int) -> Unit,
    viewModel: ProbeDetailViewModel = hiltViewModel(),
) {
    val grillOnline by viewModel.grillOnline.collectAsStateWithLifecycle()
    val probe by viewModel.probe.collectAsStateWithLifecycle()
    val alarm by viewModel.unacknowledgedAlarm.collectAsStateWithLifecycle()
    val samples by viewModel.samples.collectAsStateWithLifecycle()
    val window by viewModel.window.collectAsStateWithLifecycle()
    val unit by viewModel.unit.collectAsStateWithLifecycle()
    val supportsClearHistory by viewModel.supportsClearHistory.collectAsStateWithLifecycle()
    val supportsEta by viewModel.supportsEta.collectAsStateWithLifecycle()
    val supportsCalibration by viewModel.supportsCalibration.collectAsStateWithLifecycle()
    val features by viewModel.features.collectAsStateWithLifecycle()
    val timers by viewModel.timers.collectAsStateWithLifecycle()
    val deviceUnit by viewModel.deviceUnit.collectAsStateWithLifecycle()
    var cookingDialogUnit by remember { mutableStateOf<String?>(null) }
    val colors = LocalGrillyColors.current
    var alarmDraftProbe by remember { mutableStateOf<Probe?>(null) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    val saveScope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        CompactHeader(
            title = probe?.let(::customProbeName) ?: stringResource(R.string.probe_slot, probeId),
            onBack = onBack,
            actions = {
                IconButton(
                    onClick = { showRenameDialog = true },
                    enabled = probe != null,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_pencil),
                        contentDescription = stringResource(R.string.rename_probe),
                        modifier = Modifier.size(GrillyDimens.iconMd),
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
                val status = ProbeStatus.from(p, alarm != null)
                val label = when {
                    !grillOnline -> stringResource(R.string.monitor_disconnected)
                    !p.connected -> stringResource(R.string.probe_unplugged)
                    else -> probeStatusLabel(p, status, alarm != null)
                }
                val temperature = p.temperatureC?.takeIf { p.connected }?.let { TempUtils.format(it, unit, 1) }
                val threshold = ProbeAlarm.temperatureLabel(p, unit)?.let {
                    stringResource(if (mode == AlarmMode.TARGET) R.string.probe_target_value else R.string.probe_range_value, it)
                }
                val remaining = p.etaSeconds?.takeIf { p.connected && supportsEta && mode == AlarmMode.TARGET && it > 0 }
                    ?.let { remainingTime(it, p.etaRough) }
                val summary = listOfNotNull(temperature, label, threshold, remaining).joinToString(". ")
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(
                        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary }.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (temperature != null) {
                            Text(
                                temperature,
                                fontSize = 48.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (status == ProbeStatus.ALARM) colors.criticalRed else colors.tempDisplay,
                            )
                        }
                        IconLabel(
                            label,
                            if (!grillOnline || !p.connected) R.drawable.ic_plug_connected_x else probeStatusIcon(status),
                            style = LocalTextStyle.current,
                        )
                        if (threshold != null) IconLabel(threshold, R.drawable.ic_target, style = LocalTextStyle.current)
                        if (remaining != null) IconLabel(remaining, R.drawable.ic_hourglass, style = LocalTextStyle.current)
                    }
                }

                if (features.steps) {
                    p.stepAlert?.let {
                        IconLabel(
                            stringResource(R.string.step_now, it.action),
                            R.drawable.ic_bell_ringing,
                            style = LocalTextStyle.current,
                        )
                    }
                    p.nextStep?.let {
                        val degrees = TempUtils.displayTemp(it.temperatureC, unit).roundToInt()
                        IconLabel(
                            stringResource(R.string.step_next, it.action, degrees, TempUtils.unitSymbol(unit)),
                            R.drawable.ic_list_check,
                            style = LocalTextStyle.current,
                        )
                    }
                }
                if (features.timers) {
                    timers.running.filter { it.timer.probeId == p.id }.forEach { timer ->
                        TimerCountdown(timer, stringResource(R.string.rest_timer))
                    }
                }

                if (samples.isNotEmpty()) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Column(Modifier.padding(16.dp)) {
                            IconLabel(
                                stringResource(R.string.temperature_history),
                                R.drawable.ic_chart_line,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HistoryWindow.entries.forEach { w ->
                                    FilterChip(
                                        selected = window == w,
                                        onClick = { viewModel.setWindow(w) },
                                        label = { Text(stringResource(windowLabel(w))) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            ProbeHistoryChart(
                                samples, p, unit,
                                color = if (status == ProbeStatus.ALARM) colors.criticalRed else colors.tempDisplay,
                            )
                        }
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { alarmDraftProbe = p }) {
                        ButtonIcon(R.drawable.ic_bell)
                        Text(stringResource(R.string.edit_alarm))
                    }
                    Button(onClick = { onOpenLibrary(probeId) }) {
                        ButtonIcon(R.drawable.ic_tools_kitchen_2)
                        Text(stringResource(R.string.assign_food))
                    }
                }

                val canEditSteps = features.steps && mode == AlarmMode.TARGET
                if (canEditSteps || features.timers) {
                    OutlinedButton(
                        enabled = grillOnline && deviceUnit != null,
                        onClick = { cookingDialogUnit = deviceUnit },
                    ) {
                        ButtonIcon(R.drawable.ic_list_check)
                        Text(stringResource(probeCookingTitle(canEditSteps, features.timers)))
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
                    TextButton(onClick = { showClearHistoryDialog = true }) {
                        ButtonIcon(R.drawable.ic_eraser)
                        Text(stringResource(R.string.clear_history))
                    }
                }
            } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }

    cookingDialogUnit?.let { editUnit ->
        var config by remember { mutableStateOf<Probe?>(null) }
        var loading by remember { mutableStateOf(true) }
        LaunchedEffect(probeId) {
            config = viewModel.loadCookingConfig()
            loading = false
        }
        ProbeCookingDialog(
            probe = config, loading = loading, unit = editUnit,
            online = grillOnline && deviceUnit == editUnit,
            showSteps = features.steps, showRest = features.timers,
            onDismiss = { cookingDialogUnit = null }, onSave = viewModel::saveCookingConfig,
        )
    }

    if (showClearHistoryDialog && supportsClearHistory) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text(stringResource(R.string.clear_history)) },
            text = { Text(stringResource(R.string.confirm_clear_probe_history)) },
            confirmButton = {
                Button(onClick = {
                    showClearHistoryDialog = false
                    viewModel.clearHistory()
                }) {
                    ButtonIcon(R.drawable.ic_eraser)
                    Text(stringResource(R.string.clear_history))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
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
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        val icon = when (option) {
                            AlarmMode.OFF -> R.drawable.ic_bell_off
                            AlarmMode.TARGET -> R.drawable.ic_target
                            AlarmMode.RANGE -> R.drawable.ic_arrows_vertical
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
                            leadingIcon = {
                                Icon(
                                    painterResource(icon),
                                    contentDescription = null,
                                    modifier = Modifier.size(GrillyDimens.iconSm),
                                )
                            },
                        )
                    }
                }
                if (mode == AlarmMode.RANGE) {
                    ProbeTemperatureField(
                        value = minimumInput,
                        label = stringResource(R.string.minimum_temperature_label, symbol),
                        enabled = !saving,
                        onValueChange = { minimumInput = it },
                        onStep = { minimumInput = stepProbeTemperature(minimumInput, it, unit) },
                    )
                }
                if (mode != AlarmMode.OFF) {
                    val label = if (mode == AlarmMode.RANGE) R.string.maximum_temperature_label
                        else R.string.target_temperature_label
                    ProbeTemperatureField(
                        value = targetInput,
                        label = stringResource(label, symbol),
                        enabled = !saving,
                        onValueChange = { targetInput = it },
                        onStep = { targetInput = stepProbeTemperature(targetInput, it, unit) },
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (mode == AlarmMode.RANGE) {
                            probeRangePresets(unit).forEach { preset ->
                                AssistChip(
                                    onClick = {
                                        minimumInput = preset.first.toString()
                                        targetInput = preset.last.toString()
                                    },
                                    enabled = !saving,
                                    label = { Text(stringResource(R.string.probe_range_preset, preset.first, preset.last, symbol)) },
                                )
                            }
                        } else {
                            probeTargetPresets(unit).forEach { preset ->
                                AssistChip(
                                    onClick = { targetInput = preset.toString() },
                                    enabled = !saving,
                                    label = { Text(stringResource(R.string.probe_target_preset, preset, symbol)) },
                                )
                            }
                        }
                    }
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
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IconLabel(
                stringResource(R.string.probe_calibration),
                R.drawable.ic_adjustments,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                stringResource(R.string.probe_calibration_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = { draftOffsetC -= 0.1f }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_minus),
                        contentDescription = stringResource(R.string.probe_calibration_decrease),
                        modifier = Modifier.size(GrillyDimens.iconMd),
                    )
                }
                Text(
                    TempUtils.formatOffset(draftOffsetC, unit),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = { draftOffsetC += 0.1f }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_plus),
                        contentDescription = stringResource(R.string.probe_calibration_increase),
                        modifier = Modifier.size(GrillyDimens.iconMd),
                    )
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
