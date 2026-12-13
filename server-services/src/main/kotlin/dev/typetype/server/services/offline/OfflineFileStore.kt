package dev.typetype.server.services.offline

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class OfflineFileStore(
    private val directory: File,
    private val diskGuard: OfflineDiskGuard,
) {
    fun resolve(fileName: String): File? {
        if (!safeFileName.matches(fileName)) return null
        return File(directory, fileName).takeIf { it.isFile }
    }

    fun delete(fileName: String?) {
        if (fileName == null || !safeFileName.matches(fileName)) return
        File(directory, fileName).delete()
    }

    fun deleteLeftoverParts() {
        directory.listFiles { file -> file.name.endsWith(PART_SUFFIX) }?.forEach { it.delete() }
    }

    fun write(fileName: String, input: InputStream): OfflineDownloadOutcome {
        require(safeFileName.matches(fileName)) { "Unsafe offline file name" }
        val part = File(directory, fileName + PART_SUFFIX)
        var written = 0L
        var nextCheck = DISK_CHECK_INTERVAL_BYTES
        val paused = part.outputStream().use { output ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                written += read
                if (written >= nextCheck) {
                    nextCheck += DISK_CHECK_INTERVAL_BYTES
                    diskGuard.blockReason()?.let { return@use it }
                }
            }
            null
        }
        if (paused != null) {
            part.delete()
            return OfflineDownloadOutcome.Paused(paused)
        }
        if (written == 0L) {
            part.delete()
            return OfflineDownloadOutcome.Failed("Downloader returned an empty file")
        }
        Files.move(part.toPath(), File(directory, fileName).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        return OfflineDownloadOutcome.Ready(fileName, written)
    }

    private companion object {
        const val PART_SUFFIX = ".part"
        const val DISK_CHECK_INTERVAL_BYTES = 64L * 1024L * 1024L
        val safeFileName = Regex("[A-Za-z0-9_-]{11,64}\\.[a-z0-9]{2,5}")
    }
}
