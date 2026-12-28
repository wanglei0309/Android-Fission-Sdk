// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: HomeFragment.kt displays the user’s profile and basic home screen content.
 * It loads user details name, email,and profile image
 * from shared preferences, updates the toolbar title, and dynamically sets the profile image—using initials or a stored image.
 **/
package com.infineon.secora.wallet.ui.fragment

import android.content.pm.PackageManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.databinding.FragmentMainHomeBinding
import com.infineon.secora.wallet.logger.ApplicationLogger
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.ui.home.MainActivity

/**
 * HomeFragment is used to show the home screen
 */
class HomeFragment : BaseFragment() {

    private val logger: ApplicationLogger = getApplicationLogger(this::class.java.simpleName)
    private lateinit var binding: FragmentMainHomeBinding

    /**
     * Called to create and return the view hierarchy associated with the HomeFragment.
     *
     * @param inflater The LayoutInflater used to inflate views in the fragment.
     * @param container The parent view that the fragment's UI should be attached to.
     * @param savedInstanceState Previously saved state (if any).
     * @return The root View of the fragment layout.
     */
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentMainHomeBinding.inflate(inflater, container, false)
        val context = requireContext()
        binding.btnReadMore.setOnClickListener {
            statusDialog(context, getString(R.string.read_more_toast))
        }

        return binding.root
    }

    /**
     * onViewCreated(): Called when the view is created.
     *
     * @param view
     * @param savedInstanceState
     */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requestNotificationPermission()
    }

    /**
     * Hides the profile icon and ensures Home toolbar styling when the fragment resumes,
     * but only if the Home tab is currently the active tab.
     */
    override fun onResume() {
        super.onResume()
        val mainActivity = requireActivity() as? MainActivity
        if (mainActivity?.isHomeTabActive() == true) {
            mainActivity.setupHomeToolbar()
        }
    }

    /**
     * Requests notification permission on Android 13 and above
     * if the permission has not already been granted.
     */
    private fun requestNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                requireContext(),
                android.Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                requireActivity(),
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                1001
            )
        }
    }
}