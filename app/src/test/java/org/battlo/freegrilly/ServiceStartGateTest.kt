package org.battlo.freegrilly

import org.battlo.freegrilly.service.ServiceStartGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceStartGateTest {
    private val gate = ServiceStartGate()

    @Test
    fun stopDuringStartIsHeldBackUntilTheServiceStarted() {
        gate.onStartRequested()
        assertFalse(gate.stopNow())
        assertFalse(gate.onStarted())
        assertTrue(gate.stopNow())
    }

    @Test
    fun aNewStartOverridesAHeldBackStop() {
        gate.onStartRequested()
        gate.stopNow()
        gate.onStartRequested()
        assertTrue(gate.onStarted())
    }

    @Test
    fun aFailedStartDoesNotBlockStopping() {
        gate.onStartRequested()
        gate.onStartFailed()
        assertTrue(gate.stopNow())
        assertTrue(gate.onStarted())
    }
}
