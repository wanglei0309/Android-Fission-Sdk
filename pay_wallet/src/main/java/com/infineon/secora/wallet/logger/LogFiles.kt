// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: LogFiles.kt names the log files that debug builds write (a private recent-log file and a runtime log
 * in Download/SecoraLogs) and deletes them, for example when the user logs out.
 **/
package com.infineon.secora.wallet.logger

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Locations of the app log files and their removal.
 *
 * Only debug builds write these files (see `LogCapture` in the debug source set). Release builds never write them, but
 * still remove them, so that files left by an earlier build do not stay on the device.
 */
internal object LogFiles {

    /** Folder of the private recent-log file, inside the app files directory. */
    const val PRIVATE_LOG_DIR = "logs"

    /** Name of the private recent-log file. */
    const val PRIVATE_LOG_FILE_NAME = "recent_10min.log"

    /** Folder name of the public log files under Download. */
    const val PUBLIC_LOG_FOLDER = "SecoraLogs"

    /** Relative path of the public log files. */
    val PUBLIC_LOG_RELATIVE_PATH: String = Environment.DIRECTORY_DOWNLOADS + "/" + PUBLIC_LOG_FOLDER

    /**
     * Deletes the private log folder and the public log files that this app created in Download/SecoraLogs.
     *
     * Never throws: a file that cannot be deleted is left as it is.
     *
     * @param context Context used to reach the files directory and the media store.
     */
    fun clear(context: Context) {
        try {
            File(context.filesDir, PRIVATE_LOG_DIR).deleteRecursively()
        } catch (_: Exception) {
            // Best effort only.
        }
        try {
            // An app may delete the media store rows it created itself without any permission.
            context.contentResolver.delete(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                arrayOf("%$PUBLIC_LOG_FOLDER%")
            )
        } catch (_: Exception) {
            // Best effort only.
        }
    }
}
