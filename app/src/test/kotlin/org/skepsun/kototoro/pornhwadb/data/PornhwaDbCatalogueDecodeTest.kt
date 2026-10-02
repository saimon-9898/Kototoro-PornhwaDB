package org.skepsun.kototoro.pornhwadb.data

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Decoding of the public export.
 *
 * The JSON is copied from a real download of `https://pornhwadb.com/api/dumps/latest/json`
 * (schemaVersion v3) with the work and chapters trimmed to what the feature reads. If upstream
 * renames a field, this fails loudly instead of silently producing an empty catalogue.
 */
class PornhwaDbCatalogueDecodeTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val exportJson = """
        {
          "schemaVersion": "v3",
          "pornhwa": [
            {
              "id": 596,
              "title": "100% Personal",
              "slug": "100-personal",
              "coverImage": "https://images.pornhwadb.com/covers/100__Personal.webp",
              "status": "Completed",
              "description": "A good actor produces a good film!",
              "authors": ["Jayeon Ppang"],
              "artists": ["Jayeon Ppang"],
              "alternativeTitles": ["100% Personal 사심"],
              "releaseYear": 2022,
              "totalChapters": 32,
              "viewCount": "40400",
              "genreTags": ["Romance", "Harem"],
              "characters": [
                {
                  "id": 9713,
                  "pornhwaId": 596,
                  "name": "Park Mun-Su",
                  "image": "https://images.pornhwadb.com/characters/Park_Mun-Su.jpg",
                  "role": "Main"
                }
              ],
              "chapters": [
                {
                  "id": 53377,
                  "pornhwaId": 596,
                  "chapterStart": 3,
                  "chapterEnd": 5,
                  "description": "",
                  "tags": ["Boob Fondling", "Doggystyle", "Hotel Kiss", "Unclothing"],
                  "characters": [
                    {"id": 9713, "name": "Park Mun-Su", "role": "Main"},
                    {"id": 9715, "name": "Kang Su-A", "role": "Supporting"}
                  ]
                },
                {
                  "id": 50399,
                  "pornhwaId": 596,
                  "chapterStart": 31,
                  "chapterEnd": null,
                  "description": "Shorts scenes",
                  "tags": ["Standing Sex", "Titjob"],
                  "characters": [
                    {"id": 9713, "name": "Park Mun-Su", "role": "Main"},
                    {"id": 9714, "name": "Choi I-Seul", "role": "Supporting"},
                    {"id": 9715, "name": "Kang Su-A", "role": "Supporting"},
                    {"id": 9716, "name": "Song Da-Hee", "role": "Supporting"}
                  ]
                }
              ],
              "ratingAggregate": {"averageRating": 3.7, "totalRatings": 27}
            }
          ],
          "tags": [{"id": 1, "name": "Romance", "type": "genre", "synonyms": []}]
        }
    """.trimIndent()

    private fun decode() = json.decodeFromString(PornhwaDbExport.serializer(), exportJson)

    @Test
    fun `decodes work identity`() {
        val work = decode().works.single()
        assertEquals(596, work.id)
        assertEquals("100% Personal", work.title)
        assertEquals("100-personal", work.slug)
        assertEquals(32, work.totalChapters)
    }

    @Test
    fun `decodes chapter ranges with null end as a single chapter`() {
        val chapters = decode().works.single().chapters
        assertEquals(2, chapters.size)
        assertEquals(3, chapters[0].chapterStart)
        assertEquals(5, chapters[0].chapterEnd)
        assertEquals(31, chapters[1].chapterStart)
        assertEquals(null, chapters[1].chapterEnd)
    }

    @Test
    fun `decodes chapter 31 tags and characters`() {
        val ch31 = decode().works.single().chapters.last()
        assertEquals("Shorts scenes", ch31.description)
        assertEquals(listOf("Standing Sex", "Titjob"), ch31.tags)
        assertEquals(
            listOf("Park Mun-Su", "Choi I-Seul", "Kang Su-A", "Song Da-Hee"),
            ch31.characters.map { it.name },
        )
    }

    @Test
    fun `unknown fields do not break decoding`() {
        // Upstream adds fields freely; ignoreUnknownKeys keeps an old build working.
        val withExtra = exportJson.replace("\"totalChapters\": 32", "\"totalChapters\": 32, \"brandNewField\": 1")
        assertEquals(596, json.decodeFromString(PornhwaDbExport.serializer(), withExtra).works.single().id)
    }

    @Test
    fun `details ordering puts chapters in ascending range order`() {
        val work = decode().works.single().toDetails()
        assertEquals(listOf(3, 31), work.chapters.map { it.chapterStart })
        assertEquals("CH.3-5", work.chapters.first().rangeLabel)
        assertEquals("CH.31", work.chapters.last().rangeLabel)
    }

    @Test
    fun `details drop blank descriptions and images`() {
        val details = decode().works.single().toDetails()
        // CH.3-5 publishes an empty description; it must not render as a blank line.
        assertEquals(null, details.chapters.first().description)
        assertEquals("Shorts scenes", details.chapters.last().description)
        assertEquals(null, details.chapters.first().characters.first().imageUrl)
    }

    @Test
    fun `index finds a work by id and by slug`() {
        val index = indexOf()
        assertNotNull(index.findById(596))
        assertEquals("100% Personal", index.findBySlug("100-personal")?.title)
        assertEquals(0, index.findById(1)?.id ?: 0)
    }

    @Test
    fun `search matches title and alternative titles case-insensitively`() {
        val index = indexOf()
        assertEquals(1, index.search("100% personal").size)
        assertEquals(1, index.search("PERSONAL").size)
        assertEquals(1, index.search("사심").size)
    }

    @Test
    fun `blank search returns nothing rather than the whole catalogue`() {
        assertTrue(indexOf().search("   ").isEmpty())
    }

    private fun indexOf(): PornhwaDbIndex {
        val export = decode()
        return PornhwaDbIndex(
            worksById = export.works.associateBy { it.id },
            worksBySlug = export.works.associateBy { it.slug },
            searchIndex = export.works.map { work ->
                WorkSearchEntry(
                    id = work.id,
                    haystack = (listOf(work.title) + work.alternativeTitles)
                        .joinToString(separator = "\n") { it.lowercase() },
                )
            },
        )
    }
}