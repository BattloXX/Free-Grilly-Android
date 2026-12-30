package org.battlo.freegrilly.service

/**
 * Android crashes the app if a foreground service is stopped before it called startForeground.
 * A stop during that window is therefore held back until the service reports that it started.
 */
internal class ServiceStartGate {
    private var starting = false
    private var stopRequested = false

    fun onStartRequested() {
        starting = true
        stopRequested = false
    }

    fun onStartFailed() {
        starting = false
        stopRequested = false
    }

    /** True if the service may be stopped right away. */
    fun stopNow(): Boolean {
        if (starting) stopRequested = true
        return !starting
    }

    /** True if the service should keep running. */
    fun onStarted(): Boolean {
        val keepRunning = !stopRequested
        starting = false
        stopRequested = false
        return keepRunning
    }
}
