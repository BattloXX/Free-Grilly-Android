package org.battlo.freegrilly.data.update

import android.content.Context
import android.os.Environment
import androidx.annotation.StringRes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.*
import org.battlo.freegrilly.data.api.GrillyApiService
import org.battlo.freegrilly.data.device.GrillyDeviceApiHolder
import org.battlo.freegrilly.data.device.GrillyPlusApiAdapter
import org.battlo.freegrilly.data.device.model.DeviceIdentity
import org.battlo.freegrilly.data.device.state
import org.battlo.freegrilly.data.security.OtaPasswordStore
import org.battlo.freegrilly.di.ApplicationScope
import org.battlo.freegrilly.di.NetworkModule
import org.battlo.freegrilly.domain.AlarmController
import org.battlo.freegrilly.ui.UserMessages
import org.battlo.freegrilly.ui.update.OtaPasswordAction
import org.battlo.freegrilly.ui.update.nextOtaPasswordAction
import retrofit2.HttpException
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.TimeSource

data class FirmwareOffer(val uuid: String, val info: DeviceFirmwareInfo)

sealed interface FirmwareUpdateState {
    data object Checking : FirmwareUpdateState
    data object UpToDate : FirmwareUpdateState
    data class Confirm(val offer: FirmwareOffer, val warn: Boolean, val fileReady: Boolean = false) : FirmwareUpdateState
    data class Password(val offer: FirmwareOffer, val wrong: Boolean, val fileReady: Boolean, val warned: Boolean) : FirmwareUpdateState
    data class Running(val step: Step, val percent: Int? = null) : FirmwareUpdateState
    data class Done(val version: String) : FirmwareUpdateState
    data class Pending(val offer: FirmwareOffer) : FirmwareUpdateState
    data class Error(@StringRes val message: Int, val detail: String? = null) : FirmwareUpdateState

