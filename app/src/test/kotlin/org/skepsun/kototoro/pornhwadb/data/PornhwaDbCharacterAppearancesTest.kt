package org.skepsun.kototoro.pornhwadb.data

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Character appearance lookup over the in-memory index.
 *
 * Reuses the trimmed export shape of [PornhwaDbCatalogueDecodeTest]: two works, one where the
 * character is in the work cast and one where he only shows up in a chapter scene.
 */
class PornhwaDbCharacterAppearancesTest {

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
              "id": 100,
              "title": "Alpha",
              "slug": "alpha",
              "coverImage": null,
              "description": null,
              "authors": [],
              "artists": [],
              "alternativeTitles": [],
              "totalChapters": 10,
              "genreTags": [],
              "characters": [
                {"id": 1, "name": "Lead", "image": null, "role": "Main"}
              ],
              "chapters": [
                {
                  "id": 501,
                  "pornhwaId": 100,
                  "chapterStart": 3,
                  "chapterEnd": 5,
                  "description": null,
                  "tags": ["Kiss", "Hotel"],
                  "characters": [
                    {"id": 1, "name": "Lead", "role": "Main"},
                    {"id": 2, "name": "Guest", "role": "Supporting"}
                  ]
                },
                {
                  "id": 502,
                  "pornhwaId": 100,
                  "chapterStart": 10,
                  "chapterEnd": null,
                  "description": null,
                  "tags": ["Standing Sex"],
                  "characters": [
                    {"id": 1, "name": "Lead", "role": "Main"}
                  ]
                }
              ]
            },
            {
              "id": 200,
              "title": "Beta",
              "slug": "beta",
              "coverImage": null,
              "description": null,
              "authors": [],
              "artists": [],
              "alternativeTitles": [],
              "totalChapters": 2,
              "genreTags": [],
              "characters": [
                {"id": 3, "name": "Host", "image": null, "role": "Supporting"}
              ],
              "chapters": [
                {
                  "id": 601,
                  "pornhwaId": 200,
                  "chapterStart": 1,
                  "chapterEnd": 2,
                  "description": null,
                  "tags": ["Unclothing"],
                  "characters": [
                    {"id": 2, "name": "Guest", "role": "Supporting"}
                  ]
                }
              ]
            }
          ],
          "tags": []
        }
    """.trimIndent()

    private fun decode() = json.decodeFromString(PornhwaDbExport.serializer(), exportJson)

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

    @Test
    fun `finds a work through the work-level cast`() {
        val works = indexOf().findCharacterAppearances(1L)
        assertEquals(listOf(100L), works.map { it.id })
    }

    @Test
    fun `finds a work through a chapter scene cast only`() {
        // Character 2 is absent from Beta's work cast and present only in its CH.1-2 scene.
        val works = indexOf().findCharacterAppearances(2L)
        assertEquals(listOf(100L, 200L), works.map { it.id })
    }

    @Test
    fun `returns nothing for an unknown character`() {
        assertTrue(indexOf().findCharacterAppearances(999L).isEmpty())
    }

    @Test
    fun `falls back to the name when the id does not resolve`() {
        // The tapped id must not be the only way in: a character page that renders "nothing
        // found" is a dead end, while a shared name only ever adds a few extra works.
        val works = indexOf().findCharacterAppearances(0L, "Guest")
        assertEquals(listOf(100L, 200L), works.map { it.id })
    }

    @Test
    fun `the name fallback is case insensitive`() {
        assertEquals(listOf(200L), indexOf().findCharacterAppearances(0L, "host").map { it.id })
    }

    @Test
    fun `returns nothing for an empty catalogue`() {
        assertTrue(PornhwaDbIndex.EMPTY.findCharacterAppearances(1L).isEmpty())
    }
}
