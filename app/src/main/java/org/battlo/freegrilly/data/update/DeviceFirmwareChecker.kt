package org.battlo.freegrilly.data.update

import kotlinx.serialization.Serializable
import org.battlo.freegrilly.data.FirmwareVariant
import org.battlo.freegrilly.data.KnownDevice
import org.battlo.freegrilly.data.device.GrillyDeviceApiHolder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * §8 — Checks for firmware updates for the physical grill device.
 *
 * Fetches the latest release from [BattloXX/Free-Grilly][GITHUB_OWNER]/[GITHUB_REPO].
 * Compares the release with the device's firmware version from /api/info.
 *
 * Only called when the device reports the `ota` capability.
 * Reuses [GitHubApiService] (same client pointed at api.github.com, separate from device Retrofit).
 */
@Singleton
class DeviceFirmwareChecker @Inject constructor(
    private val api: GitHubApiService,
    private val deviceApiHolder: GrillyDeviceApiHolder,
) {

    suspend fun checkForFirmwareUpdate(device: KnownDevice): UpdateCheckResult<DeviceFirmwareInfo> {
        val source = if (device.firmwareVariant == FirmwareVariant.GRILLY_PLUS) {
            deviceApiHolder.grillyPlus.firmwareUpdateSource
        } else {
            deviceApiHolder.freeGrilly.firmwareUpdateSource
        }
        return checkRelease(
            fetchRelease = { api.getLatestRelease(source.owner, source.repository) },
            findAsset = { selectFirmwareAsset(it, source.otaOnlyAsset) },
            currentVersion = { device.firmwareVersion.trimStart('v') },
            isNewer = ::isNewer,
        ) { release, binary, remote, local ->
            DeviceFirmwareInfo(
                version = remote,
                releaseNotes = release.body,
                downloadUrl = binary.downloadUrl,
                assetSizeBytes = binary.size,
                releasePageUrl = release.htmlUrl,
                currentDeviceVersion = local,
                digest = binary.digest,
            )
        }
    }

    internal fun isNewer(remote: String, local: String): Boolean {
        val r = semver(remote)
        val l = semver(local)
        for (i in 0 until maxOf(r.size, l.size)) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv > lv) return true
            if (rv < lv) return false
        }
        return false
    }

    private fun semver(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

    internal fun selectFirmwareAsset(assets: List<GitHubAsset>, grillyPlus: Boolean): GitHubAsset? =
        assets.firstOrNull { if (grillyPlus) it.name.endsWith("-ota.bin", true) else it.name.endsWith(".bin", true) }

    companion object {
        const val GITHUB_OWNER = "BattloXX"
        const val GITHUB_REPO = "Free-Grilly"
        const val GRILLY_PLUS_OWNER = "bardesss"
        const val GRILLY_PLUS_REPO = "grilly-plus"
    }
}

/** Firmware update info for the physical device (distinct from [UpdateInfo] for the APK). */
@Serializable
data class DeviceFirmwareInfo(
    val version: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val assetSizeBytes: Long,
    val releasePageUrl: String = "",
    val currentDeviceVersion: String = "",
    val digest: String? = null,
)
