// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: LogCapture.kt (debug builds only) keeps the app logs in files for testing: a private recent-log file
 * and a runtime log in Download/SecoraLogs, which also receives the logcat output of the app process. Release builds
 * use a version of this object that writes nothing.
 **/
package com.infineon.secora.wallet.logger

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Debug-only log capture used by [ApplicationLogger] when `BuildConfig.ENABLE_APP_LOGS` is true.
 */
internal object LogCapture {

    private const val PUBLIC_LOG_FILE_NAME = "secora_runtime_all.log.txt"
    private const val PUBLIC_LOG_MAX_BYTES = 5 * 1024 * 1024L
    private const val MIME_TYPE_TEXT_PLAIN = "text/plain"

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var publicLogUri: Uri? = null

    private val logcatCaptureStarted = AtomicBoolean(false)

    /**
     * Prepares the public log file and starts copying the logcat output of the app process into it.
     *
     * @param context The application context.
     */
    fun start(context: Context) {
        appContext = context
        publicLogUri = try {
            resolveOrCreatePublicLogUri(context)
        } catch (_: Exception) {
            null
        }
        startLogcatCapture(context)
    }

    /**
     * Appends one log line to the private recent-log file and to the public runtime log.
     *
     * @param timestampMs Time of the log line, in milliseconds.
     * @param line The log line, already sanitized.
     */
    fun append(timestampMs: Long, line: String) {
        try {
            val context = appContext ?: return
            val dir = File(context.filesDir, LogFiles.PRIVATE_LOG_DIR)
            if (!dir.exists()) dir.mkdirs()
            // Avoid expensive full-file read per log line; append only.
            File(dir, LogFiles.PRIVATE_LOG_FILE_NAME).appendText("$timestampMs|$line\n")
            appendToPublicLog(context, "$timestampMs|$line")
        } catch (_: Exception) {
            // Logging persistence must never crash app flow.
        }
    }

    /**
     * Deletes the log files. Capture goes on with new files after this call.
     *
     * @param context Context used to reach the files.
     */
    fun clear(context: Context) {
        publicLogUri = null
        LogFiles.clear(context)
    }

    /**
     * Finds the public runtime log file, or creates it in Download/SecoraLogs.
     *
     * @param context Context used for the media store.
     * @return The file URI, or null when it cannot be found or created.
     */
    private fun resolveOrCreatePublicLogUri(context: Context): Uri? {
        return try {
            val resolver = context.contentResolver
            // Match by display name only, then filter path: RELATIVE_PATH format varies by OS version
            // (with/without trailing slash), so strict equality often misses an existing row and
            // insert then fails with "Failed to build unique file".
            val projection = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.RELATIVE_PATH)
            val existingId = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Downloads.DISPLAY_NAME}=?",
                arrayOf(PUBLIC_LOG_FILE_NAME),
                null
            )?.use { cursor: Cursor -> findLogFolderRow(cursor) }
            if (existingId != null) {
                Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, existingId.toString())
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, PUBLIC_LOG_FILE_NAME)
                    put(MediaStore.Downloads.MIME_TYPE, MIME_TYPE_TEXT_PLAIN)
                    put(MediaStore.Downloads.RELATIVE_PATH, LogFiles.PUBLIC_LOG_RELATIVE_PATH)
                }
                try {
                    resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                } catch (_: IllegalStateException) {
                    insertUniquePublicLog(resolver)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Returns the id of the first row of [cursor] that lies in the SecoraLogs folder, or null. */
    private fun findLogFolderRow(cursor: Cursor): Long? {
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
        val pathCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.RELATIVE_PATH)
        while (cursor.moveToNext()) {
            if (cursor.getString(pathCol).orEmpty().contains(LogFiles.PUBLIC_LOG_FOLDER, ignoreCase = true)) {
                return cursor.getLong(idCol)
            }
        }
        return null
    }

    /** Creates a public runtime log file with a unique name, used when the default name is taken. */
    private fun insertUniquePublicLog(resolver: ContentResolver): Uri? {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "secora_runtime_all_${System.currentTimeMillis()}.txt")
                put(MediaStore.Downloads.MIME_TYPE, MIME_TYPE_TEXT_PLAIN)
                put(MediaStore.Downloads.RELATIVE_PATH, LogFiles.PUBLIC_LOG_RELATIVE_PATH)
            }
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        } catch (_: Exception) {
            null
        }
    }

    /** Copies the logcat output of the app process into the public runtime log, on a daemon thread. */
    private fun startLogcatCapture(context: Context) {
        if (!logcatCaptureStarted.compareAndSet(false, true)) return
        thread(name = "secora-logcat-capture", isDaemon = true) {
            try {
                val process = ProcessBuilder("logcat", "--pid=${Process.myPid()}", "-v", "time")
                    .redirectErrorStream(true)
                    .start()
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        appendToPublicLog(context, line)
                    }
                }
            } catch (_: Exception) {
                // Best-effort capture only.
            }
        }
    }

    /** Appends [entry] to the public runtime log, starting it again when it reaches its size limit. */
    private fun appendToPublicLog(context: Context, entry: String) {
        try {
            val uri = publicLogUri ?: resolveOrCreatePublicLogUri(context)?.also { publicLogUri = it } ?: return
            val currentSize = context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Downloads.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)) else 0L
            } ?: 0L
            val mode = if (currentSize >= PUBLIC_LOG_MAX_BYTES) "wt" else "wa"
            context.contentResolver.openOutputStream(uri, mode)?.bufferedWriter()?.use { writer ->
                writer.write(entry)
                writer.newLine()
            }
        } catch (_: Exception) {
            // Best-effort write only.
        }
    }
}
