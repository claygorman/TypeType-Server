package dev.typetype.server.services.offline

class OfflineDiskGuard(
    private val maxUsedPercent: Int,
    private val space: () -> OfflineDiskSpace,
) {
    fun blockReason(expectedBytes: Long = 0L): String? {
        val current = space()
        if (current.totalBytes <= 0L) return null
        val used = current.totalBytes - current.usableBytes
        val limit = current.totalBytes / 100 * maxUsedPercent
        if (used >= limit) return "Paused: server disk is $maxUsedPercent% full"
        if (used + expectedBytes.coerceAtLeast(0L) >= limit) return "Paused: not enough disk space below the $maxUsedPercent% limit"
        return null
    }

    companion object {
        private const val ESTIMATED_BYTES_PER_SECOND = 1_000_000L
        private const val UNKNOWN_DURATION_BYTES = 1_000_000_000L

        fun estimateBytes(durationSeconds: Long, height: Int = OfflineFormatChooser.DEFAULT_HEIGHT): Long {
            if (durationSeconds <= 0L) return UNKNOWN_DURATION_BYTES
            val scale = when {
                height <= 1080 -> 1L
                height <= 1440 -> 2L
                else -> 4L
            }
            return durationSeconds * ESTIMATED_BYTES_PER_SECOND * scale
        }
    }
}
