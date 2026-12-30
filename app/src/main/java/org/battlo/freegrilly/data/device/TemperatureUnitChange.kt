package org.battlo.freegrilly.data.device

import org.battlo.freegrilly.data.api.models.ProbeConfig
import org.battlo.freegrilly.domain.TempUtils

internal enum class TemperatureUnitStep { UNIT, TARGETS }

internal fun temperatureUnitSteps(from: String, to: String): List<TemperatureUnitStep> = when {
    from == to -> emptyList()
    to == "fahrenheit" -> listOf(TemperatureUnitStep.TARGETS, TemperatureUnitStep.UNIT)
    else -> listOf(TemperatureUnitStep.UNIT, TemperatureUnitStep.TARGETS)
}

internal fun Float.alarmThresholdC(unit: String): Float =
    if (this <= 0f) 0f else TempUtils.toCelsius(this, unit)

internal fun Float.deviceAlarmThreshold(unit: String, from: String = "celcius"): Float =
    if (this <= 0f) 0f else TempUtils.roundToTenth(TempUtils.displayTemp(TempUtils.toCelsius(this, from), unit))

internal fun ProbeConfig.convertTargets(from: String, to: String): ProbeConfig = copy(
    targetTemperature = targetTemperature.deviceAlarmThreshold(to, from),
    minimumTemperature = minimumTemperature.deviceAlarmThreshold(to, from),
)
