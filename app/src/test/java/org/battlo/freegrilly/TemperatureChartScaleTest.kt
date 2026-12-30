package org.battlo.freegrilly

import org.battlo.freegrilly.domain.temperatureChartScale
import org.junit.Assert.assertEquals
import org.junit.Test

class TemperatureChartScaleTest {
    @Test fun noTargetUsesReadingsOnly() {
        assertEquals(80f..91f, temperatureChartScale(80f, 90f, null))
        assertEquals((-12f)..-5f, temperatureChartScale(-12f, -6f, 0f, 5f))
        assertEquals(80f..81f, temperatureChartScale(80f, 80f, null))
    }

    @Test fun targetKeepsExistingScale() {
        assertEquals(80f..131f, temperatureChartScale(80f, 90f, 130f))
        assertEquals(80f..90f, temperatureChartScale(80f, 90f, 70f))
    }

    @Test fun rangeIncludesBothLimitsAndReadings() {
        assertEquals(80f..131f, temperatureChartScale(90f, 120f, 130f, 80f))
        assertEquals(80f..150f, temperatureChartScale(140f, 150f, 130f, 80f))
        assertEquals(55f..131f, temperatureChartScale(55f, 70f, 130f, 80f))
    }
}
