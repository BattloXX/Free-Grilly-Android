package org.battlo.freegrilly

import org.battlo.freegrilly.domain.AlarmMode
import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.probeRangePresets
import org.battlo.freegrilly.domain.probeTargetPresets
import org.battlo.freegrilly.domain.stepProbeTemperature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeTemperatureStepTest {
    @Test
    fun stepsUseOneDegreeInEitherDisplayUnit() {
        assertEquals("55.5", stepProbeTemperature("54,5", 1, "celcius"))
        assertEquals("129", stepProbeTemperature("130", -1, "fahrenheit"))
        val before = requireNotNull(ProbeAlarm.parseInput("130", "fahrenheit"))
        val after = requireNotNull(ProbeAlarm.parseInput(stepProbeTemperature("130", 1, "fahrenheit"), "fahrenheit"))
        assertEquals(5f / 9f, after - before, 0.0001f)
    }

    @Test
    fun stepsSeedEmptyInputAndStayWithinAlarmBounds() {
        assertEquals("1", stepProbeTemperature("", 1, "celcius"))
        assertEquals("300", stepProbeTemperature("300", 1, "celcius"))
        assertEquals("34", stepProbeTemperature("34", -1, "fahrenheit"))
        assertEquals("572", stepProbeTemperature("572", 1, "fahrenheit"))
    }

    @Test
    fun presetsUseDisplayUnitsAndPassProbeAlarmValidation() {
        assertEquals(listOf(54, 57, 63, 74, 93), probeTargetPresets("celcius"))
        assertEquals(listOf(129, 135, 145, 165, 199), probeTargetPresets("fahrenheit"))
        assertEquals(listOf(225..250, 176..266), probeRangePresets("fahrenheit"))
        for (unit in listOf("celcius", "fahrenheit")) {
            for (preset in probeRangePresets(unit)) {
                val min = ProbeAlarm.parseInput(preset.first.toString(), unit)
                val max = ProbeAlarm.parseInput(preset.last.toString(), unit)
                assertTrue(ProbeAlarm.isValid(AlarmMode.RANGE, max, min))
            }
        }
    }
}
