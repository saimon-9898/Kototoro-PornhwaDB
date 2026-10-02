package org.skepsun.kototoro.pornhwadb.domain

import org.skepsun.kototoro.parsers.model.Content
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
        val chapters = content.chapters ?: return content
        if (chapters.isEmpty()) return content
        // Chapter numbers are the join key; a list without them can never be matched.
        if (chapters.none { it.number > 0f }) return content
        val decorated = chapters.map { chapter ->
            PornhwaDbChapterMetadataCodec.attach(
                chapter,
                PornhwaDbChapterMetadataCodec.metadataFor(chapter, work),
            )
        }
        return content.copy(chapters = decorated)
    }
}