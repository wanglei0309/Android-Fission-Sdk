// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: WalletRepository.kt calls and handles all apis of SecoraWalletSdk.
 **/
package com.infineon.secora.wallet.domain.walletsdk

import android.content.Context
import com.infineon.secora.wallet.MyApplication
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.client.data.models.AcknowledgePendingTaskResponse
import com.infineon.secora.wallet.client.data.models.FetchPendingTasksResponse
import com.infineon.secora.wallet.client.data.models.SetCardAsDefaultResponse
import com.infineon.secora.wallet.client.data.models.UserLogoutResponse
import com.infineon.secora.wallet.client.data.models.capturecard.CaptureCardDetailsResponse
import com.infineon.secora.wallet.client.data.models.capturecard.ColorConfig
import com.infineon.secora.wallet.client.data.models.capturecard.ScreenConfiguration
import com.infineon.secora.wallet.client.data.models.card.common.CardDetails
import com.infineon.secora.wallet.client.data.models.common.AuthenticationMethod
import com.infineon.secora.wallet.client.data.models.common.CardList
import com.infineon.secora.wallet.client.data.models.common.CheckEligibilityResponse
import com.infineon.secora.wallet.client.data.models.common.DigitizeCardResponse
import com.infineon.secora.wallet.client.data.models.common.EnableTransactionNotificationResponse
import com.infineon.secora.wallet.client.data.models.common.FetchAssetResponse
import com.infineon.secora.wallet.client.data.models.common.FetchPaymentDevicesResponse
import com.infineon.secora.wallet.client.data.models.common.FetchProvisionedCardsResponse
import com.infineon.secora.wallet.client.data.models.common.FetchProvisionedDataResponse
import com.infineon.secora.wallet.client.data.models.common.FetchTransactionHistoryResponse
import com.infineon.secora.wallet.client.data.models.common.GenerateAuthenticationCodeResponse
import com.infineon.secora.wallet.client.data.models.common.NotifyProvisionStatusResponse
import com.infineon.secora.wallet.client.data.models.common.RemovePaymentDeviceResponse
import com.infineon.secora.wallet.client.data.models.common.UpdateCardStatusResponse
import com.infineon.secora.wallet.client.data.models.common.UserLoginResponse
import com.infineon.secora.wallet.client.data.models.common.VerifyAuthenticationCodeResponse
import com.infineon.secora.wallet.client.data.models.devices.FetchSetupScriptsResponse
import com.infineon.secora.wallet.client.data.models.devices.FetchWearableModelsResponse
import com.infineon.secora.wallet.client.data.models.devices.PerformFactoryResetCleanupResponse
import com.infineon.secora.wallet.client.data.models.devices.RegisterPaymentDeviceResponse
import com.infineon.secora.wallet.client.data.models.devices.ResetWearableDeviceResponse
import com.infineon.secora.wallet.client.data.models.prepse.PrepareSecureElementResponse
import com.infineon.secora.wallet.client.data.models.provision.ApduResponsesItem
import com.infineon.secora.wallet.client.data.models.redigitization.PrepareRedigitizeCardResponse
import com.infineon.secora.wallet.client.data.models.redigitization.RedigitizeCardResponse
import com.infineon.secora.wallet.client.operations.common.logger.Logger
import com.infineon.secora.wallet.client.operations.middleware.callbacks.UiCallback
import com.infineon.secora.wallet.client.operations.middleware.interfaces.CheckEligibilityParams
import com.infineon.secora.wallet.client.operations.middleware.interfaces.PnoType as SdkPnoType
import com.infineon.secora.wallet.client.operations.middleware.interfaces.ProvisionStatus
import com.infineon.secora.wallet.client.operations.middleware.interfaces.RedigitizeCardParams
import com.infineon.secora.wallet.client.operations.middleware.interfaces.UpdateCardStatusParams
import com.infineon.secora.wallet.client.operations.middleware.service.SecoraWalletSDK
import com.infineon.secora.wallet.client.util.AppDispatchers
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.domain.walletsdk.RepositoryHelper.getErrorMessage
import com.infineon.secora.wallet.domain.walletsdk.RepositoryHelper.getErrorResponse
import com.infineon.secora.wallet.domain.walletsdk.RepositoryHelper.getSuccessResponse
import com.infineon.secora.wallet.domain.walletsdk.RepositoryHelper.storeDigitizeServerResponseData
import com.infineon.secora.wallet.domain.walletsdk.RepositoryHelper.storeGoogleUserData
import com.infineon.secora.wallet.domain.walletsdk.RepositoryHelper.storePrepSeData
import com.infineon.secora.wallet.ui.fragment.BaseFragment
import com.infineon.secora.wallet.utils.PnoType
import com.infineon.secora.wallet.utils.constants.Constants.DEVICE_NOT_BELONG_TO_OEM_MESSAGE
import com.infineon.secora.wallet.utils.constants.Constants.SUCCESS_MESSAGE
import com.infineon.secora.wallet.utils.helper.PropertiesManager
import com.infineon.secora.wallet.utils.helper.PropertiesManager.getPropertyFromAssets
import com.infineon.secora.wallet.utils.helper.PropertiesManager.isConfiguredWalletOemMismatch
import com.infineon.secora.wallet.utils.hostedui.HostedUILanguage
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Maps the app's [PnoType] to the SDK's payment network, for calls into the wallet SDK.
 */
internal fun PnoType.toSdkPnoType(): SdkPnoType = when (this) {
    PnoType.VTS -> SdkPnoType.VTS
    PnoType.MDES -> SdkPnoType.MDES
    PnoType.RUPAY -> SdkPnoType.RUPAY
}

object WalletRepository {

    private val logger = Logger.getNewLogger(WalletRepository::class.java.name.toString())

    private val walletSdk by lazy {
        SecoraWalletSDK.getInstance()
    }

    /** Longest time an SDK call may take before the screen gets an error instead of waiting forever. */
    @Volatile
    internal var sdkCallTimeoutMs: Long = 180_000L

    /**
     * Runs one Wallet SDK call that answers through a callback, so that the caller always gets a result:
     * - when the SDK instance is missing, an error at once (the callback would never come);
     * - when the SDK does not answer within [timeoutMs], an error (the call is cancelled and a late answer is
     *   ignored).
     *
     * @param timeoutMs Longest wait in milliseconds, or null for calls that wait for the user (card capture).
     * @param block Starts the SDK call and resumes the continuation from its callback.
     * @return The result given by the callback, or an error result.
     */
    private suspend fun <T : Any> sdkCall(
        timeoutMs: Long? = sdkCallTimeoutMs,
        block: (CancellableContinuation<WalletSdkResult<T>>) -> Unit
    ): WalletSdkResult<T> {
        if (walletSdk == null) {
            logger.error("Wallet SDK call made before the SDK is available")
            return getErrorResponse(MyApplication.appContext.getString(R.string.wallet_sdk_not_ready))
        }
        if (timeoutMs == null) return suspendCancellableCoroutine(block)
        return withTimeoutOrNull(timeoutMs) { suspendCancellableCoroutine(block) }
            ?: getErrorResponse<T>(MyApplication.appContext.getString(R.string.wallet_sdk_no_answer)).also {
                logger.error("Wallet SDK call got no answer within $timeoutMs ms")
            }
    }

