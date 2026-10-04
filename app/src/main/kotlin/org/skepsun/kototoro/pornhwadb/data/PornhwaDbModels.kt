package org.skepsun.kototoro.pornhwadb.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * PornhwaDB catalogue model.
 *
 * Field names mirror the public export at `https://pornhwadb.com/api/dumps/latest/json`
 * (schemaVersion v3), which was verified against a live download. The REST API uses snake_case
 * for the same data (`chapter_start`), so the two shapes are kept apart deliberately: the export
 * is the primary input and needs no API key.
 */
@Serializable
internal data class PornhwaDbExport(
    @SerialName("schemaVersion") val schemaVersion: String? = null,
    @SerialName("pornhwa") val works: List<PornhwaDbWork> = emptyList(),
    @SerialName("tags") val tags: List<PornhwaDbTag> = emptyList(),
)

/**
 * The REST API wraps every payload in a success envelope, unlike the flat export.
 *
 * The inner [data] uses the same camelCase field names as the export, so both decode into
 * [PornhwaDbWork].
 */
@Serializable
internal data class PornhwaDbEnvelope(
    @SerialName("success") val success: Boolean = false,
    @SerialName("data") val data: PornhwaDbWork? = null,
)

/**
 * One work. [chapters] are *scene records*, not readable chapters: the catalogue carries a chapter
 * range plus its tags and characters, and no page images anywhere.
 */
@Serializable
internal data class PornhwaDbWork(
    @SerialName("id") val id: Long = 0,
    @SerialName("title") val title: String = "",
    @SerialName("slug") val slug: String = "",
    @SerialName("coverImage") val coverImage: String? = null,
    @SerialName("status") val status: String? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("authors") val authors: List<String> = emptyList(),
    @SerialName("artists") val artists: List<String> = emptyList(),
    @SerialName("alternativeTitles") val alternativeTitles: List<String> = emptyList(),
    @SerialName("releaseYear") val releaseYear: Int? = null,
    @SerialName("totalChapters") val totalChapters: Int = 0,
    @SerialName("viewCount") val viewCount: String? = null,
    @SerialName("genreTags") val genreTags: List<String> = emptyList(),
    @SerialName("characters") val characters: List<PornhwaDbCharacter> = emptyList(),
    @SerialName("chapters") val chapters: List<PornhwaDbChapterScene> = emptyList(),
    @SerialName("ratingAggregate") val ratingAggregate: PornhwaDbRating? = null,
)

/**
 * A catalogue tag, shared by the work-level `genreTags` and by per-chapter `tags`.
 *
 * [type] is `"genre"` or `"theme"` upstream. It is kept as a nullable string rather than an enum so
 * a future upstream value cannot break decoding.
 */
@Serializable
internal data class PornhwaDbTag(
    @SerialName("id") val id: Long = 0,
    @SerialName("name") val name: String = "",
    @SerialName("type") val type: String? = null,
)

@Serializable
internal data class PornhwaDbCharacter(
    @SerialName("id") val id: Long = 0,
    @SerialName("name") val name: String = "",
    @SerialName("image") val image: String? = null,
    @SerialName("role") val role: String? = null,
    // Present only on the work-level cast, which is where the site shows a character's bio.
    @SerialName("description") val description: String? = null,
    @SerialName("alternativeNames") val alternativeNames: List<String> = emptyList(),
    @SerialName("tags") val tags: List<String> = emptyList(),
)

/**
 * A chapter *range* entry, e.g. `chapterStart = 3, chapterEnd = 5` renders as "CH.3-5".
 *
 * [description] carries the free-text note shown above the tags ("Shorts scenes" on CH.31).
 */
@Serializable
internal data class PornhwaDbChapterScene(
    @SerialName("id") val id: Long = 0,
    @SerialName("pornhwaId") val pornhwaId: Long = 0,
    @SerialName("chapterStart") val chapterStart: Int = 0,
    /** Null when the entry covers a single chapter. */
    @SerialName("chapterEnd") val chapterEnd: Int? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("tags") val tags: List<String> = emptyList(),
    @SerialName("characters") val characters: List<PornhwaDbCharacter> = emptyList(),
)

@Serializable
internal data class PornhwaDbRating(
    @SerialName("averageRating") val averageRating: Float? = null,
    @SerialName("totalRatings") val totalRatings: Int = 0,
)
/**
 * Search response. The payload is split across three arrays and only [pornhwa] is used: a search
 * result identifies a work, and the full record is fetched separately when a work is bound.
 */
@Serializable
internal data class PornhwaDbSearchEnvelope(
    @SerialName("success") val success: Boolean = false,
    @SerialName("data") val data: PornhwaDbSearchData? = null,
)

@Serializable
internal data class PornhwaDbSearchData(
    @SerialName("pornhwa") val pornhwa: List<PornhwaDbWorkSummaryDto> = emptyList(),
)

/** One search hit. Deliberately shallow: it carries no chapters or characters. */
@Serializable
internal data class PornhwaDbWorkSummaryDto(
    @SerialName("id") val id: Long = 0,
    @SerialName("title") val title: String = "",
    @SerialName("slug") val slug: String = "",
    @SerialName("coverImage") val coverImage: String? = null,
    @SerialName("chapterCount") val chapterCount: Int = 0,
    @SerialName("authors") val authors: List<String> = emptyList(),
    @SerialName("artists") val artists: List<String> = emptyList(),
)
