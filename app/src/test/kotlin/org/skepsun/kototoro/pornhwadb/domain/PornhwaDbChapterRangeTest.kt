package org.skepsun.kototoro.pornhwadb.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbCharacterRef
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbChapterInfo
import org.skepsun.kototoro.pornhwadb.data.findForChapter

/**
 * Matching a reading source's episode number to the catalogue's chapter range.
 *
 * This is the whole decoration step: the catalogue publishes ranges ("CH.3-5") while a reading
 * source publishes one episode per number, so every scene label the chapter list shows comes from
 * the range that covers the episode.
 */
class PornhwaDbChapterRangeTest {

    private val scenes = listOf(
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
    )

    @Test
    fun `an episode inside a range resolves to that range`() {
        assertEquals("CH.3-5", scenes.findForChapter(4f)?.rangeLabel)
    }

    @Test
    fun `every episode of a range resolves to the same range`() {
        assertEquals(listOf("CH.3-5", "CH.3-5", "CH.3-5"), listOf(3f, 4f, 5f).map { scenes.findForChapter(it)?.rangeLabel })
    }

    @Test
    fun `a single-chapter entry labels without a range`() {
        assertEquals("CH.31", scenes.findForChapter(31f)?.rangeLabel)
    }

    @Test
    fun `a fractional number stays inside its range`() {
        assertEquals("CH.3-5", scenes.findForChapter(3.5f)?.rangeLabel)
    }

    @Test
    fun `an un-catalogued episode resolves to nothing`() {
        assertNull(scenes.findForChapter(7f))
    }

    @Test
    fun `an episode with no number cannot be matched`() {
        assertNull(scenes.findForChapter(0f))
    }

    @Test
    fun `the matched range carries the tags and characters the row renders`() {
        val scene = scenes.findForChapter(31f)
        assertEquals("Shorts scenes", scene?.description)
        assertEquals(listOf("Standing Sex", "Titjob"), scene?.tags)
        assertEquals(listOf("Park Mun-Su"), scene?.characters?.map { it.name })
    }
}