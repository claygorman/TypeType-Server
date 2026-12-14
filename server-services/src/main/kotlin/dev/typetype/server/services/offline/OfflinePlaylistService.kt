package dev.typetype.server.services.offline

import dev.typetype.server.db.DatabaseFactory
import dev.typetype.server.db.tables.OfflineVideosTable
import dev.typetype.server.db.tables.PlaylistOfflineTable
import dev.typetype.server.db.tables.PlaylistVideosTable
import dev.typetype.server.db.tables.PlaylistsTable
import dev.typetype.server.models.OfflineMediaPlaylistItem
import dev.typetype.server.models.OfflinePlaylistResponse
import dev.typetype.server.models.OfflineVideoStatusItem
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.io.File

class OfflinePlaylistService(
    val config: OfflineCacheConfig?,
    private val mediaTokens: OfflineMediaTokenService,
    private val wakeSignal: OfflineWakeSignal = OfflineWakeSignal(),
    private val clock: () -> Long = System::currentTimeMillis,
    val progress: OfflineDownloadProgress = OfflineDownloadProgress(),
) {
    private val fileStore = config?.fileStore()

    val available: Boolean get() = config != null

    suspend fun status(userId: String, playlistId: String): OfflinePlaylistResponse? = DatabaseFactory.query {
        if (!ownsPlaylist(userId, playlistId)) return@query null
        statusOf(userId, playlistId)
    }

    suspend fun enable(userId: String, playlistId: String): OfflinePlaylistResponse? {
        val response = DatabaseFactory.query {
            if (!ownsPlaylist(userId, playlistId)) return@query null
            val now = clock()
            PlaylistOfflineTable.insertIgnore {
                it[PlaylistOfflineTable.playlistId] = playlistId
                it[PlaylistOfflineTable.userId] = userId
                it[enabledAt] = now
            }
            val urlsByKey = playlistUrls(userId, playlistId).associateBy(OfflineVideoKey::of)
            val existing = OfflineVideosTable.selectAll()
                .where { OfflineVideosTable.videoKey inList urlsByKey.keys }
                .associateBy { it[OfflineVideosTable.videoKey] }
            urlsByKey.forEach { (key, url) ->
                val row = existing[key]
                if (row == null) {
                    OfflineVideosTable.insert {
                        it[videoKey] = key
                        it[OfflineVideosTable.url] = url
                        it[status] = OfflineVideoStatus.QUEUED
                        it[updatedAt] = now
                    }
                } else if (row[OfflineVideosTable.status] == OfflineVideoStatus.FAILED) {
                    OfflineVideosTable.update({ OfflineVideosTable.videoKey eq key }) {
                        it[status] = OfflineVideoStatus.QUEUED
                        it[error] = null
                        it[attempts] = 0
                        it[updatedAt] = now
                    }
                }
            }
            statusOf(userId, playlistId)
        }
        if (response != null) wake()
        return response
    }

    suspend fun disable(userId: String, playlistId: String, deleteFiles: Boolean): OfflinePlaylistResponse? {
        val removedFiles = mutableListOf<String?>()
        val response = DatabaseFactory.query {
            if (!ownsPlaylist(userId, playlistId)) return@query null
            PlaylistOfflineTable.deleteWhere { PlaylistOfflineTable.playlistId eq playlistId }
            if (deleteFiles) {
                val keys = playlistUrls(userId, playlistId).map(OfflineVideoKey::of).toSet()
                val otherPlaylists = PlaylistOfflineTable.select(PlaylistOfflineTable.playlistId)
                    .where { PlaylistOfflineTable.playlistId neq playlistId }
                    .map { it[PlaylistOfflineTable.playlistId] }
                val keptKeys = PlaylistVideosTable.select(PlaylistVideosTable.url)
                    .where { PlaylistVideosTable.playlistId inList otherPlaylists }
                    .map { OfflineVideoKey.of(it[PlaylistVideosTable.url]) }
                    .toSet()
                val doomed = (keys - keptKeys).toList()
                OfflineVideosTable.select(OfflineVideosTable.fileName)
                    .where { OfflineVideosTable.videoKey inList doomed }
                    .forEach { removedFiles += it[OfflineVideosTable.fileName] }
                OfflineVideosTable.deleteWhere { OfflineVideosTable.videoKey inList doomed }
            }
            statusOf(userId, playlistId)
        }
        removedFiles.forEach { fileStore?.delete(it) }
        return response
    }

    suspend fun readyFile(videoKey: String, token: String): File? =
        if (mediaTokens.verify(videoKey, token)) readyFile(videoKey) else null

    private suspend fun readyFile(videoKey: String): File? {
        val store = fileStore ?: return null
        if (!OfflineVideoKey.isValid(videoKey)) return null
        val fileName = readyFileName(videoKey) ?: return null
        return store.resolve(fileName)
    }

    suspend fun mediaFor(url: String, userId: String? = null): OfflineMediaLink? {
        if (fileStore == null) return null
        val key = OfflineVideoKey.of(url)
        val row = readyRow(key) ?: return null
        val keptBy = userId?.let { DatabaseFactory.query { playlistsKeeping(it, key) } }.orEmpty()
        val file = row[OfflineVideosTable.fileName]?.let { fileStore.resolve(it) } ?: return null
        return OfflineMediaLink(
            url = "$MEDIA_PATH/$key?token=${mediaTokens.createToken(key)}",
            mimeType = mimeType(file),
            height = row[OfflineVideosTable.height],
            fps = row[OfflineVideosTable.fps],
            videoCodec = row[OfflineVideosTable.videoCodec],
            sizeBytes = row[OfflineVideosTable.sizeBytes],
            savedAt = row[OfflineVideosTable.updatedAt],
            playlists = keptBy,
        )
    }

    fun wake(): Unit = wakeSignal.wake()

    suspend fun awaitWake(timeoutMs: Long): Unit = wakeSignal.await(timeoutMs)

    private suspend fun readyFileName(videoKey: String): String? = readyRow(videoKey)?.get(OfflineVideosTable.fileName)

    private suspend fun readyRow(videoKey: String): ResultRow? = DatabaseFactory.query {
        OfflineVideosTable.selectAll()
            .where { (OfflineVideosTable.videoKey eq videoKey) and (OfflineVideosTable.status eq OfflineVideoStatus.READY) }
            .singleOrNull()
    }

    private fun ownsPlaylist(userId: String, playlistId: String): Boolean = PlaylistsTable.selectAll()
        .where { (PlaylistsTable.id eq playlistId) and (PlaylistsTable.userId eq userId) }
        .any()

    private fun playlistsKeeping(userId: String, videoKey: String): List<OfflineMediaPlaylistItem> {
        val enabledIds = PlaylistOfflineTable.select(PlaylistOfflineTable.playlistId)
            .where { PlaylistOfflineTable.userId eq userId }
            .map { it[PlaylistOfflineTable.playlistId] }
        if (enabledIds.isEmpty()) return emptyList()
        val containing = PlaylistVideosTable.select(PlaylistVideosTable.playlistId, PlaylistVideosTable.url)
            .where { (PlaylistVideosTable.playlistId inList enabledIds) and (PlaylistVideosTable.userId eq userId) }
            .filter { OfflineVideoKey.of(it[PlaylistVideosTable.url]) == videoKey }
            .map { it[PlaylistVideosTable.playlistId] }
            .toSet()
        if (containing.isEmpty()) return emptyList()
        return PlaylistsTable.select(PlaylistsTable.id, PlaylistsTable.name)
            .where { (PlaylistsTable.id inList containing) and (PlaylistsTable.userId eq userId) }
            .orderBy(PlaylistsTable.name to SortOrder.ASC, PlaylistsTable.id to SortOrder.ASC)
            .map { OfflineMediaPlaylistItem(id = it[PlaylistsTable.id], name = it[PlaylistsTable.name]) }
    }

    private fun playlistUrls(userId: String, playlistId: String): List<String> = PlaylistVideosTable
        .select(PlaylistVideosTable.url)
        .where { (PlaylistVideosTable.playlistId eq playlistId) and (PlaylistVideosTable.userId eq userId) }
        .orderBy(PlaylistVideosTable.position to SortOrder.ASC)
        .map { it[PlaylistVideosTable.url] }

    private fun statusOf(userId: String, playlistId: String): OfflinePlaylistResponse {
        val enabled = PlaylistOfflineTable.selectAll().where { PlaylistOfflineTable.playlistId eq playlistId }.any()
        val urls = playlistUrls(userId, playlistId)
        val keys = urls.map(OfflineVideoKey::of)
        val rows = OfflineVideosTable.selectAll()
            .where { OfflineVideosTable.videoKey inList keys.distinct() }
            .associateBy { it[OfflineVideosTable.videoKey] }
        val videos = urls.mapIndexed { index, url -> statusItem(url, keys[index], rows[keys[index]], enabled) }
        val readyBytes = rows.values
            .filter { it[OfflineVideosTable.status] == OfflineVideoStatus.READY }
            .sumOf { it[OfflineVideosTable.sizeBytes] ?: 0L }
        return OfflinePlaylistResponse(available = true, enabled = enabled, videos = videos, readyBytes = readyBytes)
    }

    private fun statusItem(url: String, key: String, row: ResultRow?, enabled: Boolean): OfflineVideoStatusItem = when {
        row != null -> {
            val status = row[OfflineVideosTable.status]
            val live = if (status == OfflineVideoStatus.DOWNLOADING) progress.forVideo(key) else null
            OfflineVideoStatusItem(
                url = url,
                status = status,
                sizeBytes = row[OfflineVideosTable.sizeBytes],
                error = row[OfflineVideosTable.error],
                progressPercent = live?.progressPercent,
                etaSeconds = live?.etaSeconds,
                height = if (status == OfflineVideoStatus.READY) row[OfflineVideosTable.height] else null,
                fps = if (status == OfflineVideoStatus.READY) row[OfflineVideosTable.fps] else null,
            )
        }
        enabled -> OfflineVideoStatusItem(url = url, status = OfflineVideoStatus.QUEUED)
        else -> OfflineVideoStatusItem(url = url, status = OfflineVideoStatus.NONE)
    }

    companion object {
        fun mimeType(file: File): String = when (file.extension.lowercase()) {
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            else -> "video/mp4"
        }

        const val MEDIA_PATH = "/api/offline-media"
        val UNAVAILABLE = OfflinePlaylistResponse(available = false, enabled = false, videos = emptyList(), readyBytes = 0)
    }
}
