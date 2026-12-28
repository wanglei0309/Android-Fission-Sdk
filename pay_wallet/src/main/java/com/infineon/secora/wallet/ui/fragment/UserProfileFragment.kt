// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: ProfileFragment.kt manages the user’s profile information — including name, email, and profile picture.
 * It allows users to edit their username, capture or select a profile photo, and preview it in full view.
 **/
package com.infineon.secora.wallet.ui.fragment

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.bumptech.glide.Glide
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.databinding.DialogProfileImagePreviewBinding
import com.infineon.secora.wallet.databinding.DialogCommonMessageBinding
import com.infineon.secora.wallet.databinding.FragmentProfileUserBinding
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.logger.ApplicationLogger
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.ui.home.MainActivity
import com.infineon.secora.wallet.utils.StringUtils.isEmptyString
import com.infineon.secora.wallet.utils.helper.showSecure
import com.infineon.secora.wallet.utils.constants.Constants.SUCCESS
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

/**
 * ProfileFragment: This fragment is used to show the profile of the user.
 *
 */
class UserProfileFragment : BaseFragment() {

    private val logger: ApplicationLogger = getApplicationLogger(this::class.java.simpleName)

    private lateinit var binding: FragmentProfileUserBinding
    private lateinit var imageUri: Uri
    private lateinit var activity: MainActivity

    private var email: String = ""
    private var profileImage: String = ""
    private var username: String = ""
    private lateinit var toolbarEditView: TextView
    private var isEditMode = false

    companion object {
        private const val TAG = "watcher_added"
    }

