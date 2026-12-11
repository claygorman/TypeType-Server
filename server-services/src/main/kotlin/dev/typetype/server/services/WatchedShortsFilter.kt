package dev.typetype.server.services

import dev.typetype.server.models.HomeRecommendationsResponse

// The Shorts pool is cached per user for up to an hour (a day when stale), so
// shorts watched since it was built kept being served. Drop them per page.
fun HomeRecommendationsResponse.filterWatched(watchedUrls: Collection<String>): HomeRecommendationsResponse {
    if (watchedUrls.isEmpty() || items.isEmpty()) return this
    val watchedIds = watchedUrls.mapNotNull(::youtubeVideoId).toSet()
    if (watchedIds.isEmpty()) return this
    return copy(items = items.filter { youtubeVideoId(it.url) !in watchedIds })
}

private val VIDEO_ID = Regex("""(?:/shorts/|[?&]v=|youtu\.be/)([A-Za-z0-9_-]{11})""")

internal fun youtubeVideoId(url: String): String? = VIDEO_ID.find(url)?.groupValues?.get(1)
