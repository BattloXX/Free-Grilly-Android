package org.battlo.freegrilly

import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.domain.AlarmReason
import org.battlo.freegrilly.domain.ProbeAlarmMonitor
import org.junit.Assert.*
import org.junit.Test

class ProbeAlarmMonitorTest {
    private val monitor = ProbeAlarmMonitor()
    private val target = Probe(id = 1, connected = true, targetTemperatureC = 80f)
    private val range = target.copy(minimumTemperatureC = 60f)

    private fun read(now: Long, probe: Probe, temperature: Float, alarm: Boolean = false, lidOpen: Boolean = false) {
        monitor.update(now, listOf(probe.copy(temperatureC = temperature, alarm = alarm, lidOpen = lidOpen)))
    }

    private fun pending(id: Int = 1) = monitor.unacknowledged[id]

    @Test
    fun firstTargetReadingAboveTargetDoesNotAlert() {
        read(0, target, 81f)
        read(1_000, target, 82f)
        assertNull(pending())
    }

    @Test
    fun firstRangeReadingAboveMaximumDoesNotAlert() {
        read(0, range, 81f)
        read(1_000, range, 82f)
        assertNull(pending())
    }

    @Test
    fun targetCrossingAlertsAtTheLimit() {
        read(0, target, 79f)
        read(1_000, target, 80f)
        assertEquals(AlarmReason.READY, pending()?.reason)
    }

    @Test
    fun rangeAlertsOnlyAboveMaximumAfterAnInRangeReading() {
        read(0, range, 75f)
        read(1_000, range, 80f)
        assertNull(pending())
        read(2_000, range, 81f)
        assertEquals(AlarmReason.TOO_HOT, pending()?.reason)
    }

    @Test
    fun lowRangeMustLastThirtySeconds() {
        read(0, range, 60f)
        read(1_000, range, 59f)
        read(30_999, range, 59f)
        assertNull(pending())
        read(31_000, range, 59f)
        assertEquals(AlarmReason.TOO_COLD, pending()?.reason)
    }

    @Test
    fun grillStillHeatingUpDoesNotAlertUntilItHasBeenInRange() {
        read(0, range, 20f)
        read(60_000, range, 40f)
        assertNull(pending())
        read(120_000, range, 65f)
        read(121_000, range, 59f)
        read(151_000, range, 59f)
        assertEquals(AlarmReason.TOO_COLD, pending()?.reason)
    }

    @Test
    fun openingLidRestartsLowRangeTimer() {
        read(0, range, 65f)
        read(1_000, range, 59f)
        read(20_000, range, 59f, lidOpen = true)
        read(60_000, range, 59f, lidOpen = true)
        assertNull(pending())
        read(61_000, range, 59f)
        read(90_999, range, 59f)
        assertNull(pending())
        read(91_000, range, 59f)
        assertEquals(AlarmReason.TOO_COLD, pending()?.reason)
    }

    @Test
    fun returnToMinimumRestartsLowRangeTimer() {
        read(0, range, 59f)
        read(29_000, range, 60f)
        read(30_000, range, 59f)
        read(59_999, range, 59f)
        assertNull(pending())
        read(60_000, range, 59f)
        assertEquals(AlarmReason.TOO_COLD, pending()?.reason)
    }

    @Test
    fun firmwareEdgeAlertsOnFirstReading() {
        read(0, target, 80f, alarm = true)
        assertEquals(AlarmReason.READY, pending()?.reason)
    }

    @Test
    fun alarmRemainsWhenFirmwareBeepEndsAfterThirtyFourSeconds() {
        read(0, target, 80f, alarm = true)
        val alarm = pending()
        read(34_000, target, 81f)
        assertNotNull(alarm)
        assertSame(alarm, pending())
    }

    @Test
    fun firmwareThenLocalDetectionReportsOnlyOnce() {
        read(0, target, 79f, alarm = true)
        val alarm = pending()
        read(1_000, target, 80f, alarm = true)
        assertSame(alarm, pending())
    }

    @Test
    fun localThenFirmwareDetectionReportsOnlyOnce() {
        read(0, target, 79f)
        read(1_000, target, 80f)
        val alarm = pending()
        read(2_000, target, 81f, alarm = true)
        assertSame(alarm, pending())
    }

    @Test
    fun simultaneousFirmwareAndLocalDetectionReportOnlyOnce() {
        read(0, target, 79f)
        read(1_000, target, 80f, alarm = true)
        val alarm = pending()
        read(2_000, target, 81f, alarm = true)
        assertNotNull(alarm)
        assertSame(alarm, pending())
    }

