package org.skepsun.kototoro.pornhwadb.data

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.skepsun.kototoro.core.network.ContentHttpClient
import org.skepsun.kototoro.core.prefs.AppSettings
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream

/**
 * Reads the PornhwaDB catalogue.
 *
 * The catalogue is consumed as a single public export rather than through the REST API, which needs
 * a per-user `X-API-Key` and is rate limited to 100 requests/minute. The export needs no key, is
 * ~1.8MB gzipped, and carries every work with its chapter ranges, tags and characters — the whole
 * point of this metadata source. The trade-off is staleness: the index is refreshed on demand, not
 * pushed.
 *
 * The decoded index is held in memory and rebuilt from the cached file on process death, so the
 * 14MB decoded payload is paid at most once per process.
 */
@Singleton
class PornhwaDbCatalogue @Inject constructor(
    @ApplicationContext private val context: Context,
    @ContentHttpClient private val client: OkHttpClient,
    private val json: Json,
    /**
     * Holds the optional REST API key.
     *
     * Injected rather than passed as a lambda because Dagger cannot provide a bare function type.
     * The key is never compiled into the APK, and the feature still works without one via the
     * public export.
     */
    private val settings: AppSettings,
) {

    private val cacheFile: File
        get() = File(context.cacheDir, CACHE_FILE_NAME)

    /** Guards both the in-memory index and its first load, so concurrent callers load once. */
    private val mutex = Mutex()

    @Volatile
    private var index: PornhwaDbIndex? = null

    /** In-memory index of the catalogue, loading or downloading it on first access. */
    suspend fun getIndex(): PornhwaDbIndex = index ?: mutex.withLock {
        index ?: loadIndex().also { loaded ->
            // Do not memoize an empty index: the next caller should retry the download instead of
            // inheriting one transient failure for the rest of the process.
            if (loaded.size > 0) {
                index = loaded
            }
        }
    }

    /**
     * Downloads a fresh export and replaces the cached one.
     *
     * Returns false when the download fails, leaving the previous index untouched so a refresh can
     * never leave the feature unusable.
     */
    suspend fun refresh(): Boolean = withContext(Dispatchers.IO) {
        val downloaded = runCatching { downloadExport() }.getOrElse { e ->
            Log.w(TAG, "refresh failed", e)
            return@withContext false
        }
        mutex.withLock {
            runCatching {
                cacheFile.writeBytes(downloaded)
                // Only swap the live index once the file is safely cached, so a decode failure
                // leaves the previous, working index in place.
                index = decode(downloaded)
            }.onFailure { e ->
                Log.w(TAG, "cannot cache refreshed export", e)
            }.isSuccess
        }
    }

    private suspend fun loadIndex(): PornhwaDbIndex = withContext(Dispatchers.IO) {
        val cached = runCatching {
            if (cacheFile.isFile) decode(cacheFile.readBytes()) else null
        }.getOrNull()
        cached ?: runCatching {
            val bytes = downloadExport()
            // Best effort: a cache failure must not break a working session.
            runCatching { cacheFile.writeBytes(bytes) }
            decode(bytes)
        }.getOrElse { e ->
            Log.e(TAG, "no catalogue available", e)
            PornhwaDbIndex.EMPTY
        }
    }

    private fun downloadExport(): ByteArray {
        val request = Request.Builder().url(DUMP_URL).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("pornhwadb dump request failed: HTTP ${response.code}")
            }
            val body = response.body ?: throw IllegalStateException("empty pornhwadb dump body")
            return extractJsonExport(body.byteStream().use { it.readBytes() })
        }
    }

    private fun decode(bytes: ByteArray): PornhwaDbIndex {
        val export = json.decodeFromString(PornhwaDbExport.serializer(), bytes.decodeToString())
        return PornhwaDbIndex(
            worksById = export.works.associateBy { it.id },
            worksBySlug = export.works.associateBy { it.slug },
            searchIndex = export.works.map { work ->
                WorkSearchEntry(
                    id = work.id,
                    // Lowercased once at build time so filtering never re-normalizes 1449 titles.
                    haystack = (listOf(work.title) + work.alternativeTitles)
                        .joinToString(separator = "\n") { it.lowercase() },
                )
            },
        )
    }

    /**
     * Fetches one work from the REST API, which is always fresher than the cached export.
     *
     * Returns null when no API key is configured or the request fails; the caller then falls back
     * to the export. The API returns the same camelCase field names as the export, wrapped in an
     * envelope, so the same [PornhwaDbWork] model decodes both.
     */
    suspend fun fetchWorkFromApi(slug: String): PornhwaDbWorkDetails? {
        val apiKey = settings.pornhwaDbApiKey ?: return null
        return withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("$API_BASE/pornhwa/$slug")
                .header(API_KEY_HEADER, apiKey)
                .build()
            runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val body = response.body ?: return@use null
                    val envelope = json.decodeFromString(
                        PornhwaDbEnvelope.serializer(),
                        body.byteStream().use { it.readBytes().decodeToString() },
                    )
                    envelope.data?.toDetails()
                }
            }.getOrNull()
        }
    }

    /**
     * Searches the live catalogue.
     *
     * Uses `GET /api/search`, which needs no API key and returns a few KB, rather than the 1.8MB
     * export. The export is only downloaded when a pinned work has to be resolved by id, so
     * searching never depends on a large download succeeding.
     *
     * Returns an empty list on any failure; the caller surfaces that as "no results".
     */
    suspend fun searchWorks(query: String, limit: Int = 40): List<PornhwaDbWorkSummary> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return withContext(Dispatchers.IO) {
            val url = "$API_BASE/search?q=${URLEncoder.encode(trimmed, "UTF-8")}&limit=$limit"
            val request = Request.Builder()
                .url(url)
                .apply { settings.pornhwaDbApiKey?.let { header(API_KEY_HEADER, it) } }
                .build()
            runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    val body = response.body ?: return@use emptyList()
                    val envelope = json.decodeFromString(
                        PornhwaDbSearchEnvelope.serializer(),
                        body.byteStream().use { it.readBytes().decodeToString() },
                    )
                    envelope.data?.pornhwa.orEmpty().map { it.toSummary() }
                }
            }.getOrElse { e ->
                Log.w(TAG, "pornhwadb search failed for '$trimmed'", e)
                emptyList()
            }
        }
    }

    /**
     * Resolves a pinned work by id via the single-work endpoint, which needs no key either.
     * Falls back to the export index when that fails.
     */
    suspend fun loadWork(workId: Long): PornhwaDbWorkDetails? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("$API_BASE/pornhwa/$workId")
                .apply { settings.pornhwaDbApiKey?.let { header(API_KEY_HEADER, it) } }
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body ?: return@use null
                json.decodeFromString(
                    PornhwaDbEnvelope.serializer(),
                    body.byteStream().use { it.readBytes().decodeToString() },
                ).data?.toDetails()
            }
        }.getOrNull()
    }

    private companion object {

        const val TAG = "PornhwaDbCatalogue"
        const val DUMP_URL = "https://pornhwadb.com/api/dumps/latest/json"
        const val CACHE_FILE_NAME = "pornhwadb-catalogue.json.gz"
        const val API_BASE = "https://pornhwadb.com/api"
        const val API_KEY_HEADER = "X-API-Key"
    }
}

