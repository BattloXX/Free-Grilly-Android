package org.battlo.freegrilly

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.runBlocking
import org.battlo.freegrilly.data.ConnectResult
import org.battlo.freegrilly.data.connectWithFallback
import org.battlo.freegrilly.data.isDeviceSwitch
import org.junit.Assert.*
import org.junit.Test

class DeviceSwitchTest {
    @Test
    fun onlyAConfirmedDifferentDeviceOrDemoRequiresClearingAlarms() {
        assertFalse(isDeviceSwitch("old", "old", wasDemo = false))
        assertFalse(isDeviceSwitch("old", null, wasDemo = false))
        assertTrue(isDeviceSwitch("old", "new", wasDemo = false))
        assertTrue(isDeviceSwitch("demo", null, wasDemo = true))
    }

    @Test
    fun failedSwitchRestoresThePreviousConnectionBeforeReturning() = runBlocking {
        var active = "old"
        val result = connectWithFallback(restore = { active = "old" }) {
            active = "new"
            ConnectResult(false)
        }
        assertFalse(result.success)
        assertEquals("old", active)
    }

    @Test
    fun successfulSwitchKeepsTheNewConnection() = runBlocking {
        var restored = false
        val result = connectWithFallback(restore = { restored = true }) { ConnectResult(true) }
        assertTrue(result.success)
        assertFalse(restored)
    }

    @Test
    fun cancellationRestoresThePreviousConnectionAndPropagates() = runBlocking {
        var restored = false
        val cancellation = CancellationException("cancelled")
        try {
            connectWithFallback(restore = { restored = true }) { throw cancellation }
            fail("Expected cancellation")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
        assertTrue(restored)
    }

    @Test
    fun cancelledConnectionCanSuspendWhileRestoringThePreviousDevice() = runBlocking {
        var restored = false
        val attempt = launch(start = CoroutineStart.UNDISPATCHED) {
            connectWithFallback(
                restore = {
                    yield()
                    restored = true
                },
            ) { awaitCancellation() }
        }
        attempt.cancelAndJoin()
        assertTrue(restored)
    }
}
