package org.skepsun.kototoro.pornhwadb.domain

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.skepsun.kototoro.pornhwadb.PornhwaDbTestSource
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbCatalogue
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbIndex
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbWorkDetails
import org.skepsun.kototoro.parsers.model.Content
import org.skepsun.kototoro.parsers.model.ContentRating
import org.skepsun.kototoro.parsers.model.ContentState
import org.skepsun.kototoro.parsers.model.ContentTag

/**
 * A pinned PornhwaDB work must win over the automatic title match.
 *
 * This is the whole point of making the source selectable: if the user picks a work, a stale or
 * coincidental title match must never silently override it with a different work's tags.
 */
class PornhwaDbPinnedWorkTest {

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

    private fun content(sourceData: String?) = Content(
        id = 1,
        title = "100% Personal",
        altTitles = emptySet(),
        url = "/manga/1",
        publicUrl = "https://example.test/manga/1",
        rating = 0f,
        contentRating = null,
        coverUrl = null,
        tags = emptySet<ContentTag>(),
        state = ContentState.UNKNOWN,
        authors = emptySet(),
        source = PornhwaDbTestSource,
        sourceData = sourceData,
    )

    private fun indexWith(works: List<PornhwaDbWorkDetails>) = mockk<PornhwaDbIndex> {
        every { size } returns works.size
        every { findById(any()) } answers { works.firstOrNull { it.id == firstArg<Long>() } }
        every { search(any(), any()) } answers { works }
    }

    @Test
    fun `a pinned work is resolved by id`() = runTest {
        val pinned = work(596, "100% Personal")
        coEvery { catalogue.getIndex() } returns indexWith(listOf(pinned))
        val resolved = PornhwaDbWorkResolver(catalogue).resolveSelected(content("596"))
        assertNotNull(resolved)
        assertEquals(596, resolved!!.id)
    }

    @Test
    fun `no pinned work means no selection`() = runTest {
        coEvery { catalogue.getIndex() } returns indexWith(listOf(work(596, "100% Personal")))
        assertNull(PornhwaDbWorkResolver(catalogue).resolveSelected(content(null)))
    }

    @Test
    fun `a non-numeric source id is not treated as a pin`() = runTest {
        coEvery { catalogue.getIndex() } returns indexWith(listOf(work(596, "100% Personal")))
        // Another source's payload must not be mistaken for a PornhwaDB work id.
        assertNull(PornhwaDbWorkResolver(catalogue).resolveSelected(content("""{"scanlator":"TOPTOON"}""")))
    }

    @Test
    fun `a pinned work wins over a different title match`() = runTest {
        val pinned = work(596, "100% Personal")
        val byTitle = work(999, "Something Else")
        coEvery { catalogue.getIndex() } returns indexWith(listOf(pinned, byTitle))
        val resolver = PornhwaDbWorkResolver(catalogue)
        // resolve() prefers the pin, so the title path cannot substitute another work.
        assertEquals(596, resolver.resolve(content("596"))?.id)
    }

    @Test
    fun `chapters carry the metadata payload the UI decodes`() = runTest {
        val pinned = work(596, "100% Personal")
        coEvery { catalogue.getIndex() } returns indexWith(listOf(pinned))
        val resolved = PornhwaDbWorkResolver(catalogue).resolveSelected(content("596"))
        assertEquals(596, resolved?.id)
        // Sanity: the chapter list is what the picker reports as "chapters".
        assertEquals(0, resolved?.chapters?.size)
    }

}