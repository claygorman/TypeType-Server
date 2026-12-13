package dev.typetype.server.db.tables

import org.jetbrains.exposed.v1.core.Table

object OfflineVideosTable : Table("offline_videos") {
    val videoKey = text("video_key")
    val url = text("url")
    val status = text("status")
    val fileName = text("file_name").nullable()
    val sizeBytes = long("size_bytes").nullable()
    val height = integer("height").nullable()
    val fps = integer("fps").nullable()
    val videoCodec = text("video_codec").nullable()
    val error = text("error").nullable()
    val attempts = integer("attempts").default(0)
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(videoKey)
}
