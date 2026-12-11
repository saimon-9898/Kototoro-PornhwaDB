package org.skepsun.kototoro.download.ui.list

import android.content.Context
import android.graphics.Color
import android.text.format.DateUtils
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.work.WorkInfo
import kotlinx.coroutines.flow.StateFlow
import org.skepsun.kototoro.core.util.ext.getThemeColor
import org.skepsun.kototoro.download.ui.list.chapters.DownloadChapter
import org.skepsun.kototoro.download.ui.worker.DownloadTaskKind
import org.skepsun.kototoro.list.ui.ListModelDiffCallback
import org.skepsun.kototoro.list.ui.model.ListModel
import org.skepsun.kototoro.parsers.model.Content
import java.time.Instant
import java.util.UUID
import androidx.appcompat.R as appcompatR

private const val SPEED_FAST_BPS = 1_500_000L
private const val SPEED_SLOW_BPS = 400_000L

data class DownloadItemModel(
    val id: UUID,
    val workState: WorkInfo.State,
    val isIndeterminate: Boolean,
    val isPaused: Boolean,
    val taskKind: DownloadTaskKind,
    val executionManga: Content?,
    val displayManga: Content?,
    val error: String?,
    val max: Int,
    val progress: Int,
    val eta: Long,
    val speedBytesPerSecond: Long = 0L,
    val isStuck: Boolean,
    val timestamp: Instant,
    val chaptersDownloaded: Int,
    val isPartial: Boolean = false,
    val isExpanded: Boolean,
    val chapters: StateFlow<List<DownloadChapter>?>,
) : ListModel, Comparable<DownloadItemModel> {

    val percent: Float
        get() = if (max > 0) progress / max.toFloat() else 0f

    val hasEta: Boolean
        get() = workState == WorkInfo.State.RUNNING && !isPaused && eta > 0L

    val canPause: Boolean
        get() = workState == WorkInfo.State.RUNNING && !isPaused && error == null

    val canResume: Boolean
        get() = (workState == WorkInfo.State.RUNNING && isPaused) || workState == WorkInfo.State.FAILED

    val hasSpeed: Boolean
        get() = workState == WorkInfo.State.RUNNING && !isPaused && speedBytesPerSecond > 0L

    /** Remaining seconds from ETA absolute timestamp; null when unknown. */
    fun getEtaRemainingSeconds(): Long? {
        if (!hasEta) return null
        val remainingMs = eta - System.currentTimeMillis()
        return if (remainingMs > 0L) remainingMs / 1000L else 0L
    }

    fun getEtaString(): CharSequence? = if (hasEta) {
        DateUtils.getRelativeTimeSpanString(
            eta,
            System.currentTimeMillis(),
            DateUtils.SECOND_IN_MILLIS,
        )
    } else {
        null
    }

    /** e.g. "1.2 MB/s". */
    fun formatSpeed(): String? = if (hasSpeed) {
        val kb = speedBytesPerSecond / 1024.0
        if (kb >= 1024) {
            String.format(java.util.Locale.US, "%.1f MB/s", kb / 1024)
        } else {
            String.format(java.util.Locale.US, "%.0f KB/s", kb)
        }
    } else null

    /** Fast / Normal / Slow from measured live speed. */
    fun speedQuality(): String? = when {
        !hasSpeed -> null
        speedBytesPerSecond >= SPEED_FAST_BPS -> "Fast"
        speedBytesPerSecond < SPEED_SLOW_BPS -> "Slow"
        else -> "Normal"
    }

    /** Clean ETA rendering "ETA 1m 20s" when known, else relative string. */
    fun formatEta(): String? {
        val remainingSec = getEtaRemainingSeconds() ?: return getEtaString()?.toString()
        val h = remainingSec / 3600
        val m = (remainingSec % 3600) / 60
        val sec = remainingSec % 60
        val body = when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m ${sec}s"
            else -> "${sec}s"
        }
        return "ETA $body"
    }

    fun getErrorMessage(context: Context): CharSequence? = if (error != null) {
        buildSpannedString {
            bold {
                color(context.getThemeColor(appcompatR.attr.colorError, Color.RED)) {
                    append(error)
                }
            }
        }
    } else {
        null
    }

    override fun compareTo(other: DownloadItemModel): Int {
        return timestamp compareTo other.timestamp
    }

    override fun areItemsTheSame(other: ListModel): Boolean {
        return other is DownloadItemModel && other.id == id
    }

    override fun getChangePayload(previousState: ListModel): Any? = when {
        previousState !is DownloadItemModel -> super.getChangePayload(previousState)
        workState != previousState.workState -> null
        isExpanded != previousState.isExpanded -> ListModelDiffCallback.PAYLOAD_CHECKED_CHANGED
        else -> ListModelDiffCallback.PAYLOAD_ANYTHING_CHANGED
    }
}
