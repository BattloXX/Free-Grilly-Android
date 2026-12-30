package org.battlo.freegrilly

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.battlo.freegrilly.data.update.GitHubApiService
import org.battlo.freegrilly.data.update.GitHubAsset
import org.battlo.freegrilly.data.update.GitHubRelease
import org.battlo.freegrilly.data.update.UpdateCheckResult
import org.battlo.freegrilly.data.update.UpdateCheckResult.Reason
import org.battlo.freegrilly.data.update.UpdateChecker
import org.battlo.freegrilly.data.update.checkRelease
import org.junit.Assert.*
import org.junit.Test

class UpdateCheckResultTest {
    private val release = GitHubRelease(
        tagName = "v2",
        assets = listOf(GitHubAsset(name = "update.bin", downloadUrl = "https://example.test/update.bin")),
    )

    private suspend fun check(
        deviceVersion: String? = "1",
        fetch: suspend () -> GitHubRelease = { release },
    ) = checkRelease(
        fetchRelease = fetch,
        findAsset = { assets -> assets.firstOrNull { it.name.endsWith(".bin") } },
        currentVersion = { deviceVersion },
        isNewer = { remote, local -> remote.toInt() > local.toInt() },
    ) { _, _, remote, _ -> remote }

    @Test
    fun newerReleaseIsAvailable() = runBlocking {
        assertEquals(UpdateCheckResult.Available("2"), check())
    }

    @Test
    fun validReleaseWithSameOrOlderVersionIsUpToDate() = runBlocking {
        assertEquals(UpdateCheckResult.UpToDate, check(deviceVersion = "2"))
        assertEquals(UpdateCheckResult.UpToDate, check(deviceVersion = "3"))
    }

    @Test
    fun networkErrorIsFailed() = runBlocking {
        assertEquals(UpdateCheckResult.Failed(Reason.RELEASE_REQUEST), check { throw IOException() })
    }

    @Test
    fun missingFileIsFailedEvenForTheCurrentVersion() = runBlocking {
        assertEquals(
            UpdateCheckResult.Failed(Reason.INVALID_RELEASE),
            check(deviceVersion = "2") { release.copy(assets = emptyList()) },
        )
    }

    @Test
    fun appReleaseRequiresAnApkRatherThanAFirmwareBinary() = runBlocking {
        val checker = UpdateChecker(object : GitHubApiService {
            override suspend fun getLatestRelease(owner: String, repo: String) = release
        })
        assertEquals(UpdateCheckResult.Failed(Reason.INVALID_RELEASE), checker.checkForUpdate())
    }

    @Test
    fun deviceWithoutVersionIsFailed() = runBlocking {
        assertEquals(UpdateCheckResult.Failed(Reason.DEVICE_UNREACHABLE), check(deviceVersion = null))
    }

    @Test
    fun draftAndPrereleaseAreFailed() = runBlocking {
        assertEquals(UpdateCheckResult.Failed(Reason.INVALID_RELEASE), check { release.copy(draft = true) })
        assertEquals(UpdateCheckResult.Failed(Reason.INVALID_RELEASE), check { release.copy(prerelease = true) })
    }

    @Test
    fun cancellationPropagates() = runBlocking {
        val cancellation = CancellationException("cancelled")
        try {
            check { throw cancellation }
            fail("Expected cancellation")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
    }
}
