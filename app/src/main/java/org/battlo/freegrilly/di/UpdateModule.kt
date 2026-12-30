package org.battlo.freegrilly.di

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import org.battlo.freegrilly.data.update.FirmwareAssetService
import org.battlo.freegrilly.data.update.GitHubApiService
import retrofit2.Retrofit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object UpdateModule {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val retrofit by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.github.com/")
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    @Provides
    @Singleton
    fun provideGitHubApiService(): GitHubApiService = retrofit.create(GitHubApiService::class.java)

    @Provides
    @Singleton
    fun provideFirmwareAssetService(): FirmwareAssetService = retrofit.create(FirmwareAssetService::class.java)
}
