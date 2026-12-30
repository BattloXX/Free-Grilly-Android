package org.battlo.freegrilly

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.battlo.freegrilly.data.api.GrillyApiService
import org.battlo.freegrilly.data.device.FreeGrillyApiAdapter
import org.battlo.freegrilly.data.device.GrillyPlusApiAdapter
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Retrofit

class FirmwareUploadAdapterTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun bothFirmwareFamiliesSendMultipartOnceAndReportImageBytes() = runBlocking {
        val image = "a".repeat(20_000)
        val file = folder.newFile("firmware-test.bin").apply { writeText(image) }

        for (plus in listOf(false, true)) {
            val progress = mutableListOf<Long>()
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                assertEquals(if (plus) "/api/update" else "/update", request.url.encodedPath)
                assertEquals(if (plus) "POST" else "PUT", request.method)
                assertEquals(if (plus) "1" else null, request.header("X-Grilly-Update"))

                val body = checkNotNull(request.body)
                assertTrue(body.isOneShot())
                assertEquals("multipart", body.contentType()?.type)
                assertTrue(progress.isEmpty())
                val bytes = Buffer()
                body.writeTo(bytes)
                assertEquals(body.contentLength(), bytes.size)
                val multipart = bytes.readUtf8()
                assertTrue(multipart.contains("name=\"firmware\"; filename=\"firmware-test.bin\""))
                assertTrue(multipart.contains(image))

                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body("".toResponseBody()).build()
            }.build()
            try {
                val service = Retrofit.Builder().baseUrl("http://127.0.0.1/").client(client)
                    .build().create(GrillyApiService::class.java)
                val adapter = if (plus) GrillyPlusApiAdapter(service) else FreeGrillyApiAdapter(service)
                adapter.uploadFirmware(file, onBytesWritten = { progress.add(it) })
                assertTrue(progress.size > 1)
                assertTrue(progress.first() > 0)
                assertTrue(progress.zipWithNext().all { (previous, next) -> previous < next })
                assertEquals(file.length(), progress.last())
            } finally {
                client.dispatcher.executorService.shutdownNow()
            }
        }
    }
}
