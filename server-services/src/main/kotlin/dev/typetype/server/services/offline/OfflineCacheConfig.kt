package dev.typetype.server.services.offline

import org.slf4j.LoggerFactory
import java.io.File

data class OfflineCacheConfig(
    val directory: File,
    val maxUsedPercent: Int = DEFAULT_MAX_USED_PERCENT,
) {
    fun diskGuard(): OfflineDiskGuard = OfflineDiskGuard(maxUsedPercent) { OfflineDiskSpace.of(directory) }

    fun fileStore(): OfflineFileStore = OfflineFileStore(directory, diskGuard())

    companion object {
        const val DEFAULT_MAX_USED_PERCENT = 90
        private val logger = LoggerFactory.getLogger(OfflineCacheConfig::class.java)

        fun fromEnvironment(read: (String) -> String? = System::getenv): OfflineCacheConfig? {
            val path = read("OFFLINE_CACHE_DIR")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val directory = File(path)
            if (!directory.isDirectory && !directory.mkdirs()) {
                logger.warn("offline_cache event=disabled reason=directory_unavailable")
                return null
            }
            if (!directory.canWrite()) {
                logger.warn("offline_cache event=disabled reason=directory_not_writable")
                return null
            }
            val maxUsedPercent = read("OFFLINE_CACHE_MAX_USED_PERCENT")
                ?.trim()
                ?.toIntOrNull()
                ?.coerceIn(1, 100)
                ?: DEFAULT_MAX_USED_PERCENT
            return OfflineCacheConfig(directory, maxUsedPercent)
        }
    }
}
