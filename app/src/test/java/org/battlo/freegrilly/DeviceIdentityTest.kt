package org.battlo.freegrilly

import org.battlo.freegrilly.data.Capabilities
import org.battlo.freegrilly.data.FirmwareVariant
import org.battlo.freegrilly.data.KnownDevice
import org.battlo.freegrilly.data.api.FakeGrillyApi
import org.battlo.freegrilly.data.api.models.GrillStatusResponse
import org.battlo.freegrilly.data.device.DemoGrillyDeviceApi
import org.battlo.freegrilly.data.device.FreeGrillyApiAdapter
import org.battlo.freegrilly.data.device.GrillyDeviceApiHolder
import org.battlo.freegrilly.data.device.GrillyPlusApiAdapter
import org.battlo.freegrilly.data.device.state
import org.junit.Assert.*
import org.junit.Test

class DeviceIdentityTest {
    private val fake = FakeGrillyApi { "Range" }
    private val holder = GrillyDeviceApiHolder(FreeGrillyApiAdapter(fake), GrillyPlusApiAdapter(fake), DemoGrillyDeviceApi(fake))

    private fun grill(uuid: String, vararg capabilities: String) = KnownDevice(
        uuid = uuid, name = uuid, ip = "example.invalid", mdnsHostname = "", capabilities = capabilities.toList(),
        firmwareName = "grilly-plus", firmwareVariant = FirmwareVariant.GRILLY_PLUS,
    )

    @Test fun savedGrillBringsItsCapabilitiesToTheAdapter() {
        holder.selectForDevice(grill("a", Capabilities.TIMERS))
        assertSame(holder.grillyPlus, holder.api)
        assertTrue(Capabilities.TIMERS in holder.api.capabilities)
    }

    @Test fun savedNameAndVersionDoNotHideTheLiveStatus() {
        holder.selectForDevice(grill("a").copy(name = "Old name", firmwareVersion = "26.12.29"))
        val state = GrillStatusResponse(name = "New name", uniqueId = "live", legacyFirmwareVersion = "26.12.30")
            .state(holder.grillyPlus.identity)
        assertEquals("New name", state.identity.name)
        assertEquals("live", state.identity.uuid)
        assertEquals("26.12.30", state.identity.firmwareVersion)
    }

    @Test fun switchingGrillsDropsTheOldCapabilities() {
        holder.selectForDevice(grill("a", Capabilities.TIMERS))
        holder.selectForDevice(grill("b"))
        assertFalse(Capabilities.TIMERS in holder.api.capabilities)
    }

    @Test fun abortedSwitchBringsBackTheIdentity() {
        holder.selectForDevice(grill("a", Capabilities.TIMERS))
        val restore = holder.snapshot()
        holder.selectForDevice(grill("b"))
        restore()
        assertTrue(Capabilities.TIMERS in holder.api.capabilities)
    }
}
