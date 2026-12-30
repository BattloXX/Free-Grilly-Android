package org.battlo.freegrilly.domain

import kotlin.math.roundToInt
import org.battlo.freegrilly.data.device.model.CookStep

const val MAX_TIMERS = 6
const val MAX_COOK_STEPS = 3

fun validTimerName(name: String): Boolean = name.toByteArray().size <= 24 && '\u0000' !in name

fun timerMinutes(text: String): Int? = text.toIntOrNull()?.takeIf { it in 1..1440 }

fun restMinutes(text: String): Int? = text.toIntOrNull()?.takeIf { it in 0..180 }

fun validStepTemperature(degrees: Int?, target: Float, alreadyStored: Boolean): Boolean =
    degrees != null && degrees >= 1 && (degrees < target || alreadyStored)

fun validStepAction(action: String): Boolean =
    action.toByteArray().size in 1..16 &&
        action.none { it < ' ' || it == '|' || it == ':' }

fun CookStep.editTemperature(unit: String): String =
    TempUtils.displayTemp(temperatureC, unit).roundToInt().toString()

/** Keep the original Celsius value when the displayed whole degrees were left alone. */
fun parseCookStep(
    action: String,
    degrees: String,
    unit: String,
    original: CookStep?,
): CookStep? {
    if (!validStepAction(action)) return null
    val whole = degrees.toIntOrNull()?.takeIf { it >= 1 } ?: return null
    if (original != null && whole.toString() == original.editTemperature(unit)) {
        return original.copy(action = action)
    }
    return CookStep(action, TempUtils.toCelsius(whole.toFloat(), unit))
}
