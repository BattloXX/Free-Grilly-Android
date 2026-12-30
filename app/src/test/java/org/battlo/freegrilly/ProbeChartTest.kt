package org.battlo.freegrilly

import org.battlo.freegrilly.data.history.TempSample
import org.battlo.freegrilly.domain.nearestProbeChartSample
import org.battlo.freegrilly.domain.probeChartSegments
import org.battlo.freegrilly.domain.probeChartTicks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeChartTest {
    @Test
    fun ticksCoverReadingsAndLimitsInDisplayUnit() {
        assertEquals(listOf(20f, 40f, 60f, 80f, 100f), probeChartTicks(23f, 99f, null, null, "celcius"))
        assertEquals(listOf(50f, 100f, 150f, 200f, 250f), probeChartTicks(23f, 99f, null, null, "fahrenheit"))
    }

    @Test
    fun constantAndNegativeReadingsStillHaveAnEvenScale() {
        val ticks = probeChartTicks(-7f, -7f, null, null, "celcius")
        assertTrue(ticks.first() <= -7f && ticks.last() >= -7f)
        assertTrue(ticks.first() < ticks.last())
        ticks.zipWithNext().forEach { (low, high) -> assertEquals(0.5f, high - low, 0.0001f) }
    }

    @Test
    fun targetAndRangeLinesStayVisibleOutsideReadings() {
        val targetTicks = probeChartTicks(85f, 100f, 54f, null, "celcius")
        assertTrue(targetTicks.first() <= 54f)
        val rangeTicks = probeChartTicks(95f, 100f, 130f, 80f, "celcius")
        assertTrue(rangeTicks.first() <= 80f && rangeTicks.last() >= 130f)
    }

    @Test
    fun touchSelectionUsesAnActualReading() {
        val first = TempSample(100L, 30f)
        val last = TempSample(200L, 80f)
        val samples = listOf(first, last)
        assertEquals(first, nearestProbeChartSample(samples, 0L))
        assertEquals(first, nearestProbeChartSample(samples, 130L))
        assertEquals(last, nearestProbeChartSample(samples, 160L))
        assertEquals(last, nearestProbeChartSample(samples, 250L))
    }

    @Test
    fun onlyGapsOverTwoMinutesSplitTheLine() {
        val samples = listOf(0L, 120_000L, 240_001L, 250_000L).map { TempSample(it, 30f) }
        assertEquals(listOf(samples.take(2), samples.drop(2)), probeChartSegments(samples))
        assertEquals(emptyList<List<TempSample>>(), probeChartSegments(emptyList()))
    }
}
