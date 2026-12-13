package dev.typetype.server.services.offline

sealed interface OfflineDownloadOutcome {
    data class Ready(val fileName: String, val sizeBytes: Long, val height: Int? = null,
        val fps: Int? = null,
        val videoCodec: String? = null,
    ) : OfflineDownloadOutcome
    data class Failed(val message: String) : OfflineDownloadOutcome
    data class Paused(val message: String) : OfflineDownloadOutcome
}
