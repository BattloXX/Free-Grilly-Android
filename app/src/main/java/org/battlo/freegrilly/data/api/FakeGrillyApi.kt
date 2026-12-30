package org.battlo.freegrilly.data.api

import android.content.Context
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.MultipartBody
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.api.models.*
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.roundToInt

@Singleton
class FakeGrillyApi(private val rangeProbeName: () -> String) : GrillyApiService {
    @Inject constructor(@ApplicationContext context: Context) : this({
        ContextCompat.getString(context, R.string.demo_range_probe_name)
    })

    private var callCount = 0
    private val startTemp = mapOf(1 to 65f, 2 to 115f, 3 to 20f)
    private val targetTemp = mapOf(1 to 72f, 2 to 130f, 3 to 63f)
    private val minimumTemp = mapOf(2 to 100f)
    private val probeNames = mapOf(1 to "Hähnchenbrust", 3 to "Schweinenacken")

    private fun probeName(id: Int) = if (id == 2) rangeProbeName() else probeNames[id] ?: "Sonde $id"

    override suspend fun getGrillStatus(): GrillStatusResponse {
        callCount++
        val elapsed = callCount * 0.5f

        val probes = (1..3).map { id ->
            val base = startTemp[id] ?: 20f
            val target = targetTemp[id] ?: 80f
            val minimum = minimumTemp[id] ?: 0f
            val inRangeMode = minimum > 0f
            val current = if (inRangeMode) min(base + elapsed * 0.3f, target - 1f)
                else min(base + elapsed * 0.3f, target + 2f)
            val atTarget = current >= target
            ProbeStatus(
                id = id,
                name = probeName(id),
                connected = true,
                temperature = (current * 10).roundToInt() / 10f,
                targetTemperature = target,
                minimumTemperature = minimum,
                alarm = atTarget,
                etaSeconds = when {
                    inRangeMode -> -1
                    atTarget -> 0
                    else -> ((target - current) / 0.3f * 60).toInt()
                }
            )
        } + listOf(
            ProbeStatus(id = 4, name = "", connected = false, temperature = 0f,
                targetTemperature = 0f, minimumTemperature = 0f, alarm = false, etaSeconds = -1),
            ProbeStatus(id = 5, name = "", connected = false, temperature = 0f,
                targetTemperature = 0f, minimumTemperature = 0f, alarm = false, etaSeconds = -1),
            ProbeStatus(id = 6, name = "", connected = false, temperature = 0f,
                targetTemperature = 0f, minimumTemperature = 0f, alarm = false, etaSeconds = -1),
            ProbeStatus(id = 7, name = "", connected = false, temperature = 0f,
                targetTemperature = 0f, minimumTemperature = 0f, alarm = false, etaSeconds = -1),
            ProbeStatus(id = 8, name = "", connected = false, temperature = 0f,
                targetTemperature = 0f, minimumTemperature = 0f, alarm = false, etaSeconds = -1)
        )

        return GrillStatusResponse(
            name = "Demo Griller",
            uuid = "demo-1234-5678-abcd",
            temperatureUnit = "celcius",
            batteryPercentage = maxOf(20, 100 - callCount / 10),
            batteryCharging = false,
            wifiConnected = true,
            wifiSignal = -55,
            alarmActive = probes.any { it.alarm },
            mdnsHostname = "free-grilly-demo1234",
            probes = probes
        )
    }

    override suspend fun getProbes(): List<ProbeConfig> = (1..3).map { id ->
        ProbeConfig(
            id = id,
            name = probeName(id),
            targetTemperature = targetTemp[id] ?: 80f,
            minimumTemperature = minimumTemp[id] ?: 0f
        )
    }

    override suspend fun updateProbes(probes: List<ProbeConfig>) = SuccessResponse(success = true)

    override suspend fun getSettings() = DeviceSettings(
        grillName = "Demo Griller",
        temperatureUnit = "celcius",
        backlightTimeoutMinutes = 3,
        screenTimeoutMinutes = 0,
        powerSaving = true,
    )

    override suspend fun updateSettings(settings: DeviceSettings) = SuccessResponse(success = true)

    override suspend fun getHistory(): HistoryResponse {
        val historyPoints = (1..30).map { it * 10 }
        return HistoryResponse(
            intervalSeconds = 10,
            probes = (1..3).map { id ->
                val base = startTemp[id] ?: 20f
                ProbeHistory(
                    id = id,
                    name = probeName(id),
                    history = historyPoints.map { sec ->
                        ((base + sec * 0.003f) * 10).roundToInt()
                    }
                )
            }
        )
    }

    override suspend fun getGrillyPlusHistory() = GrillyPlusHistoryResponse()

    override suspend fun getGrillyPlusHistory(probeId: Int) = GrillyPlusHistoryResponse()

    override suspend fun clearGrillyPlusHistory(body: Map<String, Int>) = SuccessResponse(success = true)

    override suspend fun muteAlarm(body: Map<String, String>) = SuccessResponse(success = true)

    override suspend fun muteProbeAlarm(probeId: Int) = SuccessResponse(success = true)

    override suspend fun getInfo() = DeviceInfo(
        uuid = "demo-1234-5678-abcd",
        name = "Demo Griller",
        firmware = "demo",
        mdnsHostname = "free-grilly-demo1234",
        capabilities = listOf("history", "alarm_mute", "eta", "power_saving")
    )

    override suspend fun getWifiNetworks() = listOf(
        WifiNetwork("HomeNetwork", -45, "WPA2"),
        WifiNetwork("Nachbar_WiFi", -72, "WPA2"),
        WifiNetwork("GästenetzFW", -68, "WPA2")
    )

    // §8 — OTA stub (demo: always returns success, no real upload)
    override suspend fun uploadFirmware(firmware: MultipartBody.Part) =
        SuccessResponse(success = true, message = "Demo OTA: no-op")

    override suspend fun patchGrillyPlusProbes(probes: List<GrillyPlusProbePatch>) = SuccessResponse(success = true)

    override suspend fun uploadGrillyPlusFirmware(updateHeader: String, authorization: String?, firmware: MultipartBody.Part) =
        SuccessResponse(success = true, message = "Demo OTA: no-op")
}
