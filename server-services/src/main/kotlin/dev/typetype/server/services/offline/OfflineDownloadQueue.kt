package dev.typetype.server.services.offline

import dev.typetype.server.db.DatabaseFactory
import dev.typetype.server.db.tables.OfflineVideosTable
import dev.typetype.server.db.tables.PlaylistOfflineTable
import dev.typetype.server.db.tables.PlaylistVideosTable
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert

class OfflineDownloadQueue(private val clock: () -> Long = System::currentTimeMillis) {
    suspend fun resetInterrupted(): Int = DatabaseFactory.query {
        OfflineVideosTable.update({ OfflineVideosTable.status eq OfflineVideoStatus.DOWNLOADING }) {
            it[status] = OfflineVideoStatus.QUEUED
            it[updatedAt] = clock()
        }
    }

    suspend fun next(): OfflineDownloadCandidate? = DatabaseFactory.query {
        val playlists = PlaylistOfflineTable.selectAll()
            .orderBy(PlaylistOfflineTable.enabledAt to SortOrder.ASC)
            .map { it[PlaylistOfflineTable.playlistId] }
        if (playlists.isEmpty()) return@query null
        val playlistOrder = playlists.withIndex().associate { it.value to it.index }
        val candidates = PlaylistVideosTable
            .select(PlaylistVideosTable.playlistId, PlaylistVideosTable.userId, PlaylistVideosTable.url, PlaylistVideosTable.duration, PlaylistVideosTable.position)
            .where { PlaylistVideosTable.playlistId inList playlists }
            .sortedWith(compareBy({ playlistOrder[it[PlaylistVideosTable.playlistId]] }, { it[PlaylistVideosTable.position] }))
            .map { it.toCandidate() }
            .distinctBy { it.videoKey }
        val rows = OfflineVideosTable.selectAll()
            .where { OfflineVideosTable.videoKey inList candidates.map { it.videoKey } }
            .associateBy { it[OfflineVideosTable.videoKey] }
        val now = clock()
        candidates.firstOrNull { isDue(rows[it.videoKey], now) }
    }

    suspend fun markDownloading(candidate: OfflineDownloadCandidate): Unit = save(candidate, OfflineVideoStatus.DOWNLOADING, error = null)

    suspend fun pause(candidate: OfflineDownloadCandidate, message: String): Unit = save(candidate, OfflineVideoStatus.QUEUED, message)

    suspend fun markReady(videoKey: String, outcome: OfflineDownloadOutcome.Ready): Boolean = DatabaseFactory.query {
        OfflineVideosTable.update({
            (OfflineVideosTable.videoKey eq videoKey) and (OfflineVideosTable.status eq OfflineVideoStatus.DOWNLOADING)
        }) {
            it[status] = OfflineVideoStatus.READY
            it[fileName] = outcome.fileName
            it[sizeBytes] = outcome.sizeBytes
            it[height] = outcome.height
            it[fps] = outcome.fps
            it[videoCodec] = outcome.videoCodec
            it[error] = null
            it[updatedAt] = clock()
        } > 0
    }

    suspend fun markFailed(videoKey: String, message: String): Unit = DatabaseFactory.query {
        val current = OfflineVideosTable.selectAll().where { OfflineVideosTable.videoKey eq videoKey }.singleOrNull()
            ?: return@query
        OfflineVideosTable.update({ OfflineVideosTable.videoKey eq videoKey }) {
            it[status] = OfflineVideoStatus.FAILED
            it[error] = message.take(MAX_ERROR_LENGTH)
            it[attempts] = current[OfflineVideosTable.attempts] + 1
            it[updatedAt] = clock()
        }
    }

    private suspend fun save(candidate: OfflineDownloadCandidate, newStatus: String, error: String?): Unit = DatabaseFactory.query {
        OfflineVideosTable.upsert(onUpdateExclude = listOf(OfflineVideosTable.attempts)) {
            it[videoKey] = candidate.videoKey
            it[url] = candidate.url
            it[status] = newStatus
            it[OfflineVideosTable.error] = error
            it[updatedAt] = clock()
        }
    }

    private fun isDue(row: ResultRow?, now: Long): Boolean {
        if (row == null) return true
        return when (row[OfflineVideosTable.status]) {
            OfflineVideoStatus.QUEUED -> true
            OfflineVideoStatus.FAILED -> {
                val attempts = row[OfflineVideosTable.attempts]
                attempts < MAX_ATTEMPTS && row[OfflineVideosTable.updatedAt] + retryDelayMs(attempts) <= now
            }
            else -> false
        }
    }

    private fun ResultRow.toCandidate(): OfflineDownloadCandidate {
        val url = this[PlaylistVideosTable.url]
        return OfflineDownloadCandidate(
            videoKey = OfflineVideoKey.of(url),
            url = url,
            userId = this[PlaylistVideosTable.userId],
            durationSeconds = this[PlaylistVideosTable.duration],
        )
    }

    companion object {
        const val MAX_ATTEMPTS = 3
        const val MAX_ERROR_LENGTH = 200
        private const val BASE_RETRY_DELAY_MS = 30L * 60L * 1000L

        fun retryDelayMs(attempts: Int): Long = BASE_RETRY_DELAY_MS shl (attempts - 1).coerceIn(0, 4)
    }
}
