// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: SupportFragment.kt serves as the Help & Support screen of the app
 * providing users with quick access to contact options and support resources.
 **/
package com.infineon.secora.wallet.ui.fragment

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.net.toUri
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.databinding.FragmentCommonSupportBinding

/**
 * SupportFragment : It handles the support related feature implementation
 *
 * @property contactNumber Customer support phone number
 * @property privacyPolicyURL Privacy policy URL
 * @property contactWebsite Customer support website URL
 * @property termsAndConditionsURL Terms and conditions URL
 * @property contactEmail Customer support email address
 * @property bankName Card issuer / bank name heading
 */
class SupportFragment(
    val contactNumber: String,
    val privacyPolicyURL: String,
    val contactWebsite: String,
    val termsAndConditionsURL: String,
    val contactEmail: String,
    val bankName: String = "",
) : BaseFragment() {

    private lateinit var binding: FragmentCommonSupportBinding

    /**
     * onCreateView method is used to inflate the layout for this fragment
     * It handles click listeners for call, mail, website, terms and privacy
     *
     * @param inflater
     * @param container
     * @param savedInstanceState
     * @return
     */
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentCommonSupportBinding.inflate(inflater, container, false)

        val callAction = View.OnClickListener {
            val intent = Intent(Intent.ACTION_DIAL).apply {
                data = "tel:$contactNumber".toUri()
            }
            try {
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(requireContext(), getString(R.string.text_url_unavailable), Toast.LENGTH_SHORT).show()
            }
        }
        binding.layoutCall.setOnClickListener(callAction)
        binding.tvCall.setOnClickListener(callAction)

        val mailAction = View.OnClickListener {
            openDefaultMailApp(contactEmail)
        }
        binding.layoutMail.setOnClickListener(mailAction)
        binding.tvMail.setOnClickListener(mailAction)

        val websiteAction = View.OnClickListener {
            openUrl(contactWebsite)
        }
        binding.layoutWebsite.setOnClickListener(websiteAction)
        binding.tvWebsite.setOnClickListener(websiteAction)

        binding.tvTerms.setOnClickListener {
            openUrl(termsAndConditionsURL)
        }

        binding.tvPrivacy.setOnClickListener {
            openUrl(privacyPolicyURL)
        }

        binding.tvOpenApp.setOnClickListener {
            openOrInstallApp(requireContext(), resources.getString(R.string.open_app_package_name))
        }

        return binding.root
    }

    /**
     * Called immediately after the fragment's view has been created.
     * Shows each contact option only when its value is available.
     *
     * @param view The view returned by [onCreateView].
     * @param savedInstanceState Saved instance state bundle, if any.
     */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Bank name "0" is the placeholder stored for cards that have no issuer name.
        if (!bankName.isMissing() && bankName != "0") {
            binding.tvCardIssuerName.text = bankName
            binding.tvCardIssuerName.visibility = View.VISIBLE
        } else {
            binding.tvCardIssuerName.visibility = View.GONE
        }

        if (!contactNumber.isMissing()) {
            binding.tvCall.text = contactNumber
            binding.layoutCall.visibility = View.VISIBLE
        } else {
            binding.layoutCall.visibility = View.GONE
        }

        if (!contactEmail.isMissing()) {
            binding.tvMail.text = contactEmail
            binding.layoutMail.visibility = View.VISIBLE
        } else {
            binding.layoutMail.visibility = View.GONE
        }

        if (!contactWebsite.isMissing()) {
            binding.tvWebsite.text = contactWebsite
            binding.layoutWebsite.visibility = View.VISIBLE
        } else {
            binding.layoutWebsite.visibility = View.GONE
        }

        // Terms and conditions & privacy policy hidden as of now as per design
        binding.tvTerms.visibility = View.GONE
        binding.tvPrivacy.visibility = View.GONE
        binding.tvOr.visibility = View.GONE
        binding.footerLayout.visibility = View.GONE
    }

    /**
     * True when the value is blank or the literal "null" string returned by the backend.
     */
    private fun String.isMissing(): Boolean = isBlank() || equals("null", ignoreCase = true)

    /**
     * openDefaultMailApp() : Open default mail app
     *
     * @param email
     */
    private fun openDefaultMailApp(email: String) {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = "mailto:$email".toUri()
        }
        if (intent.resolveActivity(requireActivity().packageManager) != null) {
            startActivity(intent)
        } else {
            Toast.makeText(requireContext(), getString(R.string.text_no_email_app_found), Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Opens [url] in a browser, or shows a toast if the URL is missing or cannot be handled.
     * A URL without a scheme is opened as https.
     *
     * @param url Website, terms, or privacy policy URL from card metadata.
     */
    private fun openUrl(url: String) {
        if (url.isMissing()) {
            Toast.makeText(requireContext(), getString(R.string.text_url_unavailable), Toast.LENGTH_SHORT).show()
            return
        }
        val targetUrl = url.trim()
        val formattedUrl = if (!targetUrl.startsWith("http://", ignoreCase = true) &&
            !targetUrl.startsWith("https://", ignoreCase = true)
        ) {
            "https://$targetUrl"
        } else {
            targetUrl
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, formattedUrl.toUri()))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(requireContext(), getString(R.string.text_url_unavailable), Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * openOrInstallApp() : Open or install app
     *
     * @param context
     * @param packageName
     */
    private fun openOrInstallApp(context: Context, packageName: String) {
        val pm = context.packageManager
        try {
            // Try to launch the app
            val intent = pm.getLaunchIntentForPackage(packageName)
            if (intent != null) {
                context.startActivity(intent)
            } else {
                throw PackageManager.NameNotFoundException()
            }
        } catch (_: PackageManager.NameNotFoundException) {
            // App not found, open Play Store
            try {
                val playStoreIntent = Intent(
                    Intent.ACTION_VIEW,
                    "market://details?id=$packageName".toUri()
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(playStoreIntent)
            } catch (_: ActivityNotFoundException) {
                // Fallback if Play Store is not available
                val webIntent = Intent(
                    Intent.ACTION_VIEW,
                    "https://play.google.com/store/apps/details?id=$packageName".toUri()
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(webIntent)
            }
        }
    }
}