package org.battlo.freegrilly.data

import org.battlo.freegrilly.data.device.GrillyDeviceApi
import org.battlo.freegrilly.data.device.model.GrillState

internal suspend fun pollDevice(
    adapter: GrillyDeviceApi,
    demo: Boolean,
    persist: suspend (GrillState) -> Unit,
): GrillState {
    val status = adapter.status()
    if (!demo) persist(status)
    return status
}
