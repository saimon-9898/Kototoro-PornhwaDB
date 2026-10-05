package org.skepsun.kototoro.pornhwadb.domain

import org.skepsun.kototoro.parsers.model.Content
import org.skepsun.kototoro.parsers.model.ContentChapter
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbChapterInfo
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbWorkDetails

/**
 * Maps a catalogue work's chapter ranges onto the reading source's chapters.
 *
 * Only the work the character page was opened from is eligible: other appearances may describe
 * works the app has never seen through a reading source, and a chapter number from one work must
 * never be treated as a chapter number from another. Callers get scene id to chapter id pairs,
 * with no match represented by absence rather than a guessed chapter.
 */
internal fun PornhwaDbWorkDetails.readableSceneChapters(
    manga: Content?,
    branch: String?,
    sourceWorkId: Long,
): Map<Long, Long> {
    if (manga == null || id != sourceWorkId) {
        return emptyMap()
    }
    val sourceChapters = manga.chapters.orEmpty()
    return chapters.mapNotNull { scene ->
        scene.findReadableChapter(sourceChapters, branch)?.let { chapter -> scene.id to chapter.id }
    }.toMap()
}

internal fun PornhwaDbChapterInfo.findReadableChapter(
    chapters: List<ContentChapter>,
    branch: String?,
): ContentChapter? {
    val candidates = if (branch == null) {
        chapters
    } else {
        chapters.filter { it.branch == branch }
    }
    return candidates
        .filter { matches(it.number) }
        .minWithOrNull(compareBy({ it.number }, { it.id }))
}
