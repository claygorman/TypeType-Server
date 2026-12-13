package dev.typetype.server.services.offline

import dev.typetype.server.db.DatabaseFactory
import dev.typetype.server.db.tables.SettingsTable
import dev.typetype.server.models.ExtractionResult
import dev.typetype.server.models.StreamResponse
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.select

class OfflineFormatResolver(
    private val streamInfo: suspend (String) -> ExtractionResult<StreamResponse>,
) {
    suspend fun resolve(candidate: OfflineDownloadCandidate): OfflineVideoFormat {
        val targetHeight = OfflineFormatChooser.targetHeight(defaultQuality(candidate.userId))
        val stream = (streamInfo(candidate.url) as? ExtractionResult.Success)?.data
        return OfflineFormatChooser.choose(stream?.videoOnlyStreams.orEmpty(), stream?.audioStreams.orEmpty(), targetHeight)
    }

    private suspend fun defaultQuality(userId: String): String? = DatabaseFactory.query {
        SettingsTable.select(SettingsTable.defaultQuality)
            .where { SettingsTable.userId eq userId }
            .singleOrNull()
            ?.get(SettingsTable.defaultQuality)
    }
}
