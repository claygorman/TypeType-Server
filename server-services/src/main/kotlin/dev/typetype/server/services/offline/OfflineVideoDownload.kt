package dev.typetype.server.services.offline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

class OfflineVideoDownload(
    private val downloader: OfflineDownloaderClient,
    private val fileStore: OfflineFileStore,
    private val pollIntervalMs: Long = 5_000L,
    private val jobTimeoutMs: Long = 3L * 60L * 60L * 1000L,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun run(
        candidate: OfflineDownloadCandidate,
        format: OfflineVideoFormat,
        authorization: String?,
    ): OfflineDownloadOutcome = withContext(Dispatchers.IO) {
        val jobId = runInterruptible { downloader.createJob(candidate.url, format, authorization) }
        try {
            val job = awaitJob(jobId) ?: run {
                runInterruptible { downloader.cancelJob(jobId) }
                return@withContext OfflineDownloadOutcome.Failed("Download timed out")
            }
            if (job.status != DONE) return@withContext OfflineDownloadOutcome.Failed(job.error ?: "Download failed")
            val fileName = "${candidate.videoKey}.${extension(job.container)}"
            runInterruptible {
                downloader.openArtifact(jobId).use { response ->
                    if (!response.isSuccessful) {
                        OfflineDownloadOutcome.Failed("Artifact request returned ${response.code}")
                    } else {
                        response.body.byteStream().use { input -> fileStore.write(fileName, input) }.withHeight(format.height)
                    }
                }
            }
        } finally {
            runInterruptible { downloader.deleteJob(jobId) }
        }
    }

    private fun OfflineDownloadOutcome.withHeight(height: Int): OfflineDownloadOutcome =
        if (this is OfflineDownloadOutcome.Ready) copy(height = height) else this

    private suspend fun awaitJob(jobId: String): OfflineDownloaderJob? {
        val deadline = clock() + jobTimeoutMs
        while (clock() < deadline) {
            val job = runInterruptible { downloader.job(jobId) }
            if (job.status == DONE || job.status == FAILED) return job
            delay(pollIntervalMs)
        }
        return null
    }

    private fun extension(container: String?): String =
        container?.lowercase()?.takeIf { safeExtension.matches(it) } ?: "mp4"

    private companion object {
        const val DONE = "done"
        const val FAILED = "failed"
        val safeExtension = Regex("[a-z0-9]{2,5}")
    }
}
