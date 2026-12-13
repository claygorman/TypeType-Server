package dev.typetype.server.services.offline

/** Live progress of the one video the worker is downloading right now. Memory only: it is gone after a restart. */
data class OfflineProgressSnapshot(
    val videoKey: String,
    val stage: String? = null,
    val progressPercent: Int? = null,
    val downloadedBytes: Long? = null,
    val totalBytes: Long? = null,
    val etaSeconds: Long? = null,
    val speedBytesPerSecond: Long? = null,
    val height: Int? = null,
)

class OfflineDownloadProgress {
    @Volatile
    private var current: OfflineProgressSnapshot? = null

    fun update(snapshot: OfflineProgressSnapshot) {
        current = snapshot
    }

    fun clear(videoKey: String? = null) {
        if (videoKey == null || current?.videoKey == videoKey) current = null
    }

    fun forVideo(videoKey: String): OfflineProgressSnapshot? = current?.takeIf { it.videoKey == videoKey }
}
