package dev.typetype.server.services.offline

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class OfflineDownloaderClient(
    baseUrl: String,
    client: OkHttpClient = OkHttpClient(),
) {
    private val baseUrl = baseUrl.trimEnd('/')
    private val client = client.newBuilder().followRedirects(true).followSslRedirects(true).build()
    private val artifactClient = this.client.newBuilder().readTimeout(5, TimeUnit.MINUTES).build()

    fun createJob(videoUrl: String, format: OfflineVideoFormat, authorization: String?): String {
        val request = Request.Builder()
            .url("$baseUrl/jobs")
            .post(jobRequest(videoUrl, format).toString().toRequestBody(JSON))
            .apply { authorization?.let { header("Authorization", it) } }
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) throw IOException(downloaderError(response.code, body))
            return JSONObject(body).getString("id")
        }
    }

    fun job(jobId: String): OfflineDownloaderJob {
        client.newCall(Request.Builder().url(jobUrl(jobId)).get().build()).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) throw IOException(downloaderError(response.code, body))
            return parseJob(JSONObject(body))
        }
    }

    fun openArtifact(jobId: String): Response =
        artifactClient.newCall(Request.Builder().url("${jobUrl(jobId)}/artifact").get().build()).execute()

    fun cancelJob(jobId: String) {
        runCatching {
            client.newCall(Request.Builder().url("${jobUrl(jobId)}/cancel").post(ByteArray(0).toRequestBody()).build()).execute().close()
        }
    }

    fun deleteJob(jobId: String) {
        runCatching { client.newCall(Request.Builder().url(jobUrl(jobId)).delete().build()).execute().close() }
    }

    private fun jobUrl(jobId: String): String = "$baseUrl/jobs/${jobId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }}"

    private fun downloaderError(code: Int, body: String): String {
        val message = runCatching { JSONObject(body).optString("error") }.getOrNull()?.ifBlank { null }
        return "Downloader returned $code" + (message?.let { ": $it" } ?: "")
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private const val MAX_CODEC_LENGTH = 64

        fun parseJob(json: JSONObject): OfflineDownloaderJob {
            val resolved = json.optJSONObject("resolved")
            return OfflineDownloaderJob(
                status = json.optString("status"),
                error = json.optString("error").ifBlank { null },
                container = resolved?.optString("container")?.ifBlank { null },
                stage = json.optString("stage").ifBlank { null },
                progressPercent = json.number("progressPercent")?.toInt(),
                downloadedBytes = json.number("downloadedBytes")?.toLong(),
                totalBytes = json.number("totalBytes")?.toLong(),
                etaSeconds = json.number("etaSeconds")?.toLong(),
                speedBytesPerSecond = json.number("speedBytesPerSecond")?.toLong(),
                height = resolved?.number("height")?.toInt()?.takeIf { it > 0 },
                fps = resolved?.number("fps")?.let { Math.round(it).toInt() }?.takeIf { it > 0 },
                videoCodec = resolved?.optString("videoCodec")?.trim()?.take(MAX_CODEC_LENGTH)?.ifBlank { null },
            )
        }

        private fun JSONObject.number(key: String): Double? =
            if (isNull(key)) null else optDouble(key).takeIf { it.isFinite() }

        fun jobRequest(videoUrl: String, format: OfflineVideoFormat): JSONObject = JSONObject()
            .put("url", videoUrl)
            .put(
                "options",
                JSONObject()
                    .put("mode", "video")
                    .put("quality", "best")
                    .put("format", format.container)
                    .put("container", format.container)
                    .put("height", format.height)
                    .put("videoCodec", format.videoCodec.orEmpty())
                    .put("allowQualityFallback", false)
                    .put("sponsorBlock", false)
                    .put("thumbnailOnly", false),
            )
    }
}