    /**
     * Launcher to handle capturing a photo using the device's camera.
     *
     * This uses [ActivityResultContracts.TakePicture] to capture an image
     * and store it in the location specified by `imageUri`.
     */
    private val cameraLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            if (success) {
                try {
                    // Use the same imageUri that was passed to the camera intent
                    StorageRepository.saveString(PreferenceKey.PROFILE_IMAGE, imageUri.toString())

                    Glide.with(requireActivity())
                        .load(imageUri)
                        .circleCrop()
                        .into(binding.profileIcon)

                } catch (e: Exception) {
                    logger.noStackTraceLog("CameraLauncher ", e)
                }
            }
        }

    /**
     * Launcher to handle selecting an image from the system Photo Picker.
     *
     * Photo Picker does not require [android.Manifest.permission.READ_MEDIA_IMAGES].
     * The selected image is copied into the app’s cache directory and stored via FileProvider.
     */
    private val galleryLauncher =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let {
                val inputStream = requireContext().contentResolver.openInputStream(it)
                val uniqueFileName = "profile_image_${System.currentTimeMillis()}.jpg"
                val file = File(requireContext().cacheDir, uniqueFileName)
                val outputStream = FileOutputStream(file)
                inputStream?.copyTo(outputStream)
                inputStream?.close()
                outputStream.close()

                val savedUri = FileProvider.getUriForFile(
                    requireContext(),
                    "${requireContext().packageName}.provider",
                    file
                )

                StorageRepository.saveString(PreferenceKey.PROFILE_IMAGE, savedUri.toString())
                Glide.with(requireContext())
                    .load(savedUri)
                    .circleCrop()
                    .into(binding.profileIcon)
            }
        }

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
        binding = FragmentProfileUserBinding.inflate(inflater, container, false)
        activity = requireActivity() as MainActivity
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(true)

        email = StorageRepository.readString(PreferenceKey.EMAIL_ID)
        profileImage = StorageRepository.readString(PreferenceKey.PROFILE_IMAGE)
        username = StorageRepository.readString(PreferenceKey.USER_NAME)
        loadSavedImage()

        if (!isEmptyString(username)) {
            binding.username.setText(username.substringBefore("@"))
            binding.username.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    R.color.darkGrey
                )
            )
        } else {
            binding.username.hint = getString(R.string.enter_name)
        }

        binding.email.text = StorageRepository.readString(PreferenceKey.EMAIL_ID)
        binding.email.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                R.color.darkGrey
            )
        )

        toolbarEditView = activity.findViewById(R.id.tv_toolbar_edit)
        setEditMode(false)

        // Enables profile editing and displays the keyboard.
        toolbarEditView.setOnClickListener {
            setEditMode(true)
            editUserName()
            loadSavedImage()
            showKeyboard(binding.username)
        }

        binding.ivCameraOverlay.setOnClickListener {
            if (isEditMode) {
                checkPermissionsAndOpenOptions()
            }
        }

        binding.profileIcon.setOnClickListener {
            if (!isEditMode) {
                showImagePreview()
            }
        }

        binding.username.setOnClickListener {
            if (binding.username.isFocusable) {
                showKeyboard(binding.username)
            }
        }
        handleLogoutButtonEvent()
        dismissKeyboardOnTap(requireActivity(), binding.root)
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBackPressed()
                }
            })
        return binding.root
    }

    /**
     * This method handles the logout button click event.
     *
     */
    fun handleLogoutButtonEvent() {
        binding.btnLogout.setOnClickListener {
            if (isEditMode) {
                val editedUsername = binding.username.text.toString().trim()

                if (editedUsername.isEmpty()) {
                    binding.username.error = getString(R.string.enter_name)
                    binding.username.requestFocus()
                    return@setOnClickListener
                }

                StorageRepository.saveString(
                    PreferenceKey.USER_NAME,
                    editedUsername
                )
                username = editedUsername

                hideKeyboard(binding.root)
                setEditMode(false)
                loadSavedImage()
            } else {
                logoutDialog()
            }
        }
    }


    /**
     * Handles the logout flow: asks for confirmation, calls the server logout and then always logs the user out on
     * this device. The Wallet SDK wipes its session data whatever the server answers, and
     * [navigateToLoginScreen] wipes the app data, so a failed or offline call no longer keeps the user logged in.
     */
    private fun logoutDialog() {
        val dialogBindingView = DialogCommonMessageBinding.inflate(layoutInflater)
        val alertDialog = AlertDialog.Builder(requireContext())
            .setView(dialogBindingView.root)
            .create()

        dialogBindingView.txtOK.text = getString(R.string.ok)
        dialogBindingView.txtCancel.text = getString(R.string.cancel)
        dialogBindingView.txtMessage.text = getString(R.string.logout_confirmation)

        dialogBindingView.txtCancel.setOnClickListener {
            alertDialog.dismiss()
        }
        dialogBindingView.txtOK.setOnClickListener {
            alertDialog.dismiss()

            lifecycleScope.launch {
                if (!::activity.isInitialized || activity.isFinishing) return@launch

                activity.showLoading(true, getString(R.string.text_please_wait))
                val sdkResult = WalletRepository.userLogout(activity)
                activity.showLoading(false, "")

                if (!sdkResult.isSuccess || !sdkResult.statusMessage.equals(SUCCESS, ignoreCase = true)) {
                    logger.debug("logout: server call failed, logging out on this device only")
                }
                navigateToLoginScreen(getString(R.string.logout_success))

            }
        }

        alertDialog.showSecure()
    }

    /**
     * editUserName(): This method is used to edit the username.
     *
     */
    fun editUserName() {
        binding.username.apply {
            isFocusable = true
            isFocusableInTouchMode = true
            isCursorVisible = true
            requestFocus()
            setSelection(text?.length ?: 0)
            hint = ""
        }

    }

    /**
     * Updates the profile screen UI based on the current edit mode.
     *
     * Controls the toolbar Edit button, Save/Logout button text,
     * camera overlay visibility, and username field editability.
     *
     * @param enable True to enable edit mode, false to enable view mode.
     */
    private fun setEditMode(enable: Boolean) {
        isEditMode = enable

        toolbarEditView.visibility = if (enable) View.GONE else View.VISIBLE
        toolbarEditView.text = getString(R.string.text_edit)

        binding.txtLogout.text = getString(
            if (enable) R.string.save else R.string.btn_logout
        )

        binding.ivCameraOverlay.visibility =
            if (enable) View.VISIBLE else View.GONE

        binding.username.apply {
            isFocusable = enable
            isFocusableInTouchMode = enable
            isCursorVisible = enable

            if (enable) {
                requestFocus()
                setSelection(text?.length ?: 0)
                setTextColor(ContextCompat.getColor(requireContext(), R.color.light_black))
            } else {
                clearFocus()
                setTextColor(ContextCompat.getColor(requireContext(), R.color.darkGrey))
            }
        }
    }

    /**
     * This method is used to check the permissions and open the options.
     *
     */

    /**
     * Opens the image source dialog. Gallery uses the system Photo Picker (no storage permission).
     * Camera permission is requested only when the user chooses Camera.
     */
    private fun checkPermissionsAndOpenOptions() {
        showImageSourceDialog()
    }

    /**
     * This method is used to show the image source dialog.
     *
     */
    private fun showImageSourceDialog() {
        AlertDialog.Builder(
            requireContext(),
            androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert
        )
            .setTitle(getString(R.string.text_choose_image))
            .setItems(arrayOf(getString(R.string.text_camera), getString(R.string.text_gallery))) { _, which ->
                when (which) {
                    0 -> launchCamera()
                    1 -> openGallery()
                }
            }
            .create()
            .showSecure(keepWindowBackground = true)
    }

    /**
     * Opens the system camera app to take a profile photo.
     *
     * The picture is taken by the system camera app and written to a FileProvider uri in the app cache,
     * so this app does not need the CAMERA permission.
     */
    private fun launchCamera() {
        val uniqueFileName = "profile_image_${System.currentTimeMillis()}.jpg"
        val imageFile = File(requireContext().cacheDir, uniqueFileName)
        imageUri = FileProvider.getUriForFile(
            requireContext(),
            "${requireContext().packageName}.provider",
            imageFile
        )
        cameraLauncher.launch(imageUri)
    }

    /**
     * Opens the system Photo Picker for image selection (no READ_MEDIA_IMAGES required).
     */
    private fun openGallery() {
        galleryLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    /**
     * Load saved image
     *
     */
    private fun loadSavedImage() {
        username = StorageRepository.readString(PreferenceKey.USER_NAME)
        profileImage = StorageRepository.readString(PreferenceKey.PROFILE_IMAGE)
            when {
                isEditMode -> {
                    Glide.with(requireActivity()).clear(binding.profileIcon)
                    binding.profileIcon.setImageBitmap(createProfileEmptyCircleBitmap())
                }
                !isEmptyString(profileImage) -> {
                    val uriString = profileImage

                    if (uriString.isNotEmpty()) {
                        try {
                            val savedUri = uriString.toUri()
                            Glide.with(requireActivity())
                                .load(savedUri)
                                .circleCrop()
                                .into(binding.profileIcon)
                        } catch (e: Exception) {
                            logger.noStackTraceLog("LoadSavedImage ", e)
                        }
                    }
                }

                !isEmptyString(username) -> {
                    binding.profileIcon.setImageBitmap(
                        createProfileInitialsBitmap(username)
                    )
                }

                !isEmptyString(email) -> {
                    binding.profileIcon.setImageBitmap(
                        createProfileInitialsBitmap(email.substringBefore("@"))
                    )
                }

                else -> {
                    binding.profileIcon.setImageBitmap(createProfileEmptyCircleBitmap())
                }
            }
    }

    /**
     * Creates a circular bitmap with light grey background (#EEEDED) and bold black initials.
     */
    private fun createProfileInitialsBitmap(name: String): Bitmap {
        val initial = name
            .trim()
            .split("\\s+".toRegex())
            .filter { it.isNotEmpty() }
            .take(2)
            .map { it.first().uppercaseChar() }
            .joinToString("")
        val size = 260

        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val circlePaint = Paint().apply {
            color = ContextCompat.getColor(requireContext(), R.color.bluetooth_device_select_background)
            isAntiAlias = true
        }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, circlePaint)

        val textPaint = Paint().apply {
            color = ContextCompat.getColor(requireContext(), R.color.light_black)
            textSize = size * 0.38f
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val textY = (canvas.height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f)
        canvas.drawText(initial, size / 2f, textY, textPaint)

        return bitmap
    }

    /**
     * Creates an empty circular bitmap with light grey background (#EEEDED) for edit mode.
     */
    private fun createProfileEmptyCircleBitmap(): Bitmap {
        val size = 260
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val circlePaint = Paint().apply {
            color = ContextCompat.getColor(requireContext(), R.color.bluetooth_device_select_background)
            isAntiAlias = true
        }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, circlePaint)
        return bitmap
    }

    /**
     * Show image preview
     */
    private fun showImagePreview() {
        val dialogViewBinding = DialogProfileImagePreviewBinding.inflate(layoutInflater)
        profileImage = StorageRepository.readString(PreferenceKey.PROFILE_IMAGE)

        when {
            !isEmptyString(email) && isEmptyString(username)
                && isEmptyString(profileImage) -> {
                dialogViewBinding.imagePreview.setImageBitmap(
                    (requireActivity() as MainActivity).createInitialsDrawable(
                        email
                    )
                )
            }

            !isEmptyString(username) && isEmptyString(profileImage) -> {
                dialogViewBinding.imagePreview.setImageBitmap(
                    (requireActivity() as MainActivity).createInitialsDrawable(
                        username
                    )
                )
            }

            !isEmptyString(profileImage) -> {
                try {
                    val savedUri = profileImage.toUri()
                    Glide.with(requireContext())
                        .load(savedUri)
                        .into(dialogViewBinding.imagePreview)
                } catch (e: Exception) {
                    logger.noStackTraceLog("showImagePreview", e)
                }
            }

            else -> {
                dialogViewBinding.imagePreview.setImageResource(R.drawable.ic_user_avatar)
            }
        }

        val dialog = AlertDialog.Builder(
            requireContext(),
            androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert
        )
            .setView(dialogViewBinding.root)
            .create()

        activity.showBlurryOverlay()

        // Dismiss dialog on image click
        dialogViewBinding.root.setOnClickListener {
            activity.hideBlurryOverlay()
            dialog.dismiss()
        }

        dialog.setOnCancelListener {
            activity.hideBlurryOverlay()
        }

        dialog.showSecure()
    }

    /**
     * Handles the back press action on the Profile screen.
     *
     * Checks whether the username has been modified compared to the present username.
     * - If the profile username is changed, a confirmation dialog is shown to let the user decide
     *   whether to save or discard the changes.
     */
    private fun handleBackPressed() {
        val editedUsername = binding.username.text.toString().trim()
        val actualUsername = StorageRepository.readString(PreferenceKey.USER_NAME)

        if (editedUsername != actualUsername) {
            showSaveUsernameDialog(editedUsername)
        } else {
            findNavController().popBackStack()
        }
    }

    /**
     * Displays a confirmation dialog asking the user whether to save the updated profile username.
     *
     * This dialog is shown when the user has modified their profile username but attempts
     * to navigate back without explicitly saving.
     *
     * @param editedUsername The profile username currently entered/edited by the user.
     */
    private fun showSaveUsernameDialog(editedUsername: String) {
        val dialogViewBinding = DialogCommonMessageBinding.inflate(layoutInflater)

        val alertDialog = AlertDialog.Builder(
            requireContext(),
            androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert
        )
            .setView(dialogViewBinding.root)
            .setCancelable(true)
            .create()

        alertDialog.showSecure()

        alertDialog.window?.setBackgroundDrawable(
            ContextCompat.getDrawable(requireContext(), R.drawable.bg_on_selected)
        )
        alertDialog.window?.decorView?.setPadding(0, 0, 0, 0)

        val width = (resources.displayMetrics.widthPixels * 0.80).toInt()
        alertDialog.window?.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
        alertDialog.window?.setGravity(Gravity.CENTER)

        dialogViewBinding.txtMessage.text = getString(R.string.username_update_confirmation)
        dialogViewBinding.txtOK.text = getString(R.string.text_yes)
        dialogViewBinding.txtCancel.text = getString(R.string.text_no)

        dialogViewBinding.txtOK.setOnClickListener {
            StorageRepository.saveString(PreferenceKey.USER_NAME, editedUsername)
            resetUserNameField()
            hideKeyboard(binding.root)
            alertDialog.dismiss()
            findNavController().popBackStack()
        }
        dialogViewBinding.txtCancel.setOnClickListener {
            resetUserNameField()
            hideKeyboard(binding.root)
            alertDialog.dismiss()
            findNavController().popBackStack()
        }
    }

    /**
     * Resets the profile username input field to a non-editable state.
     *
     * This method is called after saving or canceling profile username edits.
     * and re-enables the "Edit" icon for future edits.
     */
    private fun resetUserNameField() = with(binding) {
        username.apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isCursorVisible = false
            setTextColor(
                ContextCompat.getColor(requireContext(), R.color.light_grey)
            )
        }

        ivCameraOverlay.visibility = View.GONE
        toolbarEditView.text = getString(R.string.text_edit)
    }

    /**
     * Hides the toolbar Edit button, which belongs to the activity, when the profile screen is left.
     */
    override fun onDestroyView() {
        if (::toolbarEditView.isInitialized) {
            toolbarEditView.visibility = View.GONE
        }
        super.onDestroyView()
    }

}