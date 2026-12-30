package org.battlo.freegrilly

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.battlo.freegrilly.data.GrillyUiState
import org.battlo.freegrilly.data.api.FakeGrillyApi
import org.battlo.freegrilly.data.api.GrillyApiService
import org.battlo.freegrilly.data.api.models.GrillStatusResponse
import org.battlo.freegrilly.data.device.DemoGrillyDeviceApi
import org.battlo.freegrilly.data.device.FreeGrillyApiAdapter
import org.battlo.freegrilly.data.device.model.GrillState
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.data.device.model.ProbePatch
import org.battlo.freegrilly.domain.ProbeStatus
import org.battlo.freegrilly.domain.connectedProbes
import org.battlo.freegrilly.domain.finishTime
import org.battlo.freegrilly.domain.probeProgress
import org.battlo.freegrilly.domain.readingAgeMinutes
import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

class DashboardLogicTest {
    private val probe = Probe(id = 1, connected = true, temperatureC = 45f, targetTemperatureC = 70f)

    @Test
    fun targetStatusUsesFiveDegreesCelsiusAndAcknowledgement() {
        assertEquals(ProbeStatus.OFFLINE, ProbeStatus.from(probe.copy(connected = false), true))
        assertEquals(ProbeStatus.IDLE, ProbeStatus.from(probe.copy(targetTemperatureC = null), false))
        assertEquals(ProbeStatus.HEATING, ProbeStatus.from(probe.copy(temperatureC = 64.9f), false))
        assertEquals(ProbeStatus.ALMOST, ProbeStatus.from(probe.copy(temperatureC = 65f), false))
        assertEquals(ProbeStatus.READY, ProbeStatus.from(probe.copy(temperatureC = 70f, alarm = true), false))
        assertEquals(ProbeStatus.ALARM, ProbeStatus.from(probe.copy(temperatureC = 70f), true))
    }

    @Test
    fun rangeStatusIncludesBothLimits() {
        val rangeProbe = probe.copy(minimumTemperatureC = 40f)
        for (inRange in listOf(40f, 60f, 70f)) {
            assertEquals(ProbeStatus.IN_RANGE, ProbeStatus.from(rangeProbe.copy(temperatureC = inRange), false))
        }
        for (outside in listOf(39f, 71f)) {
            assertEquals(ProbeStatus.ALARM, ProbeStatus.from(rangeProbe.copy(temperatureC = outside), false))
        }
    }

    @Test
    fun onlyPendingAlarmsChangeTheNumericOrder() {
        val probes = listOf(
            probe.copy(id = 8, temperatureC = 100f),
            probe.copy(id = 7, connected = false),
            probe.copy(id = 6),
            probe.copy(id = 3, alarm = true),
            probe.copy(id = 2, temperatureC = 65f),
            probe,
        )
        assertEquals(listOf(6, 8, 1, 2, 3), connectedProbes(probes, setOf(8, 7, 6)).map { it.id })
        assertEquals(listOf(1, 2, 3, 6, 8), connectedProbes(probes, emptySet()).map { it.id })
    }

    @Test
    fun progressUsesFirstMeasurementOrRangeMinimumAndClamps() {
        assertEquals(0.5f, probeProgress(probe, 20f)!!, 0f)
        assertEquals(0.5f, probeProgress(probe, null)!!, 0f)
        assertEquals(0f, probeProgress(probe.copy(temperatureC = 10f), 20f)!!, 0f)
        assertEquals(1f, probeProgress(probe.copy(temperatureC = 80f), 20f)!!, 0f)
        assertEquals(0.5f, probeProgress(probe.copy(temperatureC = 55f, minimumTemperatureC = 40f), 10f)!!, 0f)
        assertNull(probeProgress(probe.copy(minimumTemperatureC = 70f), 20f))
        assertNull(probeProgress(probe.copy(targetTemperatureC = 0f), 20f))
        assertNull(probeProgress(probe.copy(connected = false), 20f))
    }

    @Test
    fun finishTimeUsesLocalZoneAndRequestedClockStyle() {
        val readingAt = Instant.parse("2026-07-12T16:30:00Z").toEpochMilli()
        val zone = TimeZone.getTimeZone("Europe/Vienna")
        val clock24h = SimpleDateFormat("HH:mm", Locale.GERMAN).apply { timeZone = zone }
        val clock12h = SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = zone }
        assertEquals("18:40", finishTime(readingAt, 600, clock24h))
        assertEquals("6:40 PM", finishTime(readingAt, 600, clock12h))
        assertEquals("00:00", finishTime(readingAt, 19_800, clock24h))
        assertNull(finishTime(readingAt, -1, clock24h))
    }

    @Test
    fun disconnectedAgeUsesLastReadingAndFloorsToWholeMinutes() {
        val last = GrillyUiState.Connected(deviceUuid = "grill", status = GrillState(), history = emptyMap(), readingAtMs = 100_000)
        val offline = GrillyUiState.Disconnected(last)
        assertNull(GrillyUiState.Disconnected().lastSeenAtMs)
        assertSame(last, offline.lastReading)
        val seen = requireNotNull(offline.lastSeenAtMs)
        assertEquals(0, readingAgeMinutes(seen, seen - 1))
        assertEquals(0, readingAgeMinutes(seen, seen + 59_999))
        assertEquals(1, readingAgeMinutes(seen, seen + 60_000))
        assertEquals(2, readingAgeMinutes(seen, seen + 179_999))
    }

    @Test
    fun roughEtaIsOptionalOnTheWireAndSurvivesTheAdapter() = runBlocking {
        val adapter = FreeGrillyApiAdapter(object : GrillyApiService by FakeGrillyApi({ "Innenraum" }) {
            override suspend fun getGrillStatus() = Json.decodeFromString<GrillStatusResponse>(
                """{"probes":[{"id":1,"eta_seconds":120,"eta_rough":true},{"id":2,"eta_seconds":60},{"id":3}]}""",
            )
        })
        val probes = adapter.status().probes
        assertTrue(probes[0].etaRough)
        assertEquals(120, probes[0].etaSeconds)
        assertFalse(probes[1].etaRough)
        assertNull(probes[2].etaSeconds)
    }

    @Test
    fun aFreeDemoSocketCanBeConfiguredBeforePluggingIn() = runBlocking {
        val adapter = DemoGrillyDeviceApi(FakeGrillyApi { "Innenraum" })
        adapter.updateProbe(ProbePatch(4, name = "Test", targetTemperatureC = 55f))
        val free = adapter.status().probes.first { it.id == 4 }
        assertFalse(free.connected)
        assertEquals("Test", free.name)
        assertEquals(55f, free.targetTemperatureC)
    }
}
