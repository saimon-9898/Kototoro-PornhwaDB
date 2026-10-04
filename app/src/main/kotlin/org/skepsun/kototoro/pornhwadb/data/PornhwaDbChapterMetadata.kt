package org.skepsun.kototoro.pornhwadb.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.skepsun.kototoro.parsers.model.ContentChapter

/**
 * Per-chapter metadata attached to a chapter row, decoded from [ContentChapter.sourceData].
 *
 * This is what the episode list renders underneath each chapter title.
 */
@Serializable
data class PornhwaDbChapterMetadata(
    /** Site label for the matched range, e.g. "CH.3-5". */
    val rangeLabel: String,
    /** Free-text note above the tags, e.g. "Shorts scenes". */
    val description: String? = null,
    val tags: List<String> = emptyList(),
    val characters: List<PornhwaDbCharacterRef> = emptyList(),
) {
    /** True when there is nothing to show, so the UI can skip the extra lines entirely. */
    val isEmpty: Boolean
        get() = description.isNullOrBlank() && tags.isEmpty() && characters.isEmpty()
}

/**
 * Encodes and decodes [PornhwaDbChapterMetadata] into [ContentChapter.sourceData].
 *
 * The payload rides in the chapter's existing opaque metadata slot rather than in new columns, so
 * this needs no Room migration and no change to any parser. It is deliberately absent when the
 * reading source already wrote something there: PornhwaDB is an extra layer, not an override.
 */
object PornhwaDbChapterMetadataCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(metadata: PornhwaDbChapterMetadata): String = json.encodeToString(metadata)

    /** Returns null when there is no PornhwaDB payload or it cannot be read. */
    fun decode(sourceData: String?): PornhwaDbChapterMetadata? {
        if (sourceData.isNullOrBlank()) return null
        return runCatching { json.decodeFromString<PornhwaDbChapterMetadata>(sourceData) }.getOrNull()
    }

    /**
     * Returns [chapter] with PornhwaDB metadata attached, or unchanged when there is nothing to
     * attach. An existing [ContentChapter.sourceData] that decodes as our own payload is replaced:
     * re-resolving after a corrected pin must refresh stale ranges, not keep them forever. Anything
     * else in that slot belongs to the reading source's runtime (Cloudstream, TVBox) and is left
     * alone, since its shape is opaque to us; PornhwaDB decorates, it never clobbers.
     */
    fun attach(chapter: ContentChapter, metadata: PornhwaDbChapterMetadata?): ContentChapter {
        if (metadata == null || metadata.isEmpty) return chapter
        if (!chapter.sourceData.isNullOrBlank() && decode(chapter.sourceData) == null) return chapter
        val encoded = encode(metadata)
        if (chapter.sourceData == encoded) return chapter
        return chapter.copy(sourceData = encoded)
    }

    /**
     * Matches every chapter against the catalogue and attaches what it finds.
     *
     * A reading source publishes one chapter per episode while PornhwaDB publishes ranges, so a
     * source chapter numbered 4 is decorated by the "CH.3-5" entry. Chapters the catalogue does not
     * describe are returned untouched, which keeps a partially-catalogued work usable.
     */
    fun attachAll(
        chapters: List<ContentChapter>,
        work: PornhwaDbWorkDetails,
    ): List<ContentChapter> = chapters.map { chapter ->
        attach(chapter, metadataFor(chapter, work))
    }

    /** The metadata for one chapter, or null when the catalogue has no entry covering it. */
    fun metadataFor(
        chapter: ContentChapter,
        work: PornhwaDbWorkDetails,
    ): PornhwaDbChapterMetadata? {
        val info = work.chapters.findForChapter(chapter.number) ?: return null
        return PornhwaDbChapterMetadata(
            rangeLabel = info.rangeLabel,
            description = info.description,
            tags = info.tags,
            characters = info.characters,
        )
    }
}