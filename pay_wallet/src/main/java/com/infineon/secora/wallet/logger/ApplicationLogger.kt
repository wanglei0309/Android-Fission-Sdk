// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: ApplicationLogger.kt provides a Centralized application logger providing consistent log APIs with sanitization,
 * timestamp, thread information, and safe handling of Android log limitations.
 * Designed for module-level usage to allow independent logging control.
 */
package com.infineon.secora.wallet.logger

import android.content.Context
import android.util.Log
import com.infineon.secora.wallet.BuildConfig
import java.util.Calendar

/**
 * Enhanced ApplicationLogger with sanitization, timestamp, thread info, and log levels.
 *
 * Logs are emitted only when [BuildConfig.ENABLE_APP_LOGS] is true, which release builds never are. Writing the logs
 * to files (and copying the logcat output) is done by [LogCapture], which exists in debug builds only; the release
 * version of [LogCapture] writes nothing.
 */
class ApplicationLogger private constructor(private val tag: String) {

    companion object {
        private const val MAX_LOG_SIZE = 1000
        private const val MAX_TAG_LENGTH = 23
        private val MONTHS = arrayOf(
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "July", "Aug", "Sep", "Oct", "Nov", "Dec"
        )

        /**
         * Returns an [ApplicationLogger] instance for the given [tag],
         * truncating the tag to [MAX_TAG_LENGTH] when necessary.
         */
        fun getApplicationLogger(tag: String): ApplicationLogger {
            val safeTag = if (tag.length > MAX_TAG_LENGTH) tag.takeLast(MAX_TAG_LENGTH) else tag
            return ApplicationLogger(safeTag)
        }

        /**
         * Starts the log capture of debug builds when [BuildConfig.ENABLE_APP_LOGS] is true. Does nothing otherwise.
         *
         * @param context Any context; the application context is kept.
         */
        fun initialize(context: Context) {
            if (BuildConfig.ENABLE_APP_LOGS) {
                LogCapture.start(context.applicationContext)
            }
        }

        /**
         * Deletes the log files of the app (the private recent-log file and the files in Download/SecoraLogs), for
         * example when the user logs out. Never throws.
         *
         * @param context Any context.
         */
        fun clearLogs(context: Context) {
            LogCapture.clear(context.applicationContext)
        }
    }

    /** Log levels */
    enum class Level { ERROR, WARN, DEBUG, INFO, TRACE }

    /**
     * Returns a human-readable timestamp string for the current time.
     */
    private fun now(): String {
        val cal = Calendar.getInstance()
        val mon = MONTHS[cal[Calendar.MONTH]]
        val day = cal[Calendar.DAY_OF_MONTH]
        val year = cal[Calendar.YEAR]
        val hr = cal[Calendar.HOUR_OF_DAY]
        val min = cal[Calendar.MINUTE]
        val sec = cal[Calendar.SECOND]
        return "$mon-$day-$year $hr:$min:$sec"
    }

    /**
     * Redacts sensitive values such as passwords, tokens, keys, e-mail addresses, card numbers, the CVV and
     * expiry dates from the given log [msg] (see [LogSanitizer]).
     */
    private fun sanitize(msg: String): String = LogSanitizer.sanitize(msg)

    /**
     * Emits a sanitized [message] at the given [level] when logging is enabled,
     * splitting long messages and passing them to the log capture of debug builds.
     */
    private fun log(level: Level, message: String) {
        if (!shouldEmitLog()) return

        val sanitized = sanitize(message)
        val nowMs = System.currentTimeMillis()
        val logMsg = "[${now()}] [${Thread.currentThread().name}] [$level] $tag : $sanitized"

        // Split long logs
        var start = 0
        while (start < logMsg.length) {
            val end = (start + MAX_LOG_SIZE).coerceAtMost(logMsg.length)
            val chunk = logMsg.substring(start, end)
            when (level) {
                Level.ERROR -> Log.e(tag, chunk)
                Level.WARN -> Log.w(tag, chunk)
                Level.DEBUG -> Log.d(tag, chunk)
                Level.INFO -> Log.i(tag, chunk)
                Level.TRACE -> Log.v(tag, chunk)
            }
            LogCapture.append(nowMs, chunk)
            start = end
        }
    }

    /**
     * Returns true when [BuildConfig.ENABLE_APP_LOGS] is enabled.
     */
    private fun shouldEmitLog(): Boolean = BuildConfig.ENABLE_APP_LOGS

    /**
     * Logs an error-level [message] when logging is enabled.
     */
    fun error(message: String) = log(Level.ERROR, message)

    /**
     * Logs a debug-level [message] when [BuildConfig.ENABLE_APP_LOGS] is true.
     */
    fun debug(message: String) {
        if (BuildConfig.ENABLE_APP_LOGS) log(Level.DEBUG, message)
    }

    /**
     * Logs an info-level [message] when [BuildConfig.ENABLE_APP_LOGS] is true.
     */
    fun info(message: String) {
        if (BuildConfig.ENABLE_APP_LOGS) log(Level.INFO, message)
    }

    /**
     * Logs an error message with full exception detail when [BuildConfig.ENABLE_APP_LOGS]
     * is true, otherwise logs only the exception class name.
     */
    fun noStackTraceLog(message: String, throwable: Throwable) {
        if (BuildConfig.ENABLE_APP_LOGS) {
            log(Level.DEBUG, "$message | ${throwable.message}")
        } else {
            log(Level.DEBUG, "$message | Exception: ${throwable.javaClass.simpleName}")
        }
    }
}
