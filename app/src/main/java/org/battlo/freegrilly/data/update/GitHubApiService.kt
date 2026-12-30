package org.battlo.freegrilly.data.update

import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Streaming
import retrofit2.http.Url
import retrofit2.http.Path

interface FirmwareAssetService {
    @Streaming
    @GET
    suspend fun downloadAsset(@Url url: String): ResponseBody
}

interface GitHubApiService {
    @GET("repos/{owner}/{repo}/releases/latest")
    suspend fun getLatestRelease(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
    ): GitHubRelease
}