    /**
     * Returns card row from the app database, or fetches the provision list via the SDK (no SDK DB access),
     * persists it with [StorageRepository.saveProvisionedCardsToLocalDb], and re-reads — for notification / deep-link when Room was cleared.
     */
    suspend fun getLocalCardDetailsOrRefreshFromProvisionApi(
        context: Context,
        digitizationReferenceNumber: String
    ): CardDetails = withContext(AppDispatchers.IO) {
        StorageRepository.getCardByDigitizationReferenceNumber(context, digitizationReferenceNumber)
            ?.let { return@withContext it }

        val wearableAppInstanceId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID)
        if (wearableAppInstanceId.isBlank()) return@withContext CardDetails()

        val result = fetchProvisionedCards(context, wearableAppInstanceId)
        // A failed sync (timeout, network or backend error) comes back with an empty card list: keep the local cards.
        if (result.isSuccess && result.response?.isSuccessfulSync() == true) {
            StorageRepository.saveProvisionedCardsToLocalDb(
                context,
                wearableAppInstanceId,
                result.response
            )
        }
        StorageRepository.getCardByDigitizationReferenceNumber(context, digitizationReferenceNumber) ?: CardDetails()
    }

    /**
     * Performs the user login and returns the result as [WalletSdkResult]. Suspends until the SDK callback
     * responds; on success the user data is stored.
     *
     * @param context Context passed to the SDK (which keeps its application context) and used for error messages.
     * @param idToken ID token of the sign-in used for the login request; may be null.
     * @param fcmToken FCM registration token required to send notifications from the backend server to the
     *   application.
     * @param challenge Attestation challenge from [fetchAttestationChallenge] that was bound to the sign-in; may
     *   be null.
     * @param email User email used for storing data on successful login.
     * @return Success with [UserLoginResponse] or error with message.
     */
    suspend fun userLogin(
        context: Context,
        idToken: String?,
        fcmToken: String,
        challenge: String? = null,
        email: String
    ): WalletSdkResult<UserLoginResponse> =
        sdkCall { continuation ->
            walletSdk?.userLogin(
                context = context,
                idToken = idToken,
                fcmToken = fcmToken,
                challenge = challenge,
                email = email,
                callback = object : UiCallback {
                    override fun <T : Any?> onSuccess(response: T) {
                        super.onSuccess(response)
                        if (response is UserLoginResponse) {
                            storeGoogleUserData(email, response)
                            continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                        } else {
                            continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                        }
                    }

                    override fun onError(errorNbr: Int, errorMsg: String) {
                        continuation.resume(getErrorResponse(errorMsg))
                    }
                })
        }

    /**
     * Fetches a fresh unauthenticated attestation challenge, independent of a login attempt.
     *
     * Call this before starting an OIDC provider's sign-in UI (currently used for Google) so the
     * returned value can be bound as that provider's `nonce`, then passed back into [userLogin]
     * as `challenge` — proving the OIDC sign-in and the login request share the same
     * attestation challenge.
     *
     * @param context Android context.
     * @return The raw Base64URL challenge string, or `null` if the fetch failed.
     */
    suspend fun fetchAttestationChallenge(context: Context): String? = withTimeoutOrNull(sdkCallTimeoutMs) {
        suspendCancellableCoroutine { continuation ->
            walletSdk?.fetchAttestationChallenge(context, object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    continuation.resume(response as? String)
                }

                override fun onError(errorNbr: Int, errorMsg: String) {
                    continuation.resume(null)
                }
            }) ?: continuation.resume(null)
        }
    }

    /**
     * Performs user logout and returns the result as [WalletSdkResult].
     *
     * Suspends until the SDK callback responds. On success, stores user data if
     * status indicates success; otherwise returns an error result.
     *
     * @param context Context passed to the SDK (which keeps its application context) and used for error messages.
     * @return Success with [UserLogoutResponse] or error with message.
     */
    suspend fun userLogout(context: Context): WalletSdkResult<UserLogoutResponse> =
        sdkCall { continuation ->
            walletSdk?.userLogout(context = context, callback = object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    super.onSuccess(response)
                    if (response is UserLogoutResponse) {
                        continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun onError(errorNbr: Int, errorMsg: String) {
                    continuation.resume(getErrorResponse(errorMsg))
                }
            })
        }

    /**
     * Registers a payment device and returns the result as [WalletSdkResult].
     *
     * Suspends until the SDK callback responds. Returns success when the device
     * is registered successfully, otherwise returns an error result.
     *
     * @param context Context used for SDK operation and error messages.
     * @param seId Secure element ID associated with the device.
     * @param deviceName Device identifier to be registered.
     * @param wearableDeviceModelId Wearable device model ID of the device.
     * @return Success with no data or error with message.
     */
    suspend fun registerPaymentDevice(
        context: Context,
        seId: String,
        deviceName: String,
        wearableDeviceModelId: String = ""
    ): WalletSdkResult<Unit> =
        sdkCall { continuation ->
            val configuredOemId = getPropertyFromAssets(context, PropertiesManager.PropertyKey.OEM_ID)
            val configuredOemName =
                getPropertyFromAssets(context, PropertiesManager.PropertyKey.OEM_NAME).ifBlank { "TESTQA" }
            val cplcOemId = StorageRepository.readString(PreferenceKey.CPLC_OEM_ID)
            val lastFetchedCplcOemId = StorageRepository.readString(PreferenceKey.CPLC_LAST_FETCHED_OEM_ID)
            val oemIdForValidation = cplcOemId.ifBlank { lastFetchedCplcOemId }

            if (configuredOemId.isNotBlank() &&
                oemIdForValidation.isNotBlank() &&
                !configuredOemId.equals(oemIdForValidation, ignoreCase = true)
            ) {
                continuation.resume(getErrorResponse("$DEVICE_NOT_BELONG_TO_OEM_MESSAGE $configuredOemName"))
                return@sdkCall
            }

            walletSdk?.registerPaymentDevice(
                context = context,
                seId = seId,
                deviceName = deviceName,
                wearableDeviceModelId = wearableDeviceModelId,
                callback = object : UiCallback {
                    override fun <T : Any?> onSuccess(ret: T) {
                        super.onSuccess(ret)
                        if (ret is RegisterPaymentDeviceResponse) {
                            continuation.resume(getSuccessResponse(ret.statusMessage.toString()))
                        } else {
                            continuation.resume(getErrorResponse(context.getString(R.string.unable_register) + deviceName))
                        }
                    }

                    override fun onError(errorNbr: Int, errorMsg: String) {
                        continuation.resume(getErrorResponse(errorMsg))
                    }
                })
        }

    /**
     * Fetches registered payment devices and returns the result as [WalletSdkResult].
     *
     * Suspends until the SDK callback responds. Returns success with
     * [FetchPaymentDevicesResponse] when valid, otherwise returns an error result.
     *
     * @param context Context used for SDK operation and error messages.
     * @return Success with device data or error with message.
     */
    suspend fun fetchPaymentDevices(context: Context): WalletSdkResult<FetchPaymentDevicesResponse> =
        sdkCall { continuation ->
            walletSdk?.fetchPaymentDevices(
                context = context,
                callback = object : UiCallback {
                    override fun <T : Any?> onSuccess(ret: T) {
                        super.onSuccess(ret)
                        val response = ret as? FetchPaymentDevicesResponse
                        if (response == null) {
                            continuation.resume(getErrorResponse(context.getString(R.string.something_went_wrong)))
                        } else if (response.isInvalid()) {
                            continuation.resume(getErrorResponse(response.statusMessage.toString()))
                        } else {
                            continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                        }
                    }

                    override fun onError(errorNbr: Int, errorMsg: String) {
                        continuation.resume(getErrorResponse(errorMsg))
                    }
                })

        }

    /**
     * Removes a payment device using the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param seId Secure Element ID of the device.
     * @param wearableAppInstanceId Unique wearable app instance ID.
     * @param deviceConnected Whether the device is currently connected.
     *
     * @return Success with [RemovePaymentDeviceResponse] if removal succeeds,
     * or error result if the operation fails or response is invalid.
     */
    suspend fun removePaymentDevice(
        context: Context,
        seId: String,
        wearableAppInstanceId: String,
        deviceConnected: Boolean
    ): WalletSdkResult<RemovePaymentDeviceResponse> = sdkCall { continuation ->
        walletSdk?.removePaymentDevice(
            context = context,
            seId = seId,
            wearableAppInstanceId = wearableAppInstanceId,
            deviceConnected = deviceConnected,
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    if (response is RemovePaymentDeviceResponse) {
                        continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun <T : Any?> onError(response: T) {
                    val errorMessage = getErrorMessage(response)
                    continuation.resume(getErrorResponse(errorMessage))
                }
            })
    }

    /**
     * Syncs the locally persisted CDCVM passcode challenge to the backend. Fire-and-forget: the
     * SDK launches its own background coroutine and this call returns immediately, so it never
     * blocks or affects the passcode verification flow it accompanies.
     *
     * @param context Android context.
     * @param wearableAppInstanceId Identifier of the digitized token/wearable app instance.
     * @param challenge 16-character uppercase hex representation of the 8-byte challenge.
     */
    fun saveChallenge(context: Context, wearableAppInstanceId: String, challenge: String) {
        walletSdk?.saveChallenge(context, wearableAppInstanceId, challenge)
    }

    /**
     * Deletes the CDCVM challenge the backend stored for this wearable app instance, so companion
     * devices no longer receive obsolete verification data. Call it after the wearable wallet was
     * cleared on the device, and treat the clear as incomplete until it succeeds.
     *
     * @param context Android context.
     * @param wearableAppInstanceId Identifier of the wearable app instance whose stored CDCVM
     *   challenge is deleted.
     * @return Success when the backend answered `statusCode` "0"; an error result for anything
     *   else, including no SDK instance or a network failure. Never throws.
     */
    suspend fun resetWearableDevice(
        context: Context,
        wearableAppInstanceId: String
    ): WalletSdkResult<ResetWearableDeviceResponse> = sdkCall { continuation ->
        val sdk = walletSdk
        if (sdk == null) {
            continuation.resume(getErrorResponse(context.getString(R.string.something_went_wrong)))
            return@sdkCall
        }
        sdk.resetWearableDevice(
            context = context,
            wearableAppInstanceId = wearableAppInstanceId,
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    if (!continuation.isActive) return
                    if (response is ResetWearableDeviceResponse) {
                        continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun <T : Any?> onError(response: T) {
                    if (!continuation.isActive) return
                    continuation.resume(getErrorResponse(getErrorMessage(response)))
                }
            })
    }

    /**
     * Fetches pending tasks from the wallet SDK.
     *
     * Suspends until the SDK responds and converts the callback result
     * into a [WalletSdkResult]. User and wallet identifiers are retrieved from local storage.
     *
     * @param context Android context required by the SDK.
     * @param seId Secure Element ID of the device.
     * @param digitizationReferenceNumber Optional reference number for filtering tasks.
     *
     * @return Success with [FetchPendingTasksResponse] if data is received,
     * or error result if the operation fails or response is invalid.
     */
    suspend fun fetchPendingTasks(
        context: Context,
        seId: String,
        digitizationReferenceNumber: String? = null
    ): WalletSdkResult<FetchPendingTasksResponse> = sdkCall { continuation ->

        walletSdk?.fetchPendingTasks(
            context = context,
            seId = seId,
            digitizationReferenceNumber = digitizationReferenceNumber,
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    super.onSuccess(response)
                    if (response is FetchPendingTasksResponse) {
                        continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.something_went_wrong)))
                    }
                }

                override fun <T : Any?> onError(response: T) {
                    super.onError(response)
                    val errorMessage = getErrorMessage(response)
                    continuation.resume(getErrorResponse(errorMessage))
                }
            })
    }

    /**
     * Retrieves pending task(s) from Wallet SDK for the given SE and user context.
     *
     * @param context context
     * @param seId Secure Element identifier
     * @param digitizationReferenceNumber Optional task reference
     * @param callback Callback for SDK response
     */
    fun fetchPendingTasks(
        context: Context,
        seId: String,
        digitizationReferenceNumber: String? = null,
        callback: UiCallback?
    ) {

        walletSdk?.fetchPendingTasks(
            context = context,
            seId = seId,
            digitizationReferenceNumber = digitizationReferenceNumber,
            callback = callback
        )
    }

    /**
     * Acknowledges a pending task via the wallet SDK.
     *
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param seId Secure Element ID of the device.
     * @param scriptId Identifier of the script/task to acknowledge.
     * @param digitizationReferenceNumber Digitization reference number.
     * @param provisionStatus Status to be sent (defaults to success).
     *
     * @return Success with [UpdateCardStatusResponse] if acknowledgement succeeds,
     * or error result if the operation fails or response is invalid.
     */
    suspend fun acknowledgePendingTask(
        context: Context,
        seId: String,
        scriptId: Long,
        digitizationReferenceNumber: String,
        provisionStatus: String = SUCCESS_MESSAGE
    ): WalletSdkResult<AcknowledgePendingTaskResponse> = sdkCall { continuation ->
        walletSdk?.acknowledgePendingTask(
            context = context,
            seId = seId,
            scriptId = scriptId,
            digitizationReferenceNumber = digitizationReferenceNumber,
            provisionStatus = provisionStatus,
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    super.onSuccess(response)
                    if (response is AcknowledgePendingTaskResponse) {
                        continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.something_went_wrong)))
                    }
                }

                override fun <T : Any?> onError(response: T) {
                    super.onError(response)
                    val errorMessage = getErrorMessage(response)
                    continuation.resume(getErrorResponse(errorMessage))
                }
            })
    }

    /**
     * Saves OEM details in the wallet SDK.
     *
     * @param context Android context required by the SDK.
     * @param oemId OEM identifier.
     * @param groupId Infineon group ID (sales code and group).
     */
    suspend fun saveOEMDetails(
        context: Context,
        oemId: String,
        groupId: String
    ) = withContext(AppDispatchers.IO) {
        if (isConfiguredWalletOemMismatch(context, oemId)) {
            logger.info("Skipping saveOEMDetails due to OEM mismatch. fetchedOemId=$oemId")
            return@withContext
        }
        walletSdk?.saveOEMDetails(
            context = context,
            oemId = oemId,
            groupId = groupId
        )
    }

    /**
     * @param registrationCode part of mtf registration code.
     * @param digitizationReferenceNumber Digitization reference number.
     */
    suspend fun registerTDS(registrationCode: String, digitizationReferenceNumber: String) =
        withContext(AppDispatchers.IO) {
            walletSdk?.registerTDS(
                registrationCode = registrationCode,
                digitizationReferenceNumber = digitizationReferenceNumber
            )
        }

    /**
     * Fetches provisioned cards from the wallet SDK.
     *
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param wearableAppInstanceId Unique wearable app instance ID.
     *
     * @return Success with [FetchProvisionedCardsResponse] if data is received,
     * or error result if the operation fails or response is invalid.
     */
    suspend fun fetchProvisionedCards(
        context: Context,
        wearableAppInstanceId: String
    ): WalletSdkResult<FetchProvisionedCardsResponse> = sdkCall { continuation ->
        walletSdk?.fetchProvisionedCards(
            context = context,
            wearableAppInstanceId = wearableAppInstanceId,
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(ret: T) {
                    if (ret is FetchProvisionedCardsResponse) {
                        continuation.resume(getSuccessResponse(ret.statusMessage.toString(), ret))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun onError(errorNbr: Int, errorMsg: String) {
                    continuation.resume(getErrorResponse(errorMsg))
                }
            })
    }

    /**
     * Sets the screen configuration for the Wallet SDK: the texts of the selected language and the hosted UI colors.
     *
     * This function switches the execution to the IO dispatcher and applies the [ScreenConfiguration] built from the
     * provided [HostedUILanguage] (texts) and [ColorConfig] (colors, the same for every language).
     *
     * @param context The application or activity context required to initialize the configuration.
     * @param language The selected [HostedUILanguage] used for the texts of the hosted UI.
     * @param colorConfig The hosted UI colors, normally `HostedUIColorFactory.colorConfig()`.
     *
     */
    suspend fun setScreenConfiguration(
        context: Context,
        language: HostedUILanguage,
        colorConfig: ColorConfig
    ) = withContext(AppDispatchers.IO) {
        walletSdk?.setScreenConfiguration(
            context = context,
            screenConfiguration = language.getScreenConfiguration(colorConfig)
        )
    }

    /**
     * Captures card details via the wallet SDK.
     *
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param wearableAppInstanceId Wearable app instance ID.
     *
     * @return Success with [CaptureCardDetailsResponse] if capture succeeds,
     * or error result if the operation fails.
     */
    suspend fun captureCardDetails(
        context: Context,
        wearableAppInstanceId: String
    ): WalletSdkResult<CaptureCardDetailsResponse> =
        sdkCall(timeoutMs = null) { continuation ->
            walletSdk?.captureCardDetails(
                context = context,
                wearableAppInstanceId = wearableAppInstanceId,
                callback = object : UiCallback {
                    override fun <T : Any?> onSuccess(ret: T) {
                        if (ret is CaptureCardDetailsResponse) {
                            logger.debug("captureCardDetails onSuccess, CaptureCardDetailsResponse : $ret")
                            continuation.resume(getSuccessResponse(statusMessage = "Success", response = ret))
                        } else {
                            continuation.resume(getErrorResponse(context.getString(R.string.something_went_wrong)))
                        }
                    }

                    override fun onError(errorNbr: Int, errorMsg: String?) {
                        super.onError(errorNbr, errorMsg)
                        logger.error("onError : $errorMsg")
                        continuation.resume(getErrorResponse(errorMsg.toString()))
                    }
                })
        }

    /**
     * Prepares the secure element via the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param wearableAppInstanceId Wearable app instance ID.
     * @param seId Secure Element ID.
     * @param deviceName Device name/identifier.
     * @param wearableDeviceModelId Wearable device model ID.
     *
     * @return Success with [PrepareSecureElementResponse] if preparation succeeds,
     * or error result if the operation fails or response is invalid.
     */
    suspend fun prepareSecureElement(
        context: Context,
        wearableAppInstanceId: String,
        seId: String,
        deviceName: String,
        wearableDeviceModelId: String = ""
    ): WalletSdkResult<PrepareSecureElementResponse> = sdkCall { continuation ->
        walletSdk?.prepareSecureElement(
            context = context,
            wearableAppInstanceId = wearableAppInstanceId,
            seId = seId,
            deviceName = deviceName,
            wearableDeviceModelId = wearableDeviceModelId,
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(ret: T) {
                    super.onSuccess(ret)
                    if (ret is PrepareSecureElementResponse) {
                        storePrepSeData(ret)
                        continuation.resume(getSuccessResponse(ret.statusMessage.toString(), ret))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun <T : Any?> onError(response: T) {
                    super.onError(response)
                    if (!continuation.isActive) return
                    val errorMessage = getErrorMessage(response)
                    continuation.resume(getErrorResponse(errorMessage))
                }

                /**
                 * Reports an SDK error that comes with an error number, for example when the card details of the card
                 * being added are no longer available.
                 *
                 * @param errorNbr Error number.
                 * @param errorMsg Error message.
                 */
                override fun onError(errorNbr: Int, errorMsg: String?) {
                    super.onError(errorNbr, errorMsg)
                    if (!continuation.isActive) return
                    logger.error("prepareSecureElement error: $errorNbr")
                    continuation.resume(getErrorResponse(errorMsg.orEmpty(), errorNbr))
                }
            })
    }

    /**
     * Checks card eligibility via the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param wearableAppInstanceId Wearable app instance ID.
     * @param digitizationReferenceNumber Digitization reference number.
     * @param tlvA6 TLV A6 value from the INSTALL script execution.
     * @param tag85 tag85 value from the INSTALL script execution.
     * @param tag86 tag86 value from the INSTALL script execution.
     * @param casdPkCertificate CASD public-key certificate for MDES BLE flows, or null when not required.
     *
     * @return Success with [CheckEligibilityResponse] if eligible data is received,
     * or error result if the operation fails or response is invalid.
     */
    suspend fun checkEligibility(
        context: Context,
        wearableAppInstanceId: String,
        digitizationReferenceNumber: String,
        tlvA6: String?,
        tag85: String?,
        tag86: String?,
        casdPkCertificate: String? = null
    ): WalletSdkResult<CheckEligibilityResponse> = sdkCall { continuation ->
        walletSdk?.checkEligibility(
            context = context,
            params = CheckEligibilityParams(
                wearableAppInstanceId = wearableAppInstanceId,
                digitizationReferenceNumber = digitizationReferenceNumber,
                tlvA6 = tlvA6,
                tag85 = tag85,
                tag86 = tag86,
                casdPkCertificate = casdPkCertificate
            ),
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    super.onSuccess(response)
                    if (!continuation.isActive) return
                    if (response is CheckEligibilityResponse) {
                        continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun <T : Any?> onError(response: T) {
                    super.onError(response)
                    if (!continuation.isActive) return
                    val errorMessage = getErrorMessage(response)
                    continuation.resume(getErrorResponse(errorMessage))
                }

                /**
                 * Reports an SDK error that comes with an error number, for example when the card details of the card
                 * being added are no longer available.
                 *
                 * @param errorNbr Error number.
                 * @param errorMsg Error message.
                 */
                override fun onError(errorNbr: Int, errorMsg: String?) {
                    super.onError(errorNbr, errorMsg)
                    if (!continuation.isActive) return
                    logger.error("checkEligibility error: $errorNbr")
                    continuation.resume(getErrorResponse(errorMsg.orEmpty(), errorNbr))
                }
            }
        )
    }

    /**
     * Fetches SE preparation scripts after eligibility verification.
     */
    suspend fun fetchPrepSeScripts(
        context: Context,
        wearableAppInstanceId: String,
        digitizationReferenceNumber: String
    ): WalletSdkResult<PrepareSecureElementResponse> = sdkCall { continuation ->
        walletSdk?.fetchPrepSeScripts(
            context,
            wearableAppInstanceId,
            digitizationReferenceNumber,
            object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    super.onSuccess(response)
                    if (response is PrepareSecureElementResponse) {
                        storePrepSeData(response)
                        continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun <T : Any?> onError(response: T) {
                    super.onError(response)
                    val errorMessage = getErrorMessage(response)
                    continuation.resume(getErrorResponse(errorMessage))
                }
            }
        )
    }

    /**
     * Fetches asset from the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param assetId Asset identifier (defaults to terms & conditions asset).
     * @param digitizationReferenceNumber Digitization reference number.
     * @param wearableAppInstanceId Wearable app instance ID.
     * @param isCardImage Indicates whether the requested asset is a card image.
     *
     * @return Success with [FetchAssetResponse] if data is received,
     * or error result if the operation fails or response is invalid.
     */
    suspend fun fetchAsset(
        context: Context,
        assetId: String,
        digitizationReferenceNumber: String,
        wearableAppInstanceId: String,
        isCardImage: Boolean = false
    ): WalletSdkResult<FetchAssetResponse> = sdkCall { continuation ->
        walletSdk?.fetchAsset(
            context = context,
            assetId = assetId,
            digitizationReferenceNumber = digitizationReferenceNumber,
            wearableAppInstanceId = wearableAppInstanceId,
            isCardImage = isCardImage,
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    super.onSuccess(response)
                    if (response is FetchAssetResponse) {
                        continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun <T : Any?> onError(response: T) {
                    super.onError(response)
                    val errorMessage = getErrorMessage(response)
                    continuation.resume(getErrorResponse(errorMessage))
                }
            }
        )
    }

    /**
     * Digitizes a card via the wallet SDK and persists digitize response data on success.
     *
     * @param context Android context for the SDK and local storage.
     * @param digitizationReferenceNumber Digitization reference for this card flow.
     * @param wearableAppInstanceId Wearable app instance identifier.
     * @param clientWalletAccountEmailAddress Wallet account email; defaults to the value stored in app preferences.
     * @param sdScript Combined sdScript hex from INSTALL script sequence 8, or null when not available.
     * @param casdCert CASD public-key certificate TLV as uppercase hex for VTS flows, or null when not required.
     * @return Success with [DigitizeCardResponse] or an error [WalletSdkResult].
     */
    suspend fun digitizeCard(
        context: Context,
        digitizationReferenceNumber: String,
        wearableAppInstanceId: String,
        clientWalletAccountEmailAddress: String? = null,
        sdScript: String? = null,
        casdCert: String? = null
    ): WalletSdkResult<DigitizeCardResponse> = sdkCall { continuation ->
        val email = clientWalletAccountEmailAddress?.takeIf { it.isNotBlank() }
            ?: StorageRepository.readString(PreferenceKey.EMAIL_ID)
        logger.debug("digitizeCard: clientWalletAccountEmailAddress present=${email.isNotBlank()}")
        walletSdk?.digitizeCard(
            context = context,
            digitizationReferenceNumber = digitizationReferenceNumber,
            wearableAppInstanceId = wearableAppInstanceId,
            clientWalletAccountEmailAddress = email,
            sdScript = sdScript,
            casdCert = casdCert,
            callback = object : UiCallback {
                override fun <T : Any> onSuccess(response: T) {
                    super.onSuccess(response)
                    if (response is DigitizeCardResponse) {
                        storeDigitizeServerResponseData(digitizeServerResponse = response)
                        continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun <T : Any?> onError(response: T) {
                    super.onError(response)
                    if (!continuation.isActive) return
                    val errorMessage = getErrorMessage(response)
                    continuation.resume(getErrorResponse(errorMessage))
                }

                /**
                 * Reports an SDK error that comes with an error number, for example when the card details of the card
                 * being added are no longer available.
                 *
                 * @param errorNbr Error number.
                 * @param errorMsg Error message.
                 */
                override fun onError(errorNbr: Int, errorMsg: String?) {
                    super.onError(errorNbr, errorMsg)
                    if (!continuation.isActive) return
                    logger.error("digitizeCard error: $errorNbr")
                    continuation.resume(getErrorResponse(errorMsg.orEmpty(), errorNbr))
                }
            })
    }

    /**
     * Creates a [UiCallback] for handling provision responses.
     *
     * Resumes the given [CancellableContinuation] with a success result
     * if the response is valid, or an error result otherwise.
     *
     * @param continuation Continuation to be resumed with the result.
     *
     * @return Configured [UiCallback] instance.
     */
    private fun createProvisionCallback(continuation: CancellableContinuation<WalletSdkResult<FetchProvisionedDataResponse>>): UiCallback =
        object : UiCallback {
            override fun <T : Any?> onSuccess(response: T) {
                super.onSuccess(response)
                if (response is FetchProvisionedDataResponse) {
                    continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                } else {
                    continuation.resume(getErrorResponse(MyApplication.appContext.getString(R.string.no_response_data_received)))
                }
            }

            override fun <T : Any?> onError(response: T) {
                super.onError(response)
                val errorMessage = getErrorMessage(response)
                continuation.resume(getErrorResponse(errorMessage))
            }
        }

    /**
     * Creates a [UiCallback] for handling provision responses.
     *
     * Resumes the given [CancellableContinuation] with a success result
     * if the response is valid, or an error result otherwise.
     *
     * @param continuation Continuation to be resumed with the result.
     *
     * @return Configured [UiCallback] instance.
     */
    private fun createProvisionStatusCallback(continuation: CancellableContinuation<WalletSdkResult<NotifyProvisionStatusResponse>>): UiCallback =
        object : UiCallback {
            override fun <T : Any?> onSuccess(response: T) {
                super.onSuccess(response)
                if (response is NotifyProvisionStatusResponse) {
                    continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                } else {
                    continuation.resume(getErrorResponse(MyApplication.appContext.getString(R.string.no_response_data_received)))
                }
            }

            override fun <T : Any?> onError(response: T) {
                super.onError(response)
                val errorMessage = getErrorMessage(response)
                continuation.resume(getErrorResponse(errorMessage))
            }
        }

    /**
     * Fetches provisioned data from the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult] using a provision callback.
     *
     * @param context Android context required by the SDK.
     * @param wearableAppInstanceId Wearable app instance ID.
     * @param digitizationReferenceNumber Digitization reference number.
     *
     * @return Success with [FetchProvisionedDataResponse] if data is received,
     * or error result if the operation fails.
     */
    suspend fun fetchProvisionedData(
        context: Context,
        wearableAppInstanceId: String,
        digitizationReferenceNumber: String
    ): WalletSdkResult<FetchProvisionedDataResponse> = sdkCall { continuation ->
        walletSdk?.fetchProvisionedData(
            context = context,
            wearableAppInstanceId = wearableAppInstanceId,
            digitizationReferenceNumber = digitizationReferenceNumber,
            callback = createProvisionCallback(continuation)
        )
    }

    /**
     * Notifies provision status to the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult] using a provision callback.
     *
     * @param context Android context required by the SDK.
     * @param wearableAppInstanceId Wearable app instance ID.
     * @param digitizationReferenceNumber Digitization reference number.
     * @param apduResponses Optional APDU response list for provisioning.
     * @param status [ProvisionStatus.SUCCESS] or [ProvisionStatus.ERROR] when a provisioning command failed on the
     *   wearable; when null (default) the SDK decides from [apduResponses].
     *
     * @return Success with [NotifyProvisionStatusResponse] if notification succeeds,
     * or error result if the operation fails.
     */
    suspend fun notifyProvisionStatus(
        context: Context,
        wearableAppInstanceId: String,
        digitizationReferenceNumber: String,
        apduResponses: List<ApduResponsesItem>? = null,
        status: String? = null
    ): WalletSdkResult<NotifyProvisionStatusResponse> = sdkCall { continuation ->
        walletSdk?.notifyProvisionStatus(
            context = context,
            wearableAppInstanceId = wearableAppInstanceId,
            digitizationReferenceNumber = digitizationReferenceNumber,
            apduResponses = apduResponses,
            status = status,
            callback = createProvisionStatusCallback(continuation)
        )
    }

    /**
     * Updates card status via the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param status Status to be updated for the card.
     * @param cardList Card details to be updated (nullable).
     * @param wearableAppInstanceId Wearable app instance ID.
     * @param digitizationReferenceNumber Digitization reference number.
     * @param pnoType PNO type identifier.
     * @param deviceDetails Device details like  connected status and current sequence number.
     *
     * @return Success with [UpdateCardStatusResponse] if update succeeds,
     * or error result if the operation fails or response is invalid.
     */
    suspend fun updateCardStatus(
        context: Context, status: String, cardList: CardList?, wearableAppInstanceId: String,
        digitizationReferenceNumber: String, pnoType: String, deviceDetails: BaseFragment.DeviceDetails
    ): WalletSdkResult<UpdateCardStatusResponse> = sdkCall { continuation ->
        walletSdk?.updateCardStatus(
            context = context,
            params = UpdateCardStatusParams(
                digitizationReferenceNumber = digitizationReferenceNumber,
                wearableAppInstanceId = wearableAppInstanceId,
                deviceConnected = deviceDetails.connected,
                status = status,
                card = cardList,
                pnoType = pnoType
            ),
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    when {
                        response == null -> {
                            continuation.resume(
                                getErrorResponse(context.getString(R.string.something_went_wrong))
                            )
                        }

                        response is UpdateCardStatusResponse -> {
                            if (response.statusMessage.isNullOrBlank()) {
                                continuation.resume(
                                    getErrorResponse(context.getString(R.string.something_went_wrong))
                                )
                            } else {
                                continuation.resume(
                                    getSuccessResponse(
                                        statusMessage = response.statusMessage.toString(),
                                        response = response
                                    )
                                )
                            }
                        }

                        else -> {
                            continuation.resume(
                                getErrorResponse(context.getString(R.string.no_response_data_received))
                            )
                        }
                    }
                }

                override fun onError(errorNbr: Int, errorMsg: String?) {
                    super.onError(errorNbr, errorMsg)
                    logger.error("onError : $errorMsg")
                    continuation.resume(getErrorResponse(errorMsg.toString()))
                }
            }
        )
    }

    /**
     * Sets a card as default via the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param digitizationReferenceNumber Digitization reference number.
     *
     * @return Success with [SetCardAsDefaultResponse] if update succeeds,
     * or error result if the operation fails or response is invalid.
     */
    suspend fun setCardAsDefault(
        context: Context,
        digitizationReferenceNumber: String
    ): WalletSdkResult<SetCardAsDefaultResponse> = sdkCall { continuation ->
        walletSdk?.setCardAsDefault(
            context = context,
            digitizationReferenceNumber = digitizationReferenceNumber,
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    if (response is SetCardAsDefaultResponse) {
                        continuation.resume(
                            getSuccessResponse(
                                statusMessage = response.statusMessage.toString(),
                                response = response
                            )
                        )
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun onError(errorNbr: Int, errorMsg: String) {
                    super.onError(errorNbr, errorMsg)
                    logger.error("onError : $errorMsg")
                    continuation.resume(getErrorResponse(errorMsg))
                }
            })
    }

    /**
     * Fetches transaction history from the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param wearableAppInstanceId Wearable app instance ID.
     * @param digitizationReferenceNumber Digitization reference number.
     * @param pnoType The payment network operator (PNO) type as stored for the card (VTS, MDES or RUPAY).
     *
     * @return Success with [FetchTransactionHistoryResponse] if data is received,
     * or error result if the operation fails, the response is invalid or [pnoType] is not a supported network.
     */
    suspend fun fetchTransactionHistory(
        context: Context,
        wearableAppInstanceId: String,
        digitizationReferenceNumber: String,
        pnoType: String
    ): WalletSdkResult<FetchTransactionHistoryResponse> = sdkCall { continuation ->
        val network = PnoType.fromValue(pnoType)?.toSdkPnoType()
        if (network == null) {
            logger.error("fetchTransactionHistory: unsupported payment network $pnoType")
            continuation.resume(getErrorResponse(context.getString(R.string.something_went_wrong)))
            return@sdkCall
        }
        walletSdk?.fetchTransactionHistory(
            context = context,
            wearableAppInstanceId = wearableAppInstanceId,
            digitizationReferenceNumber = digitizationReferenceNumber,
            pnoType = network,
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    if (response is FetchTransactionHistoryResponse) {
                        if (response.isValidResponse()) {
                            continuation.resume(
                                getSuccessResponse(
                                    statusMessage = response.statusMessage.toString(),
                                    response = response
                                )
                            )
                            return
                        }
                        continuation.resume(getErrorResponse(response.statusMessage.toString()))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun onError(errorNbr: Int, errorMsg: String) {
                    logger.error("onError : $errorMsg")
                    continuation.resume(getErrorResponse(errorMsg))
                }
            })
    }

    /**
     * Creates a [UiCallback] for handling activation responses.
     * Resumes the provided continuation with a success result if the response is valid, or an error result otherwise.
     *
     * @param continuation Continuation to be resumed with the result.
     *
     * @return Configured [UiCallback] instance.
     */
    private fun createGetActivationCallback(continuation: CancellableContinuation<WalletSdkResult<GenerateAuthenticationCodeResponse>>): UiCallback =
        object : UiCallback {
            override fun <T : Any?> onSuccess(response: T) {
                super.onSuccess(response)
                if (response is GenerateAuthenticationCodeResponse) {
                    continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                } else {
                    continuation.resume(getErrorResponse(MyApplication.appContext.getString(R.string.no_response_data_received)))
                }
            }

            override fun <T : Any?> onError(response: T) {
                super.onError(response)
                val errorMessage = getErrorMessage(response)
                continuation.resume(getErrorResponse(errorMessage))
            }
        }

    /**
     * Creates a [UiCallback] for handling activation verification responses.
     * Resumes the provided continuation with a success result if the response is valid, or an error result otherwise.
     *
     * @param continuation Continuation to be resumed with the result.
     *
     * @return Configured [UiCallback] instance.
     */
    private fun createVerifyAuthenticationCodeCallback(continuation: CancellableContinuation<WalletSdkResult<VerifyAuthenticationCodeResponse>>): UiCallback =
        object : UiCallback {
            override fun <T : Any?> onSuccess(response: T) {
                super.onSuccess(response)
                if (response is VerifyAuthenticationCodeResponse) {
                    continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                } else {
                    continuation.resume(getErrorResponse(MyApplication.appContext.getString(R.string.no_response_data_received)))
                }
            }

            override fun <T : Any?> onError(response: T) {
                super.onError(response)
                val errorMessage = getErrorMessage(response)
                continuation.resume(getErrorResponse(errorMessage))
            }
        }

    /**
     * Generates authentication Code via the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult] using an activation callback.
     *
     * @param context Android context required by the SDK.
     * @param digitizationReferenceNumber Reference number for authentication Code generation.
     * @param wearableAppInstanceId Wearable app instance ID.
     * @param authenticationMethod The authentication method selected for generating the authentication code.
     *
     * @return Success with [GenerateAuthenticationCodeResponse] if authentication Code generation succeeds,
     * or error result if the operation fails.
     */
    suspend fun generateAuthenticationCode(
        context: Context,
        digitizationReferenceNumber: String,
        wearableAppInstanceId: String,
        authenticationMethod: AuthenticationMethod
    ): WalletSdkResult<GenerateAuthenticationCodeResponse> = sdkCall { continuation ->
        walletSdk?.generateAuthenticationCode(
            context = context,
            digitizationReferenceNumber = digitizationReferenceNumber,
            wearableAppInstanceId = wearableAppInstanceId,
            authenticationMethod = authenticationMethod,
            callback = createGetActivationCallback(continuation)
        )
    }

    /**
     * Verifies OTP via the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult] using an activation callback.
     *
     * @param context Android context required by the SDK.
     * @param digitizationReferenceNumber Reference number used for OTP.
     * @param wearableAppInstanceId Wearable app instance ID.
     * @param authenticationCode authentication code to verify.
     *
     * @return Success with [VerifyAuthenticationCodeResponse] if verification succeeds,
     * or error result if the operation fails.
     */
    suspend fun verifyAuthenticationCode(
        context: Context,
        digitizationReferenceNumber: String,
        wearableAppInstanceId: String,
        authenticationCode: String
    ): WalletSdkResult<VerifyAuthenticationCodeResponse> = sdkCall { continuation ->
        walletSdk?.verifyAuthenticationCode(
            context = context,
            digitizationReferenceNumber = digitizationReferenceNumber,
            wearableAppInstanceId = wearableAppInstanceId,
            authenticationCode = authenticationCode,
            callback = createVerifyAuthenticationCodeCallback(continuation)
        )
    }

    /**
     * Updates Transaction Notification receiving status.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param wearableAppInstanceId Wearable app instance ID.
     * @param digitizationReferenceNumber Digitization reference number.
     * @param enabled transaction notification receiving status.
     *
     * @return Success with [EnableTransactionNotificationResponse] if data is received,
     * or error result if the operation fails or response is invalid.
     */
    suspend fun enableTransactionNotification(
        context: Context,
        wearableAppInstanceId: String,
        digitizationReferenceNumber: String,
        enabled: Boolean
    ): WalletSdkResult<EnableTransactionNotificationResponse> = sdkCall { continuation ->
        walletSdk?.enableTransactionNotification(
            context = context,
            wearableAppInstanceId = wearableAppInstanceId,
            digitizationReferenceNumber = digitizationReferenceNumber,
            enabled = enabled,
            callback = object : UiCallback {
                override fun <T : Any?> onSuccess(response: T) {
                    if (response is EnableTransactionNotificationResponse) {
                        if (response.isValidResponse()) {
                            continuation.resume(
                                getSuccessResponse(
                                    statusMessage = response.statusMessage.toString(),
                                    response = response
                                )
                            )
                            return
                        }
                        continuation.resume(getErrorResponse(response.statusMessage.toString()))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                override fun onError(errorNbr: Int, errorMsg: String) {
                    logger.error("onError : $errorMsg")
                    continuation.resume(getErrorResponse(errorMsg))
                }
            })
    }

    /**
     * Initiates token redigitization via the wallet SDK.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult].
     *
     * @param context Android context required by the SDK.
     * @param digitizationReferenceNumber Digitization reference number of the card to redigitize.
     * @param wearableAppInstanceId Wearable application instance identifier.
     * @return [WalletSdkResult] containing [PrepareRedigitizeCardResponse] on success, or an error result on failure.
     */
    suspend fun prepareRedigitizeCard(
        context: Context,
        digitizationReferenceNumber: String,
        wearableAppInstanceId: String
    ): WalletSdkResult<PrepareRedigitizeCardResponse> = sdkCall { continuation ->
        walletSdk?.prepareRedigitizeCard(
            context = context,
            digitizationReferenceNumber = digitizationReferenceNumber,
            wearableAppInstanceId = wearableAppInstanceId,
            callback = object : UiCallback {
                /**
                 * Reports the initiate redigitize response, or an error when the response has another type.
                 *
                 * @param response The response of the SDK.
                 * @param <T> Type of the response.
                 */
                override fun <T : Any?> onSuccess(response: T) {
                    if (response is PrepareRedigitizeCardResponse) {
                        continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                /**
                 * Reports the error message of the initiate redigitize call.
                 *
                 * @param errorNbr Error number.
                 * @param errorMsg Error message.
                 */
                override fun onError(errorNbr: Int, errorMsg: String) {
                    logger.error("prepareRedigitizeCard error: $errorMsg")
                    continuation.resume(getErrorResponse(errorMsg))
                }
            }
        )
    }

    /**
     * Submits token redigitization via the wallet SDK, after the INSTALL script of the initiate response ran.
     * Suspends until the SDK responds and converts the callback result into a [WalletSdkResult]; the error number of
     * the SDK (see `RedigitizeErrorCode`) is kept in [WalletSdkResult.errorNumber].
     *
     * Nothing is read from the wearable here: the caller reads the CASD certificate after the
     * INSTALL script and passes it, together with the results of that script (tag 85/86 for MDES, sdScript for VTS).
     *
     * @param context Android context required by the SDK.
     * @param params What the call needs: card identifiers, the initiate response, the CASD certificate read after the
     *   INSTALL script, and the results of that script (sdScript for VTS, tag 85/86 for MDES).
     * @return [WalletSdkResult] containing [RedigitizeCardResponse] on success, or an error result on failure.
     */
    suspend fun redigitizeCard(
        context: Context,
        params: RedigitizeCardParams
    ): WalletSdkResult<RedigitizeCardResponse> = sdkCall { continuation ->
        walletSdk?.redigitizeCard(
            context = context,
            params = params,
            callback = object : UiCallback {
                /**
                 * Reports the redigitize response, or an error when the response has another type.
                 *
                 * @param response The response of the SDK.
                 * @param <T> Type of the response.
                 */
                override fun <T : Any?> onSuccess(response: T) {
                    if (response is RedigitizeCardResponse) {
                        continuation.resume(getSuccessResponse(response.statusMessage.toString(), response))
                    } else {
                        continuation.resume(getErrorResponse(context.getString(R.string.no_response_data_received)))
                    }
                }

                /**
                 * Reports the error message and number of the redigitize call.
                 *
                 * @param errorNbr Error number.
                 * @param errorMsg Error message.
                 */
                override fun onError(errorNbr: Int, errorMsg: String) {
                    logger.error("redigitizeCard error ($errorNbr): $errorMsg")
                    continuation.resume(getErrorResponse(errorMsg, errorNbr))
                }
            }
        )
    }

    /**
     * Performs a factory reset cleanup for a wearable device.
     *
     * Note: This method is currently unused while discussions are ongoing
     * regarding where and when factory reset cleanup should be invoked
     * in the workflow.
     *
     * This API notifies the backend that the Secure Element (SE) of the wearable
     * device has been wiped. It triggers the deletion of all associated payment
     * cards and tokens across supported card schemes and clears any pending
     * setup script tasks. The wearable remains paired with the user and retains
     * its current status, allowing it to be re-digitized.
     *
     * The operation can be safely repeated, including when no payment cards
     * or tokens remain to be deleted.
     *
     * @param context The application context used to perform the factory reset cleanup.
     * @param seId The Secure Element identifier of the wearable device.
     * @param wearableAppInstanceId The wearable application instance identifier associated with the device.
     * @return A [WalletSdkResult] containing [Unit] on successful completion,
     *         or an error response if the factory reset cleanup fails.
     */
    suspend fun performFactoryResetCleanup(
        context: Context,
        seId: String,
        wearableAppInstanceId: String
    ): WalletSdkResult<Unit> =
        sdkCall { continuation ->

            walletSdk?.performFactoryResetCleanup(
                context = context,
                seId = seId,
                wearableAppInstanceId = wearableAppInstanceId,
                callback = object : UiCallback {

                    override fun <T> onSuccess(result: T) {
                        if (!continuation.isActive) return

                        continuation.resume(
                            getFactoryResetCleanupResult(result, context)
                        )
                    }

                    override fun onError(errorNbr: Int, errorMsg: String) {
                        if (!continuation.isActive) return

                        logger.error("performFactoryResetCleanup: $errorMsg")
                        continuation.resume(getErrorResponse(errorMsg))
                    }
                }
            ) ?: continuation.resume(
                getErrorResponse(
                    context.getString(R.string.no_response_data_received)
                )
            )
        }

    /**
     * Parses and converts the factory reset cleanup result into a [WalletSdkResult].
     *
     * Validates the response type and its contents before determining
     * whether the operation was successful or failed.
     *
     * @param T The type of the raw result returned by the SDK callback.
     * @param result The raw result object returned by the SDK callback.
     * @param context The application context used to retrieve string resources
     *                when the response is invalid.
     * @return A [WalletSdkResult] containing [Unit] on success,
     *         or an error response if the result is invalid or unsuccessful.
     */
    private fun <T> getFactoryResetCleanupResult(result: T, context: Context): WalletSdkResult<Unit> {

        val response = result as? PerformFactoryResetCleanupResponse ?:
            return getErrorResponse(context.getString(R.string.no_response_data_received))

        return if (response.isValidResponse()) {
            getSuccessResponse(statusMessage = response.statusMessage.orEmpty(), response = Unit)
        } else {
            getErrorResponse(response.statusMessage.orEmpty())
        }
    }

    /**
     * Fetches the supported wearable models from the wallet SDK.
     *
     * Suspends until the SDK callback returns a result and converts it into a
     * [WalletSdkResult].
     *
     * @param context The Android context required by the SDK.
     * @return A [WalletSdkResult] containing [FetchWearableModelsResponse] on success,
     *         or an error response if the operation fails or the response is invalid.
     */
    suspend fun fetchWearableModels(context: Context): WalletSdkResult<FetchWearableModelsResponse> =
        sdkCall { continuation ->

            walletSdk?.fetchWearableModels(context = context, callback = object : UiCallback {

                    override fun <T> onSuccess(result: T) {
                        if (!continuation.isActive) return
                        continuation.resume(getWearableModelsResult(result, context))
                    }

                    override fun onError(errorNbr: Int, errorMsg: String) {
                        if (!continuation.isActive) return
                        logger.error("fetchWearableModels: $errorMsg")
                        continuation.resume(getErrorResponse(errorMsg))
                    }
                }
            ) ?: continuation.resume(
                getErrorResponse(context.getString(R.string.no_response_data_received))
            )
        }

    /**
     * Parses and converts the wearable models result into a [WalletSdkResult].
     *
     * Validates the response type and its contents before determining
     * whether the operation was successful or failed.
     *
     * @param T The type of the raw result returned by the SDK callback.
     * @param result The raw response object returned by the SDK callback.
     * @param context The Android context used to retrieve string resources
     *                when the response is invalid.
     * @return A [WalletSdkResult] containing [FetchWearableModelsResponse] on success,
     *         or an error response if the result is invalid or unsuccessful.
     */
    private fun <T> getWearableModelsResult(result: T, context: Context): WalletSdkResult<FetchWearableModelsResponse> {

        val response = result as? FetchWearableModelsResponse ?:
            return getErrorResponse(
                context.getString(R.string.no_response_data_received)
            )

        return if (response.isValidResponse()) {
            getSuccessResponse(statusMessage = response.statusMessage.orEmpty(), response = response)
        } else {
            getErrorResponse(response.statusMessage.orEmpty())
        }
    }

    /**
     * Fetches Secure Element (SE) setup scripts from the backend.
     *
     * Retrieves the CPLC IC type ID and SE group ID from preferences and validates
     * that the value is not blank before initiating the SDK request.
     *
     * Suspends until the SDK callback returns a result and converts it into a
     * [WalletSdkResult].
     *
     * @param context The Android context required by the SDK.
     * @return A [WalletSdkResult] containing [FetchSetupScriptsResponse] on success,
     *         or an error response if the CPLC IC type ID is missing,
     *         the operation fails, or the response is invalid.
     */
    suspend fun fetchSetupScripts(context: Context): WalletSdkResult<FetchSetupScriptsResponse> =
        sdkCall { continuation ->

            val cplcIcTypeIdAndSeGroupId = StorageRepository.readString(PreferenceKey.CPLC_SE_TYPE_GROUP)
            if (cplcIcTypeIdAndSeGroupId.isBlank()) {
                continuation.resume(getErrorResponse(context.getString(R.string.invalid_cplc_ic_type_se_group_id)))
                return@sdkCall
            }

            walletSdk?.fetchSetupScripts(
                context = context,
                cplcIcTypeIdAndSeGroupId = cplcIcTypeIdAndSeGroupId,
                callback = object : UiCallback {

                    override fun <T> onSuccess(result: T) {
                        if (!continuation.isActive) return
                        continuation.resume(getSetupScriptsResult(result, context))
                    }

                    override fun onError(errorNbr: Int, errorMsg: String) {
                        if (!continuation.isActive) return
                        logger.error("fetchSetupScripts: $errorMsg")
                        continuation.resume(getErrorResponse(errorMsg))
                    }
                }
            ) ?: continuation.resume(
                getErrorResponse(context.getString(R.string.no_response_data_received))
            )
        }

    /**
     * Parses and converts the setup scripts result into a [WalletSdkResult].
     *
     * Validates the response type and its contents before determining
     * whether the operation was successful or failed.
     *
     * @param T The type of the raw result returned by the SDK callback.
     * @param response The raw result object returned by the SDK callback.
     * @param context The Android context used to retrieve string resources
     *                when the response is invalid.
     * @return A [WalletSdkResult] containing [FetchSetupScriptsResponse] on success,
     *         or an error response if the result is invalid or unsuccessful.
     */
    private fun <T> getSetupScriptsResult(response: T, context: Context): WalletSdkResult<FetchSetupScriptsResponse> {

        val setupScriptsResponse = response as? FetchSetupScriptsResponse
            ?: return getErrorResponse(context.getString(R.string.no_response_data_received))

        return if (setupScriptsResponse.isValidResponse()) {
            getSuccessResponse(
                statusMessage = setupScriptsResponse.statusMessage.orEmpty(),
                response = setupScriptsResponse
            )
        } else {
            getErrorResponse(setupScriptsResponse.statusMessage.orEmpty())
        }
    }
}
