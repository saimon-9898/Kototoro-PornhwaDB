package org.skepsun.kototoro.pornhwadb.data

import kotlinx.serialization.Serializable

/**
 * A work as it appears in search results.
 *
 * Deliberately shallow: a search hit carries no chapters or characters, so the picker stays fast
 * and the full record is only fetched when a work is actually bound.
 */
data class PornhwaDbWorkSummary(
    val id: Long,
    val slug: String,
    val title: String,
    val coverUrl: String?,
    val chapterCount: Int,
    val authors: List<String>,
    val artists: List<String>,
)

/**
 * A PornhwaDB work as the app consumes it: normalized, no transport shape leaking.
 */
data class PornhwaDbWorkDetails(
    val id: Long,
    val slug: String,
    val title: String,
    val coverUrl: String?,
    val description: String?,
    val authors: List<String>,
    val artists: List<String>,
    val alternativeTitles: List<String>,
    val genres: List<String>,
    val characters: List<PornhwaDbCharacterRef>,
    val chapters: List<PornhwaDbChapterInfo>,
    val totalChapters: Int,
)

/** A character reference. [imageUrl] is the portrait shown in the details screen. */
@Serializable
data class PornhwaDbCharacterRef(
    val id: Long,
    val name: String,
    val imageUrl: String?,
    val role: String?,
    /** Short bio from the catalogue, e.g. "Son of a renowned movie director." */
    val description: String? = null,
    /** Native/alternative spellings, e.g. "박문수". */
    val alternativeNames: List<String> = emptyList(),
    /** Appearance tags, e.g. "Short Hair", "Pink Hair". */
    val tags: List<String> = emptyList(),
)

/**
 * Metadata attached to a chapter range, e.g. `CH.3-5` or a single `CH.31`.
 *
 * The catalogue publishes ranges rather than single chapters, so [matches] accepts any chapter
 * number inside the range. This is what lets an episode from an unrelated reading source be
 * decorated with the right tags.
 */
data class PornhwaDbChapterInfo(
    val id: Long,
    val chapterStart: Int,
    val chapterEnd: Int?,
    val description: String?,
    val tags: List<String>,
    val characters: List<PornhwaDbCharacterRef>,
) {
    /** True when [chapterNumber] falls inside this entry's range. */
    fun matches(chapterNumber: Float): Boolean {
        if (chapterNumber <= 0f) return false
        val end = chapterEnd ?: chapterStart
        // Compare on a closed integer range: a reading source publishing "3" must match "CH.3-5",
        // and a decimal like 3.5 must match the same range. Rounding down keeps 3.5 inside 3..5.
        val number = chapterNumber.toInt()
        return number in chapterStart..end
    }

    /** Label matching the site's own display, e.g. "CH.3-5" / "CH.31". */
    val rangeLabel: String
        get() = if (chapterEnd != null && chapterEnd != chapterStart) {
            "CH.$chapterStart-$chapterEnd"
        } else {
            "CH.$chapterStart"
        }
}

/**
 * Finds the catalogue entry covering [chapterNumber].
 *
 * Ranges in the export are ordered and non-overlapping, so a linear scan over the already sorted
 * list is enough; a binary search would be premature for the handful of entries a work has.
 */
fun List<PornhwaDbChapterInfo>.findForChapter(chapterNumber: Float): PornhwaDbChapterInfo? =
    firstOrNull { it.matches(chapterNumber) }

/** Converts the transport shape into the app-facing one. */
internal fun PornhwaDbWork.toDetails(): PornhwaDbWorkDetails = PornhwaDbWorkDetails(
    id = id,
    slug = slug,
    title = title,
    coverUrl = coverImage,
    description = description?.takeIf { it.isNotBlank() },
    authors = authors,
    artists = artists,
    alternativeTitles = alternativeTitles,
    genres = genreTags,
    characters = characters.map { it.toRef() },
    // Ascending by range start so `findForChapter` sees them in reading order.
    chapters = chapters
        .sortedBy { it.chapterStart }
        .map { it.toInfo() },
    totalChapters = totalChapters,
)

private fun PornhwaDbCharacter.toRef() = PornhwaDbCharacterRef(
    id = id,
    name = name,
    imageUrl = image?.takeIf { it.isNotBlank() },
    role = role?.takeIf { it.isNotBlank() },
    description = description?.takeIf { it.isNotBlank() },
    alternativeNames = alternativeNames,
    tags = tags,
)

private fun PornhwaDbChapterScene.toInfo() = PornhwaDbChapterInfo(
    id = id,
    chapterStart = chapterStart,
    chapterEnd = chapterEnd,
    description = description?.takeIf { it.isNotBlank() },
    tags = tags,
    characters = characters.map { it.toRef() },
)
/** Converts a shallow search hit into the app-facing summary. */
internal fun PornhwaDbWorkSummaryDto.toSummary() = PornhwaDbWorkSummary(
    id = id,
    slug = slug,
    title = title,
    coverUrl = coverImage?.takeIf { it.isNotBlank() },
    chapterCount = chapterCount,
    authors = authors,
    artists = artists,
)
