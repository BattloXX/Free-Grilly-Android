package org.battlo.freegrilly

import org.battlo.freegrilly.service.MonitorConnectionAlert
import org.junit.Assert.*
import org.junit.Test

class MonitorConnectionAlertTest {
    @Test
    fun outageAlertsAtSixtySecondsWithoutAnotherStatusUpdate() {
        val alert = MonitorConnectionAlert()
        alert.onStatus(0, connected = true, hasConnectedProbe = true)
        alert.onStatus(10_000, connected = false, hasConnectedProbe = false)
        assertNull(alert.tick(69_999))
        assertEquals(MonitorConnectionAlert.Change.SHOW, alert.tick(70_000))
    }

    @Test
    fun oneAlertPerOutageAndClearsOnReconnect() {
        val alert = MonitorConnectionAlert()
        alert.onStatus(0, connected = true, hasConnectedProbe = true)
        alert.onStatus(10_000, connected = false, hasConnectedProbe = false)
        assertEquals(MonitorConnectionAlert.Change.SHOW, alert.tick(70_000))
        assertNull(alert.tick(71_000))
        alert.onStatus(75_000, connected = null, hasConnectedProbe = false)
        assertNull(alert.tick(76_000))
        assertEquals(
            MonitorConnectionAlert.Change.HIDE,
            alert.onStatus(80_000, connected = true, hasConnectedProbe = false),
        )
        alert.onStatus(90_000, connected = false, hasConnectedProbe = false)
        assertNull(alert.tick(149_999))
        assertEquals(MonitorConnectionAlert.Change.SHOW, alert.tick(150_000))
    }

    @Test
    fun reconnectBeforeSixtySecondsPreventsAlert() {
        val alert = MonitorConnectionAlert()
        alert.onStatus(0, connected = true, hasConnectedProbe = true)
        alert.onStatus(10_000, connected = false, hasConnectedProbe = false)
        assertNull(alert.onStatus(69_000, connected = true, hasConnectedProbe = true))
        assertNull(alert.tick(70_000))
    }

    @Test
    fun noAlertWhenNoProbeHasBeenConnected() {
        val alert = MonitorConnectionAlert()
        alert.onStatus(0, connected = true, hasConnectedProbe = false)
        alert.onStatus(10_000, connected = false, hasConnectedProbe = false)
        assertNull(alert.tick(70_000))
        assertNull(alert.tick(120_000))
    }
}
