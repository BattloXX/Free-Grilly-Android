package org.battlo.freegrilly.data.api

import android.content.Context
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.RequestBody
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.api.models.*
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.roundToInt

@Singleton
class FakeGrillyApi private constructor(
    private val defaultProbeName: (Int) -> String,
) : GrillyApiService {
    constructor(rangeProbeName: () -> String) : this({ id: Int ->
        if (id == 2) rangeProbeName() else ""
    })

    @Inject constructor(@ApplicationContext context: Context) : this({ id: Int ->
        when (id) {
            1 -> ContextCompat.getString(context, R.string.demo_probe_1_name)
            2 -> ContextCompat.getString(context, R.string.demo_range_probe_name)
            3 -> ContextCompat.getString(context, R.string.demo_probe_3_name)
            else -> ""
        }
    })

    private var callCount = 0
    private val startTemp = mapOf(1 to 65f, 2 to 115f, 3 to 20f)
    private val configurations = ConcurrentHashMap(
        mapOf(
            1 to ProbeConfig(id = 1, targetTemperature = 72f),
            2 to ProbeConfig(id = 2, targetTemperature = 130f, minimumTemperature = 100f),
            3 to ProbeConfig(id = 3, targetTemperature = 63f),
        ),
    )

    private fun probeConfig(id: Int): ProbeConfig {
        val config = configurations[id] ?: ProbeConfig(id = id)
        return config.copy(name = config.name.ifBlank { defaultProbeName(id) })
    }

    override suspend fun getGrillStatus(): GrillStatusResponse {
        callCount++
        val elapsed = callCount * 0.5f

        val probes = (1..3).map { id ->
            val base = startTemp[id] ?: 20f
            val config = probeConfig(id)
            val target = config.targetTemperature
            val minimum = config.minimumTemperature
            val inRangeMode = minimum > 0f
            val stopTemperature = when {
                target <= 0f -> base + 15f
                inRangeMode -> maxOf(base, target - 1f)
                else -> maxOf(base, target + 2f)
            }
            val current = min(base + elapsed * 0.3f, stopTemperature)
            val atTarget = target > 0f && !inRangeMode && current >= target
            ProbeStatus(
                id = id,
                name = config.name,
                connected = true,
                temperature = (current * 10).roundToInt() / 10f,
                targetTemperature = target,
                minimumTemperature = minimum,
                alarm = atTarget,
                etaSeconds = when {
                    inRangeMode || target <= 0f -> -1
                    atTarget -> 0
                    else -> ((target - current) / 0.3f * 60).toInt()
                },
                etaRough = !inRangeMode && target > 0f && current < target - 5f,
            )
        } + (4..8).map { id ->
            val config = probeConfig(id)
            ProbeStatus(id = id, name = config.name, targetTemperature = config.targetTemperature,
                minimumTemperature = config.minimumTemperature)
        }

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

    override suspend fun getProbes(): List<ProbeConfig> = (1..8).map(::probeConfig)

    override suspend fun updateProbes(probes: List<ProbeConfig>) {
        probes.forEach { configurations[it.resolvedId] = it }
    }

    override suspend fun getSettings() = DeviceSettings(
        grillName = "Demo Griller",
        temperatureUnit = "celcius",
        backlightTimeoutMinutes = 3,
        screenTimeoutMinutes = 0,
        powerSaving = true,
    )

    override suspend fun updateSettings(settings: DeviceSettings) = Unit

    override suspend fun getHistory(): HistoryResponse {
        val historyPoints = (1..30).map { it * 10 }
        return HistoryResponse(
            intervalSeconds = 10,
            probes = (1..3).map { id ->
                val base = startTemp[id] ?: 20f
                ProbeHistory(
                    id = id,
                    name = probeConfig(id).name,
                    history = historyPoints.map { sec ->
                        ((base + sec * 0.003f) * 10).roundToInt()
                    }
                )
            }
        )
    }

    override suspend fun getGrillyPlusHistory() = GrillyPlusHistoryResponse()

    override suspend fun getGrillyPlusHistory(probeId: Int) = GrillyPlusHistoryResponse()

    override suspend fun clearGrillyPlusHistory(body: Map<String, Int>) = Unit

    override suspend fun muteAlarm(body: Map<String, String>) = Unit

    override suspend fun muteProbeAlarm(probeId: Int) = Unit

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
    override suspend fun getCrash() = CrashReport(crash = false)

    override suspend fun uploadFirmware(firmware: RequestBody) = Unit

    override suspend fun patchGrillyPlusProbes(probes: List<GrillyPlusProbePatch>) = Unit

    override suspend fun uploadGrillyPlusFirmware(updateHeader: String, authorization: String?, firmware: RequestBody) = Unit
}
