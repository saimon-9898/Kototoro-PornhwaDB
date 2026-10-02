package org.skepsun.kototoro.pornhwadb.domain

import org.skepsun.kototoro.parsers.model.Content
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbCatalogue
import org.skepsun.kototoro.pornhwadb.data.PornhwaDbWorkDetails
import org.skepsun.kototoro.parsers.util.runCatchingCancellable
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds the PornhwaDB work that describes [content].
 *
 * Resolution is by title, because PornhwaDB and the reading sources are independent catalogues with
 * their own ids. A manga's `sourceData` may carry an explicit PornhwaDB id when the user picked one,
 * which short-circuits the search; otherwise the title is matched.
 *
 * Returns null rather than throwing. A metadata source that cannot be reached must degrade the
 * details screen to "no extra metadata", never break it.
 */
@Singleton
class PornhwaDbWorkResolver @Inject constructor(
    private val catalogue: PornhwaDbCatalogue,
) {

    /** Resolves the work for [content], or null when nothing matches or the catalogue is empty. */
    suspend fun resolve(content: Content, pinnedWorkId: Long? = null): PornhwaDbWorkDetails? =
        resolveSelected(pinnedWorkId) ?: resolveByTitle(content)

    /**
     * The work the user pinned for a manga, given the catalogue id they chose.
     *
     * [pinnedWorkId] comes from the manga's `metadataSourceKind`/`metadataSourceRemoteId` columns,
     * which is where the picker persists it. It used to be read out of `manga.sourceData` instead,
     * but that column belongs to the Cloudstream and TVBox metadata payloads, so the pin was never
     * actually found there and every lookup silently fell through to the title match.
     *
     * Returns null when nothing is pinned, which is the signal for the caller to fall back to a
     * title match.
     */
    suspend fun resolveSelected(pinnedWorkId: Long?): PornhwaDbWorkDetails? {
        if (pinnedWorkId == null) return null
        if (catalogue.getIndex().size == 0) return null
        // The export first: it is already decoded and holds chapters. The single-work endpoint is
        // the fallback, so a work added since the export was cached still resolves.
        return pinnedWorkId.runCatchingCancellable { catalogue.getIndex().findById(pinnedWorkId) }
            .getOrNull()
            ?: pinnedWorkId.runCatchingCancellable { catalogue.loadWork(pinnedWorkId) }.getOrNull()
    }

    /** Title-based lookup, used only when the user has not pinned a work. */
    suspend fun resolveByTitle(content: Content): PornhwaDbWorkDetails? {
        if (catalogue.getIndex().size == 0) return null
        return findByTitle(content.title)
    }

    /**
     * Title lookup that tolerates the decoration reading sources add.
     *
     * "The Villainess Is a Marionette" must match a catalogue entry published as
     * "Villainess Is a Marionette", so the comparison drops a leading article and ignores case.
     */
    suspend fun findByTitle(title: String): PornhwaDbWorkDetails? {
        val needle = title.normalize()
        if (needle.isEmpty()) return null
        val exact = needle.runCatchingCancellable { catalogue.getIndex().search(this, limit = 1) }.getOrNull()
        if (exact != null && exact.isNotEmpty() && exact.first().title.normalize() == needle) {
            return exact.first()
        }
        val relaxed = needle.runCatchingCancellable { catalogue.getIndex().search(this, limit = 8) }.getOrNull()
        return relaxed?.firstOrNull { it.title.normalize() == needle }
    }

    /** Normalizes a title for matching: case, leading article and punctuation are all noise. */
    private fun String.normalize(): String = trim()
        .lowercase()
        .removePrefix("the ")
        .filter { it.isLetterOrDigit() || it == ' ' }
        .split(' ')
        .filter { it.isNotEmpty() }
        .joinToString(separator = " ")
}