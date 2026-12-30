package org.battlo.freegrilly

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.battlo.freegrilly.data.Capabilities
import org.battlo.freegrilly.data.DeviceFeatures
import org.battlo.freegrilly.data.api.FakeGrillyApi
import org.battlo.freegrilly.data.api.GrillyApiService
import org.battlo.freegrilly.data.api.models.*
import org.battlo.freegrilly.data.device.DemoGrillyDeviceApi
import org.battlo.freegrilly.data.device.GrillyPlusApiAdapter
import org.battlo.freegrilly.data.device.deviceStep
import org.battlo.freegrilly.data.device.validDeviceSteps
import org.battlo.freegrilly.data.device.model.ProbePatch
import org.battlo.freegrilly.di.NetworkModule
import org.battlo.freegrilly.domain.editTemperature
import org.battlo.freegrilly.domain.parseCookStep
import org.battlo.freegrilly.domain.restMinutes
import org.battlo.freegrilly.domain.timerMinutes
import org.battlo.freegrilly.domain.validStepAction
import org.battlo.freegrilly.domain.validTimerName
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit

class CookingApiTest {
    private val json = NetworkModule.json

    @Test fun exactTimerPathsAndPayloads() = runBlocking {
        val contentType = "application/json".toMediaType()
        val requests = mutableListOf<Triple<String, String, String>>()
        val api = Retrofit.Builder().baseUrl("http://example.invalid/")
            .client(OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
                requests += Triple(request.method, request.url.encodedPath, body)
                val start = request.url.encodedPath == "/api/timers"
                val reply = if (start) {
                    """{"id":7,"name":"Wrap","remaining_s":300,"length_s":300,"done":false,"probe":0}"""
                } else """{"success":true}"""
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(if (start) 201 else 200).message("test").body(reply.toResponseBody(contentType)).build()
            }.build())
            .addConverterFactory(json.asConverterFactory(contentType)).build().create(GrillyApiService::class.java)

