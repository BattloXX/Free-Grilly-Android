package org.battlo.freegrilly

import org.battlo.freegrilly.service.MonitorAutoStop
import org.junit.Assert.*
import org.junit.Test

class MonitorAutoStopTest {
    @Test
    fun disconnectedBeforeTimeoutKeepsMonitoring() {
        val state = MonitorAutoStop.update(MonitorAutoStop.State(), 100L, true, false)
        assertNull(MonitorAutoStop.reason(state, 100L + MonitorAutoStop.TIMEOUT_MS - 1))
    }

    @Test
    fun disconnectedAtTimeoutStopsMonitoring() {
        val state = MonitorAutoStop.update(MonitorAutoStop.State(), 100L, true, false)
        assertEquals(MonitorAutoStop.Reason.DISCONNECTED, MonitorAutoStop.reason(state, 100L + MonitorAutoStop.TIMEOUT_MS))
        assertEquals(MonitorAutoStop.Reason.DISCONNECTED, MonitorAutoStop.reason(state, 101L + MonitorAutoStop.TIMEOUT_MS))
    }

    @Test
    fun connectedResetsDisconnectionTimer() {
        val disconnected = MonitorAutoStop.update(MonitorAutoStop.State(), 0L, true, false)
        val connected = MonitorAutoStop.update(disconnected, 500L, false, true)
        assertNull(connected.disconnectedSince)
        assertNull(MonitorAutoStop.reason(connected, MonitorAutoStop.TIMEOUT_MS))
        val disconnectedAgain = MonitorAutoStop.update(connected, MonitorAutoStop.TIMEOUT_MS, true, false)
        assertNull(MonitorAutoStop.reason(disconnectedAgain, MonitorAutoStop.TIMEOUT_MS + 1))
    }

    @Test
    fun connectedWithoutProbesStopsAtTimeout() {
        val state = MonitorAutoStop.update(MonitorAutoStop.State(), 0L, false, false)
        assertNull(MonitorAutoStop.reason(state, MonitorAutoStop.TIMEOUT_MS - 1))
        assertEquals(MonitorAutoStop.Reason.NO_PROBES, MonitorAutoStop.reason(state, MonitorAutoStop.TIMEOUT_MS))
    }

    @Test
    fun connectedProbeResetsNoProbeTimer() {
        val empty = MonitorAutoStop.update(MonitorAutoStop.State(), 0L, false, false)
        val withProbe = MonitorAutoStop.update(empty, 500L, false, true)
        assertNull(withProbe.noProbesSince)
        assertNull(MonitorAutoStop.reason(withProbe, MonitorAutoStop.TIMEOUT_MS))
    }

    @Test
    fun repeatedStatesDoNotRestartTimers() {
        val first = MonitorAutoStop.update(MonitorAutoStop.State(), 0L, true, false)
        val repeated = MonitorAutoStop.update(first, MonitorAutoStop.TIMEOUT_MS, true, false)
        assertEquals(MonitorAutoStop.Reason.DISCONNECTED, MonitorAutoStop.reason(repeated, MonitorAutoStop.TIMEOUT_MS))
    }

    @Test
    fun noProbeTimerSurvivesConnectionChanges() {
        val empty = MonitorAutoStop.update(MonitorAutoStop.State(), 0L, false, false)
        val disconnected = MonitorAutoStop.update(empty, 500L, true, false)
        val reconnected = MonitorAutoStop.update(disconnected, 1_000L, false, false)
        assertEquals(MonitorAutoStop.Reason.NO_PROBES, MonitorAutoStop.reason(reconnected, MonitorAutoStop.TIMEOUT_MS))
    }

    @Test
    fun disconnectedAtNoProbeDeadlineReportsLostConnection() {
        val empty = MonitorAutoStop.update(MonitorAutoStop.State(), 0L, false, false)
        val disconnected = MonitorAutoStop.update(empty, MonitorAutoStop.TIMEOUT_MS - 1, true, false)
        assertEquals(MonitorAutoStop.Reason.DISCONNECTED, MonitorAutoStop.reason(disconnected, MonitorAutoStop.TIMEOUT_MS))
    }
}
