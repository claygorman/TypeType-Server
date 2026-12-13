package dev.typetype.server.services.offline

data class OfflineDownloaderJob(
    val status: String,
    val error: String?,
    val container: String?,
    val stage: String? = null,
    val progressPercent: Int? = null,
    val downloadedBytes: Long? = null,
    val totalBytes: Long? = null,
    val etaSeconds: Long? = null,
    val speedBytesPerSecond: Long? = null,
    val height: Int? = null,
    val fps: Int? = null,
    val videoCodec: String? = null,
) {
    fun progress(videoKey: String): OfflineProgressSnapshot = OfflineProgressSnapshot(
        videoKey = videoKey,
        stage = stage,
        progressPercent = progressPercent?.coerceIn(0, 100),
        downloadedBytes = downloadedBytes,
        totalBytes = totalBytes,
        etaSeconds = etaSeconds?.takeIf { it >= 0 },
        speedBytesPerSecond = speedBytesPerSecond,
        height = height,
    )
}