    @Test
    fun acknowledgmentDoesNotRearmSameEpisode() {
        read(0, target, 79f)
        read(1_000, target, 80f)
        monitor.acknowledge(1)
        read(2_000, target, 81f, alarm = true)
        read(36_000, target, 79f)
        read(37_000, target, 80f)
        assertNull(pending())
    }

    @Test
    fun firmwareCanBeepAgainInSameEpisode() {
        read(0, target, 80f, alarm = true)
        monitor.acknowledge(1)
        read(34_000, target, 81f)
        read(41_000, target, 81f, alarm = true)
        assertEquals(AlarmReason.READY, pending()?.reason)
    }

    @Test
    fun targetRearmsOnlyBelowTargetMinusTwo() {
        read(0, target, 80f, alarm = true)
        monitor.acknowledge(1)
        read(1_000, target, 78f)
        read(2_000, target, 80f)
        assertNull(pending())
        read(3_000, target, 77.9f)
        read(4_000, target, 80f)
        assertEquals(AlarmReason.READY, pending()?.reason)
    }

    @Test
    fun targetCannotRearmWhileFirmwareAlarmIsTrue() {
        read(0, target, 80f, alarm = true)
        monitor.acknowledge(1)
        read(1_000, target, 77f, alarm = true)
        read(2_000, target, 80f)
        assertNull(pending())
    }

    @Test
    fun rangeRearmsTwoDegreesInsideWideRange() {
        read(0, range, 75f)
        read(1_000, range, 81f)
        monitor.acknowledge(1)
        read(2_000, range, 79f)
        read(3_000, range, 81f)
        assertNull(pending())
        read(4_000, range, 78f)
        read(5_000, range, 81f)
        assertEquals(AlarmReason.TOO_HOT, pending()?.reason)
    }

    @Test
    fun rangeRearmsOneQuarterInsideNarrowRange() {
        val narrow = range.copy(minimumTemperatureC = 76f)
        read(0, narrow, 78f)
        read(1_000, narrow, 81f)
        monitor.acknowledge(1)
        read(2_000, narrow, 79.5f)
        read(3_000, narrow, 81f)
        assertNull(pending())
        read(4_000, narrow, 79f)
        read(5_000, narrow, 81f)
        assertEquals(AlarmReason.TOO_HOT, pending()?.reason)
    }

    @Test
    fun recoveryKeepsUnacknowledgedAlarm() {
        read(0, target, 80f, alarm = true)
        val alarm = pending()
        read(34_000, target, 77f)
        assertSame(alarm, pending())
    }

    @Test
    fun targetChangeClearsAlarmAndSetsNewBaseline() {
        read(0, target, 80f, alarm = true)
        val changed = target.copy(targetTemperatureC = 75f)
        read(1_000, changed, 80f, alarm = true)
        assertNull(pending())
        read(2_000, changed, 81f)
        assertNull(pending())
        read(3_000, changed, 74f)
        read(4_000, changed, 75f)
        assertEquals(AlarmReason.READY, pending()?.reason)
    }

    @Test
    fun minimumChangeClearsAlarmAndSetsNewBaseline() {
        read(0, range, 75f)
        read(1_000, range, 81f)
        val changed = range.copy(minimumTemperatureC = 70f)
        read(2_000, changed, 81f)
        assertNull(pending())
        read(3_000, changed, 75f)
        read(4_000, changed, 81f)
        assertEquals(AlarmReason.TOO_HOT, pending()?.reason)
    }

    @Test
    fun unpluggingClearsAlarmAndRepluggingSetsNewBaseline() {
        read(0, target, 81f, alarm = true)
        read(1_000, target.copy(connected = false), 81f)
        assertNull(pending())
        read(2_000, target, 81f)
        assertNull(pending())
    }

    @Test
    fun missingProbeClearsAlarm() {
        read(0, target, 81f, alarm = true)
        monitor.update(1_000, emptyList())
        assertNull(pending())
    }

    @Test
    fun targetCrossedDuringConnectionLossAlertsOnNextReading() {
        read(0, target, 79f)
        read(90_000, target, 81f)
        assertEquals(AlarmReason.READY, pending()?.reason)
    }

    @Test
    fun acknowledgmentOnlyRemovesSelectedProbe() {
        val first = target.copy(temperatureC = 80f, alarm = true)
        val second = first.copy(id = 2)
        monitor.update(0, listOf(first, second))
        monitor.acknowledge(1)
        assertEquals(setOf(2), monitor.unacknowledged.keys)
        monitor.acknowledge(null)
        assertTrue(monitor.unacknowledged.isEmpty())
    }

    @Test
    fun clearAllResetsEpisodesAndPendingAlarms() {
        read(0, target, 80f, alarm = true)
        monitor.clearAll()
        assertNull(pending())
        read(1_000, target, 80f, alarm = true)
        assertNotNull(pending())
    }
}
