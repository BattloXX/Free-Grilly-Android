package org.battlo.freegrilly.domain

import org.battlo.freegrilly.data.device.model.Probe

/** Call only with actual probe readings. A lost connection is not a reading. */
class ProbeAlarmMonitor {
    class Alarm(val probe: Probe, val reason: AlarmReason?)

    private class Episode {
        var firmwareSeen = false
    }

    private class Reading(val target: Float, val minimum: Float) {
        var temperature: Float? = null
        var firmwareAlarm = false
        var episode: Episode? = null
        var coldSince: Long? = null
        /** Local range alarms need one reading inside first: a grill still heating up is no alarm. */
        var wasInRange = false
    }

    private val readings = mutableMapOf<Int, Reading>()
    private val pending = mutableMapOf<Int, Alarm>()
    val unacknowledged: Map<Int, Alarm> get() = pending.toMap()

    fun update(now: Long, probes: List<Probe>) {
        val connected = probes.filter { it.connected }
        val connectedIds = connected.mapTo(mutableSetOf()) { it.id }
        readings.keys.retainAll(connectedIds)
        pending.keys.retainAll(connectedIds)
        connected.forEach { updateProbe(now, it) }
    }

    fun acknowledge(probeId: Int?) {
        if (probeId == null) pending.clear() else pending.remove(probeId)
    }

    fun clearAll() {
        readings.clear()
        pending.clear()
    }

    private fun updateProbe(now: Long, probe: Probe) {
        val target = probe.resolvedTargetTemperature
        val minimum = probe.resolvedMinimumTemperature
        val oldReading = readings[probe.id]
        val reading = if (oldReading != null && oldReading.target == target && oldReading.minimum == minimum) {
            oldReading
        } else {
            pending.remove(probe.id)
            Reading(target, minimum).also {
                it.firmwareAlarm = oldReading?.firmwareAlarm == true
                readings[probe.id] = it
            }
        }

        val mode = ProbeAlarm.mode(probe)
        val current = probe.temperatureC
        val previous = reading.temperature
        val localReason = when (mode) {
            AlarmMode.OFF -> null
            AlarmMode.TARGET ->
                AlarmReason.READY.takeIf { previous != null && previous < target && current != null && current >= target }
            AlarmMode.RANGE -> rangeReason(now, reading, probe)
        }

        val firmwareEdge = probe.alarm && !reading.firmwareAlarm
        val episode = reading.episode
        if (episode == null && (firmwareEdge || localReason != null)) {
            reading.episode = Episode().apply { firmwareSeen = firmwareEdge }
            pending[probe.id] = Alarm(probe, localReason ?: ProbeAlarm.reason(probe))
        } else if (firmwareEdge && episode != null) {
            if (episode.firmwareSeen) pending[probe.id] = Alarm(probe, ProbeAlarm.reason(probe))
            episode.firmwareSeen = true
        }

        if (!probe.alarm && hasRecovered(mode, current, minimum, target)) {
            reading.episode = null
        }
        reading.firmwareAlarm = probe.alarm
        if (current != null) reading.temperature = current
    }

    private fun rangeReason(now: Long, reading: Reading, probe: Probe): AlarmReason? {
        val current = probe.temperatureC
        if (current != null && current in reading.minimum..reading.target) reading.wasInRange = true

        if (current == null || current >= reading.minimum || probe.lidOpen) {
            reading.coldSince = null
            return AlarmReason.TOO_HOT.takeIf { current != null && reading.wasInRange && current > reading.target }
        }

        if (!reading.wasInRange) return null
        val since = reading.coldSince ?: now.also { reading.coldSince = it }
        return AlarmReason.TOO_COLD.takeIf { now - since >= 30_000L }
    }

    private fun hasRecovered(mode: AlarmMode, current: Float?, minimum: Float, target: Float): Boolean =
        when (mode) {
            AlarmMode.OFF -> true
            AlarmMode.TARGET -> current != null && current < target - 2f
            AlarmMode.RANGE -> {
                val margin = minOf(2f, (target - minimum) / 4f)
                current != null && current in (minimum + margin)..(target - margin)
            }
        }
}
