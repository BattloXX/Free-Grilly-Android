package org.battlo.freegrilly.data.api

import android.content.Context
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.RequestBody
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.api.models.*
import org.battlo.freegrilly.domain.MAX_TIMERS
import org.battlo.freegrilly.domain.validTimerName
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.roundToInt

@Singleton
class FakeGrillyApi private constructor(
    private val defaultProbeName: (Int) -> String,
    private val defaultStepAction: () -> String,
    private val restTimerName: (String) -> String,
    private val clockMs: () -> Long,
) : GrillyApiService {
    constructor(rangeProbeName: () -> String) : this({ System.nanoTime() / 1_000_000 }, rangeProbeName)

    internal constructor(clockMs: () -> Long, rangeProbeName: () -> String) : this(
        { id -> if (id == 2) rangeProbeName() else "" }, { "" }, { it }, clockMs,
    )

    @Inject constructor(@ApplicationContext context: Context) : this({ id: Int ->
        when (id) {
            1 -> ContextCompat.getString(context, R.string.demo_probe_1_name)
            2 -> ContextCompat.getString(context, R.string.demo_range_probe_name)
            3 -> ContextCompat.getString(context, R.string.demo_probe_3_name)
            else -> ""
        }
    }, { ContextCompat.getString(context, R.string.step_wrap) },
        { context.getString(R.string.rest_timer_probe, it) }, { System.nanoTime() / 1_000_000 })

    private val lock = Any()
    private val startedAt = clockMs()
    private var nextTimerId = 0
    private data class Countdown(val timer: GrillTimer, val deadline: Long)
    private data class Progress(
        val doneSteps: MutableSet<Int> = mutableSetOf(),
        var armed: Boolean = false,
        var alertIndex: Int = -1,
        var alertAt: Long = 0L,
        var atTarget: Boolean = false,
    )
    private val timers = linkedMapOf<Int, Countdown>()
    private val progress = mutableMapOf<Int, Progress>()

    private var callCount = 0
    private val startTemp = mapOf(1 to 65f, 2 to 115f, 3 to 20f)
    private val configurations = ConcurrentHashMap(
        mapOf(
            1 to ProbeConfig(
                id = 1, targetTemperature = 72f, restMinutes = 1,
                steps = defaultStepAction().takeIf { it.isNotBlank() }?.let { listOf(ConfiguredStep(it, 68)) },
            ),
            2 to ProbeConfig(id = 2, targetTemperature = 130f, minimumTemperature = 100f),
            3 to ProbeConfig(id = 3, targetTemperature = 63f),
        ),
    )

    private fun probeConfig(id: Int): ProbeConfig {
        val config = configurations[id] ?: ProbeConfig(id = id)
        return config.copy(name = config.name.ifBlank { defaultProbeName(id) })
    }

    override suspend fun getGrillStatus(): GrillStatusResponse = synchronized(lock) {
        val now = clockMs()
        timers.values.removeAll { now - it.deadline >= 10 * 60_000L }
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
            val cook = progress.getOrPut(id) { Progress() }
            val steps = config.steps.orEmpty()
            if (!inRangeMode && target > 0) {
                steps.forEachIndexed { index, step ->
                    if (step.temperature < target && current >= step.temperature && cook.doneSteps.add(index) && cook.armed) {
                        cook.alertIndex = index
                        cook.alertAt = now
                    }
                }
                cook.armed = true
            }
            if (atTarget && !cook.atTarget && (config.restMinutes ?: 0) > 0 &&
                timers.size < MAX_TIMERS && timers.values.none { it.timer.probe == id && it.deadline > now }) {
                addTimer(restTimerName(config.name), requireNotNull(config.restMinutes), id, now)
            }
            cook.atTarget = atTarget
            val alert = cook.alertIndex.takeIf { now - cook.alertAt <= 15 * 60_000L } ?: -1
            val next = if (!inRangeMode && target > 0) {
                steps.withIndex().firstOrNull { it.index !in cook.doneSteps && it.value.temperature < target }?.value
            } else null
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
                restMinutes = config.restMinutes ?: 0,
                nextStep = next?.let { StepSetting(it.action, it.temperature) },
                stepAlert = alert,
                stepAlertAction = steps.getOrNull(alert)?.action.orEmpty(),
            )
        } + (4..8).map { id ->
            val config = probeConfig(id)
            ProbeStatus(id = id, name = config.name, targetTemperature = config.targetTemperature,
                minimumTemperature = config.minimumTemperature)
        }

        GrillStatusResponse(
            name = "Demo Griller",
            uuid = "demo-1234-5678-abcd",
            temperatureUnit = "celcius",
            batteryPercentage = maxOf(20, 100 - callCount / 10),
            batteryCharging = false,
            wifiConnected = true,
            wifiSignal = -55,
            alarmActive = probes.any { it.alarm },
            mdnsHostname = "free-grilly-demo1234",
            probes = probes,
            timers = timers.values.map { it.read(now) },
            uptimeSeconds = (now - startedAt) / 1000,
        )
    }

    override suspend fun getProbes(): List<ProbeConfig> = synchronized(lock) {
        (1..8).map { id ->
            val config = probeConfig(id)
            config.copy(steps = config.steps.orEmpty().mapIndexed { index, step ->
                step.copy(done = progress[id]?.doneSteps?.contains(index) == true,
                    ignored = step.temperature >= config.targetTemperature)
            })
        }
    }

    override suspend fun updateProbes(probes: List<ProbeConfig>) = synchronized(lock) {
        probes.forEach { patch ->
            val id = patch.resolvedId
            val before = probeConfig(id)
            val steps = patch.steps?.sortedBy { it.temperature }
            if (before.targetTemperature != patch.targetTemperature ||
                before.minimumTemperature != patch.minimumTemperature ||
                before.steps.orEmpty().map { StepSetting(it.action, it.temperature) } !=
                steps.orEmpty().map { StepSetting(it.action, it.temperature) }) {
                progress.remove(id)
            }
            configurations[id] = patch.copy(steps = steps)
        }
    }

    override suspend fun startTimer(body: StartTimerRequest): GrillTimer = synchronized(lock) {
        require(validTimerName(body.name) && body.minutes in 1..1440)
        check(timers.size < MAX_TIMERS)
        addTimer(body.name.ifEmpty { "Timer" }, body.minutes, 0, clockMs())
    }

    override suspend fun cancelTimer(body: CancelTimerRequest) {
        synchronized(lock) { check(timers.remove(body.id) != null) }
    }

    private fun addTimer(name: String, minutes: Int, probe: Int, now: Long): GrillTimer {
        do { nextTimerId = nextTimerId % 255 + 1 } while (nextTimerId in timers)
        val seconds = minutes * 60
        val timer = GrillTimer(id = nextTimerId, name = name, remainingSeconds = seconds, lengthSeconds = seconds, probe = probe)
        timers[timer.id] = Countdown(timer, now + seconds * 1000L)
        return timer
    }

    private fun Countdown.read(now: Long): GrillTimer = timer.copy(
        done = now >= deadline,
        remainingSeconds = ((deadline - now).coerceAtLeast(0) + 999).div(1000).toInt(),
    )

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
        capabilities = listOf("history", "alarm_mute", "eta", "power_saving", "timers", "steps")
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
