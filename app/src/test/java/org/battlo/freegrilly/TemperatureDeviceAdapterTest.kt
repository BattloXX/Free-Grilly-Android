package org.battlo.freegrilly

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.battlo.freegrilly.data.api.FakeGrillyApi
import org.battlo.freegrilly.data.api.GrillyApiService
import org.battlo.freegrilly.data.api.models.DeviceSettings
import org.battlo.freegrilly.data.api.models.GrillStatusResponse
import org.battlo.freegrilly.data.api.models.GrillyPlusProbeHistory
import org.battlo.freegrilly.data.api.models.GrillyPlusHistoryResponse
import org.battlo.freegrilly.data.api.models.GrillyPlusHistoryTier
import org.battlo.freegrilly.data.api.models.GrillyPlusProbePatch
import org.battlo.freegrilly.data.api.models.HistoryResponse
import org.battlo.freegrilly.data.api.models.ProbeConfig
import org.battlo.freegrilly.data.api.models.ProbeHistory
import org.battlo.freegrilly.data.api.models.ProbeStatus
import org.battlo.freegrilly.data.device.FreeGrillyApiAdapter
import org.battlo.freegrilly.data.device.GrillyPlusApiAdapter
import org.battlo.freegrilly.data.device.model.ProbePatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TemperatureDeviceAdapterTest {
    @Test fun `Fahrenheit status maps to Celsius and preserves off and null limits`() = runBlocking {
        val service = RecordingService("fahrenheit")
        service.statusProbes = listOf(
            ProbeStatus(id = 1, temperature = 122f, targetTemperature = 140f, minimumTemperature = 104f),
            ProbeStatus(id = 2, temperature = 0f, targetTemperature = 0f, minimumTemperature = -1f),
            ProbeStatus(id = 3, temperature = null, targetTemperature = null, minimumTemperature = null),
        )
        val (active, off, missing) = FreeGrillyApiAdapter(service).status().probes

        assertEquals(50f, active.resolvedTemperature, 0f)
        assertEquals(60f, active.resolvedTargetTemperature, 0f)
        assertEquals(40f, active.resolvedMinimumTemperature, 0f)
        assertEquals(-17.7778f, off.resolvedTemperature, 0.0001f)
        assertEquals(0f, requireNotNull(off.targetTemperatureC), 0f)
        assertEquals(0f, requireNotNull(off.minimumTemperatureC), 0f)
        assertNull(missing.temperatureC)
        assertNull(missing.targetTemperatureC)
        assertNull(missing.minimumTemperatureC)
    }

    @Test fun `probe configuration uses current unit and keeps offset in Celsius`() = runBlocking {
        val service = RecordingService("fahrenheit", listOf(
            ProbeConfig(id = 1, targetTemperature = 140f, minimumTemperature = 104f, offsetCelcius = 2f),
            ProbeConfig(id = 2),
        ))
        val (active, off) = GrillyPlusApiAdapter(service).probes()

        assertEquals(listOf("status", "probes"), service.calls)
        assertEquals(60f, active.resolvedTargetTemperature, 0f)
        assertEquals(40f, active.resolvedMinimumTemperature, 0f)
        assertEquals(2f, requireNotNull(active.calibrationOffsetC), 0f)
        assertEquals(0f, requireNotNull(off.targetTemperatureC), 0f)
        assertEquals(0f, requireNotNull(off.minimumTemperatureC), 0f)
    }

    @Test fun `both adapters refresh unit when updating alarm limits`() = runBlocking {
        for (plus in listOf(false, true)) {
            val service = RecordingService("fahrenheit", listOf(ProbeConfig(id = 1, minimumTemperature = 95.34f)))
            val api = if (plus) GrillyPlusApiAdapter(service) else FreeGrillyApiAdapter(service)
            val patch = ProbePatch(1, targetTemperatureC = 60f)
            api.updateProbe(patch)
            assertEquals(140f, service.configs.single().targetTemperature, 0f)
            assertEquals(95.34f, service.configs.single().minimumTemperature, 0f)

            service.unit = "celcius"
            api.updateProbe(patch.copy(minimumTemperatureC = 40.14f))
            assertEquals(60f, service.configs.single().targetTemperature, 0f)
            assertEquals(40.1f, service.configs.single().minimumTemperature, 0f)

            service.unit = "fahrenheit"
            api.updateProbe(ProbePatch(1, targetTemperatureC = 0f, minimumTemperatureC = 0f))
            assertEquals(0f, service.configs.single().targetTemperature, 0f)
            assertEquals(0f, service.configs.single().minimumTemperature, 0f)
            assertEquals(3, service.calls.count { it == "status" })
        }
    }

    @Test fun `name and calibration patches preserve raw targets without reading status`() = runBlocking {
        for (plus in listOf(false, true)) {
            val original = ProbeConfig(id = 1, targetTemperature = 140.24f, minimumTemperature = 95.34f)
            val service = RecordingService("fahrenheit", listOf(original))
            val api = if (plus) GrillyPlusApiAdapter(service) else FreeGrillyApiAdapter(service)
            api.updateProbe(ProbePatch(1, name = "Brisket"))
            api.updateProbe(ProbePatch(1, calibrationOffsetC = 1.25f))

            assertEquals(original.copy(name = "Brisket", offsetCelcius = 1.25f), service.configs.single())
            assertEquals(
                if (plus) listOf("patch", "patch") else listOf("probes", "replace", "probes", "replace"),
                service.calls,
            )
        }
    }

    @Test fun `Celsius to Fahrenheit updates active targets in one batch before unit`() = runBlocking {
        val service = RecordingService("celcius", listOf(
            ProbeConfig(id = 1, targetTemperature = 60f, minimumTemperature = 44.37f, offsetCelcius = 1.25f),
            ProbeConfig(id = 2, targetTemperature = 88.5f),
            ProbeConfig(id = 3, minimumTemperature = 10f),
        ))
        val original = service.configs
        FreeGrillyApiAdapter(service).changeTemperatureUnit("fahrenheit")

        assertEquals(listOf("status", "probes", "replace", "unit:fahrenheit"), service.calls)
        assertEquals(listOf(listOf(1, 2)), service.targetBatches)
        assertEquals(original[0].copy(targetTemperature = 140f, minimumTemperature = 111.9f), service.configs[0])
        assertEquals(original[1].copy(targetTemperature = 191.3f), service.configs[1])
        assertEquals(original[2], service.configs[2])
    }

    @Test fun `Fahrenheit to Celsius updates unit before sending one target batch`() = runBlocking {
        val service = RecordingService("fahrenheit", listOf(
            ProbeConfig(id = 1, targetTemperature = 140f, minimumTemperature = 111.9f),
            ProbeConfig(id = 2, targetTemperature = 191.3f),
            ProbeConfig(id = 3),
        ))
        GrillyPlusApiAdapter(service).changeTemperatureUnit("celcius")

        assertEquals(listOf("status", "probes", "unit:celcius", "patch"), service.calls)
        assertEquals(listOf(listOf(1, 2)), service.targetBatches)
        assertEquals(ProbeConfig(id = 1, targetTemperature = 60f, minimumTemperature = 44.4f), service.configs[0])
        assertEquals(ProbeConfig(id = 2, targetTemperature = 88.5f), service.configs[1])
    }

    @Test fun `rejected unit change restores original unrounded targets and unit`() = runBlocking {
        val original = listOf(ProbeConfig(id = 1, targetTemperature = 60.13f, minimumTemperature = 44.37f))
        val service = RecordingService("celcius", original)
        service.rejectWrite = 2

        try {
            FreeGrillyApiAdapter(service).changeTemperatureUnit("fahrenheit")
            fail("Expected device rejection")
        } catch (failure: IllegalStateException) {
            assertEquals("rejected", failure.message)
        }

        assertEquals(listOf("status", "probes", "replace", "unit:fahrenheit", "unit:celcius", "replace"), service.calls)
        assertEquals("celcius", service.unit)
        assertEquals(original, service.configs)
    }

    @Test fun `failed target write restores targets before switching back to Fahrenheit`() = runBlocking {
        val original = listOf(ProbeConfig(id = 1, targetTemperature = 140.25f, minimumTemperature = 111.95f))
        val service = RecordingService("fahrenheit", original)
        val timeout = IOException("timed out")
        service.writeFailure = 2 to timeout

        try {
            GrillyPlusApiAdapter(service).changeTemperatureUnit("celcius")
            fail("Expected target write failure")
        } catch (failure: IOException) {
            assertSame(timeout, failure)
        }

        assertEquals(listOf("status", "probes", "unit:celcius", "patch", "patch", "unit:fahrenheit"), service.calls)
        assertEquals("fahrenheit", service.unit)
        assertEquals(original, service.configs)
    }

    @Test fun `cancellation during the first write rolls back and propagates`() = runBlocking {
        val original = listOf(ProbeConfig(id = 1, targetTemperature = 60f))
        val service = RecordingService("celcius", original)
        val cancellation = CancellationException("cancelled")
        service.writeFailure = 1 to cancellation

        try {
            FreeGrillyApiAdapter(service).changeTemperatureUnit("fahrenheit")
            fail("Expected cancellation")
        } catch (failure: CancellationException) {
            assertSame(cancellation, failure)
        }

        assertEquals(listOf("status", "probes", "replace", "unit:celcius", "replace"), service.calls)
        assertEquals(original, service.configs)
        assertEquals("celcius", service.unit)
    }

    @Test fun `same unit sends no write requests`() = runBlocking {
        val service = RecordingService("fahrenheit")
        GrillyPlusApiAdapter(service).changeTemperatureUnit("fahrenheit")
        assertEquals(listOf("status"), service.calls)
    }

    @Test fun `switching unit with disabled probes does not send an empty batch`() = runBlocking {
        val service = RecordingService("celcius", listOf(ProbeConfig(id = 1)))
        FreeGrillyApiAdapter(service).changeTemperatureUnit("fahrenheit")
        assertEquals(listOf("status", "probes", "unit:fahrenheit"), service.calls)
        assertTrue(service.targetBatches.isEmpty())
    }

    @Test fun `both history formats stay in Celsius on Fahrenheit devices`() = runBlocking {
        val service = RecordingService("fahrenheit")
        val free = FreeGrillyApiAdapter(service).history().flatMap { it.points }.map { it.temperatureC }
        val plus = GrillyPlusApiAdapter(service).history().flatMap { it.points }.map { it.temperatureC }

        assertEquals(listOf(60.1f, 62.4f), free)
        assertEquals(listOf(60.1f, 62.4f), plus)
    }

    private class RecordingService(
        var unit: String,
        var configs: List<ProbeConfig> = emptyList(),
    ) : GrillyApiService by FakeGrillyApi({ "Innenraum" }) {
        var statusProbes = emptyList<ProbeStatus>()
        var rejectWrite: Int? = null
        var writeFailure: Pair<Int, Exception>? = null
        val calls = mutableListOf<String>()
        val targetBatches = mutableListOf<List<Int>>()
        private var writes = 0

        override suspend fun getGrillStatus(): GrillStatusResponse {
            calls.add("status")
            return GrillStatusResponse(temperatureUnit = unit, probes = statusProbes)
        }

        override suspend fun getProbes(): List<ProbeConfig> {
            calls.add("probes")
            return configs.toList()
        }

        override suspend fun updateProbes(probes: List<ProbeConfig>) {
            calls.add("replace")
            targetBatches.add(probes.map { it.resolvedId })
            configs = configs.map { existing -> probes.firstOrNull { it.resolvedId == existing.resolvedId } ?: existing }
            writeResponse()
        }

        override suspend fun patchGrillyPlusProbes(probes: List<GrillyPlusProbePatch>) {
            calls.add("patch")
            targetBatches.add(probes.map { it.probeId })
            configs = configs.map { existing ->
                val patch = probes.firstOrNull { it.probeId == existing.resolvedId } ?: return@map existing
                existing.copy(
                    name = patch.name ?: existing.name,
                    targetTemperature = patch.targetTemperature ?: existing.targetTemperature,
                    minimumTemperature = patch.minimumTemperature ?: existing.minimumTemperature,
                    offsetCelcius = patch.offsetCelcius ?: existing.offsetCelcius,
                )
            }
            writeResponse()
        }

        override suspend fun updateSettings(settings: DeviceSettings) {
            unit = requireNotNull(settings.temperatureUnit)
            calls.add("unit:$unit")
            writeResponse()
        }

        private fun writeResponse() {
            writes++
            writeFailure?.let { (write, failure) -> if (writes == write) throw failure }
            check(writes != rejectWrite) { "rejected" }
        }

        override suspend fun getHistory() = HistoryResponse(
            probes = listOf(ProbeHistory(1, "Probe", history = listOf(601), historyCoarse = listOf(624))),
        )

        override suspend fun getGrillyPlusHistory() = GrillyPlusHistoryResponse(probes = listOf(
            GrillyPlusProbeHistory(
                probeId = 1,
                fine = GrillyPlusHistoryTier(interval = 1, values = listOf(601)),
                coarse = GrillyPlusHistoryTier(interval = 10, values = listOf(624)),
            ),
        ))
    }
}
