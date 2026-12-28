// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: LoginFragment.kt manages user authentication, handling both email/password and Google sign-in flows.
 * It validates inputs, requests necessary permissions, and interacts with SecoraWalletSDK for login.
 * and provides dynamic environment and URL configuration options.
 **/
package com.infineon.secora.wallet.ui.fragment

import android.app.KeyguardManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.credentials.CredentialManager
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.infineon.secora.iwearable.IOdmSharedLink
import com.infineon.secora.wallet.PayExternalLaunch
import com.infineon.secora.wallet.PaySharedSecoraBridge
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.client.data.models.common.UserLoginResponse
import com.infineon.secora.wallet.client.operations.middleware.service.SecoraWalletSDK
import com.infineon.secora.wallet.client.util.AppDispatchers
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.databinding.FragmentAuthLoginBinding
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.domain.walletsdk.WalletSdkPreferenceBridge
import com.infineon.secora.wallet.oidc.OIDCFLowHelper.peekJwtClaim
import com.infineon.secora.wallet.domain.walletsdk.WalletSdkResult
import com.infineon.secora.wallet.firebase.FirebaseManager
import com.infineon.secora.wallet.logger.ApplicationLogger
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.oidc.CognitoSignInFlowCoordinator
import com.infineon.secora.wallet.oidc.GoogleSignInFlowCoordinator
import com.infineon.secora.wallet.oidc.MicrosoftSignInFlowCoordinator
import com.infineon.secora.wallet.oidc.OIDCFLowHelper.OidcLoginType
import com.infineon.secora.wallet.oidc.OIDCFLowHelper.isValidPassword
import com.infineon.secora.wallet.oidc.OIDCFLowHelper.validateEmailCredentials
import com.infineon.secora.wallet.ui.home.MainActivity
import com.infineon.secora.wallet.utils.Utils.isNetworkAvailable
import com.infineon.secora.wallet.utils.constants.BundleKey
import com.infineon.secora.wallet.utils.constants.Constants.SUCCESS
import com.infineon.secora.wallet.utils.helper.PasswordVisibilityHelper
import com.infineon.secora.wallet.utils.helper.UIHelper
import com.infineon.secora.wallet.utils.hostedui.HostedUIColorFactory
import com.infineon.secora.wallet.utils.hostedui.HostedUILanguage
import com.infineon.secora.wearable.SecoraWearableSDK
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * LoginFragment is used for login
 *
 */
class LoginFragment : BaseFragment() {

