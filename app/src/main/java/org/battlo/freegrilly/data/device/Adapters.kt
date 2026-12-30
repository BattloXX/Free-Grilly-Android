package org.battlo.freegrilly.data.device

import android.util.Base64
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import org.battlo.freegrilly.data.Capabilities
import org.battlo.freegrilly.data.api.FakeGrillyApi
import org.battlo.freegrilly.data.api.GrillyApiService
import org.battlo.freegrilly.data.api.models.DeviceInfo
import org.battlo.freegrilly.data.api.models.GrillStatusResponse
import org.battlo.freegrilly.data.api.models.GrillyPlusProbePatch
import org.battlo.freegrilly.data.api.models.ProbeConfig
import org.battlo.freegrilly.data.api.models.ProbeStatus
import org.battlo.freegrilly.data.api.models.DeviceSettings as ApiDeviceSettings
import org.battlo.freegrilly.data.device.model.DeviceIdentity
import org.battlo.freegrilly.data.device.model.DeviceSettings
import org.battlo.freegrilly.data.device.model.DeviceWifiNetwork
import org.battlo.freegrilly.data.device.model.Diagnostics
import org.battlo.freegrilly.data.device.model.GrillState
import org.battlo.freegrilly.data.device.model.HistoryPoint
import org.battlo.freegrilly.data.device.model.HistorySeries
import org.battlo.freegrilly.data.device.model.HistoryTier
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.data.device.model.ProbePatch
import org.battlo.freegrilly.data.history.GrillyPlusHistoryMapper
import org.battlo.freegrilly.domain.TempUtils

private fun DeviceInfo.identity() = DeviceIdentity(
    uuid = resolvedUuid, name = name, hostname = resolvedHostname,
    firmwareName = firmware, firmwareVersion = resolvedFirmwareVersion,
    apiVersion = apiVersion, capabilities = Capabilities.normalize(capabilities),
)

internal fun GrillStatusResponse.state(identity: DeviceIdentity) = GrillState(
    identity = identity.copy(
        uuid = identity.uuid.ifBlank { resolvedUuid }, name = identity.name.ifBlank { name },
        hostname = identity.hostname.ifBlank { resolvedHostname },
        firmwareVersion = identity.firmwareVersion.ifBlank { resolvedFirmware },
    ),
    temperatureUnit = temperatureUnit,
    batteryPercentage = batteryPercentage,
    batteryCharging = batteryCharging,
    wifiConnected = wifiConnected,
    wifiSignalDbm = wifiSignal,
    alarmActive = isAlarmSounding || alarmTimers != 0,
    timerActive = timers.any { !it.done },
    cookSessionId = resolvedCookSessionId,
    probes = probes.map { it.probe(temperatureUnit) },
    diagnostics = Diagnostics(
        batteryMillivolts.takeIf { it != 0 }, lastOffReason.ifBlank { null },
        lastResetReason.ifBlank { null }, uptimeSeconds,
    ),
)

private fun ProbeStatus.probe(unit: String) = Probe(
    id = resolvedId, name = name, connected = connected, temperatureC = temperature?.let { TempUtils.toCelsius(it, unit) },
    targetTemperatureC = targetTemperature?.alarmThresholdC(unit), minimumTemperatureC = minimumTemperature?.alarmThresholdC(unit),
    alarm = alarm, etaSeconds = etaSeconds.takeIf { it >= 0 }, lidOpen = lidOpen, etaRough = etaRough,
)

private fun ProbeConfig.probe(unit: String) = Probe(
    id = resolvedId, name = name, type = probeType.ifBlank { type },
    targetTemperatureC = targetTemperature.alarmThresholdC(unit), minimumTemperatureC = minimumTemperature.alarmThresholdC(unit),
    calibrationOffsetC = offsetCelcius,
)

private fun ApiDeviceSettings.deviceSettings() = DeviceSettings(
    grillName = resolvedGrillName, wifiSsid = wifiSsid, wifiPassword = wifiPassword,
    temperatureUnit = temperatureUnit, backlightTimeoutMinutes = backlightTimeoutMinutes,
    screenTimeoutMinutes = screenTimeoutMinutes, powerSaving = powerSaving,
)

private fun File.firmwareBody(onBytesWritten: (Long) -> Unit): RequestBody {
    val image = object : RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()
        override fun contentLength() = length()

        override fun writeTo(sink: BufferedSink) {
            source().use { input ->
                var written = 0L
                while (true) {
                    val count = input.read(sink.buffer, 8192)
                    if (count == -1L) break
                    sink.emitCompleteSegments()
                    written += count
                    onBytesWritten(written)
                }
            }
        }
    }
    val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
        .addFormDataPart("firmware", name, image)
        .build()
    return object : RequestBody() {
        override fun contentType() = multipart.contentType()
        override fun contentLength() = multipart.contentLength()
        override fun writeTo(sink: BufferedSink) = multipart.writeTo(sink)
        // OkHttp can retry a replayable request after a disconnect during the reboot.
        override fun isOneShot() = true
    }
}

