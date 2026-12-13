package dev.typetype.server.services.offline

import java.io.File

data class OfflineDiskSpace(val totalBytes: Long, val usableBytes: Long) {
    companion object {
        fun of(directory: File): OfflineDiskSpace = OfflineDiskSpace(directory.totalSpace, directory.usableSpace)
    }
}
