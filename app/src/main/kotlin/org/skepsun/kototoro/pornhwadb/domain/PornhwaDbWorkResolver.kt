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
    suspend fun resolve(content: Content): PornhwaDbWorkDetails? = resolveSelected(content) ?: resolveByTitle(content)

    /**
     * The work the user pinned for [content], via its explicit metadata id.
     *
     * Returns null when nothing is pinned, which is the signal for the caller to fall back to a
     * title match.
     */
    suspend fun resolveSelected(content: Content): PornhwaDbWorkDetails? {
        if (catalogue.getIndex().size == 0) return null
        val id = content.sourceData?.let { explicitId(it) } ?: return null
        return id.runCatchingCancellable { catalogue.getIndex().findById(id) }.getOrNull()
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

    /** Reads an explicit PornhwaDB work id out of a manga's opaque metadata slot. */
    private fun explicitId(sourceData: String): Long? =
        sourceData.trim().runCatchingCancellable { toLong() }.getOrNull()?.takeIf { it > 0 }

    private fun String.normalize(): String = trim()
        .lowercase()
        .removePrefix("the ")
        .filter { it.isLetterOrDigit() || it == ' ' }
        .split(' ')
        .filter { it.isNotEmpty() }
        .joinToString(separator = " ")
}