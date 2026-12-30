package org.battlo.freegrilly.domain

internal fun temperatureChartScale(
    readingMin: Float,
    readingMax: Float,
    targetTemp: Float?,
    minimumTemp: Float? = null,
): ClosedFloatingPointRange<Float> {
    val target = targetTemp?.takeIf { it > 0f }
    val minimum = minimumTemp?.takeIf { it > 0f && target != null }
    val lower = if (minimum != null) minOf(readingMin, minimum, requireNotNull(target)) else readingMin
    val upper = when {
        minimum != null -> maxOf(readingMax, minimum, requireNotNull(target) + 1f)
        target != null -> maxOf(readingMax, target + 1f)
        else -> readingMax + 1f
    }
    return lower..maxOf(upper, lower + 1f)
}