    enum class Step { PREPARING, DOWNLOADING, VALIDATING, UPLOADING, RESTARTING, CONFIRMING }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Singleton
class FirmwareUpdateCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val devices: DeviceStore,
    private val repository: GrillyRepository,
    private val connector: DeviceConnector,
    private val adapters: GrillyDeviceApiHolder,
    private val api: GrillyApiService,
    private val httpClient: OkHttpClient,
    private val assets: FirmwareAssetService,
    private val checker: DeviceFirmwareChecker,
    private val passwords: OtaPasswordStore,
    private val alarms: AlarmController,
    private val messages: UserMessages,
) {
    private val operationLock = Mutex()
    private val checkLock = Mutex()
    private val operation = MutableStateFlow<Pair<String, FirmwareUpdateState>?>(null)
    private val binary get() = File(context.cacheDir, "firmware-update.bin")

    val state: Flow<FirmwareUpdateState?> = combine(operation, devices.selectedDeviceUuid, repository.isDemo) { task, uuid, demo ->
        task?.takeIf { it.first == uuid && !demo }?.second
    }
    val busy: Flow<Boolean> = operation.map {
        it?.second is FirmwareUpdateState.Running || it?.second == FirmwareUpdateState.Checking
    }

    private val savedOffer = devices.selectedDeviceUuid.distinctUntilChanged().flatMapLatest { uuid ->
        if (uuid == null) flowOf(null)
        else devices.firmwareOffer(uuid).map { info -> info?.let { FirmwareOffer(uuid, it) } }
    }
    val available: Flow<FirmwareOffer?> = combine(
        savedOffer, devices.selectedDeviceUuid, devices.knownDevices, repository.features, repository.isDemo,
    ) { offer, uuid, known, features, demo ->
        val device = known.firstOrNull { it.uuid == uuid }
        offer?.takeIf {
            it.uuid == uuid && !demo && features.ota && device != null &&
                checker.isNewer(it.info.version, device.firmwareVersion.trimStart('v'))
        }
    }

    val dashboardOffer: Flow<FirmwareOffer?> = available.flatMapLatest { offer ->
        if (offer == null) flowOf(null)
        else devices.isFirmwareDismissed(offer.uuid, offer.info.version).map { hidden -> offer.takeUnless { hidden } }
    }.combine(busy) { offer, updating -> offer.takeUnless { updating } }

    init {
        scope.launch {
            repository.statusFlow.map { (it as? GrillyUiState.Connected)?.deviceUuid }
                .distinctUntilChanged().collect { uuid ->
                    if (uuid != null) quietly { automaticCheck(uuid) }
                }
        }
        scope.launch(Dispatchers.IO) {
            operationLock.withLock {
                if (operation.value == null) cleanBinaries()
            }
            devices.selectedDeviceUuid.distinctUntilChanged().collect {
                operationLock.withLock {
                    if (operation.value?.first != devices.selectedDeviceUuid.first()) {
                        binary.delete()
                        operation.value = null
                    }
                }
            }
        }
    }

    private suspend fun automaticCheck(uuid: String) = checkLock.withLock {
        val device = selectedOtaDevice(uuid) ?: return@withLock
        if (!devices.claimFirmwareCheck(uuid, System.currentTimeMillis())) return@withLock
        cacheCheckResult(device.uuid, checker.checkForFirmwareUpdate(device))
    }

    fun checkNow() = runOperation { uuid ->
        val device = selectedOtaDevice(uuid) ?: return@runOperation
        publish(uuid, FirmwareUpdateState.Checking)
        val result = checkLock.withLock {
            checker.checkForFirmwareUpdate(device).also {
                savePreference { cacheCheckResult(uuid, it) }
            }
        }
        when (result) {
            is UpdateCheckResult.Available -> operation.value = null
            UpdateCheckResult.UpToDate -> publish(uuid, FirmwareUpdateState.UpToDate)
            is UpdateCheckResult.Failed -> fail(uuid, when (result.reason) {
                UpdateCheckResult.Reason.RELEASE_REQUEST -> R.string.firmware_no_internet
                UpdateCheckResult.Reason.DEVICE_UNREACHABLE -> R.string.firmware_grill_unreachable
                UpdateCheckResult.Reason.INVALID_RELEASE -> R.string.update_check_release_invalid
            })
        }
    }

    private suspend fun cacheCheckResult(uuid: String, result: UpdateCheckResult<DeviceFirmwareInfo>) {
        when (result) {
            is UpdateCheckResult.Available -> devices.saveFirmwareOffer(uuid, result.info)
            UpdateCheckResult.UpToDate -> devices.saveFirmwareOffer(uuid, null)
            is UpdateCheckResult.Failed -> Unit
        }
    }

    fun dismissOffer(offer: FirmwareOffer) {
        scope.launch {
            savePreference { devices.dismissFirmware(offer.uuid, offer.info.version) }
        }
    }

    fun prepare(offer: FirmwareOffer) = runOperation { uuid ->
        if (offer.uuid != uuid || selectedOtaDevice(uuid) == null) return@runOperation
        cleanBinaries()
        publish(uuid, FirmwareUpdateState.Running(FirmwareUpdateState.Step.PREPARING))
        val ready = connector.withSelectedDeviceRequest(uuid) { preflight(offer) }
        if (ready == null) fail(uuid, R.string.firmware_device_changed)
        else if (ready == FirmwarePreflight.READY || ready == FirmwarePreflight.WARN) {
            publish(uuid, FirmwareUpdateState.Confirm(offer, ready == FirmwarePreflight.WARN))
        }
    }

    fun install(confirmation: FirmwareUpdateState.Confirm) = runOperation { uuid ->
        if (!isCurrent(uuid, confirmation)) return@runOperation
        val stored = if (adapters.api is GrillyPlusApiAdapter) quietly { passwords.load(uuid) } else null
        val authHint = adapters.api is GrillyPlusApiAdapter && repository.capabilitiesFlow.value.hasFlag(Capabilities.OTA_AUTH)
        when (nextOtaPasswordAction(authHint, stored != null)) {
            OtaPasswordAction.ASK_FOR_PASSWORD ->
                publish(uuid, FirmwareUpdateState.Password(confirmation.offer, wrong = false, confirmation.fileReady, confirmation.warn))
            OtaPasswordAction.UPLOAD_WITH_STORED_PASSWORD, OtaPasswordAction.UPLOAD_WITHOUT_PASSWORD ->
                install(confirmation.offer, stored.orEmpty(), remember = false, fileReady = confirmation.fileReady, warned = confirmation.warn)
        }
    }

    fun submitPassword(prompt: FirmwareUpdateState.Password, password: String, remember: Boolean) = runOperation { uuid ->
        if (!isCurrent(uuid, prompt)) return@runOperation
        install(prompt.offer, password, remember, prompt.fileReady, warned = prompt.warned)
    }

    fun forgetPassword(prompt: FirmwareUpdateState.Password) = runOperation { uuid ->
        if (isCurrent(uuid, prompt)) savePreference { passwords.delete(uuid) }
    }

    fun dismiss(state: FirmwareUpdateState) = runOperation { uuid ->
        if (!isCurrent(uuid, state)) return@runOperation
        binary.delete()
        operation.value = null
    }

    fun retryConfirmation(pending: FirmwareUpdateState.Pending) = runOperation { uuid ->
        if (!isCurrent(uuid, pending)) return@runOperation
        val outcome = connector.withFirmwareConnection(uuid) { verify(pending.offer) } ?: FirmwareOutcome.DeviceChanged
        showOutcome(pending.offer, outcome, fileReady = false)
    }

    private suspend fun install(
        offer: FirmwareOffer,
        password: String,
        remember: Boolean,
        fileReady: Boolean,
        warned: Boolean,
    ) {
        val uuid = offer.uuid
        try {
            if (!fileReady && !download(offer)) return
            publish(uuid, FirmwareUpdateState.Running(FirmwareUpdateState.Step.VALIDATING))
            val valid = quietly { isValidFirmware(binary, offer.info.assetSizeBytes, offer.info.digest) } == true
            if (!valid) {
                fail(uuid, R.string.firmware_invalid_file)
                return
            }
            val outcome = connector.withFirmwareConnection(uuid) {
                publish(uuid, FirmwareUpdateState.Running(FirmwareUpdateState.Step.PREPARING))
                when (preflight(offer)) {
                    FirmwarePreflight.LOW_BATTERY, FirmwarePreflight.UNAVAILABLE -> return@withFirmwareConnection null
                    FirmwarePreflight.WARN -> if (!warned) {
                        publish(uuid, FirmwareUpdateState.Confirm(offer, warn = true, fileReady = true))
                        return@withFirmwareConnection null
                    }
                    FirmwarePreflight.READY -> Unit
                }
                var accepted = false
                transferFirmware(
                    stillSelected = { repository.selectedDeviceUuid() == uuid && !repository.isDemo.value },
                    upload = { upload(offer, password).also { accepted = it == FirmwareTransfer.Accepted } },
                    verify = {
                        verify(offer).also {
                            if (remember && (accepted || it is FirmwareOutcome.Confirmed)) {
                                savePreference { passwords.save(uuid, password) }
                            }
                        }
                    },
                )
            }
            if (outcome != null) {
                if (outcome == FirmwareOutcome.UploadFailed(FirmwareTransfer.WrongPassword)) {
                    savePreference { passwords.delete(uuid) }
                }
                showOutcome(offer, outcome, fileReady = true, warned, triedPassword = password.isNotEmpty())
            } else if (operation.value?.second is FirmwareUpdateState.Running) {
                fail(uuid, R.string.firmware_device_changed)
            }
        } finally {
            val keepFile = when (val state = operation.value?.second) {
                is FirmwareUpdateState.Password -> state.fileReady
                is FirmwareUpdateState.Confirm -> state.fileReady
                else -> false
            }
            if (!keepFile) binary.delete()
        }
    }

    private suspend fun preflight(offer: FirmwareOffer): FirmwarePreflight {
        val uuid = offer.uuid
        val info = quietly { api.getInfo() }
        val version = info?.resolvedFirmwareVersion
        if (info == null || version.isNullOrBlank()) {
            fail(uuid, R.string.firmware_grill_unreachable)
            return FirmwarePreflight.UNAVAILABLE
        }
        if (info.resolvedUuid != uuid || !firmwareVersionMatches(version, offer.info.currentDeviceVersion) ||
            !Capabilities.normalize(info.capabilities).hasFlag(Capabilities.OTA)
        ) {
            savePreference { devices.saveFirmwareOffer(uuid, null) }
            fail(uuid, R.string.firmware_device_changed)
            return FirmwarePreflight.UNAVAILABLE
        }
        val status = quietly { api.getGrillStatus().state(DeviceIdentity()) }
        if (status != null && status.identity.uuid.isNotBlank() && status.identity.uuid != uuid) {
            fail(uuid, R.string.firmware_device_changed)
            return FirmwarePreflight.UNAVAILABLE
        }
        return firmwarePreflight(status, repository.isDemo.value, alarms.unacknowledged.value.isNotEmpty()).also {
            when (it) {
                FirmwarePreflight.LOW_BATTERY -> fail(uuid, R.string.firmware_low_battery)
                FirmwarePreflight.UNAVAILABLE -> fail(uuid, R.string.firmware_grill_unreachable)
                else -> Unit
            }
        }
    }

    private suspend fun download(offer: FirmwareOffer): Boolean {
        val uuid = offer.uuid
        val size = offer.info.assetSizeBytes
        publish(uuid, FirmwareUpdateState.Running(FirmwareUpdateState.Step.DOWNLOADING, 0))
        return try {
            assets.downloadAsset(offer.info.downloadUrl).use { body ->
                binary.outputStream().buffered().use { output ->
                    val input = body.byteStream()
                    val buffer = ByteArray(8192)
                    var written = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        written += count
                        if (written > size) {
                            fail(uuid, R.string.firmware_invalid_file)
                            return false
                        }
                        output.write(buffer, 0, count)
                        publish(uuid, FirmwareUpdateState.Running(FirmwareUpdateState.Step.DOWNLOADING, percent(written, size)))
                    }
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: HttpException) {
            fail(uuid, R.string.firmware_download_failed)
            false
        } catch (_: IOException) {
            fail(uuid, R.string.firmware_no_internet)
            false
        }
    }

    private suspend fun upload(offer: FirmwareOffer, password: String): FirmwareTransfer {
        val size = offer.info.assetSizeBytes
        var sent = 0L
        publish(offer.uuid, FirmwareUpdateState.Running(FirmwareUpdateState.Step.UPLOADING, 0))
        return try {
            // The upload cannot be repeated, so it must not hit a pooled connection the grill already closed.
            httpClient.connectionPool.evictAll()
            adapters.api.uploadFirmware(binary, password) { written ->
                sent = written
                publish(offer.uuid, FirmwareUpdateState.Running(FirmwareUpdateState.Step.UPLOADING, percent(written, size)))
            }
            FirmwareTransfer.Accepted
        } catch (e: HttpException) {
            val text = e.response()?.errorBody()?.use { quietly { it.string() } }
            firmwareHttpFailure(e.code(), adapters.api is GrillyPlusApiAdapter, errorDetail(text, password))
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            if (sent >= size) FirmwareTransfer.ResponseLost else FirmwareTransfer.Unreachable
        }
    }

    private suspend fun DeviceConnector.FirmwareConnection.verify(offer: FirmwareOffer): FirmwareOutcome {
        val uuid = offer.uuid
        publish(uuid, FirmwareUpdateState.Running(FirmwareUpdateState.Step.RESTARTING))
        val outcome = confirmFirmware(
            uuid, offer.info.version,
            waitForRestart = { probe ->
                withTimeoutOrNull(90_000) {
                    delay(2_500)
                    while (true) {
                        val started = TimeSource.Monotonic.markNow()
                        if (probe()) break
                        delay((2_500 - started.elapsedNow().inWholeMilliseconds).coerceAtLeast(0))
                    }
                }
            },
            readInfo = { withTimeoutOrNull(2_500) { firmwareInfo() } },
            reconnect = {
                publish(uuid, FirmwareUpdateState.Running(FirmwareUpdateState.Step.CONFIRMING))
                reconnect()
            },
        )
        if (outcome is FirmwareOutcome.Confirmed) {
            publish(uuid, FirmwareUpdateState.Running(FirmwareUpdateState.Step.CONFIRMING))
            savePreference { confirm(outcome.info) }
            savePreference { devices.saveFirmwareOffer(uuid, null) }
        }
        return outcome
    }

    private fun showOutcome(
        offer: FirmwareOffer,
        outcome: FirmwareOutcome,
        fileReady: Boolean,
        warned: Boolean = false,
        triedPassword: Boolean = false,
    ) {
        val uuid = offer.uuid
        when (outcome) {
            is FirmwareOutcome.Confirmed -> publish(uuid, FirmwareUpdateState.Done(offer.info.version))
            FirmwareOutcome.NoReply -> publish(uuid, FirmwareUpdateState.Pending(offer))
            FirmwareOutcome.NotInstalled -> fail(uuid, R.string.firmware_not_installed)
            FirmwareOutcome.DeviceChanged -> fail(uuid, R.string.firmware_device_changed)
            is FirmwareOutcome.UploadFailed -> when (val transfer = outcome.transfer) {
                FirmwareTransfer.WrongPassword -> publish(uuid, FirmwareUpdateState.Password(offer, wrong = triedPassword, fileReady, warned))
                is FirmwareTransfer.Rejected -> fail(uuid, R.string.firmware_rejected, transfer.detail)
                else -> fail(uuid, R.string.firmware_grill_unreachable)
            }
        }
    }

    private fun errorDetail(text: String?, password: String): String? {
        val detail = quietly { NetworkModule.json.parseToJsonElement(text.orEmpty()).jsonObject["error"]?.jsonPrimitive?.content }
        return detail?.takeIf { it.isNotBlank() }?.let {
            if (password.isEmpty()) it else it.replace(password, "•••")
        }
    }

    private suspend fun selectedOtaDevice(uuid: String): KnownDevice? {
        if (repository.isDemo.value || devices.selectedDeviceUuid.first() != uuid) return null
        return devices.knownDevices.first().firstOrNull {
            it.uuid == uuid && Capabilities.normalize(it.capabilities).hasFlag(Capabilities.OTA)
        }
    }

    private fun cleanBinaries() {
        listOfNotNull(context.cacheDir, context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)).forEach { dir ->
            dir.listFiles()?.filter { it.isFile && it.name.startsWith("firmware-") && it.extension == "bin" }
                ?.forEach { it.delete() }
        }
    }

    private fun isCurrent(uuid: String, state: FirmwareUpdateState) = operation.value == (uuid to state)
    private fun publish(uuid: String, state: FirmwareUpdateState) { operation.value = uuid to state }
    private fun fail(uuid: String, @StringRes message: Int, detail: String? = null) =
        publish(uuid, FirmwareUpdateState.Error(message, detail))

    private fun percent(written: Long, size: Long): Int =
        if (size > 0) (written.toDouble() * 100 / size).toInt().coerceIn(0, 100) else 0

    private fun runOperation(block: suspend (String) -> Unit) {
        scope.launch(Dispatchers.IO) {
            if (!operationLock.tryLock()) return@launch
            try {
                val uuid = devices.selectedDeviceUuid.first() ?: return@launch
                if (repository.isDemo.value) return@launch
                try {
                    block(uuid)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    binary.delete()
                    fail(uuid, R.string.firmware_upload_failed)
                }
            } finally {
                operationLock.unlock()
            }
        }
    }

    private inline fun <T> quietly(block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private inline fun savePreference(block: () -> Unit) {
        if (quietly { block(); true } == null) messages.show(R.string.firmware_save_failed)
    }
}
