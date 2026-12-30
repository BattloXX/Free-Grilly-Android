package org.battlo.freegrilly.domain

import org.battlo.freegrilly.data.Capabilities
import org.battlo.freegrilly.data.device.model.GrillState
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.data.device.model.StepAlert

enum class CookingNoticeKind {
    ALMOST_READY, STALLED, LID_OPEN, BATTERY, AUTO_OFF, UNPLUGGED,
}

data class CookingNotice(val kind: CookingNoticeKind, val probe: Probe? = null, val batteryThreshold: Int = 0)

/** The firmware reports an open lid for five minutes by default, so the notice has to come earlier. */
private const val LID_NOTICE_MS = 240_000L

class CookingNoticeMonitor {
    private class Episode {
        private var active = false

        fun update(trigger: Boolean, recovered: Boolean): Boolean {
            if (recovered) active = false
            if (active || !trigger) return false
            active = true
            return true
        }
    }

    private class Reading(val target: Float, val minimum: Float) {
        val almost = Episode()
        val stall = Episode()
        val lid = Episode()
        var lidSince: Long? = null
        var stallClearedSince: Long? = null
        var cooking = false
        var connectedSince: Long? = null
        var unplugged = false
        var lastConnected: Probe? = null
    }

    private val probes = mutableMapOf<Int, Reading>()
    private val lowBattery = Episode()
    private val criticalBattery = Episode()
    private val shutdown = Episode()

    fun update(now: Long, status: GrillState): List<CookingNotice> = buildList {
        val battery = status.batteryPercentage?.takeIf { it in 0..100 }
        val discharging = status.batteryCharging == false
        val charging = status.batteryCharging == true
        val low = lowBattery.update(discharging && battery != null && battery < 20,
            charging || battery != null && battery >= 23)
        val critical = criticalBattery.update(discharging && battery != null && battery < 10,
            charging || battery != null && battery >= 13)
        if (critical || low) {
            add(CookingNotice(CookingNoticeKind.BATTERY, batteryThreshold = if (critical) 10 else 20))
        }
        if (Capabilities.AUTO_OFF in status.identity.capabilities) {
            val seconds = status.autoOffSeconds
            if (shutdown.update(seconds != null && seconds in 0..299, seconds == null || seconds >= 330)) {
                add(CookingNotice(CookingNoticeKind.AUTO_OFF))
            }
        }

        val current = status.probes.associateBy { it.id }
        for (id in probes.keys.toList() + (current.keys - probes.keys)) {
            val probe = current[id]
            if (probe?.connected != true) {
                val previous = probes[id] ?: continue
                val lastConnected = previous.lastConnected
                if (previous.cooking && !previous.unplugged && lastConnected != null) {
                    add(CookingNotice(CookingNoticeKind.UNPLUGGED, lastConnected))
                    previous.unplugged = true
                }
                previous.cooking = false
                previous.connectedSince = null
                previous.lidSince = null
                previous.stallClearedSince = null
                continue
            }
            val target = probe.resolvedTargetTemperature
            val minimum = probe.resolvedMinimumTemperature
            val reading = probes[id]?.takeIf { it.target == target && it.minimum == minimum }
                ?: Reading(target, minimum).also { probes[id] = it }
            val since = reading.connectedSince ?: now.also { reading.connectedSince = it }
            if (now - since >= 10_000) reading.unplugged = false
            val targetMode = ProbeAlarm.mode(probe) == AlarmMode.TARGET
            val distance = probe.temperatureC?.takeIf { it.isFinite() }?.let { target - it }
            reading.cooking = when (ProbeAlarm.mode(probe)) {
                AlarmMode.OFF -> false
                AlarmMode.RANGE -> true
                AlarmMode.TARGET -> distance != null && distance > 0
            }
            reading.lastConnected = probe
            if (reading.almost.update(targetMode && distance != null && distance > 0 && distance <= 5,
                    distance != null && distance >= 7)) {
                add(CookingNotice(CookingNoticeKind.ALMOST_READY, probe))
            }
            val stallCleared = if (probe.stalled == false) {
                reading.stallClearedSince ?: now.also { reading.stallClearedSince = it }
            } else null
            reading.stallClearedSince = stallCleared
            if (reading.stall.update(targetMode && probe.stalled == true,
                    stallCleared != null && now - stallCleared >= 10_000)) {
                add(CookingNotice(CookingNoticeKind.STALLED, probe))
            }
            if (!probe.lidOpen) reading.lidSince = null
            val lidSince = if (probe.lidOpen) reading.lidSince ?: now.also { reading.lidSince = it } else null
            if (reading.lid.update(lidSince != null && now - lidSince >= LID_NOTICE_MS, !probe.lidOpen)) {
                add(CookingNotice(CookingNoticeKind.LID_OPEN, probe))
            }
        }
    }
}

class StepAlertMonitor {
    private val previous = mutableMapOf<Int, StepAlert>()

    fun update(probes: List<Probe>): List<Pair<Probe, StepAlert>> = buildList {
        probes.forEach { probe ->
            val alert = probe.stepAlert
            if (alert == null) {
                previous.remove(probe.id)
            } else if (probe.connected && previous.put(probe.id, alert) != alert) {
                add(probe to alert)
            }
        }
    }
}
