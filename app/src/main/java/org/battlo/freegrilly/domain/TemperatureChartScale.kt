package org.battlo.freegrilly.domain

import org.battlo.freegrilly.data.history.TempSample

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

/** Evenly spaced, rounded ticks in the display unit, with all readings and limits inside. */
internal fun probeChartTicks(
    readingMinC: Float,
    readingMaxC: Float,
    targetC: Float?,
    minimumC: Float?,
    unit: String,
): List<Float> {
    val lower = minOf(readingMinC, targetC ?: readingMinC)
    val boundsC = temperatureChartScale(lower, readingMaxC, targetC, minimumC)
    val low = TempUtils.displayTemp(boundsC.start, unit).toDouble()
    val high = TempUtils.displayTemp(boundsC.endInclusive, unit).toDouble()
    val roughStep = (high - low).coerceAtLeast(1.0) / 4
    val magnitude = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(roughStep)))
    val step = listOf(1, 2, 5, 10).first { it * magnitude >= roughStep } * magnitude
    val first = kotlin.math.floor(low / step).toInt()
    val last = maxOf(first + 1, kotlin.math.ceil(high / step).toInt())
    return (first..last).map { (it * step).toFloat() }
}

internal fun probeChartSegments(samples: List<TempSample>): List<List<TempSample>> = buildList {
    if (samples.isEmpty()) return@buildList
    var first = 0
    for (index in 1 until samples.size) {
        if (samples[index].tsMs - samples[index - 1].tsMs > 120_000L) {
            add(samples.subList(first, index))
            first = index
        }
    }
    add(samples.subList(first, samples.size))
}


internal fun nearestProbeChartSample(samples: List<TempSample>, time: Long): TempSample? {
    val index = samples.binarySearchBy(time) { it.tsMs }
    if (index >= 0) return samples[index]
    val next = -index - 1
    val before = samples.getOrNull(next - 1) ?: return samples.getOrNull(next)
    val after = samples.getOrNull(next) ?: return before
    return if (time - before.tsMs <= after.tsMs - time) before else after
}
