package org.battlo.freegrilly.data.api
import okhttp3.RequestBody
import org.battlo.freegrilly.data.api.models.*
import retrofit2.http.*

/**
 * Writes return no value: Grilly+ answers with the current probes or settings, older firmware with
 * `{"success": true}` or an empty body. The HTTP status alone tells whether a write was accepted.
 */
interface GrillyApiService {
    @GET("/api/grill")
    suspend fun getGrillStatus(): GrillStatusResponse

    @POST("/api/timers")
    suspend fun startTimer(@Body body: StartTimerRequest): GrillTimer

    @POST("/api/timers/cancel")
    suspend fun cancelTimer(@Body body: CancelTimerRequest)

    @GET("/api/probes")
    suspend fun getProbes(): List<ProbeConfig>

    @POST("/api/probes")
    suspend fun updateProbes(@Body probes: List<ProbeConfig>)

    @POST("/api/probes")
    suspend fun patchGrillyPlusProbes(@Body probes: List<GrillyPlusProbePatch>)

    @GET("/api/settings")
    suspend fun getSettings(): DeviceSettings

    @POST("/api/settings")
    suspend fun updateSettings(@Body settings: DeviceSettings)

    @GET("/api/probes/history")
    suspend fun getHistory(): HistoryResponse

    @GET("/api/history")
    suspend fun getGrillyPlusHistory(): GrillyPlusHistoryResponse

    @GET("/api/history")
    suspend fun getGrillyPlusHistory(@Query("probe") probeId: Int): GrillyPlusHistoryResponse

    @POST("/api/history/clear")
    suspend fun clearGrillyPlusHistory(@Body body: Map<String, Int>)

    @POST("/api/alarm/mute")
    suspend fun muteAlarm(@Body body: Map<String, String> = emptyMap())

    @POST("/api/probes/{probeId}/alarm/mute")
    suspend fun muteProbeAlarm(@Path("probeId") probeId: Int)

    @GET("/api/info")
    suspend fun getInfo(): DeviceInfo

    @GET("/api/crash")
    suspend fun getCrash(): CrashReport

    @GET("/api/wifiscan")
    suspend fun getWifiNetworks(): List<WifiNetwork>

    /**
     * §8 — OTA firmware upload (ElegantOTA-compatible, PUT /update).
     * Only called when the device reports the `ota` capability.
     * The multipart part must be named "firmware" and contain the .bin file bytes.
     */
    @PUT("/update")
    suspend fun uploadFirmware(@Body firmware: RequestBody)

    @POST("/api/update")
    suspend fun uploadGrillyPlusFirmware(
        @Header("X-Grilly-Update") updateHeader: String = "1",
        @Header("Authorization") authorization: String? = null,
        @Body firmware: RequestBody,
    )
}
