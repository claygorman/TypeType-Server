package dev.typetype.server.services.offline

data class OfflineDownloaderJob(
    val status: String,
    val error: String?,
    val container: String?,
)
