package org.battlo.freegrilly.data

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.battlo.freegrilly.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.battlo.freegrilly.data.api.BaseUrlInterceptor
import org.battlo.freegrilly.data.api.DeviceHost
import org.battlo.freegrilly.data.api.GrillyApiService
import org.battlo.freegrilly.data.api.models.DeviceInfo
import org.battlo.freegrilly.data.api.models.GrillStatusResponse
import org.battlo.freegrilly.data.device.GrillyDeviceApiHolder
import org.battlo.freegrilly.data.device.RetrofitGrillyDeviceApi
import org.battlo.freegrilly.service.MonitoringController
import org.battlo.freegrilly.util.Permissions
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared connection logic used by both [org.battlo.freegrilly.ui.MainViewModel] (auto-reconnect
 * on launch) and [org.battlo.freegrilly.ui.devices.DeviceSelectorViewModel] (manual selection).
 *
 * Strategy:
 * Try the saved IP, the saved mDNS hostname, then NSD rediscovery by UUID.
 * Pause polling before changing the host. A verified connection is saved in [DeviceStore]
 * before polling resumes with its adapter and capabilities.
 */
@Singleton
class DeviceConnector @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: GrillyApiService,
    private val nsdDiscovery: NsdDiscovery,
    private val deviceStore: DeviceStore,
    private val baseUrlInterceptor: BaseUrlInterceptor,
    private val repository: GrillyRepository,
    private val deviceApiHolder: GrillyDeviceApiHolder,
    private val monitoringController: MonitoringController,
) {
    private val TAG = "DeviceConnector"
    private val connectionMutex = Mutex()
    private val firmwareDiscovery by lazy { NsdDiscovery(context) }
    @Volatile private var pendingReconnect: Job? = null

    /**
     * Reconnects to the selected device. Looking for an unreachable grill takes up to half a
     * minute, so any other connection request cancels this one instead of waiting for it.
     */
    suspend fun reconnect(device: KnownDevice, restoreOnLaunch: Boolean = false): ConnectResult {
        cancelReconnect()
        val job = currentCoroutineContext().job
        pendingReconnect = job
        return try {
            connectLocked(device, restoreOnLaunch)
        } finally {
            if (pendingReconnect === job) pendingReconnect = null
        }
    }

    suspend fun cancelReconnect() {
        pendingReconnect?.cancelAndJoin()
    }

    suspend fun connect(device: KnownDevice): ConnectResult {
        cancelReconnect()
        return connectLocked(device, restoreOnLaunch = false)
    }

    internal suspend fun <T> withSelectedDeviceRequest(uuid: String, request: suspend () -> T): T? =
        connectionMutex.withLock {
            if (!isSelectedDevice(uuid)) return@withLock null
            repository.betweenPolls(request)
        }

    private suspend fun isSelectedDevice(uuid: String): Boolean =
        !repository.isDemo.value && deviceStore.selectedDeviceUuid.first() == uuid

    internal suspend fun <T> withFirmwareConnection(
        uuid: String,
        operation: suspend FirmwareConnection.() -> T,
    ): T? = connectionMutex.withLock {
        if (!isSelectedDevice(uuid) || !repository.activeCapabilities.hasFlag(Capabilities.OTA)) return@withLock null
        val device = deviceStore.knownDevices.first().firstOrNull { it.uuid == uuid } ?: return@withLock null
        val originalHost = baseUrlInterceptor.currentHost.value
        val connection = FirmwareConnection(device)
        repository.firmwareTransfer.value = true
        try {
            repository.pauseForConnectionChange(clearAlarms = false, resetHistory = false)
            connection.operation()
        } finally {
            baseUrlInterceptor.currentHost.value = connection.verifiedHost ?: originalHost
            repository.resumeConnection(demo = false, deviceUuid = uuid)
            if (!monitoringController.isRunning.value) repository.onBackgroundMonitoringStopped()
            repository.firmwareTransfer.value = false
        }
    }

    /** All requests run under the connection lock, including rediscovery after reboot. */
    internal inner class FirmwareConnection(private val device: KnownDevice) {
        var verifiedHost: String? = null
            private set

        suspend fun reconnect(): DeviceInfo? {
            var response: DeviceInfo? = null
            this@DeviceConnector.reconnect(device.copy(ip = baseUrlInterceptor.currentHost.value), firmwareDiscovery) { candidate ->
                baseUrlInterceptor.currentHost.value = candidate.ip
                response = firmwareInfo()
                if (response != null) verifiedHost = candidate.ip
                response != null
            }
            return response
        }

        suspend fun firmwareInfo(): DeviceInfo? = requestInfo()?.takeIf {
            it.resolvedUuid == device.uuid && it.resolvedFirmwareVersion.isNotBlank()
        }

        suspend fun confirm(info: DeviceInfo) {
            require(info.resolvedUuid == device.uuid)
            val updated = enrich(device.copy(ip = baseUrlInterceptor.currentHost.value), info)
            verifiedHost = updated.ip
            selectAdapter(updated)
            (deviceApiHolder.api as? RetrofitGrillyDeviceApi)?.acceptInfo(info)
            repository.setCapabilities(updated.capabilities)
            deviceStore.saveAndSelectDevice(updated)
        }
    }

    private suspend fun connectLocked(device: KnownDevice, restoreOnLaunch: Boolean): ConnectResult =
        connectionMutex.withLock {
            if (restoreOnLaunch && (repository.isDemo.value || deviceStore.selectedDeviceUuid.first() != device.uuid)) {
                return@withLock ConnectResult(false)
            }
            changeConnection(device.uuid, device.takeIf { restoreOnLaunch }) { connectKnownDevice(device) }
        }

    suspend fun enterDemo(persist: Boolean = true) {
        cancelReconnect()
        connectionMutex.withLock { startDemo(persist) }
    }

    private suspend fun startDemo(persist: Boolean) {
        if (repository.isDemo.value) {
            repository.startPolling()
            return
        }
        val previousUuid = deviceStore.selectedDeviceUuid.first()?.takeUnless { it == "demo" }
        val wasMonitoring = monitoringController.isRunning.value
        withContext(NonCancellable) {
            monitoringController.stop()
            repository.pauseForConnectionChange(clearAlarms = true, resetHistory = true)
            try {
                if (persist) deviceStore.setDemoMode(true)
            } catch (e: Exception) {
                repository.resumeConnection(demo = false, deviceUuid = previousUuid)
                if (wasMonitoring) monitoringController.start()
                throw e
            }
            repository.setDemoMode()
        }
    }

    suspend fun exitDemo() = connectionMutex.withLock {
        withContext(NonCancellable) {
            deviceStore.setDemoMode(false)
            repository.pauseForConnectionChange(clearAlarms = true, resetHistory = true)
            deviceApiHolder.selectForFirmware(null)
            repository.setCapabilities(emptyList())
            repository.resumeConnection(demo = false)
        }
    }

    suspend fun <T> withSetupDevice(host: String, request: suspend () -> T): T {
        cancelReconnect()
        return connectionMutex.withLock { runOnSetupDevice(host, request) }
    }

    private suspend fun <T> runOnSetupDevice(host: String, request: suspend () -> T): T {
        val oldHost = baseUrlInterceptor.currentHost.value
        val oldAdapter = deviceApiHolder.api
        val demo = repository.isDemo.value
        val oldUuid = deviceStore.selectedDeviceUuid.first()?.takeUnless { it == "demo" }
        return try {
            repository.pauseForConnectionChange(clearAlarms = false, resetHistory = false)
            baseUrlInterceptor.currentHost.value = host
            request()
        } finally {
            baseUrlInterceptor.currentHost.value = oldHost
            deviceApiHolder.restore(oldAdapter)
            repository.resumeConnection(demo = demo, deviceUuid = oldUuid)
        }
    }

    private suspend fun changeConnection(
        targetUuid: String?,
        savedDeviceAtLaunch: KnownDevice? = null,
        attempt: suspend () -> ConnectResult,
    ): ConnectResult {
        val oldUuid = deviceStore.selectedDeviceUuid.first()
        val oldHost = baseUrlInterceptor.currentHost.value
        val oldAdapter = deviceApiHolder.api
        val oldCapabilities = repository.activeCapabilities.toList()
        val wasDemo = repository.isDemo.value
        val wasMonitoring = monitoringController.isRunning.value
        val previousDevice = oldUuid != null && oldUuid != "demo"
        val monitoringEnabled = deviceStore.backgroundMonitoring.first()
        val switching = isDeviceSwitch(oldUuid, targetUuid, wasDemo)
        val restoreOnLaunch = savedDeviceAtLaunch != null
        return try {
            connectWithFallback(
                restore = {
                    if (savedDeviceAtLaunch == null) {
                        baseUrlInterceptor.currentHost.value = oldHost
                        deviceApiHolder.restore(oldAdapter)
                        repository.setCapabilities(oldCapabilities)
                    } else {
                        baseUrlInterceptor.currentHost.value = savedDeviceAtLaunch.ip
                        selectAdapter(savedDeviceAtLaunch)
                        repository.setCapabilities(savedDeviceAtLaunch.capabilities)
                    }
                    repository.resumeConnection(
                        demo = wasDemo,
                        deviceUuid = oldUuid.takeIf { previousDevice },
                        seedHistory = restoreOnLaunch,
                        // This grill was just unreachable. Polling continues and corrects the state.
                        unreachable = !switching && targetUuid != null,
                    )
                    if (restoreOnLaunch) monitoringController.startOnAppOpen(allowFirstStart = true)
                    else if (wasMonitoring) monitoringController.start()
                },
            ) {
                if (switching || targetUuid == null) monitoringController.stop()
                // Alarms and history of the old grill stay until the new one is confirmed.
                repository.pauseForConnectionChange(
                    clearAlarms = false,
                    resetHistory = false,
                    keepDisconnectedReading = !switching && targetUuid != null,
                )
                val result = attempt()
                if (result.success && restoreOnLaunch) {
                    monitoringController.startOnAppOpen(allowFirstStart = true)
                } else if (result.success && monitoringEnabled) {
                    monitoringController.start()
                }
                result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Connection failed", e)
            ConnectResult(false, R.string.connection_failed)
        }
    }

    private suspend fun connectKnownDevice(device: KnownDevice): ConnectResult =
        reconnect(device) { verifyAndSave(it, savedByHost = device.uuid == device.ip) }

    private suspend fun reconnect(
        device: KnownDevice,
        discovery: NsdDiscovery = nsdDiscovery,
        verify: suspend (KnownDevice) -> Boolean,
    ): ConnectResult {
        if (DeviceHost.isValid(device.ip) && verify(device)) return ConnectResult(true)

        // A saved hostname can still resolve after DHCP changes the device IP.
        val mdnsHost = device.mdnsHostname.takeIf { it.isNotBlank() }
            ?.let { if (it.endsWith(".local")) it else "$it.local" }
        if (mdnsHost != null && DeviceHost.isValid(mdnsHost) && verify(device.copy(ip = mdnsHost))) {
            return ConnectResult(true)
        }

        // 3) Slow path: NSD re-discovery by UUID. Requires the Nearby-Wi-Fi runtime
        //    permission on Android 13+; without it discovery silently finds nothing, so
        //    surface an actionable message instead of a generic "not found".
        if (!Permissions.hasNearbyWifi(context)) {
            Log.w(TAG, "Nearby-Wi-Fi permission missing — cannot run mDNS discovery")
            return ConnectResult(
                success = false,
                errorRes = R.string.connection_nearby_permission,
            )
        }

        Log.d(TAG, "Fast/hostname path failed for ${device.name}; starting mDNS re-discovery")
        discovery.startDiscovery(includeOriginal = true, targetUuid = device.uuid)
        val found = try {
            withTimeoutOrNull(15_000) {
                discovery.state.filterIsInstance<DiscoveryState.Found>().first()
            }
        } finally {
            discovery.stopDiscovery()
        }

        if (found != null && verify(device.copy(ip = found.ip))) return ConnectResult(true)
        return ConnectResult(false, R.string.connection_device_not_found)
    }

    /**
     * Connect by raw IP address (no UUID known — e.g. manual entry or freshly discovered device).
     * Fetches /api/info to build a full [KnownDevice] record.
     */
    suspend fun connectByIp(ip: String, expectedUuid: String? = null): ConnectResult {
        val normalized = DeviceHost.normalize(ip)
            ?: return ConnectResult(false, R.string.connection_invalid_ip, ip)
        cancelReconnect()
        return connectionMutex.withLock {
            changeConnection(expectedUuid) {
                connectDirectly(normalized, expectedUuid)
            }
        }
    }

    private suspend fun connectDirectly(
        host: String,
        expectedUuid: String?,
    ): ConnectResult {
        val status = requestStatus(host) ?: return ConnectResult(false, R.string.connection_ip_unreachable, host)
        val info = requestInfo()
        if (expectedUuid != null && info?.resolvedUuid != expectedUuid) {
            return ConnectResult(false, R.string.connection_device_not_found)
        }
        val fallback = KnownDevice(
            uuid = status.resolvedUuid.ifBlank { host },
            name = status.name.ifBlank { "Grilleye" },
            ip = host,
            mdnsHostname = status.resolvedHostname,
            firmwareVersion = status.resolvedFirmware,
        )
        val device = enrich(fallback, info)
        persistDevice(device)
        return ConnectResult(true)
    }

    private suspend fun requestStatus(host: String): GrillStatusResponse? {
        baseUrlInterceptor.currentHost.value = host
        return withTimeoutOrNull(8_000) {
            runCatching { api.getGrillStatus() }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        }
    }

    private suspend fun requestInfo(): DeviceInfo? =
        runCatching { api.getInfo() }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    private suspend fun verifyAndSave(device: KnownDevice, savedByHost: Boolean = device.uuid == device.ip): Boolean {
        val status = requestStatus(device.ip) ?: return false
        val info = requestInfo()
        val reportedUuid = info?.resolvedUuid.orEmpty().ifBlank { status.resolvedUuid }
        // Some legacy devices were saved using their IP because no UUID was available.
        if (reportedUuid.isNotBlank() && reportedUuid != device.uuid && !savedByHost) return false
        val updated = enrich(device, info)
        persistDevice(updated)
        return true
    }

    private fun enrich(fallback: KnownDevice, info: DeviceInfo?): KnownDevice {
        val seen = fallback.copy(lastSeen = System.currentTimeMillis())
        return if (info == null) seen else seen.copy(
            uuid = info.resolvedUuid.ifBlank { seen.uuid },
            name = info.name.ifBlank { seen.name },
            mdnsHostname = info.resolvedHostname.ifBlank { seen.mdnsHostname },
            capabilities = info.capabilities,
            firmwareVersion = info.resolvedFirmwareVersion.ifBlank { seen.firmwareVersion },
            apiVersion = info.apiVersion,
            firmwareName = info.firmware,
            firmwareVariant = if (info.firmware.equals("grilly-plus", ignoreCase = true)) {
                FirmwareVariant.GRILLY_PLUS
            } else {
                FirmwareVariant.FREE_GRILLY
            },
        )
    }

    private fun selectAdapter(device: KnownDevice) {
        deviceApiHolder.selectForFirmware(
            device.firmwareName.ifBlank { if (device.firmwareVariant == FirmwareVariant.GRILLY_PLUS) "grilly-plus" else "" },
        )
    }

    private suspend fun persistDevice(device: KnownDevice) {
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            if (isDeviceSwitch(deviceStore.selectedDeviceUuid.first(), device.uuid, repository.isDemo.value)) {
                repository.pauseForConnectionChange(clearAlarms = true, resetHistory = true)
            }
            deviceStore.saveAndSelectDevice(device)
            selectAdapter(device)
            repository.setCapabilities(device.capabilities)
            repository.resumeConnection(demo = false, deviceUuid = device.uuid, seedHistory = true)
        }
    }
}

/** Result of a [DeviceConnector] connect operation. */
data class ConnectResult(
    val success: Boolean,
    @StringRes val errorRes: Int? = null,
    val errorArgument: String? = null,
)
