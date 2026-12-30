package org.battlo.freegrilly.service

internal enum class MonitoringOnOpen { NONE, START, RESUME_INTERRUPTED }

internal fun monitoringOnOpen(
    enabled: Boolean,
    selectedDevice: String?,
    demo: Boolean,
    recordedDevice: String?,
    wasRunning: Boolean,
    runningOrStarting: Boolean,
    allowFirstStart: Boolean,
): MonitoringOnOpen = when {
    !enabled || selectedDevice.isNullOrBlank() || demo || runningOrStarting -> MonitoringOnOpen.NONE
    recordedDevice == selectedDevice && wasRunning -> MonitoringOnOpen.RESUME_INTERRUPTED
    // A fresh launch always starts monitoring, also after it ended on its own last time.
    allowFirstStart -> MonitoringOnOpen.START
    else -> MonitoringOnOpen.NONE
}
