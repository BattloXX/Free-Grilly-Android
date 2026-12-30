package org.battlo.freegrilly.domain

import org.battlo.freegrilly.data.device.model.Probe
import kotlin.math.roundToInt

enum class AlarmMode { OFF, TARGET, RANGE }

enum class ProbeState { NONE, HEATING, READY, IN_RANGE, TOO_COLD, TOO_HOT, LID_OPEN }

enum class AlarmReason { READY, TOO_COLD, TOO_HOT, OUTSIDE_RANGE }

object ProbeAlarm {
    private const val MIN_TEMPERATURE_C = 1f
    private const val MAX_TEMPERATURE_C = 300f

    fun mode(probe: Probe): AlarmMode = when {
        probe.resolvedTargetTemperature <= 0f -> AlarmMode.OFF
        probe.resolvedMinimumTemperature > 0f -> AlarmMode.RANGE
        else -> AlarmMode.TARGET
    }

    fun state(probe: Probe): ProbeState {
        val temperature = probe.temperatureC ?: return ProbeState.NONE
        if (!probe.connected) return ProbeState.NONE
        return when (mode(probe)) {
            AlarmMode.OFF -> ProbeState.NONE
            AlarmMode.TARGET -> if (temperature >= probe.resolvedTargetTemperature) ProbeState.READY else ProbeState.HEATING
            AlarmMode.RANGE -> when {
                temperature < probe.resolvedMinimumTemperature -> if (probe.lidOpen) ProbeState.LID_OPEN else ProbeState.TOO_COLD
                temperature > probe.resolvedTargetTemperature -> ProbeState.TOO_HOT
                else -> ProbeState.IN_RANGE
            }
        }
    }

    fun label(probe: Probe, unit: String): String? {
        val temperatureLabel = temperatureLabel(probe, unit) ?: return null
        return if (mode(probe) == AlarmMode.TARGET) "→ $temperatureLabel" else temperatureLabel
    }

    fun temperatureLabel(probe: Probe, unit: String): String? {
        val mode = mode(probe)
        if (mode == AlarmMode.OFF) return null
        val target = TempUtils.displayTemp(probe.resolvedTargetTemperature, unit).roundToInt()
        val symbol = TempUtils.unitSymbol(unit)
        if (mode == AlarmMode.TARGET) return "$target°$symbol"
        val minimum = TempUtils.displayTemp(probe.resolvedMinimumTemperature, unit).roundToInt()
        return "$minimum–$target°$symbol"
    }

    fun isValid(mode: AlarmMode, targetC: Float?, minimumC: Float?): Boolean = when (mode) {
        AlarmMode.OFF -> true
        AlarmMode.TARGET -> targetC != null && targetC in MIN_TEMPERATURE_C..MAX_TEMPERATURE_C
        AlarmMode.RANGE -> targetC != null && minimumC != null && targetC <= MAX_TEMPERATURE_C &&
            minimumC >= MIN_TEMPERATURE_C && minimumC < targetC
    }

    fun suggestedMinimum(targetC: Float): Float = maxOf(MIN_TEMPERATURE_C, targetC - 10f)

    fun parseInput(input: String, unit: String): Float? = input.replace(',', '.').toDoubleOrNull()
        ?.let { TempUtils.toCelsius(it, unit).toFloat() }?.takeIf { it.isFinite() }

    fun inputBounds(unit: String): IntRange =
        TempUtils.displayTemp(MIN_TEMPERATURE_C, unit).roundToInt()..
            TempUtils.displayTemp(MAX_TEMPERATURE_C, unit).roundToInt()

    fun suggestedMinimumInput(targetC: Float?, unit: String): String =
        TempUtils.displayTemp(suggestedMinimum(targetC ?: 0f), unit).roundToInt().toString()

    /** Describes an alarm already raised by the firmware. */
    fun reason(probe: Probe): AlarmReason? {
        if (!probe.alarm) return null
        return when (mode(probe)) {
            AlarmMode.OFF -> null
            AlarmMode.TARGET -> AlarmReason.READY
            AlarmMode.RANGE -> {
                val temperature = probe.temperatureC
                when {
                    temperature == null -> AlarmReason.OUTSIDE_RANGE
                    temperature < probe.resolvedMinimumTemperature -> AlarmReason.TOO_COLD
                    temperature > probe.resolvedTargetTemperature -> AlarmReason.TOO_HOT
                    else -> AlarmReason.OUTSIDE_RANGE
                }
            }
        }
    }
}
