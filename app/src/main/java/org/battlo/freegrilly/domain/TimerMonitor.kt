package org.battlo.freegrilly.domain

import kotlin.math.abs
import org.battlo.freegrilly.data.device.model.DeviceTimer

data class TrackedTimer(val token: Int, val timer: DeviceTimer, val deadlineMs: Long) {
    fun remainingSeconds(now: Long): Int =
        ((deadlineMs - now).coerceAtLeast(0) + 999).div(1000).toInt()
}

/** Firmware IDs identify slots within a boot. A phone token identifies one countdown. */
class TimerMonitor {
    private companion object {
        /** A response can arrive this much later than the grill measured the remaining time. */
        const val MAX_RESPONSE_DELAY_MS = 10_000L
    }

    private data class Entry(val reading: TrackedTimer, var reported: Boolean = false)

    private class DeviceReadings {
        var lastReadingAt: Long? = null
        var lastUptime: Long? = null
        var tracked = emptyMap<Int, Entry>()
    }

    private var nextToken = 0
    private val devices = mutableMapOf<String, DeviceReadings>()
    private var readings = DeviceReadings()
    private var tracked: Map<Int, Entry>
        get() = readings.tracked
        set(value) { readings.tracked = value }
    private val pending = linkedMapOf<Int, TrackedTimer>()
    val running: List<TrackedTimer> get() = tracked.values.filterNot { it.reported }.map { it.reading }
    val unacknowledged: List<TrackedTimer> get() = pending.values.toList()
    val occupiedSlots: Int get() = tracked.size

    fun update(now: Long, uptimeSeconds: Long?, timers: List<DeviceTimer>) {
        // A slow response makes the boot look a few seconds later than it was. Only a boot after
        // the previous reading is a real restart.
        val reboot = uptimeSeconds != null && (
            readings.lastUptime?.let { uptimeSeconds < it } == true ||
                readings.lastReadingAt?.let { now - uptimeSeconds * 1000 > it } == true
            )
        if (uptimeSeconds != null) {
            readings.lastUptime = uptimeSeconds
            readings.lastReadingAt = now
        }

        val previous = tracked.toMutableMap()
        tracked = timers.associate { timer ->
            val sameId = previous[timer.id]
            val match = if (reboot) {
                // A restored countdown can have a different ID. A finished slot is never restored.
                val secondsRun = if (timer.done) timer.lengthSeconds else timer.lengthSeconds - timer.remainingSeconds
                val wasRunningBeforeBoot = secondsRun > requireNotNull(uptimeSeconds) + 1
                val candidates = previous.values.filter {
                    wasRunningBeforeBoot && !it.reading.timer.done && compatible(it, timer) &&
                        if (timer.done) it.reading.deadlineMs <= now + 999
                        else abs(it.reading.deadlineMs - deadline(now, timer)) <= 2_000
                }
                candidates.singleOrNull()
            } else {
                sameId?.takeIf {
                    compatible(it, timer) && (timer.done || (!it.reading.timer.done &&
                        deadline(now, timer) <= it.reading.deadlineMs + MAX_RESPONSE_DELAY_MS))
                }
            }
            if (match != null) previous.remove(match.reading.timer.id)
            val entry = entry(now, timer, match)
            if (timer.done) finish(entry)
            timer.id to entry
        }
        previous.values.filter { now >= it.reading.deadlineMs }.forEach(::finish)
    }

    /** The POST response is already a reading, even if the next status request fails. */
    fun started(now: Long, timer: DeviceTimer) {
        tracked = tracked + (timer.id to entry(now, timer))
    }

    fun tick(now: Long) {
        tracked.values.filter { now >= it.reading.deadlineMs }.forEach(::finish)
    }

    fun cancel(token: Int) {
        tracked = tracked.filterValues { it.reading.token != token }
    }

    fun acknowledge(token: Int) {
        pending.remove(token)
    }

    fun selectDevice(deviceKey: String?) {
        readings = if (deviceKey == null) DeviceReadings() else devices.getOrPut(deviceKey) { DeviceReadings() }
    }

    private fun compatible(entry: Entry, timer: DeviceTimer): Boolean {
        val previous = entry.reading.timer
        return previous.name == timer.name && previous.probeId == timer.probeId &&
            previous.lengthSeconds == timer.lengthSeconds
    }

    private fun entry(now: Long, timer: DeviceTimer, match: Entry? = null): Entry =
        Entry(TrackedTimer(match?.reading?.token ?: ++nextToken, timer, deadline(now, timer)), match?.reported == true)

    private fun deadline(now: Long, timer: DeviceTimer): Long = now + timer.remainingSeconds.coerceAtLeast(0) * 1000L

    private fun finish(entry: Entry) {
        if (entry.reported) return
        entry.reported = true
        pending[entry.reading.token] = entry.reading
    }
}
