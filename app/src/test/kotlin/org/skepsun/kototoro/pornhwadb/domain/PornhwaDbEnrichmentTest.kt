package org.skepsun.kototoro.pornhwadb.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.skepsun.kototoro.pornhwadb.PornhwaDbTestSource
import org.skepsun.kototoro.parsers.model.Content
import org.skepsun.kototoro.parsers.model.ContentChapter
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbCharacterRef
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbChapterInfo
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbChapterMetadataCodec
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbWorkDetails

/**
 * Title resolution and chapter decoration.
 *
 * These two steps are the whole feature's brain: pick the right work, then attach the right scene
 * to each episode. Both must degrade to "no metadata" rather than throwing, because a metadata
 * source that is offline must not take the details screen down with it.
 */
class PornhwaDbEnrichmentTest {

    private val work = PornhwaDbWorkDetails(
        id = 596,
        slug = "100-personal",
        title = "100% Personal",
        coverUrl = null,
        description = null,
        authors = emptyList(),
        artists = emptyList(),
        alternativeTitles = listOf("100% Personal 사심"),
        genres = listOf("Romance"),
        characters = emptyList(),
        chapters = listOf(
            PornhwaDbChapterInfo(
                id = 53377,
                chapterStart = 3,
                chapterEnd = 5,
                description = null,
                tags = listOf("Boob Fondling", "Doggystyle"),
                characters = listOf(PornhwaDbCharacterRef(9713, "Park Mun-Su", null, "Main")),
            ),
            PornhwaDbChapterInfo(
                id = 50399,
                chapterStart = 31,
                chapterEnd = null,
                description = "Shorts scenes",
                tags = listOf("Standing Sex", "Titjob"),
                characters = listOf(PornhwaDbCharacterRef(9713, "Park Mun-Su", null, "Main")),
            ),
        ),
        totalChapters = 32,
    )

    private val useCase = PornhwaDbEnrichmentUseCase()

    private fun content(vararg numbers: Float, sourceData: String? = null) = Content(
        id = 1,
        title = "100% Personal",
        altTitles = emptySet(),
        url = "/manga/1",
        publicUrl = "https://example.test/manga/1",
        rating = 0f,
        contentRating = null,
        coverUrl = null,
        tags = emptySet(),
        state = null,
        authors = emptySet(),
        chapters = numbers.map {
            ContentChapter(
                id = 1000L + it.toInt(),
                title = "Chapter ${it.toInt()}",
                number = it,
                volume = 0,
                url = "/chapter/$it",
                scanlator = null,
                uploadDate = 0,
                branch = null,
                source = PornhwaDbTestSource,
            )
        },
        source = PornhwaDbTestSource,
        sourceData = sourceData,
    )

    @Test
    fun `decorates an episode with its scene metadata`() {
        val enriched = useCase.enrich(content(31f), work)
        val metadata = PornhwaDbChapterMetadataCodec.decode(enriched.chapters!!.single().sourceData)
        assertNotNull(metadata)
        assertEquals("CH.31", metadata!!.rangeLabel)
        assertEquals("Shorts scenes", metadata.description)
        assertEquals(listOf("Standing Sex", "Titjob"), metadata.tags)
    }

    @Test
    fun `decorates every episode in a range`() {
        val enriched = useCase.enrich(content(3f, 4f, 5f), work)
        assertEquals(3, enriched.chapters!!.count { it.sourceData != null })
    }

    @Test
    fun `leaves an un-catalogued episode undecorated`() {
        val enriched = useCase.enrich(content(99f), work)
        assertNull(enriched.chapters!!.single().sourceData)
    }

    @Test
    fun `a null work returns the content untouched`() {
        val original = content(31f)
        assertSame(original, useCase.enrich(original, null))
    }

    @Test
    fun `content without chapters still gets genres`() {
        val original = content().copy(chapters = null)
        val enriched = useCase.enrich(original, work)
        // Genres are work-level, so they no longer depend on there being chapters to decorate.
        assertEquals(1, enriched.tags.size)
        assertEquals("Romance", enriched.tags.single().title)
        // The chapter list itself is untouched.
        assertNull(enriched.chapters)
    }

    @Test
    fun `chapters without numbers cannot be matched and are left alone`() {
        val original = content(0f)
        val enriched = useCase.enrich(original, work)
        assertTrue(enriched.chapters!!.none { it.sourceData != null })
    }

    @Test
    fun `branch identity is preserved when decorating`() {
        val branched = content(31f).let { c ->
            c.copy(chapters = c.chapters!!.map { it.copy(branch = "Translated") })
        }
        val enriched = useCase.enrich(branched, work)
        assertEquals("Translated", enriched.chapters!!.single().branch)
        assertNotNull(enriched.chapters!!.single().sourceData)
    }

    @Test
    fun `catalogue genres land in the content tags`() {
        val enriched = useCase.enrich(content(31f), work)
        val romance = enriched.tags.singleOrNull { it.title == "Romance" }
        assertNotNull(romance, "expected the catalogue genre to be added, got ${enriched.tags}")
        // Namespaced so it cannot collide with a tag of the reading source's own.
        assertEquals("pornhwadb:genre:romance", romance!!.key)
    }

    @Test
    fun `a genre the source already reported is not duplicated`() {
        val tagged = content(31f).let { c ->
            c.copy(
                tags = setOf(
                    org.skepsun.kototoro.parsers.model.ContentTag(
                        title = "Romance",
                        key = "romance",
                        source = PornhwaDbTestSource,
                    ),
                ),
            )
        }
        val enriched = useCase.enrich(tagged, work)
        assertEquals(1, enriched.tags.size)
        assertEquals("romance", enriched.tags.single().key)
    }

    @Test
    fun `tags survive when the work has no genres`() {
        val noGenres = work.copy(genres = emptyList())
        val enriched = useCase.enrich(content(31f), noGenres)
        assertTrue(enriched.tags.isEmpty())
    }
}

