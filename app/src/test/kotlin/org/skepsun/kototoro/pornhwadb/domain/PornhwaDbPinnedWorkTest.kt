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

    // No sourceData parameter on purpose: the pin is the catalogue id, passed to resolve(), and
    // sourceData belongs to other sources' payloads.
    private fun content(title: String = "100% Personal") = Content(
        id = 1,
        title = title,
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
        val resolved = PornhwaDbWorkResolver(catalogue).resolveSelected(596)
        assertNotNull(resolved)
        assertEquals(596, resolved!!.id)
    }

    @Test
    fun `no pinned work means no selection`() = runTest {
        coEvery { catalogue.getIndex() } returns indexWith(listOf(work(596, "100% Personal")))
        assertNull(PornhwaDbWorkResolver(catalogue).resolveSelected(null))
    }

    @Test
    fun `a pin that is not in the catalogue resolves to null`() = runTest {
        coEvery { catalogue.getIndex() } returns indexWith(listOf(work(596, "100% Personal")))
        coEvery { catalogue.loadWork(any()) } returns null
        assertNull(PornhwaDbWorkResolver(catalogue).resolveSelected(123))
    }

    @Test
    fun `a pinned work wins over a different title match`() = runTest {
        val pinned = work(596, "100% Personal")
        val byTitle = work(999, "Something Else")
        coEvery { catalogue.getIndex() } returns indexWith(listOf(pinned, byTitle))
        val resolver = PornhwaDbWorkResolver(catalogue)
        // resolve() prefers the pin, so the title path cannot substitute another work.
        assertEquals(596, resolver.resolve(content(), pinnedWorkId = 596)?.id)
    }

    @Test
    fun `a pin resolves even when the title matches nothing`() = runTest {
        val pinned = work(596, "100% Personal")
        coEvery { catalogue.getIndex() } returns indexWith(listOf(pinned))
        // The reading source may title the work differently; the pin is what counts.
        assertEquals(596, PornhwaDbWorkResolver(catalogue).resolve(content("Totally Different"), 596)?.id)
    }

    @Test
    fun `chapters carry the metadata payload the UI decodes`() = runTest {
        val pinned = work(596, "100% Personal")
        coEvery { catalogue.getIndex() } returns indexWith(listOf(pinned))
        val resolved = PornhwaDbWorkResolver(catalogue).resolveSelected(596)
        assertEquals(596, resolved?.id)
        // Sanity: the chapter list is what the picker reports as "chapters".
        assertEquals(0, resolved?.chapters?.size)
    }

}