package org.skepsun.kototoro.download.ui.dialog

import androidx.collection.ArrayMap
import androidx.collection.ArraySet
import androidx.collection.MutableLongLongMap
import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.kanade.tachiyomi.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
            val candidates = repo.resolveVideoCandidates(firstChapter)
                .filter { it.url.isNotBlank() && it.title.isNotBlank() }
                .distinctBy { it.url }
            PlaybackDiagFile.log(
                "Download",
                "resolved ${candidates.size} files for chapter=${firstChapter.id} " +
                    candidates.joinToString { "${it.title.take(24)}|${it.mediaKind}|${it.resolution}" },
            )
            if (candidates.isEmpty()) return@runCatchingCancellable
            // Describing a file costs a request, so only the first few are probed.
            val described = candidates.take(MAX_DESCRIBED_FILES).map { describe(it) }
            videoFiles.value = described
            videoQualities.value = described.map { it.key }.distinct()
        }.onFailure {
            it.printStackTraceDebug()
            PlaybackDiagFile.logThrowable("Download", "file resolution failed", it)
        }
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
        val sizeBytes = if (kind == "MP4") probeSize(candidate.url, headers) else null
        val label = buildString {
            append(candidate.title.trim().ifEmpty { kind })
            resolution?.let { append(" · ").append(it).append('p') }
            append(" · ").append(kind)
            durationMs?.let { append(" · ").append(formatDuration(it)) }
            sizeBytes?.let { append(" · ").append(formatSize(it)) }
        }
        return VideoFileOption(
            key = candidate.title.trim(),
            label = label,
            kind = kind,
            resolution = resolution,
            durationMs = durationMs,
            sizeBytes = sizeBytes,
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

    private suspend fun httpText(url: String, headers: Map<String, String>): String? = runCatching {
        val request = Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
        }.get().build()
        httpClient.newCall(request).await().use { response ->
            if (!response.isSuccessful) return null
            response.body.string()
        }
    }.getOrNull()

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

    /** Total size from a HEAD request; null when the server does not report it. */
    private suspend fun probeSize(url: String, headers: Map<String, String>): Long? = runCatching {
        val request = Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
        }.head().build()
        httpClient.newCall(request).await().use { response ->
            response.header("Content-Length")?.toLongOrNull()
        }
    }.getOrNull()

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
    }
}
