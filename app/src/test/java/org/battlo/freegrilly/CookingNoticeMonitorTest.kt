package org.battlo.freegrilly

import org.battlo.freegrilly.data.Capabilities
import org.battlo.freegrilly.data.device.model.DeviceIdentity
import org.battlo.freegrilly.data.device.model.GrillState
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.data.device.model.StepAlert
import org.battlo.freegrilly.domain.CookingNoticeKind.*
import org.battlo.freegrilly.domain.CookingNoticeMonitor
import org.battlo.freegrilly.domain.StepAlertMonitor
import org.junit.Assert.*
import org.junit.Test

class CookingNoticeMonitorTest {
    private val monitor = CookingNoticeMonitor()
    private val probe = Probe(1, connected = true, temperatureC = 60f, targetTemperatureC = 70f)

    private fun read(now: Long, probe: Probe) = monitor.update(now, GrillState(probes = listOf(probe))).map { it.kind }

    @Test fun almostReadyTriggersWithinFiveDegreesAndRearmsAtSeven() {
        assertTrue(read(0, probe).isEmpty())
        assertEquals(listOf(ALMOST_READY), read(1_000, probe.copy(temperatureC = 65f)))
        assertTrue(read(2_000, probe.copy(temperatureC = 64f)).isEmpty())
        assertTrue(read(3_000, probe.copy(temperatureC = 66f)).isEmpty())
        assertTrue(read(4_000, probe.copy(temperatureC = 63f)).isEmpty())
        assertEquals(listOf(ALMOST_READY), read(5_000, probe.copy(temperatureC = 68f)))
        assertTrue(read(6_000, probe.copy(temperatureC = 70f)).isEmpty())
        assertTrue(read(7_000, probe.copy(temperatureC = 69f, minimumTemperatureC = 60f)).isEmpty())
    }

    @Test fun stallNeedsSustainedRecovery() {
        assertTrue(read(0, probe).isEmpty())
        assertEquals(listOf(STALLED), read(1_000, probe.copy(stalled = true)))
        assertTrue(read(2_000, probe.copy(stalled = false)).isEmpty())
        assertTrue(read(3_000, probe.copy(stalled = true)).isEmpty())
        assertTrue(read(4_000, probe.copy(stalled = false)).isEmpty())
        assertTrue(read(14_000, probe.copy(stalled = false)).isEmpty())
        assertEquals(listOf(STALLED), read(15_000, probe.copy(stalled = true)))
    }

    @Test fun lidNeedsFourMinutesAndOneAlertPerOpening() {
        val open = probe.copy(lidOpen = true, minimumTemperatureC = 50f)
        assertTrue(read(0, open).isEmpty())
        assertTrue(read(239_999, open).isEmpty())
        assertEquals(listOf(LID_OPEN), read(240_000, open))
        assertTrue(read(360_000, open).isEmpty())
        assertTrue(read(361_000, open.copy(lidOpen = false)).isEmpty())
        assertTrue(read(362_000, open).isEmpty())
        assertEquals(listOf(LID_OPEN), read(602_000, open))
    }

    @Test fun batteryThresholdsHaveHysteresisAndDoNotAlertWhileCharging() {
        fun battery(percent: Int, charging: Boolean = false) =
            monitor.update(0, GrillState(batteryPercentage = percent, batteryCharging = charging))
                .map { it.batteryThreshold }

        assertTrue(battery(20).isEmpty())
        assertEquals(listOf(20), battery(19))
        assertTrue(battery(21).isEmpty())
        assertTrue(battery(19).isEmpty())
        assertTrue(battery(10).isEmpty())
        assertEquals(listOf(10), battery(9))
        assertTrue(battery(11).isEmpty())
        assertTrue(battery(9).isEmpty())
        assertTrue(battery(13).isEmpty())
        assertEquals(listOf(10), battery(9))
        assertTrue(battery(8, charging = true).isEmpty())
        assertEquals(listOf(10), battery(8))
    }

    @Test fun shutdownNeedsCapabilityAndRearmsOnlyAfterTheCountdownResets() {
        val identity = DeviceIdentity(capabilities = setOf(Capabilities.AUTO_OFF))
        fun seconds(value: Int?, enabled: Boolean = true) = monitor.update(0, GrillState(
            identity = if (enabled) identity else DeviceIdentity(), autoOffSeconds = value,
        )).map { it.kind }
        assertTrue(seconds(299, enabled = false).isEmpty())
        assertTrue(seconds(300).isEmpty())
        assertEquals(listOf(AUTO_OFF), seconds(299))
        assertTrue(seconds(310).isEmpty())
        assertTrue(seconds(290).isEmpty())
        assertTrue(seconds(330).isEmpty())
        assertEquals(listOf(AUTO_OFF), seconds(299))
    }

    @Test fun unpluggingRequiresPriorCookingAndDebouncesReconnection() {
        val unplugged = probe.copy(connected = false)
        assertTrue(read(0, unplugged).isEmpty())
        assertTrue(read(1_000, probe).isEmpty())
        assertEquals(listOf(UNPLUGGED), read(2_000, unplugged))
        assertTrue(read(3_000, unplugged).isEmpty())
        assertTrue(read(4_000, probe).isEmpty())
        assertTrue(read(5_000, unplugged).isEmpty())
        assertTrue(read(6_000, probe).isEmpty())
        assertTrue(read(16_000, probe).isEmpty())
        assertEquals(listOf(UNPLUGGED), read(17_000, unplugged))
        assertTrue(read(18_000, probe.copy(temperatureC = 70f)).isEmpty())
        assertTrue(read(19_000, unplugged).isEmpty())
    }

    @Test fun stepAlertsReportEachFirmwareEdgeOnce() {
        val steps = StepAlertMonitor()
        val wrap = probe.copy(stepAlert = StepAlert(0, "Wrap"))
        val flip = probe.copy(stepAlert = StepAlert(1, "Flip"))
        assertTrue(steps.update(listOf(probe)).isEmpty())
        assertEquals("Wrap", steps.update(listOf(wrap)).single().second.action)
        assertTrue(steps.update(listOf(wrap)).isEmpty())
        assertEquals("Flip", steps.update(listOf(flip)).single().second.action)
        assertTrue(steps.update(listOf(flip)).isEmpty())
        assertTrue(steps.update(listOf(probe)).isEmpty())
        assertEquals("Wrap", steps.update(listOf(wrap)).single().second.action)
    }
}
