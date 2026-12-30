package org.battlo.freegrilly.service

class MonitorConnectionAlert {
    enum class Change { SHOW, HIDE }

    private var hasSeenProbe = false
    private var disconnectedSince: Long? = null
    private var reported = false

    /** A loading state can occur during a reconnect attempt. Keep the outage until connected. */
    fun onStatus(now: Long, connected: Boolean?, hasConnectedProbe: Boolean): Change? = when (connected) {
        true -> {
            hasSeenProbe = hasSeenProbe || hasConnectedProbe
            disconnectedSince = null
            val wasReported = reported
            reported = false
            Change.HIDE.takeIf { wasReported }
        }
        false -> {
            disconnectedSince = disconnectedSince ?: now
            null
        }
        null -> null
    }

    fun tick(now: Long): Change? {
        val since = disconnectedSince ?: return null
        if (!hasSeenProbe || reported || now - since < 60_000L) return null
        reported = true
        return Change.SHOW
    }
}
