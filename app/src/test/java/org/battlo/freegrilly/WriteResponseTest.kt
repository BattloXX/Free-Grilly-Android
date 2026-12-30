package org.battlo.freegrilly

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.battlo.freegrilly.data.api.GrillyApiService
import org.battlo.freegrilly.data.api.models.DeviceSettings
import org.battlo.freegrilly.data.api.models.GrillyPlusProbePatch
import org.battlo.freegrilly.di.NetworkModule
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Retrofit

/** Runs the real Retrofit service against the bodies the firmwares send after a write. */
class WriteResponseTest {
    private val json = "application/json".toMediaType()

    private fun service(code: Int, body: String): GrillyApiService = Retrofit.Builder()
        .baseUrl("http://192.168.200.10/")
        .client(OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("test").body(body.toResponseBody(json)).build()
        }.build())
        .addConverterFactory(NetworkModule.json.asConverterFactory(json))
        .build()
        .create(GrillyApiService::class.java)

    @Test fun `accepted writes succeed whatever body the firmware returns`() = runBlocking {
        val bodies = listOf(
            "[{\"probe_id\":1,\"target_temperature\":60}]",
            "{\"name\":\"Grill\",\"temperature_unit\":\"celcius\"}",
            "{\"success\": true}",
            "",
        )
        for (body in bodies) {
            val service = service(200, body)
            service.patchGrillyPlusProbes(listOf(GrillyPlusProbePatch(1, targetTemperature = 60f)))
            service.updateProbes(emptyList())
            service.updateSettings(DeviceSettings(temperatureUnit = "celcius"))
            service.muteAlarm()
        }
    }

    @Test fun `rejected writes still fail`() = runBlocking {
        try {
            service(400, "{\"error\": \"bad value\"}").updateSettings(DeviceSettings())
            fail("Expected HttpException")
        } catch (e: HttpException) {
            assertEquals(400, e.code())
        }
    }
}
