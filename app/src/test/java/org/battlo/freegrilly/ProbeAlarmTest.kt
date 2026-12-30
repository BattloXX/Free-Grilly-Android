package org.battlo.freegrilly

import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.domain.AlarmMode
import org.battlo.freegrilly.domain.AlarmReason
import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.ProbeState
import org.junit.Assert.*
import org.junit.Test

class ProbeAlarmTest {
    private val range = Probe(1, connected = true, temperatureC = 100f,
        targetTemperatureC = 130f, minimumTemperatureC = 80f)
    private val target = range.copy(targetTemperatureC = 63f, minimumTemperatureC = 0f)

    @Test fun modes() {
        for (off in listOf(null, 0f, -1f)) {
            assertEquals(AlarmMode.OFF, ProbeAlarm.mode(range.copy(targetTemperatureC = off)))
        }
        for (noMinimum in listOf(null, 0f, -1f)) {
            assertEquals(AlarmMode.TARGET, ProbeAlarm.mode(target.copy(minimumTemperatureC = noMinimum)))
        }
        assertEquals(AlarmMode.RANGE, ProbeAlarm.mode(range))
    }

    @Test fun inactiveOrUnavailableProbesHaveNoState() {
        assertEquals(ProbeState.NONE, ProbeAlarm.state(range.copy(targetTemperatureC = 0f)))
        assertEquals(ProbeState.NONE, ProbeAlarm.state(range.copy(connected = false)))
        assertEquals(ProbeState.NONE, ProbeAlarm.state(range.copy(temperatureC = null)))
    }

    @Test fun targetStates() {
        assertEquals(ProbeState.HEATING, ProbeAlarm.state(target.copy(temperatureC = 62f)))
        assertEquals(ProbeState.READY, ProbeAlarm.state(target.copy(temperatureC = 63f)))
        assertEquals(ProbeState.READY, ProbeAlarm.state(target.copy(temperatureC = 64f)))
    }

    @Test fun rangeStates() {
        for (temperature in listOf(80f, 100f, 130f)) {
            assertEquals(ProbeState.IN_RANGE, ProbeAlarm.state(range.copy(temperatureC = temperature)))
        }
        val cold = range.copy(temperatureC = 79.9f)
        assertEquals(ProbeState.TOO_COLD, ProbeAlarm.state(cold))
        assertEquals(ProbeState.LID_OPEN, ProbeAlarm.state(cold.copy(lidOpen = true)))
        assertEquals(ProbeState.TOO_HOT, ProbeAlarm.state(range.copy(temperatureC = 130.1f, lidOpen = true)))
    }

    @Test fun labelsRoundAndUseTheDisplayUnit() {
        assertNull(ProbeAlarm.label(range.copy(targetTemperatureC = null), "celcius"))
        assertNull(ProbeAlarm.label(range.copy(targetTemperatureC = 0f), "fahrenheit"))
        val fractionalTarget = target.copy(targetTemperatureC = 62.6f)
        assertEquals("→ 63°C", ProbeAlarm.label(fractionalTarget, "celcius"))
        assertEquals("→ 145°F", ProbeAlarm.label(fractionalTarget, "fahrenheit"))
        val fractionalRange = range.copy(minimumTemperatureC = 79.8f, targetTemperatureC = 129.8f)
        assertEquals("80–130°C", ProbeAlarm.label(fractionalRange, "celcius"))
        assertEquals("176–266°F", ProbeAlarm.label(fractionalRange, "fahrenheit"))
    }

    @Test fun validatesLimitsInCelsius() {
        assertTrue(ProbeAlarm.isValid(AlarmMode.OFF, null, null))
        for (valid in listOf(1f, 300f)) {
            assertTrue(ProbeAlarm.isValid(AlarmMode.TARGET, valid, null))
        }
        for (invalid in listOf(null, 0.9f, 300.1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertFalse(ProbeAlarm.isValid(AlarmMode.TARGET, invalid, null))
        }
        assertTrue(ProbeAlarm.isValid(AlarmMode.RANGE, 300f, 1f))
        assertFalse(ProbeAlarm.isValid(AlarmMode.RANGE, 300f, 0.9f))
        assertFalse(ProbeAlarm.isValid(AlarmMode.RANGE, 300.1f, 1f))
        assertFalse(ProbeAlarm.isValid(AlarmMode.RANGE, 80f, 80f))
        assertFalse(ProbeAlarm.isValid(AlarmMode.RANGE, 80f, 81f))
        assertFalse(ProbeAlarm.isValid(AlarmMode.RANGE, 80f, null))
        assertFalse(ProbeAlarm.isValid(AlarmMode.RANGE, null, 1f))
    }

    @Test fun suggestsTenDegreesBelowTargetWithAFloorOfOne() {
        assertEquals(53f, ProbeAlarm.suggestedMinimum(63f), 0f)
        assertEquals(1f, ProbeAlarm.suggestedMinimum(10f), 0f)
        assertEquals(1f, ProbeAlarm.suggestedMinimum(1f), 0f)
    }

    @Test fun explainsFirmwareAlarmsEvenWhenTheReadingHasChanged() {
        assertNull(ProbeAlarm.reason(range.copy(temperatureC = 79f)))
        val raised = range.copy(alarm = true)
        assertEquals(AlarmReason.READY, ProbeAlarm.reason(target.copy(alarm = true, temperatureC = null)))
        assertEquals(AlarmReason.TOO_COLD, ProbeAlarm.reason(raised.copy(temperatureC = 79f, lidOpen = true)))
        assertEquals(AlarmReason.TOO_HOT, ProbeAlarm.reason(raised.copy(temperatureC = 131f)))
        for (temperature in listOf(null, 80f, 100f, 130f)) {
            assertEquals(AlarmReason.OUTSIDE_RANGE, ProbeAlarm.reason(raised.copy(temperatureC = temperature)))
        }
        assertNull(ProbeAlarm.reason(raised.copy(targetTemperatureC = 0f)))
    }
}
