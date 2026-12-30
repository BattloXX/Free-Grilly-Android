package org.battlo.freegrilly.data.update

import kotlinx.coroutines.CancellationException

sealed interface UpdateCheckResult<out T> {
    data class Available<T>(val info: T) : UpdateCheckResult<T>
    data object UpToDate : UpdateCheckResult<Nothing>
    data class Failed(val reason: Reason) : UpdateCheckResult<Nothing>

    enum class Reason { RELEASE_REQUEST, INVALID_RELEASE, DEVICE_UNREACHABLE }
}

internal suspend fun <T> checkRelease(
    fetchRelease: suspend () -> GitHubRelease,
    findAsset: (List<GitHubAsset>) -> GitHubAsset?,
    currentVersion: suspend () -> String?,
    isNewer: (remote: String, local: String) -> Boolean,
    buildInfo: (GitHubRelease, GitHubAsset, remote: String, local: String) -> T,
): UpdateCheckResult<T> {
    val release = try {
        fetchRelease()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return UpdateCheckResult.Failed(UpdateCheckResult.Reason.RELEASE_REQUEST)
    }
    val version = release.tagName.trimStart('v')
    val asset = findAsset(release.assets)
    if (release.draft || release.prerelease || version.isBlank() || asset == null || asset.downloadUrl.isBlank()) {
        return UpdateCheckResult.Failed(UpdateCheckResult.Reason.INVALID_RELEASE)
    }
    val local = currentVersion()?.takeIf { it.isNotBlank() }
        ?: return UpdateCheckResult.Failed(UpdateCheckResult.Reason.DEVICE_UNREACHABLE)
    return if (isNewer(version, local)) UpdateCheckResult.Available(buildInfo(release, asset, version, local))
    else UpdateCheckResult.UpToDate
}
