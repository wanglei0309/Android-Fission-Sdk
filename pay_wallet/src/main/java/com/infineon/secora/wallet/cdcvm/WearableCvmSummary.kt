// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: WearableCvmSummary.kt is the app-side summary of the wearable CDCVM state (passcode setup needed,
 * blocked) that the UI reads instead of the SDK's CvmState.
 **/
package com.infineon.secora.wallet.cdcvm

/**
 * App-side view of the CDCVM state the UI actually needs — no dependency on the SDK's
 * [com.infineon.secora.wearable.cdcvm.CvmState].
 *
 * Produced by [WearableStatusMonitor] once per poll and read by the passcode CTA on the card list
 * and the status label on the wearable settings screen. The applet's `isConsentSet` and
 * `isAuthenticated` flags stay inside the monitor (they drive the PA-timer gate and the
 * `WearableStatus.verified` flag respectively); they do not need to travel to the UI.
 *
 * @property needsPasscodeSetup `true` when the wearable has no passcode provisioned yet — the UI
 *   should offer UC-01 Setup rather than UC-02 Verify.
 * @property isBlocked `true` when the CVM has consumed every retry — the UI should route the user
 *   to UC-09 Reset rather than another verify attempt.
 * @property remainingRetries Verification attempts left before [isBlocked] flips.
 */
data class WearableCvmSummary(
    val needsPasscodeSetup: Boolean,
    val isBlocked: Boolean
) {
    companion object {
        /**
         * Retry counter reported by the applet on a fresh, unused passcode. Used by
         * [PROVISIONED] as a best-effort default when the poller has skipped GET CVM STATE
         * because the persisted passcode-set marker is already true for this wearable.
         */
        const val FRESH_RETRY_COUNT = 5

        /**
         * Summary for a wearable whose passcode-set marker is persisted — passcode confirmed
         * provisioned, not blocked, retries assumed fresh. Any actual blocked / low-retries
         * condition surfaces on the next verify attempt.
         */
        val PROVISIONED = WearableCvmSummary(
            needsPasscodeSetup = false,
            isBlocked = false
        )
    }
}