abstract class RetrofitGrillyDeviceApi(protected val service: GrillyApiService) : GrillyDeviceApi {
    protected var identity = DeviceIdentity()
    override val capabilities: Set<String> get() = identity.capabilities
    // Keep polling and probe edits from seeing mismatched units and targets during a change.
    private val probeConfigMutex = Mutex()

    internal fun acceptInfo(info: DeviceInfo): DeviceIdentity = info.identity().also { identity = it }
    override suspend fun info(): DeviceIdentity = acceptInfo(service.getInfo())
    override suspend fun status(): GrillState = probeConfigMutex.withLock { service.getGrillStatus().state(identity) }
    override suspend fun probes(): List<Probe> = probeConfigMutex.withLock {
        val unit = service.getGrillStatus().temperatureUnit
        service.getProbes().map { it.probe(unit) }
    }

    final override suspend fun updateProbe(patch: ProbePatch) = probeConfigMutex.withLock {
        val unit = if (patch.targetTemperatureC != null || patch.minimumTemperatureC != null)
            service.getGrillStatus().temperatureUnit else "celcius"
        writeProbe(GrillyPlusProbePatch(
            probeId = patch.id, name = patch.name, probeType = patch.type, offsetCelcius = patch.calibrationOffsetC,
            targetTemperature = patch.targetTemperatureC?.deviceAlarmThreshold(unit),
            minimumTemperature = patch.minimumTemperatureC?.deviceAlarmThreshold(unit),
        ))
    }

    protected abstract suspend fun writeProbe(patch: GrillyPlusProbePatch)
    protected abstract suspend fun writeTargets(probes: List<ProbeConfig>)

    final override suspend fun changeTemperatureUnit(unit: String) = probeConfigMutex.withLock {
        val oldUnit = service.getGrillStatus().temperatureUnit
        val steps = temperatureUnitSteps(oldUnit, unit)
        if (steps.isEmpty()) return@withLock

        val oldTargets = service.getProbes().filter { it.targetTemperature > 0f }
        val newTargets = oldTargets.map { it.convertTargets(oldUnit, unit) }
        try {
            for (step in steps) applyTemperatureUnitStep(step, unit, newTargets)
        } catch (failure: Exception) {
            // A failed request may already have reached the device. Restore the raw snapshot.
            withContext(NonCancellable) {
                for (step in temperatureUnitSteps(unit, oldUnit)) {
                    try {
                        applyTemperatureUnitStep(step, oldUnit, oldTargets)
                    } catch (rollbackFailure: CancellationException) {
                        throw rollbackFailure
                    } catch (rollbackFailure: Exception) {
                        if (rollbackFailure !== failure) failure.addSuppressed(rollbackFailure)
                    }
                }
            }
            throw failure
        }
    }

    private suspend fun applyTemperatureUnitStep(step: TemperatureUnitStep, unit: String, targets: List<ProbeConfig>) {
        when (step) {
            TemperatureUnitStep.UNIT -> service.updateSettings(ApiDeviceSettings(temperatureUnit = unit))
            TemperatureUnitStep.TARGETS -> if (targets.isNotEmpty()) writeTargets(targets)
        }
    }
    override suspend fun wifiScan(): List<DeviceWifiNetwork> = service.getWifiNetworks().map {
        DeviceWifiNetwork(it.ssid, it.resolvedRssi, it.resolvedEncryption)
    }
    override suspend fun muteAlarm(probeId: Int?) {
        when (alarmMuteEndpoint(capabilities, probeId)) {
            AlarmMuteEndpoint.GLOBAL -> service.muteAlarm()
            AlarmMuteEndpoint.PROBE -> service.muteProbeAlarm(requireNotNull(probeId))
        }
    }
}

/** Free-Grilly's probe endpoint replaces the submitted probe, so preserve all other fields. */
@Singleton
open class FreeGrillyApiAdapter @Inject constructor(service: GrillyApiService) : RetrofitGrillyDeviceApi(service) {
    override suspend fun writeProbe(patch: GrillyPlusProbePatch) {
        val current = service.getProbes().firstOrNull { it.resolvedId == patch.probeId }
            ?: error("Probe ${patch.probeId} not found")
        service.updateProbes(listOf(current.copy(
            name = patch.name ?: current.name,
            targetTemperature = patch.targetTemperature ?: current.targetTemperature,
            minimumTemperature = patch.minimumTemperature ?: current.minimumTemperature,
            type = patch.probeType ?: current.type,
            offsetCelcius = patch.offsetCelcius ?: current.offsetCelcius,
        )))
    }

    override suspend fun writeTargets(probes: List<ProbeConfig>) {
        service.updateProbes(probes)
    }

