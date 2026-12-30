package org.battlo.freegrilly.data.update

import org.battlo.freegrilly.BuildConfig
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UpdateChecker @Inject constructor(private val api: GitHubApiService) {

    companion object {
        const val GITHUB_OWNER = "BattloXX"
        const val GITHUB_REPO = "Free-Grilly-Android"
    }

    suspend fun checkForUpdate(): UpdateCheckResult<UpdateInfo> = checkRelease(
        fetchRelease = { api.getLatestRelease(GITHUB_OWNER, GITHUB_REPO) },
        findAsset = { assets -> assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) } },
        currentVersion = { BuildConfig.VERSION_NAME },
        isNewer = ::isNewer,
    ) { release, apk, remote, _ ->
        UpdateInfo(
            version = remote,
            releaseNotes = release.body,
            downloadUrl = apk.downloadUrl,
            assetSizeBytes = apk.size,
            releasePageUrl = release.htmlUrl,
        )
    }

    private fun isNewer(remote: String, local: String): Boolean {
        val r = semver(remote)
        val l = semver(local)
        for (i in 0 until maxOf(r.size, l.size)) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }

    private fun semver(v: String) = v.split('.').map { it.toIntOrNull() ?: 0 }
}
