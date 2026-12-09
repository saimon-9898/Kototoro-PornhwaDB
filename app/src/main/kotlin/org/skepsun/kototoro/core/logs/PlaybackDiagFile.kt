package org.skepsun.kototoro.core.logs

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A small mirror of the playback pipeline written to a file the user (or a shell on the same
 * device) can read without adb, root or logcat. Playback problems on real devices are otherwise
 * invisible: an ExoPlayer failure only surfaces as "An error occurred".
 *
 * Two targets are written, cheapest first: a file in the internal app dir, and a copy in the
 * public Downloads collection (`Download/kototoro/kototoro-diag.txt`) so it can be pulled with
 * any file manager or shell app.
 */
object PlaybackDiagFile {

	private const val MAX_LINES = 1500
	private const val FLUSH_DELAY_MS = 1500L
	private const val INTERNAL_FILE_NAME = "playback-diag.txt"
	private const val PUBLIC_FILE_NAME = "kototoro-diag.txt"
	private const val PUBLIC_DIRECTORY = "kototoro"

	private val lines = ArrayDeque<String>(MAX_LINES + 1)
	private val lock = Any()
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	@Volatile
	private var appContext: Context? = null

	@Volatile
	private var flushJob: Job? = null

	@Volatile
	private var header: String = ""

	fun install(context: Context) {
		val app = context.applicationContext
		appContext = app
		header = buildString {
			append("app=")
			append(
				runCatching {
					val info = app.packageManager.getPackageInfo(app.packageName, 0)
					if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
						"${info.versionName} (${info.longVersionCode})"
					} else {
						"${info.versionName} (${info.versionCode})"
					}
				}.getOrDefault("?"),
			)
			append(" android=").append(Build.VERSION.SDK_INT)
			append(" device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
			append(" log=").append(internalFile(app).absolutePath)
		}
		log("Diag", "session started")
	}

	fun log(tag: String, message: String) {
		val line = buildString {
			append(time())
			append("  ")
			append(tag)
			append("  ")
			append(message)
		}
		synchronized(lock) {
			lines.addLast(line)
			while (lines.size > MAX_LINES) {
				lines.removeFirst()
			}
		}
		if (flushJob?.isActive != true) {
			flushJob = scope.launch {
				delay(FLUSH_DELAY_MS)
				flush()
			}
		}
	}

	fun logThrowable(tag: String, message: String, throwable: Throwable?) {
		if (throwable == null) {
			log(tag, message)
			return
		}
		val text = buildString {
			append(message)
			var current: Throwable? = throwable
			var depth = 0
			while (current != null && depth < 6) {
				append(if (depth == 0) " :: " else "  <- caused by: ")
				append(current.javaClass.name)
				append(": ")
				append(current.message)
				current = current.cause
				depth++
			}
		}
		log(tag, text)
	}

	fun snapshot(): String = synchronized(lock) { lines.joinToString("\n") }

	private fun flush() {
		val context = appContext ?: return
		val body = buildString {
			append("# ")
			append(header)
			append('\n')
			append("# flushed ")
			append(timeLong())
			append("\n\n")
			append(snapshot())
			append('\n')
		}
		runCatching { internalFile(context).writeText(body) }
		runCatching { writePublicCopy(context, body) }
	}

	private fun internalFile(context: Context) = File(context.filesDir, INTERNAL_FILE_NAME)

	private fun writePublicCopy(context: Context, body: String) {
		val bytes = body.toByteArray(Charsets.UTF_8)
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
			val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), PUBLIC_DIRECTORY)
			dir.mkdirs()
			File(dir, PUBLIC_FILE_NAME).writeText(body)
			return
		}
		val resolver = context.contentResolver
		val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
		val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_DIRECTORY/"
		val existing = runCatching {
			resolver.query(
				collection,
				arrayOf(MediaStore.Downloads._ID),
				"${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?",
				arrayOf(PUBLIC_FILE_NAME, relativePath),
				null,
			)?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
		}.getOrNull()
		val uri = if (existing != null) {
			ContentUris.withAppendedId(collection, existing)
		} else {
			val values = ContentValues().apply {
				put(MediaStore.Downloads.DISPLAY_NAME, PUBLIC_FILE_NAME)
				put(MediaStore.Downloads.MIME_TYPE, "text/plain")
				put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
				put(MediaStore.Downloads.IS_PENDING, 0)
			}
			resolver.insert(collection, values)
		} ?: return
		resolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
	}

	private fun time(): String = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())

	private fun timeLong(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
}
