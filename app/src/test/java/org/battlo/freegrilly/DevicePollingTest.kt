package org.battlo.freegrilly

import kotlinx.coroutines.runBlocking
import org.battlo.freegrilly.data.api.FakeGrillyApi
import org.battlo.freegrilly.data.device.DemoGrillyDeviceApi
import org.battlo.freegrilly.data.pollDevice
import org.junit.Assert.*
import org.junit.Test

class DevicePollingTest {
    private val adapter = DemoGrillyDeviceApi(FakeGrillyApi { "Range probe" })

    @Test
    fun demoReadsConnectedProbesWithoutPersisting() = runBlocking {
        val status = pollDevice(adapter, demo = true) { fail("Demo readings must not be persisted") }
        assertTrue(status.probes.any { it.connected })
    }

    @Test
    fun realPollingPassesTheReadingToPersistence() = runBlocking {
        var saved = emptyList<Int>()
        val status = pollDevice(adapter, demo = false) { reading -> saved = reading.probes.map { it.id } }
        assertTrue(saved.isNotEmpty())
        assertEquals(status.probes.map { it.id }, saved)
    }
}
