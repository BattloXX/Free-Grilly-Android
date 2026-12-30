package org.battlo.freegrilly.domain

import kotlin.math.roundToInt

object TempUtils {
    fun celsiusToFahrenheit(celsius: Float): Float = celsius * 9f / 5f + 32f
    fun fahrenheitToCelsius(fahrenheit: Float): Float = (fahrenheit - 32f) * 5f / 9f

    fun format(celsius: Float, unit: String, decimals: Int = 1): String {
        val display = if (unit == "fahrenheit") celsiusToFahrenheit(celsius) else celsius
        val symbol = unitSymbol(unit)
        return if (decimals == 0) "${display.toInt()}°$symbol"
        else "%.${decimals}f°$symbol".format(display)
    }

    fun unitSymbol(unit: String): String = if (unit == "fahrenheit") "F" else "C"

    /** Map dBm to % via: percent = 140 + dBm, clamped 0-100 */
    fun dBmToPercent(dBm: Int): Int = (140 + dBm).coerceIn(0, 100)

    /** Decode history samples stored in tenths of a degree Celsius. */
    fun decodeRaw(raw: Int): Float = raw / 10f

    fun displayTemp(celsius: Float, unit: String): Float =
        if (unit == "fahrenheit") celsiusToFahrenheit(celsius) else celsius

    fun toCelsius(temperature: Float, unit: String): Float =
        if (unit == "fahrenheit") fahrenheitToCelsius(temperature) else temperature

    internal fun toCelsius(temperature: Double, unit: String): Double =
        if (unit == "fahrenheit") (temperature - 32.0) * 5.0 / 9.0 else temperature

    fun roundToTenth(temperature: Float): Float = (temperature * 10f).roundToInt() / 10f

    fun formatInput(celsius: Float, unit: String): String =
        roundToTenth(displayTemp(celsius, unit)).toString().removeSuffix(".0")

    /** Formats a temperature difference; unlike an absolute temperature no 32° offset applies. */
    fun formatOffset(celsius: Float, unit: String, decimals: Int = 1): String {
        val display = if (unit == "fahrenheit") celsius * 9f / 5f else celsius
        return "%+.${decimals}f °${unitSymbol(unit)}".format(display)
    }
}
