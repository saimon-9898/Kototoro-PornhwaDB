package org.skepsun.kototoro.pornhwadb.domain

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.skepsun.kototoro.parsers.model.Content
import org.skepsun.kototoro.parsers.model.ContentSource
import org.skepsun.kototoro.parsers.model.ContentType
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbCatalogue
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbWorkDetails

/**
 * Title matching between the reading source and the catalogue.
 *
 * The two catalogues are independent, so the only join key available is the title. Getting this
 * wrong attaches the wrong work's tags to a manga, which is worse than showing none, so the
 * matching stays deliberately strict.
 */
class PornhwaDbWorkResolverTest {

    private val catalogue = mockk<PornhwaDbCatalogue>()

    private fun work(id: Long, title: String) = PornhwaDbWorkDetails(
        id = id,
        slug = "slug-$id",
        title = title,
        coverUrl = null,
        description = null,
        authors = emptyList(),
        artists = emptyList(),
        alternativeTitles = emptyList(),
        genres = emptyList(),
        characters = emptyList(),
        chapters = emptyList(),
        totalChapters = 0,
    )

    private fun content(title: String, sourceData: String? = null) = Content(
        id = 1,
        title = title,
        altTitles = emptySet(),
        url = "/manga/1",
        publicUrl = "https://example.test/manga/1",
        rating = 0f,
        contentRating = null,
        coverUrl = null,
        tags = emptySet(),
        state = null,
        authors = emptySet(),
        source = TestSource,
        sourceData = sourceData,
    )

    @Test
    fun `resolves an exact title`() = runTest {
        val target = work(596, "100% Personal")
        every { catalogue.getIndex() } returns mockk {
            every { size } returns 1
            every { search("100% personal", limit = 1) } returns listOf(target)
            every { search("100% personal", limit = 8) } returns listOf(target)
        }
        assertEquals(596, PornhwaDbWorkResolver(catalogue).findByTitle("100% Personal")?.id)
    }

    @Test
    fun `ignores case and surrounding whitespace`() = runTest {
        val target = work(596, "100% Personal")
        every { catalogue.getIndex() } returns mockk {
            every { size } returns 1
            every { search("100% personal", limit = 1) } returns listOf(target)
            every { search("100% personal", limit = 8) } returns listOf(target)
        }
        assertNotNull(PornhwaDbWorkResolver(catalogue).findByTitle("  100% PERSONAL  "))
    }

    @Test
    fun `returns null when nothing matches`() = runTest {
        every { catalogue.getIndex() } returns mockk {
            every { size } returns 1
            every { search(any(), limit = any()) } returns emptyList()
        }
        assertNull(PornhwaDbWorkResolver(catalogue).findByTitle("Something Else Entirely"))
    }

    @Test
    fun `returns null for a blank title without querying`() = runTest {
        every { catalogue.getIndex() } returns mockk { every { size } returns 1 }
        assertNull(PornhwaDbWorkResolver(catalogue).findByTitle("   "))
    }

    @Test
    fun `an explicit id short-circuits the title search`() = runTest {
        val byId = work(596, "100% Personal")
        val different = work(1, "Some Other Work")
        every { catalogue.getIndex() } returns mockk {
            every { size } returns 2
            every { findById(596) } returns byId
            every { search(any(), limit = any()) } returns listOf(different)
        }
        val resolver = PornhwaDbWorkResolver(catalogue)
        assertEquals(596, resolver.resolve(content("Completely Different Name", sourceData = "596"))?.id)
    }

    @Test
    fun `an empty catalogue resolves to null`() = runTest {
        every { catalogue.getIndex() } returns mockk { every { size } returns 0 }
        assertNull(PornhwaDbWorkResolver(catalogue).resolve(content("100% Personal")))
    }
}

/** Minimal Android-free [ContentSource]; the `:app` factory pulls in platform classes. */
private object TestSource : ContentSource {
    override val name: String = "TEST"
    override val locale: String = "en"
    override val contentType: ContentType = ContentType.MANGA
}
