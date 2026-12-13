package dev.typetype.server.services.offline

import dev.typetype.server.services.AuthService
import dev.typetype.server.services.StreamService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

class OfflineDownloadWorker(
    private val service: OfflinePlaylistService,
    private val queue: OfflineDownloadQueue,
    private val download: OfflineVideoDownload,
    private val fileStore: OfflineFileStore,
    private val diskGuard: OfflineDiskGuard,
    private val sessions: OfflineDownloadSessions? = null,
    private val resolveFormat: suspend (OfflineDownloadCandidate) -> OfflineVideoFormat = {
        OfflineFormatChooser.fallback(OfflineFormatChooser.DEFAULT_HEIGHT)
    },
    private val idleMs: Long = 10L * 60L * 1000L,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            queue.resetInterrupted()
            fileStore.deleteLeftoverParts()
            while (isActive) {
                val worked = try {
                    runOnce()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    logger.warn("offline_cache event=tick_failed error={}", error.javaClass.simpleName)
                    false
                }
                if (!worked) service.awaitWake(idleMs)
            }
        }
    }

    suspend fun runOnce(): Boolean {
        val candidate = queue.next() ?: return false
        val format = try {
            resolveFormat(candidate)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            OfflineFormatChooser.fallback(OfflineFormatChooser.DEFAULT_HEIGHT)
        }
        val expectedBytes = format.expectedBytes ?: OfflineDiskGuard.estimateBytes(candidate.durationSeconds, format.height)
        diskGuard.blockReason(expectedBytes)?.let { reason ->
            queue.pause(candidate, reason)
            logger.info("offline_cache event=paused video={} reason=disk_limit", candidate.videoKey)
            return false
        }
        queue.markDownloading(candidate)
        logger.info(
            "offline_cache event=download_start video={} target_height={} height={} codec={} container={} source={}",
            candidate.videoKey,
            format.targetHeight ?: "auto",
            format.height,
            format.videoCodec ?: "default",
            format.container,
            format.source,
        )
        val startedAt = System.nanoTime()
        val outcome = try {
            withSession(candidate.userId) { authorization -> download.run(candidate, format, authorization) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            OfflineDownloadOutcome.Failed(error.message?.take(OfflineDownloadQueue.MAX_ERROR_LENGTH) ?: "Download failed")
        } finally {
            service.progress.clear(candidate.videoKey)
        }
        logger.info(
            "offline_cache event=download_end video={} outcome={} bytes={} duration_s={}",
            candidate.videoKey,
            outcome.label,
            (outcome as? OfflineDownloadOutcome.Ready)?.sizeBytes ?: 0,
            (System.nanoTime() - startedAt) / 1_000_000_000L,
        )
        return when (outcome) {
            is OfflineDownloadOutcome.Ready -> {
                if (!queue.markReady(candidate.videoKey, outcome)) fileStore.delete(outcome.fileName)
                true
            }
            is OfflineDownloadOutcome.Failed -> {
                queue.markFailed(candidate.videoKey, outcome.message)
                logger.warn("offline_cache event=failed video={}", candidate.videoKey)
                true
            }
            is OfflineDownloadOutcome.Paused -> {
                queue.pause(candidate, outcome.message)
                logger.info("offline_cache event=paused video={} reason=disk_limit", candidate.videoKey)
                false
            }
        }
    }

    private val OfflineDownloadOutcome.label: String
        get() = when (this) {
            is OfflineDownloadOutcome.Ready -> "ready"
            is OfflineDownloadOutcome.Failed -> "failed"
            is OfflineDownloadOutcome.Paused -> "paused"
        }

    fun close() {
        scope.cancel()
    }

    private suspend fun <T> withSession(userId: String, block: suspend (String?) -> T): T {
        val active = sessions ?: return block(null)
        val session = active.open(userId)
        try {
            return block(session?.authorization)
        } finally {
            session?.let { active.close(it) }
        }
    }

    companion object {
        private val logger = LoggerFactory.getLogger(OfflineDownloadWorker::class.java)

        fun create(
            service: OfflinePlaylistService,
            config: OfflineCacheConfig,
            downloaderServiceUrl: String,
            authService: AuthService,
            streamService: StreamService,
        ): OfflineDownloadWorker = OfflineDownloadWorker(
            service = service,
            queue = OfflineDownloadQueue(),
            download = OfflineVideoDownload(OfflineDownloaderClient(downloaderServiceUrl), config.fileStore(), service.progress),
            fileStore = config.fileStore(),
            diskGuard = config.diskGuard(),
            sessions = OfflineDownloadSessions(authService),
            resolveFormat = OfflineFormatResolver(streamService::getStreamInfo)::resolve,
        )
    }
}