    override suspend fun settings(): DeviceSettings = service.getSettings().deviceSettings()
    override suspend fun updateSettings(settings: DeviceSettings) {
        service.updateSettings(ApiDeviceSettings(
            grillName = settings.grillName, wifiSsid = settings.wifiSsid, wifiPassword = settings.wifiPassword,
            temperatureUnit = settings.temperatureUnit, backlightTimeoutMinutes = settings.backlightTimeoutMinutes,
            screenTimeoutMinutes = settings.screenTimeoutMinutes, powerSaving = settings.powerSaving,
        ))
    }
    override suspend fun history(): List<HistorySeries> {
        val response = service.getHistory(); val now = System.currentTimeMillis()
        return response.probes.flatMap { p -> listOf(
            HistorySeries(p.id, HistoryTier.FINE, p.history.mapIndexed { i, raw ->
                HistoryPoint(now - (p.history.size - 1 - i).toLong() * response.intervalSeconds.coerceAtLeast(1) * 1000, raw / 10f) }),
            HistorySeries(p.id, HistoryTier.COARSE, p.historyCoarse.mapIndexed { i, raw ->
                HistoryPoint(now - (p.historyCoarse.size - 1 - i).toLong() * response.coarseIntervalSeconds.coerceAtLeast(1) * 1000, raw / 10f) }),
        ) }
    }
    override suspend fun clearHistory(probeId: Int) = error("History clearing is unsupported")
    override suspend fun uploadFirmware(file: File, adminPassword: String, onBytesWritten: (Long) -> Unit) { service.uploadFirmware(file.firmwareBody(onBytesWritten)) }
}

@Singleton
class GrillyPlusApiAdapter @Inject constructor(service: GrillyApiService) : RetrofitGrillyDeviceApi(service) {
    override val firmwareUpdateSource = FirmwareUpdateSource("BattloXX", "Free-Grilly", true)
    override val supportsHistoryGapFill = true
    override suspend fun writeProbe(patch: GrillyPlusProbePatch) {
        service.patchGrillyPlusProbes(listOf(patch))
    }
    override suspend fun writeTargets(probes: List<ProbeConfig>) {
        service.patchGrillyPlusProbes(probes.map {
            GrillyPlusProbePatch(it.resolvedId, targetTemperature = it.targetTemperature, minimumTemperature = it.minimumTemperature)
        })
    }
    override suspend fun settings(): DeviceSettings = service.getSettings().deviceSettings()
    override suspend fun updateSettings(settings: DeviceSettings) {
        service.updateSettings(ApiDeviceSettings(
            name = settings.grillName, wifiSsid = settings.wifiSsid, wifiPassword = settings.wifiPassword,
            temperatureUnit = settings.temperatureUnit, backlightTimeoutMinutes = settings.backlightTimeoutMinutes,
            screenTimeoutMinutes = settings.screenTimeoutMinutes, powerSaving = settings.powerSaving,
        ))
    }
    override suspend fun history(): List<HistorySeries> {
        val now = System.currentTimeMillis()
        // Plain /api/history is coarse only in current Grilly+ firmware. Ask each connected
        // probe for its fine tier, retaining the plain response as a safe fallback.
        val coarse = service.getGrillyPlusHistory()
        val fine = service.getGrillStatus().probes.filter { it.connected }.flatMap { probe ->
            runCatching { service.getGrillyPlusHistory(probe.resolvedId).probes }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                .getOrDefault(emptyList())
        }
        return (coarse.probes + fine).flatMap { p -> listOfNotNull(
            p.fine?.let { HistorySeries(p.probeId, HistoryTier.FINE, GrillyPlusHistoryMapper.samples(p.probeId, it, now).map { s -> HistoryPoint(s.tsMs, s.tempCx10 / 10f) }) },
            p.coarse?.let { HistorySeries(p.probeId, HistoryTier.COARSE, GrillyPlusHistoryMapper.samples(p.probeId, it, now).map { s -> HistoryPoint(s.tsMs, s.tempCx10 / 10f) }) },
        ) }
    }
    override suspend fun clearHistory(probeId: Int) { service.clearGrillyPlusHistory(mapOf("probe_id" to probeId)) }
    override suspend fun uploadFirmware(file: File, adminPassword: String, onBytesWritten: (Long) -> Unit) {
        val auth = adminPassword.takeIf { it.isNotEmpty() }?.let { "Basic " + Base64.encodeToString("admin:$it".toByteArray(), Base64.NO_WRAP) }
        service.uploadGrillyPlusFirmware(authorization = auth, firmware = file.firmwareBody(onBytesWritten))
    }
}

/** Demo mode exercises the same neutral boundary as a physical device. */
@Singleton
class DemoGrillyDeviceApi @Inject constructor(fake: FakeGrillyApi) : FreeGrillyApiAdapter(fake)
