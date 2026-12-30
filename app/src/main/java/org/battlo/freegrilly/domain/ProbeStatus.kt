package org.battlo.freegrilly.domain

import org.battlo.freegrilly.data.device.model.Probe

enum class ProbeStatus {
    IDLE, HEATING, ALMOST, READY, IN_RANGE, ALARM, OFFLINE;

    companion object {
        fun from(probe: Probe, unacknowledgedAlarm: Boolean): ProbeStatus {
            if (!probe.connected) return OFFLINE
            if (unacknowledgedAlarm) return ALARM
            return when (ProbeAlarm.state(probe)) {
                ProbeState.NONE -> IDLE
                ProbeState.HEATING -> if (probe.resolvedTargetTemperature - probe.resolvedTemperature <= 5f) {
                    ALMOST
                } else {
                    HEATING
                }
                ProbeState.READY -> READY
                ProbeState.IN_RANGE -> IN_RANGE
                ProbeState.TOO_COLD, ProbeState.TOO_HOT, ProbeState.LID_OPEN -> ALARM
            }
        }
    }
}

fun connectedProbes(probes: List<Probe>, unacknowledgedAlarmIds: Set<Int>): List<Probe> =
    probes.filter { it.connected }.sortedWith(
        compareBy<Probe> { it.id !in unacknowledgedAlarmIds }.thenBy { it.id },
    )

fun probeProgress(probe: Probe, firstTemperatureC: Float?): Float? {
    val current = probe.temperatureC?.takeIf { it.isFinite() } ?: return null
    if (!probe.connected) return null
    val target = probe.resolvedTargetTemperature.takeIf { it.isFinite() } ?: return null
    val start = when (ProbeAlarm.mode(probe)) {
        AlarmMode.OFF -> return null
        AlarmMode.RANGE -> probe.resolvedMinimumTemperature.takeIf { it < target } ?: return null
        AlarmMode.TARGET -> firstTemperatureC?.takeIf { it.isFinite() && it < target }
            ?: minOf(20f, target - 5f)
    }
    return ((current - start) / (target - start)).coerceIn(0f, 1f)
}
