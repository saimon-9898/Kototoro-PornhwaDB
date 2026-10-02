package org.skepsun.kototoro.pornhwadb.domain

import org.skepsun.kototoro.parsers.model.Content
import org.skepsun.kototoro.parsers.model.ContentChapter
import org.skepsun.kototoro.parsers.model.ContentTag
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbChapterMetadataCodec
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbWorkDetails
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Attaches PornhwaDB scene metadata to a manga's chapters.
 *
 * PornhwaDB is a catalogue, not a reader: it publishes no pages, so it can only decorate chapters a
 * real reading source already produced. The metadata rides in each chapter's existing opaque
 * `sourceData` slot, which Room already persists, so this needs no schema migration and no parser
 * change.
 *
 * Failure-tolerant by design: a null [work], a chapter with no number, or an entry the catalogue
 * does not describe all leave the chapter untouched, so a partially catalogued work stays usable.
 */
@Singleton
class PornhwaDbEnrichmentUseCase @Inject constructor() {

    /**
     * Returns [content] with its chapters decorated, or unchanged when [work] is null.
     *
     * Matching is by chapter number only, so the same ranges apply to every branch of a
     * multi-branch source (translations, alternate scans) without any per-branch bookkeeping.
     */
    fun enrich(content: Content, work: PornhwaDbWorkDetails?): Content {
        if (work == null) return content
        return content.copy(
            tags = content.tags.withPornhwaDbGenres(work),
            chapters = content.chapters?.let { chapters -> enrichChapters(chapters, work) },
        )
    }

    /**
     * Merges the catalogue's genres into the content's tags.
     *
     * The details screen already renders [Content.tags], so adding to that set is what puts the
     * genres on screen without a new UI block. Keys are namespaced so they cannot collide with the
     * reading source's own tags, and existing tags are kept: PornhwaDB adds to the list, it never
     * replaces what the source reported.
     */
    private fun Content.withPornhwaDbGenres(work: PornhwaDbWorkDetails): Set<ContentTag> {
        if (work.genres.isEmpty()) return tags
        val existingKeys = tags.mapTo(HashSet()) { it.key }
        val added = work.genres
            .asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .filter { genre -> tags.none { it.title.equals(genre, ignoreCase = true) } }
            .map { genre ->
                ContentTag(
                    title = genre,
                    key = "pornhwadb:genre:${genre.lowercase().replace(' ', '-')}",
                    source = source,
                )
            }
            .filter { it.key !in existingKeys }
            .toList()
        return if (added.isEmpty()) tags else tags + added
    }

    /** Decorates chapters, leaving [content] untouched when there is nothing to match on. */
    private fun enrichChapters(
        chapters: List<ContentChapter>,
        work: PornhwaDbWorkDetails,
    ): List<ContentChapter> {
        if (chapters.isEmpty()) return chapters
        // Chapter numbers are the join key; a list without them can never be matched.
        if (chapters.none { it.number > 0f }) return chapters
        return chapters.map { chapter ->
            PornhwaDbChapterMetadataCodec.attach(
                chapter,
                PornhwaDbChapterMetadataCodec.metadataFor(chapter, work),
            )
        }
    }
}