package org.skepsun.kototoro.download.ui.dialog

import androidx.collection.ArrayMap
import androidx.collection.ArraySet
import androidx.collection.MutableLongLongMap
import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.kanade.tachiyomi.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.skepsun.kototoro.R
import org.skepsun.kototoro.core.model.getPreferredBranch
import org.skepsun.kototoro.core.model.parcelable.ParcelableContent
import org.skepsun.kototoro.core.nav.AppRouter
import org.skepsun.kototoro.core.logs.PlaybackDiagFile
import org.skepsun.kototoro.core.network.ContentHttpClient
import org.skepsun.kototoro.core.parser.ContentDataRepository
import org.skepsun.kototoro.core.parser.ContentRepository
import org.skepsun.kototoro.core.prefs.AppSettings
import org.skepsun.kototoro.core.prefs.DownloadFormat
import org.skepsun.kototoro.core.ui.BaseViewModel
import org.skepsun.kototoro.core.util.ext.MutableEventFlow
import org.skepsun.kototoro.core.util.ext.call
import org.skepsun.kototoro.core.util.ext.printStackTraceDebug
import org.skepsun.kototoro.core.util.ext.require
import org.skepsun.kototoro.core.model.getContentType
import org.skepsun.kototoro.parsers.model.ContentType
import org.skepsun.kototoro.download.ui.worker.DownloadTask
import org.skepsun.kototoro.download.ui.worker.DownloadWorker
import org.skepsun.kototoro.download.ui.worker.ExecutionChapterRef
import org.skepsun.kototoro.history.data.HistoryRepository
import org.skepsun.kototoro.local.data.LocalMangaRepository
import org.skepsun.kototoro.local.data.LocalStorageManager
import org.skepsun.kototoro.parsers.model.Content
import org.skepsun.kototoro.parsers.util.mapToSet
import org.skepsun.kototoro.parsers.util.runCatchingCancellable
import org.skepsun.kototoro.parsers.util.sizeOrZero
import org.skepsun.kototoro.parsers.util.suspendlazy.suspendLazy
import org.skepsun.kototoro.settings.storage.DirectoryModel
import org.skepsun.kototoro.video.domain.VideoCandidate
import org.skepsun.kototoro.video.domain.resolveVideoCandidates
import org.skepsun.kototoro.video.player.PlaybackMediaKind
import java.net.URI
import java.util.Locale
import javax.inject.Inject

/** One downloadable file behind a video server, with the facts the picker can show. */
data class VideoFileOption(
    /** The candidate title, kept verbatim: the download worker matches on it. */
    val key: String,
    val label: String,
    val kind: String,
    val resolution: Int?,
    val durationMs: Long?,
    val sizeBytes: Long?,
    /** Fast / Normal / Slow, measured with a short throughput probe when possible. */
    val speedQuality: String? = null,
)

