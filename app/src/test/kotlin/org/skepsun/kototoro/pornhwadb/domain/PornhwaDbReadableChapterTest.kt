package org.skepsun.kototoro.pornhwadb.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.skepsun.kototoro.parsers.model.Content
import org.skepsun.kototoro.parsers.model.ContentChapter
import org.skepsun.kototoro.parsers.model.ContentTag
import org.skepsun.kototoro.pornhwadb.PornhwaDbTestSource
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbChapterInfo
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbWorkDetails

/**
 * The reverse of the chapter-list decoration: catalogue ranges back to readable episodes.
 *
 * A tap must never guess. An unmatched scene, another branch, or another work all map to no
 * chapter rather than to the nearest available episode.
 */
class PornhwaDbReadableChapterTest {

    @Test
    fun `a range maps to the first episode in the selected branch`() {
        val manga = manga(
            chapter(id = 101, number = 4f, branch = "EN"),
            chapter(id = 102, number = 5f, branch = "EN"),
            chapter(id = 201, number = 4f, branch = "KR"),
        )

        assertEquals(mapOf(53377L to 101L), work().readableSceneChapters(manga, "EN", 596))
    }

    @Test
    fun `a range with no episode in the selected branch maps to nothing`() {
        val manga = manga(chapter(id = 201, number = 4f, branch = "KR"))

        assertEquals(emptyMap<Long, Long>(), work().readableSceneChapters(manga, "EN", 596))
    }

    @Test
    fun `another work never borrows the source manga's chapters`() {
        val manga = manga(chapter(id = 101, number = 4f, branch = "EN"))

        assertEquals(emptyMap<Long, Long>(), work().readableSceneChapters(manga, "EN", 597))
    }

    @Test
    fun `a missing manga maps to nothing`() {
        assertEquals(emptyMap<Long, Long>(), work().readableSceneChapters(null, "EN", 596))
    }

    private fun work() = PornhwaDbWorkDetails(
        id = 596,
        slug = "100-personal",
        title = "100% Personal",
        coverUrl = null,
        description = null,
        authors = emptyList(),
        artists = emptyList(),
        alternativeTitles = emptyList(),
        genres = emptyList(),
        characters = emptyList(),
        chapters = listOf(
            PornhwaDbChapterInfo(
                id = 53377,
                chapterStart = 3,
                chapterEnd = 5,
                description = null,
                tags = emptyList(),
                characters = emptyList(),
            ),
        ),
        totalChapters = 32,
    )

    private fun manga(vararg chapters: ContentChapter) = Content(
        id = 1,
        title = "100% Personal",
        altTitles = emptySet(),
        url = "/manga/1",
        publicUrl = "https://example.test/manga/1",
        rating = 0f,
        contentRating = null,
        coverUrl = null,
        tags = emptySet<ContentTag>(),
        state = null,
        authors = emptySet(),
        source = PornhwaDbTestSource,
        sourceData = null,
        chapters = chapters.toList(),
    )

    private fun chapter(id: Long, number: Float, branch: String) = ContentChapter(
        id = id,
        title = null,
        number = number,
        volume = 0,
        url = "/manga/1/$id",
        scanlator = null,
        uploadDate = 0L,
        branch = branch,
        source = PornhwaDbTestSource,
    )
}
