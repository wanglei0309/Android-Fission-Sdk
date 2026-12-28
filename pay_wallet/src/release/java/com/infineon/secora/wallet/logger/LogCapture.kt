// SPDX-FileCopyrightText: 2026 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: LogCapture.kt (release builds) writes no log files and captures no logcat output. Debug builds use a
 * version of this object that does.
 **/
package com.infineon.secora.wallet.logger

import android.content.Context

/**
 * Release version of the log capture used by [ApplicationLogger]: logs are never written to a file.
 */
internal object LogCapture {

    /** Does nothing: release builds capture no logs. */
    @Suppress("UNUSED_PARAMETER")
    fun start(context: Context) = Unit

    /** Does nothing: release builds write no log files. */
    @Suppress("UNUSED_PARAMETER")
    fun append(timestampMs: Long, line: String) = Unit

    /**
     * Deletes log files that an earlier build may have left on the device.
     *
     * @param context Context used to reach the files.
     */
    fun clear(context: Context) {
        LogFiles.clear(context)
    }
}
