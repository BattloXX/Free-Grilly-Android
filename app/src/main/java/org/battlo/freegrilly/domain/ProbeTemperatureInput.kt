package org.battlo.freegrilly.domain

import kotlin.math.roundToInt

internal fun stepProbeTemperature(input: String, delta: Int, unit: String): String {
    val bounds = ProbeAlarm.inputBounds(unit)
    val current = input.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
        ?: if (delta > 0) bounds.first.toDouble() - 1 else bounds.first.toDouble()
    return (current + delta).coerceIn(bounds.first.toDouble(), bounds.last.toDouble())
        .toString().removeSuffix(".0")
}

internal fun probeTargetPresets(unit: String): List<Int> =
    listOf(54, 57, 63, 74, 93).map { TempUtils.displayTemp(it.toFloat(), unit).roundToInt() }

internal fun probeRangePresets(unit: String): List<IntRange> =
    listOf(107..121, 80..130).map {
        TempUtils.displayTemp(it.first.toFloat(), unit).roundToInt()..
            TempUtils.displayTemp(it.last.toFloat(), unit).roundToInt()
    }
