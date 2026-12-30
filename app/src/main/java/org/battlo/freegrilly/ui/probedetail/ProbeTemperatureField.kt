package org.battlo.freegrilly.ui.probedetail

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.battlo.freegrilly.R
import org.battlo.freegrilly.ui.theme.GrillyDimens

@Composable
internal fun ProbeTemperatureField(
    value: String,
    label: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onStep: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TemperatureStepButton(-1, label, enabled) { onStep(-1) }
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                enabled = enabled,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f).semantics { contentDescription = label },
            )
            TemperatureStepButton(1, label, enabled) { onStep(1) }
        }
    }
}

@Composable
private fun TemperatureStepButton(delta: Int, label: String, enabled: Boolean, onStep: () -> Unit) {
    val step by rememberUpdatedState(onStep)
    var holding by remember { mutableStateOf(false) }
    var repeated by remember { mutableStateOf(false) }
    LaunchedEffect(holding, enabled) {
        if (!holding || !enabled) return@LaunchedEffect
        delay(400)
        repeated = true
        var interval = 150L
        while (true) {
            step()
            delay(interval)
            interval = (interval - 10L).coerceAtLeast(55L)
        }
    }

    FilledTonalIconButton(
        onClick = {
            if (repeated) repeated = false else step()
        },
        enabled = enabled,
        modifier = Modifier.size(48.dp).pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                repeated = false
                holding = true
                try {
                    waitForUpOrCancellation()
                } finally {
                    holding = false
                }
            }
        },
    ) {
        Icon(
            painterResource(if (delta < 0) R.drawable.ic_minus else R.drawable.ic_plus),
            contentDescription = stringResource(
                if (delta < 0) R.string.probe_temperature_decrease else R.string.probe_temperature_increase,
                label,
            ),
            modifier = Modifier.size(GrillyDimens.iconMd),
        )
    }
}