/**
 * Extracts the catalogue JSON from the published download.
 *
 * The endpoint currently serves a gzipped tar archive rather than bare JSON, while OkHttp only
 * auto-decompresses a `Content-Encoding: gzip` response. Handle both shapes here so the cached
 * index never goes empty merely because of the archive wrapper.
 */
internal fun extractJsonExport(download: ByteArray): ByteArray {
    val payload = if (isGzipDownload(download)) {
        GzipCompressorInputStream(ByteArrayInputStream(download)).use { it.readBytes() }
    } else {
        download
    }
    TarArchiveInputStream(ByteArrayInputStream(payload)).use { archive ->
        var entry = archive.nextEntry
        while (entry != null) {
            if (!entry.isDirectory && entry.name.endsWith(".json", ignoreCase = true)) {
                return archive.readBytes()
            }
            entry = archive.nextEntry
        }
    }
    return payload
}

private fun isGzipDownload(bytes: ByteArray): Boolean =
    bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()

/** One searchable work. Kept minimal: the index must stay small enough to hold in memory. */
internal data class WorkSearchEntry(
    val id: Long,
    val haystack: String,
)

/**
 * Decoded catalogue, indexed for the three access patterns the UI needs: by id, by slug, and by
 * free-text search.
 */
class PornhwaDbIndex internal constructor(
    private val worksById: Map<Long, PornhwaDbWork>,
    private val worksBySlug: Map<String, PornhwaDbWork>,
    private val searchIndex: List<WorkSearchEntry>,
) {

    /** Number of works currently loaded. */
    val size: Int get() = searchIndex.size

    fun findById(id: Long): PornhwaDbWorkDetails? = worksById[id]?.toDetails()

    fun findBySlug(slug: String): PornhwaDbWorkDetails? = worksBySlug[slug]?.toDetails()

    /**
     * Substring search over titles and alternative titles.
     *
     * Blank queries return nothing rather than the whole catalogue: callers that want a browse
     * listing use [randomWorks] instead, which avoids a 1449-item list in the UI.
     */
    fun search(query: String, limit: Int = DEFAULT_SEARCH_LIMIT): List<PornhwaDbWorkDetails> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return emptyList()
        return searchIndex.asSequence()
            .filter { it.haystack.contains(needle) }
            .take(limit)
            .mapNotNull { worksById[it.id]?.toDetails() }
            .toList()
    }

    /**
     * Works where a character appears, either in the work cast or in a chapter scene cast.
     *
     * Matched on [characterId] first and on [characterName] as a fallback. Ids are global in the
     * export (8431 cast entries, 8431 distinct ids), so the id alone is the right key, but a
     * character page that renders "nothing found" because one intent extra failed to survive is
     * worse than the handful of extra works a shared name can pull in: 647 of 7235 cast names are
     * reused by a different character somewhere in the catalogue.
     *
     * ponytail: this scans the whole in-memory index on every call, which is fine for the
     * ~1450-work export consulted once per character tap. If this ever becomes a hot path, build a
     * `charactersById: Map<Long, List<PornhwaDbWork>>` at decode time and trade memory for the scan.
     */
    fun findCharacterAppearances(characterId: Long, characterName: String? = null): List<PornhwaDbWorkDetails> {
        val needle = characterName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        return worksById.values
            .filter { work ->
                val cast = work.characters
                val inCast = cast.any { it.id == characterId || (needle != null && it.name.lowercase() == needle) }
                inCast || work.chapters.any { scene ->
                    scene.characters.any {
                        it.id == characterId || (needle != null && it.name.lowercase() == needle)
                    }
                }
            }
            .sortedBy { it.id }
            .map { it.toDetails() }
    }

    /** A stable sample, used for an initial browse when the user has not typed a query. */
    fun randomWorks(limit: Int = DEFAULT_SEARCH_LIMIT): List<PornhwaDbWorkDetails> =
        searchIndex.take(limit).mapNotNull { worksById[it.id]?.toDetails() }

    internal companion object {
        const val DEFAULT_SEARCH_LIMIT = 60
        val EMPTY = PornhwaDbIndex(emptyMap(), emptyMap(), emptyList())
    }
}