        val started = api.startTimer(StartTimerRequest("Wrap", 5))
        api.cancelTimer(CancelTimerRequest(started.id))
        assertEquals(GrillTimer(id = 7, name = "Wrap", remainingSeconds = 300, lengthSeconds = 300), started)
        assertEquals(listOf(
            Triple("POST", "/api/timers", """{"name":"Wrap","minutes":5}"""),
            Triple("POST", "/api/timers/cancel", """{"id":7}"""),
        ), requests)
    }

    @Test fun statusReadsExactFirmwareFieldsAndLegacyDefaults() {
        val status = json.decodeFromString<GrillStatusResponse>("""
            {"timers":[{"id":2,"name":"Rest","remaining_s":27,"length_s":60,"done":false,"probe":1}],
             "alarm_timers":2,"auto_off_in_seconds":119,"uptime_seconds":123,
             "probes":[{"probe_id":1,"next_step":{"action":"Flip","temperature":150},
               "step_alert":0,"step_alert_action":"Wrap","rest_minutes":1,"stalled":true,"lid_open":true,"eta_rough":true}]}
        """.trimIndent())
        val probe = status.probes.single()
        assertEquals(1, status.timers.single().probe)
        assertEquals(27, status.timers.single().remainingSeconds)
        assertEquals(60, status.timers.single().lengthSeconds)
        assertEquals(2, status.alarmTimers)
        assertEquals(119, status.autoOffInSeconds)
        assertEquals(123L, status.uptimeSeconds)
        assertEquals(StepSetting("Flip", 150), probe.nextStep)
        assertEquals(0, probe.stepAlert)
        assertEquals("Wrap", probe.stepAlertAction)
        assertEquals(1, probe.restMinutes)
        assertEquals(true, probe.stalled)
        assertTrue(probe.lidOpen && probe.etaRough)
        val legacy = json.decodeFromString<GrillStatusResponse>("""{"probes":[{"id":1}]}""")
        assertTrue(legacy.timers.isEmpty())
        assertNull(legacy.autoOffInSeconds)
        assertNull(legacy.probes.single().stalled)
        assertNull(legacy.probes.single().restMinutes)
        assertNull(legacy.probes.single().nextStep)
        assertFalse(DeviceFeatures.from(emptySet()).timers)
        assertFalse(DeviceFeatures.from(emptySet()).steps)
        assertTrue(DeviceFeatures.from(setOf(Capabilities.TIMERS, Capabilities.STEPS)).steps)
    }

    @Test fun stepAndRestPatchesDistinguishOmissionFromClearing() {
        val edit = GrillyPlusProbePatch(1, restMinutes = 0, steps = listOf(StepSetting("Flip", 150)))
        assertEquals(json.parseToJsonElement("""{"probe_id":1,"rest_minutes":0,"steps":[{"action":"Flip","temperature":150}]}"""),
            json.parseToJsonElement(json.encodeToString(edit)))
        assertEquals("""{"probe_id":1,"rest_minutes":0,"steps":[]}""", json.encodeToString(edit.copy(steps = emptyList())))
        val target = GrillyPlusProbePatch(1, targetTemperature = 140f)
        assertEquals("""{"probe_id":1,"target_temperature":140.0}""", json.encodeToString(target))
        val config = json.decodeFromString<ProbeConfig>(
            """{"probe_id":1,"rest_minutes":15,"steps":[{"action":"Flip","temperature":150,"done":true,"ignored":true}]}""",
        )
        assertEquals(15, config.restMinutes)
        assertEquals(ConfiguredStep("Flip", 150, done = true, ignored = true), config.steps?.single())
    }

    @Test fun fahrenheitStepsRoundTripWithoutMovingAndTargetPatchOmitsThem() = runBlocking {
        val config = ProbeConfig(
            probeId = 1, targetTemperature = 160f, restMinutes = 15,
            steps = listOf(ConfiguredStep("Wrap", 149), ConfiguredStep("Spritz", 159)),
        )
        val writes = mutableListOf<GrillyPlusProbePatch>()
        val api = GrillyPlusApiAdapter(object : GrillyApiService by FakeGrillyApi({ "Range" }) {
            override suspend fun getGrillStatus() = GrillStatusResponse(
                temperatureUnit = "fahrenheit",
                probes = listOf(ProbeStatus(probeId = 1, nextStep = StepSetting("Wrap", 149))),
            )
            override suspend fun getProbes() = listOf(config)
            override suspend fun patchGrillyPlusProbes(probes: List<GrillyPlusProbePatch>) { writes += probes }
        })
        api.info()
        val probe = api.probes().single()
        val steps = requireNotNull(probe.steps)
        assertEquals(65f, steps[0].temperatureC, 0.0001f)
        assertEquals(65f, requireNotNull(api.status().probes.single().nextStep).temperatureC, 0.0001f)
        val edited = steps.map { requireNotNull(parseCookStep(it.action, it.editTemperature("celcius"), "celcius", it)) }
        api.updateProbe(ProbePatch(1, steps = edited, restMinutes = 15))
        api.updateProbe(ProbePatch(1, targetTemperatureC = 60f))
        assertEquals(listOf(StepSetting("Wrap", 149), StepSetting("Spritz", 159)), writes[0].steps)
        assertEquals(15, writes[0].restMinutes)
        assertEquals(140f, writes[1].targetTemperature!!, 0f)
        assertNull(writes[1].steps)
        assertNull(writes[1].restMinutes)
        val newCelsiusStep = requireNotNull(parseCookStep("Turn", "70", "celcius", null))
        assertEquals(158, newCelsiusStep.deviceStep("fahrenheit").temperature)
    }

    @Test fun validationUsesBytesWholeDegreesAndTargetMode() {
        assertTrue(validTimerName("ä".repeat(12)))
        assertFalse(validTimerName("ä".repeat(13)))
        assertFalse(validTimerName("bad\u0000name"))
        assertNull(timerMinutes("0"))
        assertNull(timerMinutes("1441"))
        assertNull(timerMinutes("5.5"))
        assertEquals(1440, timerMinutes("1440"))
        assertEquals(0, restMinutes("0"))
        assertEquals(180, restMinutes("180"))
        assertNull(restMinutes("181"))
        assertTrue(validStepAction("ü".repeat(8)))
        assertFalse(validStepAction("ü".repeat(9)))
        listOf("", "A|B", "A:B", "A\nB").forEach { assertFalse(validStepAction(it)) }
        assertNull(parseCookStep("Turn", "50.5", "celcius", null))
        assertNull(parseCookStep("Turn", "0", "celcius", null))
        val config = ProbeConfig(targetTemperature = 70f, steps = listOf(ConfiguredStep("Wrap", 74)))
        assertTrue(validDeviceSteps(listOf(StepSetting("Rewrap", 74)), config))
        assertFalse(validDeviceSteps(listOf(StepSetting("Wrap", 70)), config))
        assertFalse(validDeviceSteps(listOf(StepSetting("Wrap", 0)), config))
        assertFalse(validDeviceSteps(List(4) { StepSetting("Wrap", 50) }, config))
        assertFalse(validDeviceSteps(listOf(StepSetting("Wrap", 50)), config.copy(minimumTemperature = 40f)))
    }

    @Test fun allSixDemoSlotsCountUntilRemovedEvenAfterExpiry() = runBlocking {
        var now = 0L
        val api = DemoGrillyDeviceApi(FakeGrillyApi({ now }, { "Range" }))
        val timers = (1..6).map { api.startTimer("Timer $it", 1) }
        assertEquals(6, timers.map { it.id }.distinct().size)
        now += 60_000
        assertTrue(api.status().timers.all { it.done })
        try {
            api.startTimer("Seventh", 1)
            fail("Expected the six-slot limit")
        } catch (_: IllegalStateException) {
            assertEquals(6, api.status().timers.size)
        }
        api.cancelTimer(timers.first().id)
        api.startTimer("Replacement", 2)
        assertEquals(6, api.status().timers.size)
    }

    @Test fun demoSupportsCountingCancellationStepsAndARestTimer() = runBlocking {
        var now = 0L
        val api = DemoGrillyDeviceApi(FakeGrillyApi({ now }, { "Range" }))
        val timer = api.startTimer("Flip", 1)
        now += 10_000
        assertEquals(50, api.status().timers.single().remainingSeconds)
        api.cancelTimer(timer.id)
        assertTrue(api.status().timers.isEmpty())
        val step = requireNotNull(parseCookStep("Wrap", "66", "celcius", null))
        api.updateProbe(ProbePatch(1, targetTemperatureC = 67f))
        api.updateProbe(ProbePatch(1, steps = listOf(step), restMinutes = 1))
        assertEquals("Wrap", api.status().probes.first().nextStep?.action)
        repeat(15) { api.status() }
        val state = api.status()
        assertEquals("Wrap", state.probes.first().stepAlert?.action)
        assertNull(state.probes.first().nextStep)
        assertEquals(1, state.timers.single().probeId)
        now += 60_000
        assertTrue(api.status().timers.single().done)
    }
}
