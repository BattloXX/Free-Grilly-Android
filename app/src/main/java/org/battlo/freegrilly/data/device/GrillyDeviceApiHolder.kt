package org.battlo.freegrilly.data.device

import javax.inject.Inject
import javax.inject.Singleton
import org.battlo.freegrilly.data.FirmwareVariant
import org.battlo.freegrilly.data.KnownDevice

/** The connector selects the concrete firmware adapter exactly once per connection. */
@Singleton
class GrillyDeviceApiHolder @Inject constructor(
    val freeGrilly: FreeGrillyApiAdapter,
    val grillyPlus: GrillyPlusApiAdapter,
    val demo: DemoGrillyDeviceApi,
) {
    @Volatile private var selected: GrillyDeviceApi = freeGrilly
    @Volatile var firmwareVariant: FirmwareVariant = FirmwareVariant.FREE_GRILLY
        private set
    val api: GrillyDeviceApi get() = selected

    fun selectForFirmware(firmware: String?) {
        val plus = firmware.equals("grilly-plus", ignoreCase = true)
        restore(if (plus) grillyPlus else freeGrilly)
    }

    fun selectForDevice(device: KnownDevice) {
        selectForFirmware(
            device.firmwareName.ifBlank { if (device.firmwareVariant == FirmwareVariant.GRILLY_PLUS) "grilly-plus" else "" },
        )
        (selected as? RetrofitGrillyDeviceApi)?.adoptIdentity(device.savedIdentity())
    }

    /** Captures the current adapter and its identity; the returned function puts both back. */
    fun snapshot(): () -> Unit {
        val adapter = selected
        val identity = (adapter as? RetrofitGrillyDeviceApi)?.identity
        return {
            restore(adapter)
            if (identity != null) (adapter as RetrofitGrillyDeviceApi).adoptIdentity(identity)
        }
    }

    private fun restore(adapter: GrillyDeviceApi) {
        selected = adapter
        firmwareVariant = if (adapter === grillyPlus) FirmwareVariant.GRILLY_PLUS else FirmwareVariant.FREE_GRILLY
    }

    fun selectDemo() = restore(demo)
}
