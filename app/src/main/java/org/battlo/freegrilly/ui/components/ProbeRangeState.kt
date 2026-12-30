package org.battlo.freegrilly.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.ProbeState
import org.battlo.freegrilly.ui.theme.LocalGrillyColors

@Composable
internal fun ProbeRangeState(probe: Probe, style: TextStyle) {
    val colors = LocalGrillyColors.current
    val (label, color) = when (ProbeAlarm.state(probe)) {
        ProbeState.IN_RANGE -> R.string.alarm_in_range to colors.successGreen
        ProbeState.TOO_COLD -> R.string.alarm_too_cold to colors.criticalRed
        ProbeState.TOO_HOT -> R.string.alarm_too_hot to colors.criticalRed
        ProbeState.LID_OPEN -> R.string.alarm_lid_open to MaterialTheme.colorScheme.onSurfaceVariant
        else -> return
    }
    Text(text = stringResource(label), style = style, color = color)
}