@HiltViewModel
class DownloadDialogViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val scheduler: DownloadWorker.Scheduler,
    private val localStorageManager: LocalStorageManager,
    private val localContentRepository: LocalMangaRepository,
    private val contentDataRepository: ContentDataRepository,
    private val mangaRepositoryFactory: ContentRepository.Factory,
    private val historyRepository: HistoryRepository,
    private val settings: AppSettings,
    @ContentHttpClient private val httpClient: OkHttpClient,
) : BaseViewModel() {

    private val initialManga = savedStateHandle.get<Array<ParcelableContent>>(AppRouter.KEY_MANGA)
        ?.map { it.manga }
        .orEmpty()
    private val initialMangaIds = savedStateHandle.get<LongArray>(AppRouter.KEY_ID)?.toList().orEmpty()

    var manga: List<Content> = emptyList()
        private set

    private val mangaDetails = suspendLazy {
        coroutineScope {
            manga.map { m ->
                async { m.getDetails() }
            }.awaitAll()
        }
    }
    val onScheduled = MutableEventFlow<Boolean>()
    val defaultFormat = MutableStateFlow<DownloadFormat?>(null)
    val availableDestinations = MutableStateFlow(listOf(defaultDestination()))
    val chaptersSelectOptions = MutableStateFlow(
        ChapterSelectOptions(
            wholeContent = ChaptersSelectMacro.WholeContent(0),
            wholeBranch = null,
            firstChapters = null,
            unreadChapters = null,
        ),
    )
    val isOptionsLoading = MutableStateFlow(true)
    val videoQualities = MutableStateFlow<List<String>?>(null)

    /** Every file the servers of the first chapter offer, with type, resolution and duration. */
    val videoFiles = MutableStateFlow<List<VideoFileOption>?>(null)
    val isVideoContent = MutableStateFlow(false)
    val isVideoQualitiesLoading = MutableStateFlow(false)

    private var isInitialized = false

    init {
        launchJob(Dispatchers.Default) {
            if (initialMangaIds.isEmpty()) return@launchJob
            val resolved = initialMangaIds.mapNotNull { id ->
                contentDataRepository.findDisplayContentById(id, withChapters = false)
                    ?: initialManga.firstOrNull { it.id == id }
            }
            if (resolved.isNotEmpty()) {
                initialize(resolved)
            }
        }
    }

    fun initialize(mangaList: List<Content>) {
        if (isInitialized || mangaList.isEmpty()) return
        isInitialized = true
        this.manga = mangaList

        launchJob(Dispatchers.Default) {
            defaultFormat.value = settings.preferredDownloadFormat
        }
        launchJob(Dispatchers.Default) {
            try {
                loadAvailableOptions()
            } finally {
                isOptionsLoading.value = false
            }
        }
        launchJob(Dispatchers.Default) {
            try {
                val firstManga = mangaDetails.get().firstOrNull()
                if (firstManga?.source?.getContentType() == ContentType.VIDEO) {
                    isVideoContent.value = true
                    isVideoQualitiesLoading.value = true
                    loadAvailableVideoQualities()
                }
            } catch (e: Exception) {
                e.printStackTraceDebug()
            } finally {
                isVideoQualitiesLoading.value = false
            }
        }
        loadAvailableDestinations()
    }

    fun confirm(
        startNow: Boolean,
        chaptersMacro: ChaptersSelectMacro,
        format: DownloadFormat?,
        destination: DirectoryModel?,
        allowMetered: Boolean,
        preferredQuality: String? = null,
        includeNovelImages: Boolean = settings.isDownloadNovelImagesEnabled,
    ) {
        launchLoadingJob(Dispatchers.Default) {
            val tasks = mangaDetails.get().map { m ->
                val chapters = checkNotNull(m.chapters) { "Content \"${m.title}\" cannot be loaded" }
                val selectedChapterIds = chaptersMacro.getChaptersIds(m.id, chapters)
                val selectedChapterRefs = selectedChapterIds
                    ?.mapNotNull { chapterId -> chapters.firstOrNull { it.id == chapterId }?.let(ExecutionChapterRef::fromChapter) }
                m to DownloadTask.createExecutionTask(
                    executionMangaId = m.id,
                    displayMangaId = m.id,
                    isPaused = !startNow,
                    isSilent = false,
                    executionChapterIds = selectedChapterIds?.toLongArray(),
                    executionChapterRefs = selectedChapterRefs,
                    destination = destination?.root?.uri,
                    format = format,
                    includeNovelImages = includeNovelImages,
                    allowMeteredNetwork = allowMetered,
                    preferredQuality = preferredQuality,
                )
            }
            scheduler.schedule(tasks)
            onScheduled.call(startNow)
        }
    }

    fun setSelectedBranch(branch: String?) {
        val snapshot = chaptersSelectOptions.value
        chaptersSelectOptions.value = snapshot.copy(
            wholeBranch = snapshot.wholeBranch?.copy(branch),
        )
    }

    fun setFirstChaptersCount(count: Int) {
        val snapshot = chaptersSelectOptions.value
        chaptersSelectOptions.value = snapshot.copy(
            firstChapters = snapshot.firstChapters?.copy(count),
        )
    }

    fun setUnreadChaptersCount(count: Int) {
        val snapshot = chaptersSelectOptions.value
        chaptersSelectOptions.value = snapshot.copy(
            unreadChapters = snapshot.unreadChapters?.copy(count),
        )
    }

    fun isDownloadNovelImagesEnabled(): Boolean = settings.isDownloadNovelImagesEnabled

    private fun defaultDestination() = DirectoryModel(
        title = null,
        titleRes = R.string.system_default,
        root = null,
        isRemovable = false,
        isChecked = true,
        isAvailable = true,
    )

    private suspend fun loadAvailableOptions() {
        val details = mangaDetails.get()
        var totalChapters = 0
        val branches = ArrayMap<String?, Int>()
        var maxChapters = 0
        var maxUnreadChapters = 0
        val preferredBranches = ArraySet<String?>(details.size)
        val currentChaptersIds = MutableLongLongMap(details.size)

        details.forEach { m ->
            val history = historyRepository.getOne(m)
            if (history != null) {
                val historyChapter = m.chapters?.firstOrNull { it.id == history.chapterId }
                if (historyChapter != null) {
                    currentChaptersIds[m.id] = historyChapter.id
                }
                val unreadChaptersCount = if (historyChapter != null) {
                    m.chapters?.dropWhile { it.id != historyChapter.id }.sizeOrZero()
                } else {
                    m.chapters.sizeOrZero()
                }
                maxUnreadChapters = maxOf(maxUnreadChapters, unreadChaptersCount)
            } else {
                maxUnreadChapters = maxOf(maxUnreadChapters, m.chapters.sizeOrZero())
            }
            maxChapters = maxOf(maxChapters, m.chapters.sizeOrZero())
            preferredBranches.add(m.getPreferredBranch(history))
            m.chapters?.forEach { c ->
                totalChapters++
                branches.increment(c.branch)
            }
        }
        val defaultBranch = preferredBranches.firstOrNull()
        chaptersSelectOptions.value = ChapterSelectOptions(
            wholeContent = ChaptersSelectMacro.WholeContent(totalChapters),
            wholeBranch = if (branches.size > 1) {
                ChaptersSelectMacro.WholeBranch(
                    branches = branches,
                    selectedBranch = defaultBranch,
                )
            } else {
                null
            },
            firstChapters = if (maxChapters > 0) {
                ChaptersSelectMacro.FirstChapters(
                    chaptersCount = minOf(5, maxChapters),
                    maxAvailableCount = maxChapters,
                    branch = defaultBranch,
                )
            } else {
                null
            },
            unreadChapters = if (currentChaptersIds.isNotEmpty()) {
                ChaptersSelectMacro.UnreadChapters(
                    chaptersCount = minOf(5, maxUnreadChapters),
                    maxAvailableCount = maxUnreadChapters,
                    currentChaptersIds = currentChaptersIds,
                )
            } else {
                null
            },
        )
    }

    private fun loadAvailableDestinations() = launchJob(Dispatchers.Default) {
        val defaultDir = manga.mapToSet {
            localContentRepository.getOutputDir(it, null)
        }.singleOrNull()

        val isVideo = manga.firstOrNull()?.source?.getContentType() == ContentType.VIDEO
        val isNovel = manga.firstOrNull()?.source?.getContentType() == ContentType.NOVEL

        val dirs = when {
            isVideo -> localStorageManager.getVideoWriteableRoots()
            isNovel -> localStorageManager.getNovelWriteableRoots()
            else -> localStorageManager.getWriteableRoots()
        }
        availableDestinations.value = buildList(dirs.size + 1) {
            if (defaultDir == null) {
                add(defaultDestination())
            } else if (defaultDir !in dirs) {
                add(
                    DirectoryModel(
                        title = localStorageManager.getDirectoryDisplayName(defaultDir, isFullPath = false),
                        titleRes = 0,
                        root = defaultDir,
                        isChecked = true,
                        isAvailable = true,
                        isRemovable = false,
                    ),
                )
            }
            dirs.mapTo(this) { dir ->
                DirectoryModel(
                    title = localStorageManager.getDirectoryDisplayName(dir, isFullPath = false),
                    titleRes = 0,
                    root = dir,
                    isChecked = dir == defaultDir,
                    isAvailable = true,
                    isRemovable = false,
                )
            }
        }
    }

    private suspend fun loadAvailableVideoQualities() {
        val firstManga = mangaDetails.get().firstOrNull() ?: return
        val firstChapter = firstManga.chapters?.firstOrNull() ?: return
        val repo = mangaRepositoryFactory.create(firstManga.source)

        runCatchingCancellable {
            val publishLock = Any()
            val streamed = mutableListOf<VideoFileOption>()
            val candidates = repo.resolveVideoCandidates(firstChapter) { candidate ->
                // Stream each server into the picker as soon as it resolves, instead of
                // waiting for every mirror (sequential in the provider) to finish.
                if (candidate.url.isNotBlank() && candidate.title.isNotBlank()) {
                    synchronized(publishLock) {
                        val basic = basicVideoFileOption(candidate)
                        if (streamed.none { it.key == basic.key } && streamed.size < MAX_DESCRIBED_FILES) {
                            streamed += basic
                            videoFiles.value = streamed.toList()
                            videoQualities.value = streamed.map { it.key }.distinct()
                        }
                    }
                }
            }
                .filter { it.url.isNotBlank() && it.title.isNotBlank() }
                .distinctBy { it.url }
            PlaybackDiagFile.log(
                "Download",
                "resolved ${candidates.size} files for chapter=${firstChapter.id} " +
                    candidates.joinToString { "${it.title.take(24)}|${it.mediaKind}|${it.resolution}" },
            )
            if (candidates.isEmpty()) return@runCatchingCancellable
            // Publish basics immediately from candidate data (no network), then enrich
            // size/duration/speed in parallel so the picker is usable right away instead
            // of staying on "Fetching video qualities..." behind sequential probes.
            val limited = candidates.take(MAX_DESCRIBED_FILES)
            val basics = limited.map { basicVideoFileOption(it) }
            videoFiles.value = basics
            videoQualities.value = basics.map { it.key }.distinct()
            coroutineScope {
                limited.mapIndexed { index, candidate ->
                    async {
                        val enriched = try {
                            withTimeoutOrNull(ENRICH_TIMEOUT_MS) { describe(candidate) }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        } ?: basics[index]
                        synchronized(publishLock) {
                            val current = videoFiles.value ?: basics
                            videoFiles.value = current.mapIndexed { i, option ->
                                if (i == index) enriched else option
                            }
                            videoQualities.value = videoFiles.value.orEmpty().map { it.key }.distinct()
                        }
                    }
                }.awaitAll()
            }
        }.onFailure {
            it.printStackTraceDebug()
            PlaybackDiagFile.logThrowable("Download", "file resolution failed", it)
        }
    }

    /** Label from candidate data only (no network): shown instantly, enriched later. */
    private fun basicVideoFileOption(candidate: VideoCandidate): VideoFileOption {
        val resolution = candidate.resolution
            ?: Regex("""(\d{3,4})p""").find(candidate.title)?.groupValues?.get(1)?.toIntOrNull()
        val kind = when (candidate.mediaKind) {
            PlaybackMediaKind.HLS -> "HLS"
            PlaybackMediaKind.DASH -> "DASH"
            PlaybackMediaKind.TORRENT -> "TORRENT"
            PlaybackMediaKind.PROGRESSIVE -> "MP4"
            else -> detectKind(candidate.url)
        }
        val label = buildString {
            append(candidate.title.trim().ifEmpty { kind })
            resolution?.let { append(" · ").append(it).append('p') }
            append(" · ").append(kind)
        }
        return VideoFileOption(
            key = candidate.title.trim(),
            label = label,
            kind = kind,
            resolution = resolution,
            durationMs = null,
            sizeBytes = null,
            speedQuality = null,
        )
    }

    private suspend fun describe(candidate: VideoCandidate): VideoFileOption {
        val resolution = candidate.resolution
            ?: Regex("""(\d{3,4})p""").find(candidate.title)?.groupValues?.get(1)?.toIntOrNull()
        val kind = when (candidate.mediaKind) {
            PlaybackMediaKind.HLS -> "HLS"
            PlaybackMediaKind.DASH -> "DASH"
            PlaybackMediaKind.TORRENT -> "TORRENT"
            PlaybackMediaKind.PROGRESSIVE -> "MP4"
            else -> detectKind(candidate.url)
        }
        val headers = candidate.headers.orEmpty()
        val durationMs = if (kind == "HLS") probeHls(candidate.url, headers) else null
        val sizeBytes = when (kind) {
            "MP4" -> probeSize(candidate.url, headers)
            "HLS" -> probeHlsSize(candidate.url, headers, durationMs)
            else -> probeSize(candidate.url, headers)
        }
        // Estimated size: MP4 is exact when Content-Length is present; HLS is an
        // estimate from BANDWIDTH x duration (or sampled segment); others best-effort.
        val speedQuality = probeSpeedQuality(candidate.url, kind, headers)
        val sizeIsEstimate = kind == "HLS" || kind != "MP4"
        val label = buildString {
            append(candidate.title.trim().ifEmpty { kind })
            resolution?.let { append(" · ").append(it).append('p') }
            append(" · ").append(kind)
            durationMs?.let { append(" · ").append(formatDuration(it)) }
            sizeBytes?.let {
                append(if (sizeIsEstimate) " · Est. " else " · ").append(formatSize(it))
            }
            speedQuality?.let { append(" · ").append(it) }
        }
        return VideoFileOption(
            key = candidate.title.trim(),
            label = label,
            kind = kind,
            resolution = resolution,
            durationMs = durationMs,
            sizeBytes = sizeBytes,
            speedQuality = speedQuality,
        )
    }

    private fun detectKind(url: String): String = when {
        url.contains(".m3u8", ignoreCase = true) || url.contains(".txt", ignoreCase = true) -> "HLS"
        url.contains(".mpd", ignoreCase = true) -> "DASH"
        url.contains(".mp4", ignoreCase = true) ||
            url.contains(".mkv", ignoreCase = true) ||
            url.contains(".webm", ignoreCase = true) -> "MP4"
        else -> "FILE"
    }

    private suspend fun httpText(url: String, headers: Map<String, String>): String? = withTimeoutOrNull(HTTP_TIMEOUT_MS) {
        runCatching {
            val request = Request.Builder().url(url).apply {
                headers.forEach { (name, value) -> header(name, value) }
            }.get().build()
            httpClient.newCall(request).await().use { response ->
                if (!response.isSuccessful) return@runCatching null
                response.body.string()
            }
        }.getOrNull()
    }

    /**
     * Length of an HLS stream: the sum of its segment durations, following the first variant when
     * the URL is a master playlist. Null when the playlist cannot be read.
     */
    private suspend fun probeHls(url: String, headers: Map<String, String>): Long? {
        var playlist = httpText(url, headers) ?: return null
        if (playlist.contains("#EXT-X-STREAM-INF")) {
            val variant = playlist.lineSequence()
                .dropWhile { !it.startsWith("#EXT-X-STREAM-INF") }
                .firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                ?.trim()
                ?: return null
            val variantUrl = runCatching { URI(url).resolve(variant).toString() }.getOrNull() ?: return null
            playlist = httpText(variantUrl, headers) ?: return null
        }
        val durations = Regex("""#EXTINF:\s*([0-9.]+)""")
            .findAll(playlist)
            .mapNotNull { it.groupValues[1].toDoubleOrNull() }
            .toList()
        if (durations.isEmpty()) return null
        return (durations.sum() * 1000).toLong()
    }

    /**
     * Estimated total size for an HLS stream: BANDWIDTH (or AVERAGE-BANDWIDTH) x
     * total duration when a master playlist advertises it; otherwise sample the
     * first segment's Content-Length and scale by segment count.
     */
    private suspend fun probeHlsSize(url: String, headers: Map<String, String>, durationMs: Long?): Long? = runCatching {
        var playlist = httpText(url, headers) ?: return null
        if (durationMs == null || durationMs <= 0L) return null
        val durationSec = durationMs / 1000.0
        if (playlist.contains("#EXT-X-STREAM-INF")) {
            val streamInf = playlist.lineSequence().firstOrNull { it.startsWith("#EXT-X-STREAM-INF") }.orEmpty()
            val bandwidth = Regex("""AVERAGE-BANDWIDTH=(\d+)""").find(streamInf)?.groupValues?.get(1)?.toLongOrNull()
                ?: Regex("""BANDWIDTH=(\d+)""").find(streamInf)?.groupValues?.get(1)?.toLongOrNull()
            if (bandwidth != null && bandwidth > 0L) {
                return (durationSec * bandwidth / 8.0).toLong()
            }
            val variant = playlist.lineSequence()
                .dropWhile { !it.startsWith("#EXT-X-STREAM-INF") }
                .firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                ?.trim() ?: return null
            val variantUrl = runCatching { URI(url).resolve(variant).toString() }.getOrNull() ?: return null
            playlist = httpText(variantUrl, headers) ?: return null
        }
        // Sample first segment size x segment count (uniform segments assumption).
        val segmentUrls = hlsSegmentUrls(url, playlist)
        if (segmentUrls.isEmpty()) return null
        val firstLen = probeSize(segmentUrls.first(), headers) ?: return null
        return firstLen * segmentUrls.size
    }.getOrNull()

    /** Resolve segment URLs from an (already-fetched) media playlist. */
    private fun hlsSegmentUrls(baseUrl: String, playlist: String): List<String> {
        val out = mutableListOf<String>()
        val lines = playlist.lineSequence().map { it.trim() }.toList()
        for (i in lines.indices) {
            val line = lines[i]
            if (line.isEmpty() || line.startsWith("#")) continue
            if (!lines.take(i).any { it.startsWith("#EXTINF") }) continue
            runCatching { URI(baseUrl).resolve(line).toString() }.getOrNull()?.let { out.add(it) }
        }
        return out.ifEmpty {
            lines.filter { it.endsWith(".ts") || it.endsWith(".aac") || it.endsWith(".mp4") || it.contains(".ts?") }
                .mapNotNull { runCatching { URI(baseUrl).resolve(it).toString() }.getOrNull() }
        }
    }

    /** First media segment URL from a (possibly master) HLS playlist. */
    private suspend fun firstHlsSegmentUrl(url: String, headers: Map<String, String>): String? {
        var playlist = httpText(url, headers) ?: return null
        var baseUrl = url
        if (playlist.contains("#EXT-X-STREAM-INF")) {
            val variant = playlist.lineSequence()
                .dropWhile { !it.startsWith("#EXT-X-STREAM-INF") }
                .firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                ?.trim() ?: return null
            val variantUrl = runCatching { URI(url).resolve(variant).toString() }.getOrNull() ?: return null
            playlist = httpText(variantUrl, headers) ?: return null
            baseUrl = variantUrl
        }
        val lines = playlist.lineSequence().map { it.trim() }.toList()
        for (i in lines.indices) {
            val line = lines[i]
            if (line.isEmpty() || line.startsWith("#")) continue
            if (lines.take(i).any { it.startsWith("#EXTINF") }) {
                return runCatching { URI(baseUrl).resolve(line).toString() }.getOrNull()
            }
        }
        return null
    }

    /** Fast / Normal / Slow from a short bounded throughput probe. */
    private suspend fun probeSpeedQuality(url: String, kind: String, headers: Map<String, String>): String? {
        val probeUrl = if (kind == "HLS") firstHlsSegmentUrl(url, headers) ?: return null else url
        val bytesPerSecond = probeThroughput(probeUrl, headers) ?: return null
        return when {
            bytesPerSecond >= SPEED_FAST_BPS -> "Fast"
            bytesPerSecond < SPEED_SLOW_BPS -> "Slow"
            else -> "Normal"
        }
    }

    /** Measure approximate throughput reading up to PROBE_BYTES with a Range request. */
    private suspend fun probeThroughput(url: String, headers: Map<String, String>): Long? {
        val request = Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
            header("Range", "bytes=0-${PROBE_BYTES - 1}")
        }.get().build()
        val startedNs = System.nanoTime()
        var readTotal = 0L
        var badResponse = false
        try {
            withTimeout(PROBE_TIMEOUT_MS) {
                httpClient.newCall(request).await().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        badResponse = true
                    } else {
                        val body = response.body
                        val buf = okio.Buffer()
                        val source = body.source()
                        while (readTotal < PROBE_BYTES) {
                            val n = source.read(buf, PROBE_BYTES - readTotal)
                            if (n == -1L) break
                            buf.clear()
                            readTotal += n
                        }
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            // Slow server: classify from bytes read so far instead of hanging.
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        if (badResponse) return null
        val elapsedNs = (System.nanoTime() - startedNs).coerceAtLeast(1L)
        return if (readTotal <= 0L) null else readTotal * 1_000_000_000L / elapsedNs
    }

    /** Total size from a HEAD request; null when the server does not report it. */
    private suspend fun probeSize(url: String, headers: Map<String, String>): Long? = withTimeoutOrNull(HTTP_TIMEOUT_MS) {
        runCatching {
            val request = Request.Builder().url(url).apply {
                headers.forEach { (name, value) -> header(name, value) }
            }.head().build()
            httpClient.newCall(request).await().use { response ->
                response.header("Content-Length")?.toLongOrNull()
            }
        }.getOrNull()
    }

    private fun formatDuration(ms: Long): String {
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    private fun formatSize(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024) {
            String.format(Locale.US, "%.1f GB", mb / 1024)
        } else {
            String.format(Locale.US, "%.0f MB", mb)
        }
    }

    private suspend fun Content.getDetails(): Content = runCatchingCancellable {
        mangaRepositoryFactory.create(source).getDetails(this)
    }.onFailure { e ->
        e.printStackTraceDebug()
    }.getOrDefault(this)

    private fun <T> MutableMap<T, Int>.increment(key: T) {
        put(key, getOrDefault(key, 0) + 1)
    }

    private companion object {
        const val MAX_DESCRIBED_FILES = 12
        const val PROBE_BYTES = 256 * 1024L
        const val HTTP_TIMEOUT_MS = 5_000L
        const val PROBE_TIMEOUT_MS = 3_000L
        const val ENRICH_TIMEOUT_MS = 9_000L
        const val SPEED_FAST_BPS = 1_500_000L   // ~1.5 MB/s
        const val SPEED_SLOW_BPS = 400_000L     // ~400 KB/s
    }
}
