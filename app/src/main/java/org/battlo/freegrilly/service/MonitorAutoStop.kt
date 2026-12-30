package org.battlo.freegrilly.service

object MonitorAutoStop {
    const val TIMEOUT_MS = 30 * 60_000L

    enum class Reason { DISCONNECTED, NO_PROBES }

    data class State(
        val disconnectedSince: Long? = null,
        val noProbesSince: Long? = null,
    )

    fun update(previous: State, now: Long, disconnected: Boolean, hasConnectedProbe: Boolean): State = State(
        disconnectedSince = if (disconnected) previous.disconnectedSince ?: now else null,
        noProbesSince = if (!hasConnectedProbe) previous.noProbesSince ?: now else null,
    )

    fun reason(state: State, now: Long): Reason? {
        val disconnected = state.disconnectedSince
        val noProbes = state.noProbesSince
        val expired = (disconnected != null && now - disconnected >= TIMEOUT_MS) ||
            (noProbes != null && now - noProbes >= TIMEOUT_MS)
        if (!expired) return null
        return if (disconnected != null) Reason.DISCONNECTED else Reason.NO_PROBES
    }
}
