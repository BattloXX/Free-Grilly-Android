package org.battlo.freegrilly.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.domain.AlarmMode
import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.ProbeState
import org.battlo.freegrilly.domain.ProbeStatus
import org.battlo.freegrilly.domain.TempUtils
import org.battlo.freegrilly.domain.customProbeName
import org.battlo.freegrilly.domain.finishTime
import org.battlo.freegrilly.domain.probeProgress
import org.battlo.freegrilly.ui.theme.GrillyDimens
import org.battlo.freegrilly.ui.theme.LocalGrillyColors
import java.text.DateFormat
import kotlin.math.roundToInt

@Composable
fun ProbeCard(
    probe: Probe,
    unit: String,
    historyData: List<Float>,
    firstTemperatureC: Float?,
    unacknowledgedAlarm: Boolean,
    stale: Boolean,
    etaEnabled: Boolean,
    readingAtMs: Long,
    clock: DateFormat,
    onClick: () -> Unit,
    stepsEnabled: Boolean = false,
) {
    val colors = LocalGrillyColors.current
    val status = if (stale) ProbeStatus.OFFLINE else ProbeStatus.from(probe, unacknowledgedAlarm)
    val temperatureColor = when (status) {
        ProbeStatus.IDLE, ProbeStatus.HEATING -> colors.tempDisplay
        ProbeStatus.ALMOST -> colors.warningAmber
        ProbeStatus.READY, ProbeStatus.IN_RANGE -> colors.successGreen
        ProbeStatus.ALARM -> colors.criticalRed
        ProbeStatus.OFFLINE -> colors.probeInactive
    }

    val name = customProbeName(probe) ?: stringResource(R.string.probe_slot, probe.id)
    val temperature = probe.temperatureC?.let { TempUtils.format(it, unit, 1) }
        ?: stringResource(R.string.status_value_unknown)
    val statusLabel = probeStatusLabel(probe, status, unacknowledgedAlarm)
    val mode = ProbeAlarm.mode(probe)
    val threshold = ProbeAlarm.temperatureLabel(probe, unit)?.let {
        stringResource(if (mode == AlarmMode.TARGET) R.string.probe_target_value else R.string.probe_range_value, it)
    }
    val eta = probe.etaSeconds?.takeIf { etaEnabled && mode == AlarmMode.TARGET && it > 0 }
    val remaining = eta?.let { remainingTime(it, probe.etaRough) }
    val finish = eta?.let { finishTime(readingAtMs, it, clock) }?.let {
        stringResource(R.string.probe_finish_time, it)
    }
    val progress = probeProgress(probe, firstTemperatureC)
    val progressLabel = progress?.let {
        stringResource(
            if (mode == AlarmMode.RANGE) R.string.probe_range_progress else R.string.probe_target_progress,
            (it * 100).roundToInt(),
        )
    }
    val stepAlert = probe.stepAlert?.takeIf { stepsEnabled && !stale && probe.connected }?.let {
        stringResource(R.string.step_now, it.action)
    }
    val nextStep = probe.nextStep?.takeIf { stepsEnabled }?.let {
        val degrees = TempUtils.displayTemp(it.temperatureC, unit).roundToInt()
        stringResource(R.string.step_next, it.action, degrees, TempUtils.unitSymbol(unit))
    }
    val announcement = listOfNotNull(name, temperature, statusLabel, threshold, progressLabel, remaining, finish, stepAlert, nextStep)
        .joinToString(". ")
    Card(
        onClick = onClick,
        enabled = !stale,
        border = BorderStroke(
            1.dp,
            if (status == ProbeStatus.ALARM) temperatureColor else MaterialTheme.colorScheme.outlineVariant,
        ),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContentColor = colors.probeInactive,
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = announcement }.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(
                temperature,
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                color = temperatureColor,
            )
            IconLabel(
                statusLabel, probeStatusIcon(status),
                style = MaterialTheme.typography.labelLarge,
                color = temperatureColor,
            )
            if (threshold != null) IconLabel(threshold, R.drawable.ic_target)
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    color = temperatureColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    drawStopIndicator = {},
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (remaining != null) IconLabel(remaining, R.drawable.ic_hourglass)
            if (finish != null) IconLabel(finish, R.drawable.ic_clock)
            if (stepAlert != null) IconLabel(stepAlert, R.drawable.ic_bell_ringing, style = MaterialTheme.typography.titleSmall)
            if (nextStep != null) IconLabel(nextStep, R.drawable.ic_list_check)
            if (historyData.size > 2) {
                Sparkline(
                    data = historyData,
                    targetTemp = probe.targetTemperatureC,
                    minimumTemp = probe.minimumTemperatureC,
                    color = temperatureColor,
                    rangeColor = if (stale) colors.probeInactive else colors.successGreen,
                    modifier = Modifier.fillMaxWidth().height(36.dp),
                )
            }
        }
    }
}

@DrawableRes
internal fun probeStatusIcon(status: ProbeStatus): Int = when (status) {
    ProbeStatus.IDLE -> R.drawable.ic_temperature
    ProbeStatus.HEATING -> R.drawable.ic_trending_up
    ProbeStatus.ALMOST -> R.drawable.ic_flame
    ProbeStatus.READY, ProbeStatus.IN_RANGE -> R.drawable.ic_circle_check
    ProbeStatus.OFFLINE -> R.drawable.ic_plug_connected_x
    ProbeStatus.ALARM -> R.drawable.ic_bell_ringing
}

@Composable
internal fun probeStatusLabel(probe: Probe, status: ProbeStatus, unacknowledgedAlarm: Boolean): String =
    stringResource(
        when (status) {
            ProbeStatus.IDLE -> R.string.probe_idle
            ProbeStatus.HEATING -> R.string.probe_heating
            ProbeStatus.ALMOST -> R.string.probe_almost
            ProbeStatus.READY -> R.string.probe_ready
            ProbeStatus.IN_RANGE -> R.string.alarm_in_range
            ProbeStatus.OFFLINE -> R.string.probe_offline
            ProbeStatus.ALARM -> if (unacknowledgedAlarm) R.string.probe_alarm_pending else when (ProbeAlarm.state(probe)) {
                ProbeState.TOO_COLD -> R.string.alarm_too_cold
                ProbeState.TOO_HOT -> R.string.alarm_too_hot
                ProbeState.LID_OPEN -> R.string.alarm_lid_open
                else -> R.string.probe_alarm_pending
            }
        },
    )

@Composable
internal fun remainingTime(seconds: Int, rough: Boolean): String {
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    val duration = when {
        hours > 0 && minutes > 0 -> stringResource(R.string.eta_hours_minutes, hours, minutes)
        hours > 0 -> stringResource(R.string.eta_hours, hours)
        minutes > 0 -> stringResource(R.string.eta_minutes, minutes)
        else -> stringResource(R.string.eta_less_than_minute)
    }
    return stringResource(if (rough) R.string.eta_rough_remaining else R.string.eta_remaining, duration)
}
