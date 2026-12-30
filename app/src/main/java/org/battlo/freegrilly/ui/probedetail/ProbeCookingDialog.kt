package org.battlo.freegrilly.ui.probedetail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.device.model.CookStep
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.domain.AlarmMode
import org.battlo.freegrilly.domain.MAX_COOK_STEPS
import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.TempUtils
import org.battlo.freegrilly.domain.editTemperature
import org.battlo.freegrilly.domain.parseCookStep
import org.battlo.freegrilly.domain.restMinutes
import org.battlo.freegrilly.domain.validStepAction
import org.battlo.freegrilly.domain.validStepTemperature
import org.battlo.freegrilly.ui.components.ButtonIcon

internal fun probeCookingTitle(showSteps: Boolean, showRest: Boolean): Int = when {
    showSteps && showRest -> R.string.probe_cooking
    showSteps -> R.string.cook_steps
    else -> R.string.rest_timer
}

private data class StepInput(val action: String, val degrees: String, val original: CookStep? = null)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProbeCookingDialog(
    probe: Probe?,
    loading: Boolean,
    unit: String,
    online: Boolean,
    showSteps: Boolean,
    showRest: Boolean,
    onDismiss: () -> Unit,
    onSave: suspend (List<CookStep>?, Int?) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    val originals = probe?.steps.orEmpty()
    val rows = remember(probe, unit) {
        mutableStateListOf<StepInput>().apply {
            addAll(originals.map { StepInput(it.action, it.editTemperature(unit), it) })
        }
    }
    val oldRest = probe?.restMinutes ?: 0
    var rest by remember(probe) { mutableStateOf(oldRest.toString()) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val minutes = restMinutes(rest)
    val symbol = TempUtils.unitSymbol(unit)
    val mode = probe?.let(ProbeAlarm::mode)
    val target = probe?.targetTemperatureC?.let { TempUtils.displayTemp(it, unit) } ?: 0f
    val isBelowTarget: (StepInput) -> Boolean = { input ->
        val degrees = input.degrees.toIntOrNull()
        validStepTemperature(degrees, target, originals.any { it.editTemperature(unit) == degrees.toString() })
    }
    val parsed = rows.map { parseCookStep(it.action, it.degrees, unit, it.original) }
    val canAdd = rows.size < MAX_COOK_STEPS && target > 1f
    val targetMode = mode == AlarmMode.TARGET
    val editSteps = showSteps && targetMode
    val canSave = online && !saving && probe != null && (editSteps || showRest) &&
        (!editSteps || parsed.all { it != null } && rows.all(isBelowTarget)) && (!showRest || minutes != null)
    val wrap = stringResource(R.string.step_wrap)
    val actions = listOf(wrap, stringResource(R.string.step_spritz), stringResource(R.string.step_flip))
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(probeCookingTitle(showSteps && (loading || targetMode || !showRest), showRest))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading) {
                    CircularProgressIndicator()
                } else if (probe == null) {
                    Text(stringResource(R.string.probe_cooking_load_failed))
                } else {
                    if (showSteps && !targetMode) Text(stringResource(R.string.steps_require_target))
                    if (editSteps) {
                        Text(stringResource(R.string.cook_steps), style = MaterialTheme.typography.titleSmall)
                        rows.forEachIndexed { index, row ->
                            if (index > 0) HorizontalDivider()
                            OutlinedTextField(
                                value = row.action,
                                onValueChange = { rows[index] = row.copy(action = it) },
                                label = { Text(stringResource(R.string.step_action)) },
                                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !saving,
                                isError = !validStepAction(row.action),
                                supportingText = if (!validStepAction(row.action)) {
                                    { Text(stringResource(R.string.step_action_limit)) }
                                } else null,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                actions.forEach { action ->
                                    SuggestionChip(
                                        onClick = { rows[index] = row.copy(action = action) },
                                        label = { Text(action) },
                                        enabled = !saving,
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = row.degrees,
                                onValueChange = { rows[index] = row.copy(degrees = it) },
                                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !saving,
                                label = { Text(stringResource(R.string.step_temperature, symbol)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                isError = !isBelowTarget(row),
                                supportingText = when {
                                    !isBelowTarget(row) -> { { Text(stringResource(R.string.step_temperature_limit)) } }
                                    row.degrees.toIntOrNull()?.let { it >= target } == true ->
                                        { { Text(stringResource(R.string.step_ignored)) } }
                                    else -> null
                                },
                            )
                            TextButton(onClick = { rows.removeAt(index) }, enabled = !saving) {
                                ButtonIcon(R.drawable.ic_trash)
                                Text(stringResource(R.string.step_remove))
                            }
                        }
                        if (canAdd) {
                            OutlinedButton(
                                enabled = !saving,
                                onClick = { rows.add(StepInput(wrap, (target - if (unit == "fahrenheit") 35 else 20)
                                    .toInt().coerceAtLeast(1).toString())) },
                            ) {
                                ButtonIcon(R.drawable.ic_plus)
                                Text(stringResource(R.string.step_add))
                            }
                        }
                    }
                    if (showRest) {
                        OutlinedTextField(
                            value = rest, onValueChange = { rest = it }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), enabled = !saving,
                            label = { Text(stringResource(R.string.rest_minutes)) },
                            supportingText = { Text(stringResource(if (targetMode) R.string.rest_minutes_hint else R.string.rest_requires_target)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = minutes == null,
                        )
                    }
                    if (failed) Text(stringResource(R.string.probe_cooking_save_failed), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canSave,
                onClick = {
                    saving = true
                    val edits = parsed.filterNotNull().takeIf { editSteps && it != originals }
                    val restEdit = minutes?.takeIf { showRest && it != oldRest }
                    scope.launch {
                        try {
                            if (onSave(edits, restEdit)) onDismiss() else failed = true
                        } finally {
                            saving = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
