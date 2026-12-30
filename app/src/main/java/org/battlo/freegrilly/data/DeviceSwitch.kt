package org.battlo.freegrilly.data

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal fun isDeviceSwitch(previousUuid: String?, targetUuid: String?, wasDemo: Boolean): Boolean =
    wasDemo || (targetUuid != null && targetUuid != previousUuid)

internal suspend fun connectWithFallback(
    restore: suspend () -> Unit,
    connect: suspend () -> ConnectResult,
): ConnectResult {
    var connected = false
    try {
        return connect().also { connected = it.success }
    } finally {
        if (!connected) withContext(NonCancellable) { restore() }
    }
}
