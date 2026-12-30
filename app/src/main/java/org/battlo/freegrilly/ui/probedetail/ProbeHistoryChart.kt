package org.battlo.freegrilly.ui.probedetail

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.data.history.Downsample
import org.battlo.freegrilly.data.history.TempSample
import org.battlo.freegrilly.domain.AlarmMode
import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.TempUtils
import org.battlo.freegrilly.domain.nearestProbeChartSample
import org.battlo.freegrilly.domain.probeChartSegments
import org.battlo.freegrilly.domain.probeChartTicks
import java.text.SimpleDateFormat
import java.util.Date

@Composable
internal fun ProbeHistoryChart(samples: List<TempSample>, probe: Probe, unit: String, color: Color) {
    val context = LocalContext.current
    val clock = remember(context) { DateFormat.getTimeFormat(context) }
    val date = remember(context) { DateFormat.getDateFormat(context) }
    val preciseClock = remember(context) {
        val locale = context.resources.configuration.locales[0]
        val skeleton = if (DateFormat.is24HourFormat(context)) "Hms" else "hms"
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
    }
    val start = samples.first().tsMs
    val end = samples.last().tsMs
    val span = (end - start).coerceAtLeast(1L)
    val mode = ProbeAlarm.mode(probe)
    val target = probe.targetTemperatureC?.takeIf { mode != AlarmMode.OFF && it.isFinite() }
    val minimum = probe.minimumTemperatureC?.takeIf { mode == AlarmMode.RANGE && it.isFinite() }
    val lowest = remember(samples) { samples.minOf { it.value } }
    val highest = remember(samples) { samples.maxOf { it.value } }
    val ticks = probeChartTicks(lowest, highest, target, minimum, unit)
    val segments = remember(samples) {
        probeChartSegments(samples).map { Downsample.minMax(it, 300) }
    }
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val targetColor = MaterialTheme.colorScheme.primary
    val minimumColor = MaterialTheme.colorScheme.tertiary
    val cursorColor = MaterialTheme.colorScheme.onSurface
    val dashes = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 6f)) }
    val dots = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 5f)) }
    var selectedTime by remember(start) { mutableStateOf<Long?>(null) }
    val selected = selectedTime?.let { nearestProbeChartSample(samples, it) }

    fun dateTime(ts: Long): String = "${date.format(Date(ts))}, ${preciseClock.format(Date(ts))}"
    val summary = stringResource(
        R.string.probe_chart_summary, dateTime(start), dateTime(end),
        TempUtils.format(lowest, unit), TempUtils.format(highest, unit),
    )
    val symbol = TempUtils.unitSymbol(unit)
    val limitLabel = if (minimum == null) R.string.probe_target_value else R.string.probe_chart_maximum

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (minimum != null) {
            ChartLimit(
                stringResource(R.string.probe_chart_minimum, TempUtils.format(minimum, unit)),
                minimumColor, dots,
            )
        }
        if (target != null) {
            ChartLimit(stringResource(limitLabel, TempUtils.format(target, unit)), targetColor, dashes)
        }

        Row(verticalAlignment = Alignment.Top) {
            Column(
                Modifier.height(180.dp).padding(end = 8.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                ticks.asReversed().forEach { tick ->
                    Text(
                        "${TempUtils.formatInput(TempUtils.toCelsius(tick, unit), unit)}°$symbol",
                        style = MaterialTheme.typography.labelSmall,
                        color = axisColor,
                    )
                }
            }

            val selectAt: (Float, Int) -> Unit = { x, width ->
                selectedTime = start + (span * (x / width).coerceIn(0f, 1f).toDouble()).toLong()
            }
            val select by rememberUpdatedState(selectAt)
            Column(Modifier.weight(1f)) {
                Canvas(
                    Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = summary }
                        .pointerInput(Unit) { detectTapGestures { select(it.x, size.width) } }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(onDragStart = { select(it.x, size.width) }) { change, _ ->
                                select(change.position.x, size.width)
                            }
                        },
                ) {
                    val inset = 8.dp.toPx()
                    fun xOf(ts: Long): Float = (ts - start).toFloat() / span * size.width
                    fun yDisplay(value: Float): Float = size.height - inset -
                        (value - ticks.first()) / (ticks.last() - ticks.first()) * (size.height - 2 * inset)
                    fun yOf(value: Float): Float = yDisplay(TempUtils.displayTemp(value, unit))

                    ticks.forEach {
                        val y = yDisplay(it)
                        drawLine(gridColor, Offset(0f, y), Offset(size.width, y))
                    }
                    minimum?.let {
                        val y = yOf(it)
                        drawLine(minimumColor, Offset(0f, y), Offset(size.width, y), 2.dp.toPx(), pathEffect = dots)
                    }
                    target?.let {
                        val y = yOf(it)
                        drawLine(targetColor, Offset(0f, y), Offset(size.width, y), 2.dp.toPx(), pathEffect = dashes)
                    }
                    segments.forEach { segment ->
                        val first = segment.first()
                        if (segment.size == 1) {
                            drawCircle(color, 2.dp.toPx(), Offset(xOf(first.tsMs), yOf(first.value)))
                        } else {
                            val path = Path().apply {
                                moveTo(xOf(first.tsMs), yOf(first.value))
                                for (i in 1 until segment.size) lineTo(xOf(segment[i].tsMs), yOf(segment[i].value))
                            }
                            drawPath(path, color, style = Stroke(2.dp.toPx()))
                        }
                    }
                    selected?.let {
                        val x = xOf(it.tsMs)
                        drawLine(cursorColor, Offset(x, inset), Offset(x, size.height - inset), 1.dp.toPx())
                        drawCircle(cursorColor, 4.dp.toPx(), Offset(x, yOf(it.value)))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val times = if (start == end) listOf(start) else listOf(start, start + span / 2, end)
                    times.forEach {
                        Text(clock.format(Date(it)), style = MaterialTheme.typography.labelSmall, color = axisColor)
                    }
                }
            }
        }

        selected?.let {
            Text(
                stringResource(R.string.probe_chart_reading, dateTime(it.tsMs), TempUtils.format(it.value, unit)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun ChartLimit(label: String, color: Color, effect: PathEffect) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(24.dp, 8.dp)) {
            drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), pathEffect = effect)
        }
        Text(label)
    }
}
