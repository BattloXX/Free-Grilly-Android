package org.battlo.freegrilly

import org.battlo.freegrilly.domain.AlarmMode
import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.TempUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeAlarmTemperatureInputTest {
    @Test fun `Fahrenheit prefill uses at most one decimal and omits trailing zero`() {
        assertEquals("140", TempUtils.formatInput(60f, "fahrenheit"))
        assertEquals("140.2", TempUtils.formatInput(60.1f, "fahrenheit"))
        assertEquals("60", TempUtils.formatInput(60f, "celcius"))
    }

    @Test fun `Fahrenheit input parses to Celsius before validation`() {
        val target = ProbeAlarm.parseInput("140", "fahrenheit")
        val minimum = ProbeAlarm.parseInput("122,9", "fahrenheit")
        assertEquals(60f, requireNotNull(target), 0f)
        assertEquals(50.5f, requireNotNull(minimum), 0f)
        assertTrue(ProbeAlarm.isValid(AlarmMode.RANGE, target, minimum))
        assertFalse(ProbeAlarm.isValid(AlarmMode.RANGE, minimum, target))
        assertNull(ProbeAlarm.parseInput("NaN", "fahrenheit"))
    }

    @Test fun `Fahrenheit display bounds and minimum suggestion use whole numbers`() {
        assertEquals(34..572, ProbeAlarm.inputBounds("fahrenheit"))
        assertEquals(1..300, ProbeAlarm.inputBounds("celcius"))
        assertEquals("122", ProbeAlarm.suggestedMinimumInput(60f, "fahrenheit"))
        assertEquals("50", ProbeAlarm.suggestedMinimumInput(60f, "celcius"))
    }

    @Test fun `Celsius limits remain valid after Fahrenheit prefill and input`() {
        val minimum = ProbeAlarm.parseInput(TempUtils.formatInput(1f, "fahrenheit"), "fahrenheit")
        val maximum = ProbeAlarm.parseInput(TempUtils.formatInput(300f, "fahrenheit"), "fahrenheit")
        assertEquals(1f, requireNotNull(minimum), 0f)
        assertEquals(300f, requireNotNull(maximum), 0f)
        assertTrue(ProbeAlarm.isValid(AlarmMode.RANGE, maximum, minimum))
        assertFalse(ProbeAlarm.isValid(AlarmMode.TARGET, ProbeAlarm.parseInput("573", "fahrenheit"), null))
    }
}