    private val logger: ApplicationLogger = getApplicationLogger(this::class.java.simpleName)
    private lateinit var binding: FragmentAuthLoginBinding
    private lateinit var activity: MainActivity
    private lateinit var currentPermission: String
    private lateinit var credentialManager: CredentialManager
    private var selectedOidcType: OidcLoginType = OidcLoginType.NONE

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                handleNextPermission(selectedOidcType)
            } else {
                showToast("$currentPermission " + getString(R.string.permission_denied))
            }
        }

    private val requiredPermissions = emptyList<String>()
    private var permissionIndex = 0
    private var enableBackPress = false

    /**
     * onCreateView method is used to inflate the layout for this fragment
     *
     * @param inflater
     * @param container
     * @param savedInstanceState
     * @return
     */
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        // Inflate the layout for this fragment
        binding = FragmentAuthLoginBinding.inflate(inflater, container, false)
        activity = (requireActivity() as MainActivity)
        activity.binding.toolbar.profileIcon.visibility = View.GONE
        credentialManager = CredentialManager.create(requireContext())
        dismissKeyboardOnTap(requireActivity(), binding.root)
        initListeners()
        setupBackPressedCallback()
        val walletSdkVersion = SecoraWalletSDK.getInstance()?.getSDKVersion()
        val wearableSdkVersion = SecoraWearableSDK.getInstance().getSDKVersion()
        logger.debug("Using walletSdkVersion : $walletSdkVersion")
        logger.debug("Using wearableSdkVersion : $wearableSdkVersion")
        return binding.root
    }

    /**
     * retrieve fcm token before calling login api.
     *
     * @param challenge Attestation challenge pre-fetched for the Google OIDC nonce binding, if
     *   any; carried through to [walletServerLoginFlow] so the same value is also sent as the
     *   login request's `challenge` field. Null for Microsoft/Cognito, which don't pre-fetch one.
     */
    private fun retrieveFcmToken(email: String, challenge: String? = null) {

        val fcmToken = StorageRepository.readString(PreferenceKey.FCM_TOKEN)
        if (fcmToken.isNotEmpty()) {
            logger.debug("fcm :: login token present")
            walletServerLoginFlow(email, fcmToken, challenge)
            return
        }
        FirebaseManager.fetchToken(
            { token ->
                logger.debug("fcm :: login Token: ${token.takeLast(6)}")
                StorageRepository.saveString(PreferenceKey.FCM_TOKEN, token)
                walletServerLoginFlow(email, token, challenge)
            }, { error ->
                statusDialog(activity, getString(R.string.failed_to_fetch_fcm_token))
                activity.showLoading(false, "")
                logger.debug("fcm :: login Token failed to fetch: $error")
            })
    }

    /**
     * Handles back press action events.
     *
     */
    private fun setupBackPressedCallback() {
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (PayExternalLaunch.isHostLaunch()) {
                        PayExternalLaunch.finishWalletKeepingHostBle(activity)
                        return
                    }
                    if (!enableBackPress) {
                        enableBackPress = true
                        return
                    }
                    activity.finish()
                }
            })
    }

    /**
     *  onViewCreated method is used to initialize the views for this fragment
     *
     * @param view
     * @param savedInstanceState
     */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        activity.binding.toolbar.profileIcon.visibility = View.GONE
    }

    /**
     * Validates login form inputs and initiates the Cognito
     * sign-in flow when all validations pass.
     */
    private fun handleLoginButtonClickEvent() {
        if (!validateEmailCredentials(requireContext(), binding.etUsername)) {
            return
        }
        if (!isValidPassword(requireContext(), binding.etPassword.text.toString())) {
            return
        }
        handleOidcLogin(OidcLoginType.COGNITO_LOGIN)
    }

    /**
     * Toggles visibility of the login password field and updates
     * the visibility icon while preserving the cursor position.
     */
    private fun handleLoginPasswordVisibilityToggle() {
        PasswordVisibilityHelper.toggle(binding.etPassword, binding.ivToggleEye)
    }

    /**
     * Initializes click listeners for UI elements within this fragment.
     * Handles navigation, login flows (Google and email), and validations.
     */
    private fun initListeners() {

        binding.btnGoogleLogin.setOnClickListener {
            handleOidcLogin(OidcLoginType.GOOGLE_LOGIN)
        }

        binding.btnLogin.setOnClickListener {
            handleLoginButtonClickEvent()
        }

        binding.btnMicrosoftLogin.setOnClickListener {
          handleOidcLogin(OidcLoginType.MICROSOFT_LOGIN)
        }

        binding.tvRegister.setOnClickListener {
            handleOidcLogin(OidcLoginType.COGNITO_REGISTER)
        }

        binding.ivToggleEye.setOnClickListener {
            handleLoginPasswordVisibilityToggle()
        }

        binding.tvForgotPassword.setOnClickListener {
            handleOidcLogin(OidcLoginType.COGNITO_FORGOT_PWD)
        }

        binding.textviewOem.setOnClickListener {
            navigateToOemFragment()
        }

        binding.pencil.setOnClickListener {
            navigateToOemFragment()
        }
    }

    /**
     * Whether the device has a secure lock screen (PIN, pattern, password or biometric-backed lock).
     */
    private fun isDeviceLockSecure(): Boolean =
        requireContext().getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /** Handles the Google login button click */
    private fun handleOidcLogin(oidcLoginType: OidcLoginType) {
        val isSignInFlow = oidcLoginType != OidcLoginType.COGNITO_REGISTER &&
            oidcLoginType != OidcLoginType.COGNITO_FORGOT_PWD
        if (isSignInFlow && !isDeviceLockSecure()) {
            statusDialog(requireActivity(), getString(R.string.device_lock_required_message))
            return
        }
        selectedOidcType = oidcLoginType

        when {
            !isNetworkAvailable(requireContext()) -> {
                activity.showLoading(false, "")
                confirmDataDialog(getString(R.string.data_enable))
            }

            else -> startSequentialPermissionCheck(oidcLoginType)
        }
    }

    /** Navigates to the OEM fragment and hides the profile icon */
    private fun navigateToOemFragment() {
        findNavController().navigate(R.id.oemFragment)
        activity.binding.toolbar.profileIcon.visibility = View.GONE
    }

    /**
     * Navigates the user to the appropriate screen based on wallet pin status.
     */
    private fun navigateBasedOnWalletPin() {
        if (!::activity.isInitialized || activity.isFinishing) return

        val walletPin = StorageRepository.readString(PreferenceKey.WALLET_PIN)

        activity.runOnUiThread {
            activity.requestWalletBiometricAfterLogin()
            if (walletPin.isEmpty()) {
                findNavController().navigate(R.id.createwalletpin)
            } else {
                findNavController().navigate(R.id.enterWalletPin)
            }
        }
    }

    /**
     * Completes the wallet server login.
     *
     * Reads the stored ID token and sends it with the e-mail, FCM token and challenge through
     * [WalletRepository.userLogin]. On success it continues to the wallet PIN screens; otherwise it hides
     * the loader and shows an error dialog.
     *
     * @param email The user's e-mail address.
     * @param fcmToken The FCM token registered for push notifications.
     * @param challenge The attestation challenge sent as the login `challenge`, or null.
     */
    private fun walletServerLoginFlow(email: String, fcmToken: String, challenge: String? = null) {
        lifecycleScope.launch {
            if (!::activity.isInitialized || activity.isFinishing) return@launch
            val idToken = StorageRepository.readString(PreferenceKey.JWT_TOKEN)
            if (idToken.isBlank()) {
                activity.showLoading(false, "")
                statusDialog(activity, getString(R.string.user_session_expired))
                return@launch
            }
            WalletSdkPreferenceBridge.prepareForWalletLogin(activity, idToken)
            peekJwtClaim(idToken, "iss")?.let { iss ->
                logger.debug("wallet userLogin :: id token iss=$iss")
            }
            val sdkResult = requestWalletServerLogin(email, idToken, fcmToken, challenge)
            withContext(AppDispatchers.MAIN) {
                handleWalletServerLoginResult(sdkResult, email)
            }
        }
    }

    /**
     * Calls the wallet server login.
     *
     * The SDK always uses the attested login, for every kind of ID token.
     *
     * @param email The user's e-mail address.
     * @param idToken The stored OIDC ID token.
     * @param fcmToken The FCM token registered for push notifications.
     * @param challenge The attestation challenge sent as the login `challenge`, or null.
     * @return The SDK result of the login call.
     */
    private suspend fun requestWalletServerLogin(
        email: String,
        idToken: String,
        fcmToken: String,
        challenge: String?
    ): WalletSdkResult<UserLoginResponse> {
        return WalletRepository.userLogin(
            context = activity,
            idToken = idToken,
            fcmToken = fcmToken,
            challenge = challenge,
            email = email
        )
    }

    /**
     * Shows the outcome of the wallet server login: continues to the PIN screens on success, otherwise hides the
     * loader and shows the error. Must run on the main thread.
     *
     * @param sdkResult The SDK result of the login call.
     * @param email The user's e-mail address.
     */
    private fun handleWalletServerLoginResult(sdkResult: WalletSdkResult<UserLoginResponse>, email: String) {
        if (!sdkResult.isSuccess) {
            activity.showLoading(false, "")
            preserveHostSharedBleAfterAuthFailure()
            statusDialog(activity, formatWalletLoginErrorMessage(sdkResult.errorMessage))
            return
        }
        val response = sdkResult.response
        if (response == null) {
            activity.showLoading(false, "")
            preserveHostSharedBleAfterAuthFailure()
            statusDialog(activity, getString(R.string.no_response_data_received))
            return
        }
        handleWalletServerLoginSuccess(response.statusMessage.orEmpty(), email)
    }

    /**
     * Keeps the Fission host GATT up after a failed wallet login so error/reconnect paths do not
     * release the shared SECORA transport or spawn a second GATT.
     */
    private fun preserveHostSharedBleAfterAuthFailure() {
        if (!PayExternalLaunch.isHostLaunch()) return
        val mac = StorageRepository.readString(PreferenceKey.SELECTED_DEVICE_ADDRESS).trim()
        val seId = StorageRepository.readString(PreferenceKey.DEVICE_SE_ID).trim()
        val protocol = BluetoothStateManager.activeProtocol
        if (protocol is IOdmSharedLink && protocol.isConnected && mac.isNotEmpty()) {
            BluetoothStateManager.registerHostProtocol(
                protocol,
                mac,
                seId.takeIf { it.isNotEmpty() }
            )
            return
        }
        if (PaySharedSecoraBridge.sharedSecoraNeedsRecovery()) {
            PaySharedSecoraBridge.ensureReady(
                onReady = { logger.debug("login fail: shared SECORA recovered on host BLE") },
                onFailure = { logger.debug("login fail: shared SECORA recovery skipped: $it") }
            )
        }
    }

    /**
     * Handles a successful Wallet Server login response.
     *
     * @param statusMessage The statusMessage from response object returned from the Google login process.
     */
    private fun handleWalletServerLoginSuccess(statusMessage: String, email: String) {
        if (statusMessage.equals(SUCCESS, ignoreCase = true)) {
            if (email.isNotEmpty()) {
                StorageRepository.saveString(PreferenceKey.EMAIL_ID, email)
            }
            setScreenConfiguration()
            saveLoginDateTime()
            navigateBasedOnWalletPin()
        } else {
            activity.showLoading(false, "")
            preserveHostSharedBleAfterAuthFailure()
            statusDialog(activity, formatWalletLoginErrorMessage(statusMessage))
        }
    }

    /**
     * Explains USER_SERVICE_LOGIN_00014 (OIDC issuer not registered on the wallet backend for this OEM/env).
     */
    private fun formatWalletLoginErrorMessage(message: String?): String {
        val raw = message.orEmpty()
        if (!raw.contains("00014", ignoreCase = true) &&
            !raw.contains("issuer", ignoreCase = true)
        ) {
            return raw.ifEmpty { getString(R.string.no_response_data_received) }
        }
        val iss = peekJwtClaim(
            StorageRepository.readString(PreferenceKey.JWT_TOKEN),
            "iss"
        ).orEmpty().ifEmpty { "(unknown)" }
        return getString(R.string.wallet_login_oidc_issuer_mismatch, iss)
    }

    /**
     * This function will call setScreenConfiguration of SecoraWalletSDK to set Hosted Screen Settings
     * Based on this hosted UI will be displayed.
     */
    private fun setScreenConfiguration() {
        lifecycleScope.launch {
            if (activity.isFinishing) return@launch
            WalletRepository.setScreenConfiguration(
                context = activity,
                language = HostedUILanguage.ENGLISH,
                colorConfig = HostedUIColorFactory.colorConfig()
            )
        }
    }

    /**
     * startSequentialPermissionCheck(): start sequential permission check
     *
     */
    private fun startSequentialPermissionCheck(oidcLoginType: OidcLoginType) {
        permissionIndex = 0
        handleNextPermission(oidcLoginType)
    }

    /**
     * handleNextPermission(): handle next permission
     *
     */
    private fun handleNextPermission(oidcLoginType: OidcLoginType) {
        if (permissionIndex < requiredPermissions.size) {
            currentPermission = requiredPermissions[permissionIndex]
            if (!checkPermission(currentPermission)) {
                permissionLauncher.launch(currentPermission)
            } else {
                permissionIndex++
                handleNextPermission(oidcLoginType)
            }
        } else {
            UIHelper.hideKeyboard(requireView(), requireContext())
            requireActivity().window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            // Amplify Auth, Credential Manager, and UI must run on the main thread; IO here broke sign-in callbacks.
            lifecycleScope.launch {
                when (oidcLoginType) {
                    OidcLoginType.COGNITO_REGISTER -> navigateToRegisterScreen()
                    OidcLoginType.COGNITO_FORGOT_PWD -> navigateToResetPasswordScreen()
                    OidcLoginType.GOOGLE_LOGIN -> handleGoogleOidcFlow()
                    OidcLoginType.COGNITO_LOGIN -> handleCognitoLoginOidcFlow()
                    OidcLoginType.MICROSOFT_LOGIN -> handleMicrosoftLoginOidcFlow()
                    else -> {
                        statusDialog(requireActivity(), getString(R.string.invalid_operation))
                    }
                }
            }
        }
    }

    /**
     * Initiates the Google Sign-In authentication flow.
     *
     * Authenticates the user through Google Identity Services and
     * proceeds with wallet server login upon successful authentication.
     *
     * Fetches the attestation challenge first and binds it as the Google ID token's `nonce`,
     * then carries that exact same challenge through to the login call — so the OIDC sign-in
     * and the attestation are provably tied together. If the
     * challenge fetch fails, sign-in still proceeds without a nonce rather than blocking login.
     */
    private suspend fun handleGoogleOidcFlow() {
        activity.showLoading(true, getString(R.string.verify_identity))
        WalletSdkPreferenceBridge.clearStaleWalletSessionInSdk(requireContext())
        val challenge = WalletRepository.fetchAttestationChallenge(requireContext())
        GoogleSignInFlowCoordinator.loginWithGoogle(
            context = requireActivity(),
            nonce = challenge,
            onSuccess = { email ->
                retrieveFcmToken(email, challenge)
            },
            onFailure = { errorMessage ->
                activity.showLoading(false, "")
                statusDialog(requireActivity(), errorMessage)
            }
        )
    }

    /**
     * Starts the Microsoft login flow after validating any existing user session.
     */
    private fun handleMicrosoftLoginOidcFlow() {
        activity.showLoading(true, getString(R.string.verify_identity))
        MicrosoftSignInFlowCoordinator.checkUserSession({ isUserFound ->
            if (isUserFound) {
                proceedWithMicrosoftLogOutFlow()
            } else {
                proceedWithMicrosoftLoginFlow()
            }
        }, { errorMessage ->
            activity.runOnUiThread {
                activity.showLoading(false, "")
                statusDialog(requireActivity(), errorMessage)
            }

        })
    }

    /**
     * Performs Microsoft user authentication.
     */
    private fun proceedWithMicrosoftLoginFlow() {
        MicrosoftSignInFlowCoordinator.login(requireActivity(), { email ->
            retrieveFcmToken(email)
        }, { errorMessage ->
            activity.runOnUiThread {
                activity.showLoading(false, "")
                statusDialog(requireActivity(), errorMessage)
            }

        })
    }

    /**
     * Performs Microsoft user logout.
     */
    private fun proceedWithMicrosoftLogOutFlow() {
        MicrosoftSignInFlowCoordinator.logout({
            proceedWithMicrosoftLoginFlow()
        }, { errorMessage ->
            activity.runOnUiThread {
                activity.showLoading(false, "")
                statusDialog(requireActivity(), errorMessage)
            }

        })
    }

    /**
     * Starts the Cognito login flow after validating any existing user session.
     */
    private fun handleCognitoLoginOidcFlow() {
        activity.showLoading(true, getString(R.string.verify_identity))
        validateUserSession({
            proceedWithCognitoLoginFlow()
        })
    }

    /**
     * Performs Cognito user authentication using the provided
     * username and password credentials.
     */
    private fun proceedWithCognitoLoginFlow() {

        val userName = binding.etUsername.text.toString()
        val password = binding.etPassword.text.toString()
        CognitoSignInFlowCoordinator.signIn(
            userName, password, { isSuccess ->
                if (!isSuccess) {
                    handleResendConfirmationCodeFlow(
                        userName, {
                            activity.runOnUiThread {
                                activity.showLoading(false, "")
                                val bundle = Bundle().apply {
                                    putString(BundleKey.USERNAME, userName)
                                    putString(BundleKey.OPERATION_TYPE, OidcLoginType.COGNITO_LOGIN.name)
                                }
                                findNavController().navigate(
                                    R.id.verifyCodeFragment, bundle
                                )
                            }
                        },
                        { errorMessage ->
                            activity.runOnUiThread {
                                activity.showLoading(false, "")
                                statusDialog(requireActivity(), errorMessage)
                            }
                        })
                    return@signIn
                }
                activity.runOnUiThread {
                    handleCognitoSuccessFlow()
                }
            },
            { errorMessage ->
                activity.runOnUiThread {
                    activity.showLoading(false, "")
                    statusDialog(requireActivity(), errorMessage)
                }

            })
    }

    /**
     * Completes the Cognito authentication process by retrieving
     * token details and initiating wallet server authentication.
     */
    private fun handleCognitoSuccessFlow() {
        CognitoSignInFlowCoordinator.fetchTokenDetails({ email ->
            retrieveFcmToken(email)
        }, { errorMessage ->
            activity.runOnUiThread {
                activity.showLoading(false, "")
                statusDialog(requireActivity(), errorMessage)
            }
        })
    }

    /**
     * Navigates to the register screen.
     */
    private fun navigateToRegisterScreen() {
        findNavController().navigate(
            R.id.registerFragment
        )
    }

    /**
     * Navigates to the password reset screen and initializes
     * the first step of the reset workflow.
     */
    private fun navigateToResetPasswordScreen() {
        findNavController().navigate(
            R.id.forgotPasswordFragment
        )
    }

}
