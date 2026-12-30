package org.battlo.freegrilly

import org.battlo.freegrilly.data.device.model.DeviceTimer
import org.battlo.freegrilly.domain.TimerMonitor
import org.junit.Assert.*
import org.junit.Test

class TimerMonitorTest {
    private val timer = DeviceTimer(1, "Flip", 60, 60, false, null)
    private val monitor = TimerMonitor()

    @Test fun countdownReconcilesAndUsesMonotonicTime() {
        monitor.started(0, timer)
        val token = monitor.running.single().token
        assertEquals(55, monitor.running.single().remainingSeconds(5_001))
        monitor.update(5_000, 20, listOf(timer.copy(remainingSeconds = 53)))
        assertEquals(53, monitor.running.single().remainingSeconds(5_000))
        assertEquals(token, monitor.running.single().token)
    }

    @Test fun expirationDuringGapIsReportedOnceAndSurvivesRemoval() {
        monitor.update(0, 100, listOf(timer.copy(remainingSeconds = 3)))
        monitor.tick(2_999)
        assertTrue(monitor.unacknowledged.isEmpty())
        monitor.tick(3_000)
        val token = monitor.unacknowledged.single().token
        monitor.update(8_000, 108, listOf(timer.copy(remainingSeconds = 0, done = true)))
        assertEquals(token, monitor.unacknowledged.single().token)
        monitor.acknowledge(token)
        monitor.update(9_000, 109, listOf(timer.copy(remainingSeconds = 0, done = true)))
        monitor.update(10_000, 110, emptyList())
        assertTrue(monitor.unacknowledged.isEmpty())
    }

    @Test fun missingExpiredTimerIsReportedEvenWithoutTick() {
        monitor.update(0, 100, listOf(timer.copy(remainingSeconds = 3)))
        monitor.update(8_000, 108, emptyList())
        monitor.tick(30_000)
        assertEquals(1, monitor.unacknowledged.size)
    }

    @Test fun cancellationAndEarlyRemovalDoNotRing() {
        monitor.started(0, timer)
        monitor.cancel(monitor.running.single().token)
        monitor.tick(60_000)
        monitor.update(60_001, 600, listOf(timer))
        monitor.update(62_000, 602, emptyList())
        monitor.tick(180_000)
        assertTrue(monitor.unacknowledged.isEmpty())
    }

    @Test fun reusedIdAfterRebootProducesANewAlarm() {
        monitor.update(0, 100, listOf(timer.copy(remainingSeconds = 0, done = true)))
        val old = monitor.unacknowledged.single()
        monitor.update(5_000, 1, listOf(timer))
        val new = monitor.running.single()
        assertNotEquals(old.token, new.token)
        monitor.tick(65_000)
        assertEquals(listOf(old.token, new.token), monitor.unacknowledged.map { it.token })
        monitor.acknowledge(old.token)
        assertEquals(new.token, monitor.unacknowledged.single().token)
    }

    @Test fun rebootCanRestoreARunningCountdownUnderAnotherId() {
        monitor.update(0, 100, listOf(timer.copy(remainingSeconds = 33)))
        val token = monitor.running.single().token
        monitor.update(4_000, 1, listOf(timer.copy(id = 3, remainingSeconds = 29)))
        assertEquals(token, monitor.running.single().token)
        assertEquals(3, monitor.running.single().timer.id)
        monitor.tick(33_000)
        assertEquals(token, monitor.unacknowledged.single().token)
    }

    @Test fun slowResponsesNeitherRepeatAnAlarmNorReplaceACountdown() {
        val done = timer.copy(remainingSeconds = 0, done = true)
        monitor.update(0, 100, listOf(done, timer.copy(id = 2, remainingSeconds = 40)))
        val finished = monitor.unacknowledged.single().token
        val running = monitor.running.single().token
        monitor.acknowledge(finished)
        // Measured at 5 s, received at 9 s. The next response is quick again.
        monitor.update(9_000, 105, listOf(done, timer.copy(id = 2, remainingSeconds = 35)))
        monitor.update(10_000, 110, listOf(done, timer.copy(id = 2, remainingSeconds = 30)))
        assertTrue(monitor.unacknowledged.isEmpty())
        assertEquals(running, monitor.running.single().token)
    }

    @Test fun restartDuringALongGapIsRecognizedDespiteAHigherUptime() {
        val done = timer.copy(remainingSeconds = 0, done = true)
        monitor.update(0, 100, listOf(done))
        monitor.acknowledge(monitor.unacknowledged.single().token)
        monitor.update(600_000, 200, listOf(done))
        assertEquals(1, monitor.unacknowledged.size)
    }

    @Test fun switchingDevicesDoesNotDropOrRepeatACompletion() {
        val done = timer.copy(remainingSeconds = 0, done = true)
        monitor.selectDevice("grill-a")
        monitor.update(0, 100, listOf(done))
        val token = monitor.unacknowledged.single().token
        monitor.selectDevice("grill-b")
        assertEquals(token, monitor.unacknowledged.single().token)
        monitor.acknowledge(token)
        monitor.selectDevice("grill-a")
        monitor.update(10_000, 110, listOf(done))
        assertTrue(monitor.unacknowledged.isEmpty())
    }
}
