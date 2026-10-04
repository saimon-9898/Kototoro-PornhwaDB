package org.skepsun.kototoro.pornhwadb.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.skepsun.kototoro.pornhwadb.PornhwaDbTestSource
import org.skepsun.kototoro.parsers.model.ContentChapter

/**
 * Chapter-range matching and per-episode metadata.
 *
 * The fixtures are the real entries published for "100% Personal" (id 596), taken from the public
 * export. Matching those exactly is the point: the ranges are inclusive and overlapping-looking,
 * and an off-by-one here shows up as wrong tags on a real episode row.
 */
class PornhwaDbChapterMetadataTest {

    private val parkMunSu = PornhwaDbCharacterRef(9713, "Park Mun-Su", null, "Main")
    private val choiISeul = PornhwaDbCharacterRef(9714, "Choi I-Seul", null, "Supporting")
    private val kangSuA = PornhwaDbCharacterRef(9715, "Kang Su-A", null, "Supporting")
    private val songDaHee = PornhwaDbCharacterRef(9716, "Song Da-Hee", null, "Supporting")

    /** Ascending, exactly as `toDetails()` orders them. */
    private val work = PornhwaDbWorkDetails(
        id = 596,
        slug = "100-personal",
        title = "100% Personal",
        coverUrl = null,
        description = null,
        authors = listOf("Jayeon Ppang"),
        artists = listOf("Jayeon Ppang"),
        alternativeTitles = emptyList(),
        genres = listOf("Romance"),
        characters = listOf(parkMunSu),
        chapters = listOf(
            PornhwaDbChapterInfo(
                id = 53377,
                chapterStart = 3,
                chapterEnd = 5,
                description = null,
                tags = listOf("Boob Fondling", "Doggystyle", "Hotel Kiss", "Unclothing"),
                characters = listOf(parkMunSu, kangSuA),
            ),
            PornhwaDbChapterInfo(
                id = 50399,
                chapterStart = 31,
                chapterEnd = null,
                description = "Shorts scenes",
                tags = listOf("Standing Sex", "Titjob"),
                characters = listOf(parkMunSu, choiISeul, kangSuA, songDaHee),
            ),
        ),
        totalChapters = 32,
    )

    private fun chapter(number: Float, sourceData: String? = null) = ContentChapter(
        id = 1000L + number.toInt(),
        title = "Chapter ${number.toInt()}",
        number = number,
        volume = 0,
        url = "/chapter/$number",
        scanlator = null,
        uploadDate = 0,
        branch = null,
        source = PornhwaDbTestSource,
        sourceData = sourceData,
    )

    @Test
    fun `matches a chapter inside a range`() {
        val range = work.chapters.first()
        assertTrue(range.matches(3f))
        assertTrue(range.matches(4f))
        assertTrue(range.matches(5f))
    }

    @Test
    fun `does not match outside a range`() {
        val range = work.chapters.first()
        assertTrue(!range.matches(2f))
        assertTrue(!range.matches(6f))
    }

    @Test
    fun `matches a decimal chapter inside a range`() {
        // A reading source publishing "4.5" must still land in CH.3-5.
        assertTrue(work.chapters.first().matches(4.5f))
    }

    @Test
    fun `does not match a zero or negative chapter number`() {
        assertTrue(!work.chapters.first().matches(0f))
        assertTrue(!work.chapters.first().matches(-1f))
    }

    @Test
    fun `single chapter entry matches only its own number`() {
        val single = work.chapters.last()
        assertEquals("CH.31", single.rangeLabel)
        assertTrue(single.matches(31f))
        assertTrue(!single.matches(32f))
    }

    @Test
    fun `range label collapses a single chapter range`() {
        val degenerate = PornhwaDbChapterInfo(1, chapterStart = 7, chapterEnd = 7, null, emptyList(), emptyList())
        assertEquals("CH.7", degenerate.rangeLabel)
    }

    @Test
    fun `finds the entry covering a chapter number`() {
        assertEquals("CH.3-5", work.chapters.findForChapter(4f)?.rangeLabel)
        assertEquals("CH.31", work.chapters.findForChapter(31f)?.rangeLabel)
    }

    @Test
    fun `returns null for a chapter the catalogue does not describe`() {
        assertNull(work.chapters.findForChapter(99f))
    }

    @Test
    fun `builds metadata for chapter 31 with its tags and characters`() {
        val metadata = PornhwaDbChapterMetadataCodec.metadataFor(chapter(31f), work)
        assertNotNull(metadata)
        assertEquals("CH.31", metadata!!.rangeLabel)
        assertEquals("Shorts scenes", metadata.description)
        assertEquals(listOf("Standing Sex", "Titjob"), metadata.tags)
        assertEquals(
            listOf("Park Mun-Su", "Choi I-Seul", "Kang Su-A", "Song Da-Hee"),
            metadata.characters.map { it.name },
        )
    }

    @Test
    fun `attaches metadata to sourceData`() {
        val attached = PornhwaDbChapterMetadataCodec.attachAll(listOf(chapter(31f)), work).single()
        val decoded = PornhwaDbChapterMetadataCodec.decode(attached.sourceData)
        assertNotNull(decoded)
        assertEquals("CH.31", decoded!!.rangeLabel)
        assertEquals(listOf("Standing Sex", "Titjob"), decoded.tags)
    }

    @Test
    fun `attaches metadata to every chapter in a range`() {
        val decorated = PornhwaDbChapterMetadataCodec.attachAll(
            listOf(chapter(3f), chapter(4f), chapter(5f)),
            work,
        )
        assertEquals(3, decorated.count { PornhwaDbChapterMetadataCodec.decode(it.sourceData) != null })
        assertTrue(decorated.all { it.sourceData?.contains("Boob Fondling") == true })
    }

    @Test
    fun `leaves an uncovered chapter untouched`() {
        val untouched = PornhwaDbChapterMetadataCodec.attachAll(listOf(chapter(99f)), work).single()
        assertNull(untouched.sourceData)
    }

    @Test
    fun `does not overwrite metadata a parser already owns`() {
        // PornhwaDB decorates; it must never clobber another source's own payload.
        val owned = chapter(31f, sourceData = """{"scanlator":"TOPTOON"}""")
        val result = PornhwaDbChapterMetadataCodec.attachAll(listOf(owned), work).single()
        assertEquals("""{"scanlator":"TOPTOON"}""", result.sourceData)
    }

    @Test
    fun `refreshes stale metadata of its own kind`() {
        // Re-resolving after a corrected pin must replace the old ranges, not keep them forever.
        val stale = PornhwaDbChapterMetadata(
            rangeLabel = "CH.3-5",
            tags = listOf("Boob Fondling"),
            characters = emptyList(),
        )
        val chapter = chapter(31f, sourceData = PornhwaDbChapterMetadataCodec.encode(stale))
        val result = PornhwaDbChapterMetadataCodec.attachAll(listOf(chapter), work).single()
        val decoded = PornhwaDbChapterMetadataCodec.decode(result.sourceData)
        assertNotNull(decoded)
        assertEquals("CH.31", decoded!!.rangeLabel)
        assertEquals(listOf("Standing Sex", "Titjob"), decoded.tags)
    }

    @Test
    fun `decoding a foreign payload yields null instead of throwing`() {
        assertNull(PornhwaDbChapterMetadataCodec.decode("not json"))
        assertNull(PornhwaDbChapterMetadataCodec.decode(null))
        assertNull(PornhwaDbChapterMetadataCodec.decode(""))
    }
}

