package org.battlo.freegrilly.data.update

import org.battlo.freegrilly.data.api.models.DeviceInfo
import org.battlo.freegrilly.data.device.model.GrillState
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest

internal const val FIRMWARE_CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L

internal fun firmwareCheckDue(lastCheck: Long?, now: Long): Boolean =
    lastCheck == null || now - lastCheck >= FIRMWARE_CHECK_INTERVAL_MS

internal enum class FirmwarePreflight { READY, WARN, LOW_BATTERY, UNAVAILABLE }

internal fun firmwarePreflight(status: GrillState?, demo: Boolean, pendingAlarm: Boolean): FirmwarePreflight = when {
    demo || status == null -> FirmwarePreflight.UNAVAILABLE
    (status.batteryPercentage ?: 100) < 30 && status.batteryCharging != true -> FirmwarePreflight.LOW_BATTERY
    pendingAlarm || status.alarmActive || status.timerActive || status.probes.any { it.connected || it.alarm } ->
        FirmwarePreflight.WARN
    else -> FirmwarePreflight.READY
}

internal fun isValidFirmware(file: File, expectedSize: Long, digest: String?): Boolean {
    if (expectedSize <= 0 || !file.isFile || file.length() != expectedSize) return false
    val expectedHash = digest?.takeIf { it.startsWith("sha256:", ignoreCase = true) }?.substringAfter(':')
    return file.inputStream().buffered().use { input ->
        if (expectedHash == null) return@use input.read() == 0xE9
        val sha256 = MessageDigest.getInstance("SHA-256")
        val verifiedInput = DigestInputStream(input, sha256)
        if (verifiedInput.read() != 0xE9) return@use false
        val buffer = ByteArray(8192)
        while (verifiedInput.read(buffer) != -1) Unit
        sha256.digest().joinToString("") { "%02x".format(it) }.equals(expectedHash, ignoreCase = true)
    }
}

internal fun firmwareVersionMatches(reported: String, expected: String): Boolean =
    reported.trim().removePrefix("v") == expected.trim().removePrefix("v")

internal sealed interface FirmwareTransfer {
    data object Accepted : FirmwareTransfer
    data object ResponseLost : FirmwareTransfer
    data object WrongPassword : FirmwareTransfer
    data object Unreachable : FirmwareTransfer
    data class Rejected(val detail: String?) : FirmwareTransfer
}

internal fun firmwareHttpFailure(code: Int, supportsPassword: Boolean, detail: String?): FirmwareTransfer =
    if (code == 401 && supportsPassword) FirmwareTransfer.WrongPassword else FirmwareTransfer.Rejected(detail)

internal sealed interface FirmwareOutcome {
    data object DeviceChanged : FirmwareOutcome
    data class UploadFailed(val transfer: FirmwareTransfer) : FirmwareOutcome
    data class Confirmed(val info: DeviceInfo) : FirmwareOutcome
    data object NotInstalled : FirmwareOutcome
    data object NoReply : FirmwareOutcome
}

internal suspend fun transferFirmware(
    stillSelected: suspend () -> Boolean,
    upload: suspend () -> FirmwareTransfer,
    verify: suspend () -> FirmwareOutcome,
): FirmwareOutcome {
    if (!stillSelected()) return FirmwareOutcome.DeviceChanged
    return when (val result = upload()) {
        FirmwareTransfer.Accepted, FirmwareTransfer.ResponseLost -> verify()
        else -> FirmwareOutcome.UploadFailed(result)
    }
}

internal suspend fun confirmFirmware(
    uuid: String,
    version: String,
    waitForRestart: suspend (probe: suspend () -> Boolean) -> Unit,
    readInfo: suspend () -> DeviceInfo?,
    reconnect: suspend () -> DeviceInfo?,
): FirmwareOutcome {
    var matched: DeviceInfo? = null
    var answered = false
    fun observe(info: DeviceInfo?): Boolean {
        if (info == null || info.resolvedUuid != uuid || info.resolvedFirmwareVersion.isBlank()) return false
        answered = true
        if (!firmwareVersionMatches(info.resolvedFirmwareVersion, version)) return false
        matched = info
        return true
    }
    waitForRestart { observe(readInfo()) }
    if (matched == null) observe(reconnect())
    return matched?.let { FirmwareOutcome.Confirmed(it) }
        ?: if (answered) FirmwareOutcome.NotInstalled else FirmwareOutcome.NoReply
}

internal fun firmwareReleaseText(markdown: String): String = markdown
    .replace(Regex("""(?m)^[ \t]*```[^\n]*$"""), "")
    .replace(Regex("""(?m)^[ \t]{0,3}#{1,6}[ \t]+"""), "")
    .replace(Regex("""(?m)^[ \t]*[-*+][ \t]+"""), "• ")
    .replace(Regex("""!?\[([^\]]+)]\(([^)]+)\)"""), "$1 ($2)")
    .replace(Regex("""(\*\*|__|~~|`)([^\n]+?)\1"""), "$2")
    .replace(Regex("""(?<!\w)(\*|_)([^\n]+?)\1(?!\w)"""), "$2")
