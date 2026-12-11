package dev.typetype.server.services

import dev.typetype.server.models.HomeRecommendationsResponse
import dev.typetype.server.models.VideoItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WatchedShortsFilterTest {
    private fun short(id: String) = VideoItem(
        id = id, title = id, url = "https://www.youtube.com/shorts/$id", thumbnailUrl = "",
        uploaderName = "", uploaderUrl = "", uploaderAvatarUrl = "", duration = 30, viewCount = 0,
        uploadDate = "", streamType = "VIDEO_STREAM", isShortFormContent = true,
        uploaderVerified = false, shortDescription = null,
    )

    private val page = HomeRecommendationsResponse(
        items = listOf(short("aaaaaaaaaaa"), short("bbbbbbbbbbb"), short("ccccccccccc")),
        nextCursor = null,
        hasMore = false,
    )

    @Test
    fun `drops shorts already in history whatever the url form`() {
        val filtered = page.filterWatched(
            listOf("https://youtube.com/shorts/aaaaaaaaaaa", "https://www.youtube.com/watch?v=ccccccccccc"),
        )
        assertEquals(listOf("bbbbbbbbbbb"), filtered.items.map { it.id })
    }

    @Test
    fun `empty history keeps the page`() {
        assertEquals(page, page.filterWatched(emptyList()))
    }
}
