package org.battlo.freegrilly

import org.battlo.freegrilly.service.MonitoringOnOpen
import org.battlo.freegrilly.service.monitoringOnOpen
import org.junit.Assert.assertEquals
import org.junit.Test

class MonitoringRecoveryTest {
    @Test
    fun resumesAnInterruptedServiceForTheSelectedGrill() {
        assertEquals(MonitoringOnOpen.RESUME_INTERRUPTED, decide())
        assertEquals(MonitoringOnOpen.NONE, decide(runningOrStarting = true))
    }

    @Test
    fun explicitAndAutomaticEndsDoNotTriggerRecovery() {
        assertEquals(MonitoringOnOpen.START, decide(wasRunning = false, firstStart = true))
        assertEquals(MonitoringOnOpen.NONE, decide(wasRunning = false, firstStart = false))
    }

    @Test
    fun onlyRealSelectedGrillsWithMonitoringEnabledCanRecover() {
        assertEquals(MonitoringOnOpen.NONE, decide(enabled = false))
        assertEquals(MonitoringOnOpen.NONE, decide(selected = null))
        assertEquals(MonitoringOnOpen.NONE, decide(demo = true))
        assertEquals(MonitoringOnOpen.NONE, decide(recorded = "other"))
    }

    @Test
    fun coldLaunchWithoutARecordedRunStartsSilently() {
        assertEquals(MonitoringOnOpen.START, decide(recorded = null, firstStart = true))
        assertEquals(MonitoringOnOpen.NONE, decide(recorded = null, firstStart = false))
    }

    private fun decide(
        enabled: Boolean = true,
        selected: String? = "grill",
        demo: Boolean = false,
        recorded: String? = "grill",
        wasRunning: Boolean = true,
        runningOrStarting: Boolean = false,
        firstStart: Boolean = false,
    ) = monitoringOnOpen(enabled, selected, demo, recorded, wasRunning, runningOrStarting, firstStart)
}
