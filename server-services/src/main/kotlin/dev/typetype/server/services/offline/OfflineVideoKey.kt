package dev.typetype.server.services.offline

import java.net.URI
import java.security.MessageDigest

object OfflineVideoKey {
    private const val HASH_LENGTH = 32
    private val youtubeId = Regex("(?:[?&]v=|/shorts/|/live/|/embed/|youtu\\.be/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])")
    private val validKey = Regex("[A-Za-z0-9_-]{11,64}")

    fun of(url: String): String {
        val trimmed = url.trim()
        if (isYoutube(trimmed)) youtubeId.find(trimmed)?.let { return it.groupValues[1] }
        val canonical = trimmed.substringBefore('#')
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(HASH_LENGTH)
    }

    fun isValid(key: String): Boolean = validKey.matches(key)

    private fun isYoutube(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()?.lowercase() ?: return false
        return host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")
    }
}
