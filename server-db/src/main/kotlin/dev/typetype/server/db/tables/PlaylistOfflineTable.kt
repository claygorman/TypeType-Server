package dev.typetype.server.db.tables

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

object PlaylistOfflineTable : Table("playlist_offline") {
    val playlistId = text("playlist_id").references(PlaylistsTable.id, onDelete = ReferenceOption.CASCADE)
    val userId = text("user_id")
    val enabledAt = long("enabled_at")
    override val primaryKey = PrimaryKey(playlistId)
}
