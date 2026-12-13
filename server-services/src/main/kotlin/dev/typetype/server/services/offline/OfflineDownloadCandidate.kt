package dev.typetype.server.services.offline

data class OfflineDownloadCandidate(
    val videoKey: String,
    val url: String,
    val userId: String,
    val durationSeconds: Long,
)
