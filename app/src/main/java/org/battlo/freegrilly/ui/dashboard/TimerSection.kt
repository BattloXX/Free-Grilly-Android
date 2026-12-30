package org.battlo.freegrilly.ui.dashboard

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.domain.MAX_TIMERS
import org.battlo.freegrilly.domain.TrackedTimer
import org.battlo.freegrilly.domain.timerMinutes
import org.battlo.freegrilly.domain.validTimerName
import org.battlo.freegrilly.service.TimerDisplay
import org.battlo.freegrilly.ui.components.ButtonIcon
import org.battlo.freegrilly.ui.components.IconLabel
import org.battlo.freegrilly.ui.components.TimerCountdown

@Composable
internal fun TimerSection(
    timers: TimerDisplay,
    probes: List<Probe>,
    online: Boolean,
    onStart: suspend (String, Int) -> Boolean,
    onCancel: suspend (TrackedTimer) -> Boolean,
) {
    var create by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<TrackedTimer?>(null) }
    // Without timers only the button is needed, not a whole card.
    if (timers.running.isEmpty() && timers.occupiedSlots < MAX_TIMERS) {
        OutlinedButton(onClick = { create = true }, enabled = online) {
            ButtonIcon(R.drawable.ic_stopwatch)
            Text(stringResource(R.string.timer_add))
        }
    } else Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            IconLabel(stringResource(R.string.timers), R.drawable.ic_stopwatch, style = MaterialTheme.typography.titleMedium)
            timers.running.forEach { timer ->
                val probeId = timer.timer.probeId
                val label = if (probeId != null) {
                    val probeName = probes.firstOrNull { it.id == probeId }?.name.orEmpty()
                        .ifBlank { stringResource(R.string.probe_slot, probeId) }
                    stringResource(R.string.rest_timer_probe, probeName)
                } else timer.timer.name.ifBlank { stringResource(R.string.timer_default_name) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { TimerCountdown(timer, label) }
                    TextButton(onClick = { selected = timer }, enabled = online) {
                        ButtonIcon(R.drawable.ic_player_stop)
                        Text(stringResource(R.string.timer_stop))
                    }
                }
            }
            if (timers.occupiedSlots >= MAX_TIMERS) Text(stringResource(R.string.timer_limit))
            OutlinedButton(onClick = { create = true }, enabled = online && timers.occupiedSlots < MAX_TIMERS) {
                ButtonIcon(R.drawable.ic_plus)
                Text(stringResource(R.string.timer_add))
            }
        }
    }
    if (create) StartTimerDialog(online && timers.occupiedSlots < MAX_TIMERS, { create = false }, onStart)
    selected?.let { timer ->
        val scope = rememberCoroutineScope()
        var saving by remember(timer.token) { mutableStateOf(false) }
        var failed by remember(timer.token) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!saving) selected = null },
            title = {
                val name = timer.timer.name.ifBlank { stringResource(R.string.timer_default_name) }
                Text(stringResource(R.string.timer_stop_question, name))
            },
            text = if (failed) {
                { Text(stringResource(R.string.timer_stop_failed), color = MaterialTheme.colorScheme.error) }
            } else null,
            confirmButton = {
                Button(
                    enabled = online && !saving && timers.running.any { it.token == timer.token },
                    onClick = {
                        saving = true
                        scope.launch {
                            try {
                                if (onCancel(timer)) selected = null else failed = true
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) {
                    ButtonIcon(R.drawable.ic_player_stop)
                    Text(stringResource(R.string.timer_stop))
                }
            },
            dismissButton = {
                TextButton(enabled = !saving, onClick = { selected = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StartTimerDialog(
    available: Boolean,
    onDismiss: () -> Unit,
    onStart: suspend (String, Int) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("5") }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val minutes = timerMinutes(duration)
    val nameValid = validTimerName(name)
    val defaultName = stringResource(R.string.timer_default_name)
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.timer_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), enabled = !saving,
                    label = { Text(stringResource(R.string.timer_name)) },
                    isError = !nameValid,
                    supportingText = if (!nameValid) { { Text(stringResource(R.string.timer_name_limit)) } } else null,
                )
                OutlinedTextField(
                    value = duration, onValueChange = { duration = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), enabled = !saving,
                    label = { Text(stringResource(R.string.timer_minutes)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = minutes == null,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 10, 15, 30, 60).forEach { preset ->
                        FilterChip(
                            selected = minutes == preset,
                            onClick = { duration = preset.toString() },
                            label = { Text(stringResource(R.string.eta_minutes, preset)) },
                            enabled = !saving,
                        )
                    }
                }
                if (failed) Text(stringResource(R.string.timer_start_failed), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(
                enabled = available && nameValid && minutes != null && !saving,
                onClick = {
                    saving = true
                    scope.launch {
                        try {
                            if (onStart(name.ifBlank { defaultName }, requireNotNull(minutes))) onDismiss() else failed = true
                        } finally {
                            saving = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.timer_start)) }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
