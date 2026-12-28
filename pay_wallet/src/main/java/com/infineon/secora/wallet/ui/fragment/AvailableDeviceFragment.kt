// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: AvailableDeviceFragment.kt is a comprehensive fragment that manages Bluetooth and BLE scanning for SECORA wearable devices.
 * It handles device discovery, connection, registration, and UI updates while managing permissions, connection states, and error handling.
 * The fragment integrates with SecoraWalletSDK
 **/
package com.infineon.secora.wallet.ui.fragment
import com.infineon.secora.wallet.domain.wearable.ble.bluetoothDevice

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.net.Uri
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresPermission
import androidx.annotation.StringRes
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.os.BundleCompat
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.bumptech.glide.Glide
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.adapter.BluetoothScanAdapter
import com.infineon.secora.wallet.adapter.PaymentDeviceAdapter
import com.infineon.secora.wallet.cdcvm.BodyPresenceTracker
import com.infineon.secora.wallet.cdcvm.CdcvmApi
import com.infineon.secora.wallet.cdcvm.WearableHandState
import com.infineon.secora.wallet.cdcvm.WearableStatus
import com.infineon.secora.wallet.cdcvm.WearableStatusMonitor
import com.infineon.secora.wallet.client.data.models.AcknowledgePendingTaskResponse
import com.infineon.secora.wallet.client.data.models.DeleteScriptResponse
import com.infineon.secora.wallet.client.data.models.FetchPendingTasksResponse
import com.infineon.secora.wallet.client.data.models.ScriptExecutionResults
import com.infineon.secora.wallet.client.data.models.common.RemovePaymentDeviceResponse
import com.infineon.secora.wallet.client.data.models.common.DeleteScript
import com.infineon.secora.wallet.client.data.models.common.DeleteScriptList
import com.infineon.secora.wallet.client.data.models.common.FetchPaymentDevicesResponse
import com.infineon.secora.wallet.client.data.models.devices.WearableModel
import com.infineon.secora.wallet.client.data.models.prepse.ScriptItem
import com.infineon.secora.wallet.client.operations.common.enums.CardStatus
import com.infineon.secora.wallet.client.operations.middleware.callbacks.UiCallback
import com.infineon.secora.wallet.client.util.AppDispatchers
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.databinding.DialogCommonMessageBinding
import com.infineon.secora.wallet.databinding.FragmentWalletAvailableDeviceBinding
import com.infineon.secora.wallet.utils.helper.showSecure
import com.infineon.secora.wallet.domain.devicedetach.DeviceDetachBleCleanup
import com.infineon.secora.wallet.domain.devicedetach.DeviceDetachTargetResolver
import com.infineon.secora.wallet.domain.walletsdk.WalletRepository
import com.infineon.secora.wallet.PayExternalLaunch
import com.infineon.secora.wallet.utils.helper.ConfiguredWalletIdentity
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.domain.wearable.ble.resolveBluetoothDevice
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothUiStateManager
import com.infineon.secora.wallet.domain.wearable.ble.script.ScriptHandler
import com.infineon.secora.wallet.domain.wearable.ble.WearableSession
import com.infineon.secora.wallet.firebase.AppEvent
import com.infineon.secora.wallet.firebase.EventBus
import com.infineon.secora.wallet.logger.ApplicationLogger
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.models.BluetoothDeviceUiModel
import com.infineon.secora.wallet.models.PaymentDeviceList
import com.infineon.secora.wallet.ui.home.MainActivity
import com.infineon.secora.wallet.utils.CommonResponse
import com.infineon.secora.wallet.utils.helper.FcmSecureFlowCoordinator
import com.infineon.secora.wallet.utils.ImageUtils
import com.infineon.secora.wallet.utils.helper.ManualDeviceDelinkGate
import com.infineon.secora.wallet.utils.helper.NfcScriptExecutionTracker
import com.infineon.secora.wallet.utils.helper.PendingDeleteScriptExecutionGate
import com.infineon.secora.wallet.utils.helper.PropertiesManager.isConfiguredWalletOemMismatch
import com.infineon.secora.wallet.utils.helper.ScriptDataParser
import com.infineon.secora.wallet.utils.Utils.isNetworkAvailable
import com.infineon.secora.wallet.utils.constants.BundleKey
import com.infineon.secora.wallet.utils.constants.Constants
import com.infineon.secora.wallet.utils.constants.Constants.ACTION_DEVICE_DETACH_COMPLETED
import com.infineon.secora.wallet.utils.constants.Constants.ACTION_DEVICE_STATUS_UPDATE
import com.infineon.secora.wallet.utils.constants.Constants.ACTION_LISTENER
import com.infineon.secora.wallet.utils.constants.Constants.BLUETOOTH_PERMISSION
import com.infineon.secora.wallet.utils.constants.Constants.BLUETOOTH_SCAN_PERMISSION_REQUIRED
import com.infineon.secora.wallet.utils.constants.Constants.CPLC
import com.infineon.secora.wallet.utils.constants.Constants.DEFAULT_CARD_CHANGE
import com.infineon.secora.wallet.utils.constants.Constants.DEFAULT_DEVICE_NAME
import com.infineon.secora.wallet.utils.constants.Constants.DEVICE_SUSPEND_UPDATE
import com.infineon.secora.wallet.utils.constants.Constants.DELETE_SCRIPT_CLEAR_DEFAULT
import com.infineon.secora.wallet.utils.constants.Constants.UNKNOWN_DEVICE
import com.infineon.secora.ble.SecoraBleSDK
import com.infineon.secora.wearable.apdu.ApduResponsesItem
import com.infineon.secora.iwearable.IWearable
import com.infineon.secora.wearable.nfc.ScriptExecutionCallback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock

/*
 * AvailableDeviceFragment is used to show the available Bluetooth devices
 */
class AvailableDeviceFragment : BaseFragment(), ScriptExecutionCallback {

    private val logger: ApplicationLogger = getApplicationLogger(this::class.java.simpleName)
    private lateinit var binding: FragmentWalletAvailableDeviceBinding
    private lateinit var bluetoothAdapter: BluetoothAdapter
    private val bluetoothDevices = mutableListOf<BluetoothDevice>()
    private lateinit var deviceAdapter: BluetoothScanAdapter
    private lateinit var activity: MainActivity
    private val bluetoothList = mutableListOf<String>()
    private val bleLock = ReentrantLock()
    private val handler = Handler(Looper.getMainLooper())

    // Connected BLE devices are stored in BluetoothStateManager (multi-device); use it for icon state.
    private var isScanning = false
    private var lastConnectedDevice: BluetoothDevice? = null
    private var bluetoothLeScanner: BluetoothLeScanner? = null
    private var scanRunnable: Runnable? = null
    private val scanTimeoutMs = 15000L // 15 seconds scan timeout
    private val scanLoaderMinVisibleMs = 1000L
    private val scanNoDeviceCheckpointMs = 5000L
    private var scanLoaderStartTimeMs = 0L
    private var scanLoaderSessionToken = 0L
    private var noDeviceCheckpointRunnable: Runnable? = null
    private var delayedScanRunnable: Runnable? = null
    private val scanRetryDelayMs = 5000L
    private var activeDialog: AlertDialog? = null
    private var addDeviceSheet: com.google.android.material.bottomsheet.BottomSheetDialog? = null
    private var postRegisterLoaderSafetyRunnable: Runnable? = null
    private val linkedDeviceAddresses = mutableSetOf<String>()
    private val scanUpdateHandler = Handler(Looper.getMainLooper())
    private var isUpdateScheduled = false
    private var scanEventCount = 0
    private var lastLogTime = 0L
    private var tagId = ""
    private var wearableModels: List<WearableModel> = emptyList()
    private var areWearableModelsLoaded = false

    private data class ScriptExecutionContext(
        val deleteScriptList: List<Any>,
        val currentIndex: Int,
        val seId: String,
        val selectedDevice: String,
        val retryCount: Int,
        val scriptResults: MutableList<Boolean>,
        val suppressPostDelinkActions: Boolean = false,
        val delinkFromDifferentUser: Boolean = false
    )

    data class DelinkOptions(
        val suppressPostDelinkActions: Boolean = false,
        val delinkFromDifferentUser: Boolean = false
    )

    enum class SecureBLEState {
        UNPAIRED,
        PAIRING,
        PAIRED_CONNECTED,
        GHOST_PAIRED
    }

    private var secureBleState: SecureBLEState = SecureBLEState.UNPAIRED

    private companion object {
    }

    /**
     * BLE Scan callback for handling scan results and errors.
     */
    private val bleScanCallback = object : ScanCallback() {

        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!hasBluetoothPermissions()) {
                handleMissingPermissions()
            } else {
                handleScanResult(result)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            logger.error("BLE scan failed with error code: $errorCode")
            isScanning = false
            noDeviceCheckpointRunnable?.let { handler.removeCallbacks(it) }
            noDeviceCheckpointRunnable = null
            scanRunnable?.let { handler.removeCallbacks(it) }
            scanRunnable = null
            requireActivity().runOnUiThread {
                applyScanBackgroundBlur(false)
                binding.scanLoader.clProgressBar.visibility = View.GONE
                binding.rvScanDevices.visibility = View.VISIBLE
                binding.swipeRefreshScan.isRefreshing = false
                binding.swipeRefreshScan.isEnabled = true

                when (errorCode) {
                    ScanCallback.SCAN_FAILED_ALREADY_STARTED -> {
                        showScanEmptyStateMessage(getString(R.string.bluetooth_scan_already_active))
                    }

                    ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> {
                        showScanEmptyStateMessage(getString(R.string.bluetooth_scan_failed_try_again_delayed))

                        delayedScanRunnable?.let { handler.removeCallbacks(it) }
                        delayedScanRunnable = Runnable {
                            if (
                                isAdded &&
                                lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                                binding.swipeRefreshScan.visibility == View.VISIBLE
                            ) {
                                logger.debug("Retrying BLE scan after scan frequency backoff")
                                startBleScan()
                            }
                        }
                        handler.postDelayed(delayedScanRunnable!!, scanRetryDelayMs)
                    }

                    ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> {
                        showScanEmptyStateMessage(getString(R.string.bluetooth_scan_feature_unsupported))
                    }

                    ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> {
                        showScanEmptyStateMessage(getString(R.string.bluetooth_scan_internal_error))
                    }

                    else -> {
                        showScanEmptyStateMessage(getString(R.string.bluetooth_scan_failed_generic))
                    }
                }
            }
        }
    }

    /**
     * Checks and shows permission-related messages/toasts.
     */
    private fun handleMissingPermissions() {
        logger.debug("BLE scan: BLUETOOTH_CONNECT permission not granted")
        showToast(BLUETOOTH_PERMISSION)
        requestBluetoothPermissions()
        StorageRepository.saveBoolean(PreferenceKey.BACK_PRESSED_FLAG, false)
        binding.customBottom.root.visibility = View.VISIBLE
        binding.customBottom.llActive.visibility = View.VISIBLE
        binding.customBottom.llPassive.visibility = View.GONE
        binding.tvCancel.visibility = View.GONE
        binding.tvNoDevice.visibility =
            if (distinctDevices.isEmpty()) View.VISIBLE else View.GONE
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
        showLoading(false)
        restoreAddDeviceScreen()
    }

    /**
     * Determines whether a BLE scan result should be ignored before adding to the device list.
     *
     * Filters out non-SECORA devices, already-linked wearables, and duplicates already present
     * in [bluetoothDevices].
     *
     * @param result The [ScanResult] from the BLE scan callback.
     * @param device The [BluetoothDevice] associated with the scan result.
     * @return A reason code (`not_secora`, `linked`, `duplicate`) when the result should be skipped,
     *         or `null` when the device may be added.
     */
    private fun getBleScanIgnoreReason(result: ScanResult, device: BluetoothDevice): String? {
        if (!isSecoraScanResult(result)) return "not_secora"
        if (linkedDeviceAddresses.contains(device.address)) return "linked"
        if (bluetoothDevices.any { it.address == device.address }) return "duplicate"
        return null
    }

    /**
     * Handles the result of a BLE scan for a discovered Bluetooth device.
     *
     * @param result [ScanResult] received from scanning callback
     *
     * @throws SecurityException If required Bluetooth permissions are missing.
     */
    private fun handleScanResult(result: ScanResult) {
        background {
            if (!bluetoothAdapter.isEnabled) {
                return@background
            }
            if (!isAdded || view == null) return@background

            try {
                val startTime = SystemClock.elapsedRealtime()
                val device = result.device
                val rssi = result.rssi
                val deviceName = withContext(AppDispatchers.IO) { resolveDeviceNameFromScan(result) }

                val ignoreReason = getBleScanIgnoreReason(result, device)
                if (ignoreReason != null) {
                    logger.debug(
                        "BLE scan ignored device: name=$deviceName addr=${device.address} reason=$ignoreReason"
                    )
                    return@background
                }

                logDeviceDetails(device, deviceName, rssi)

                bluetoothDevices.add(device)

                scanEventCount++
                val now = SystemClock.elapsedRealtime()

                if (now - lastLogTime > 1000) {
                    logger.info("SCAN_STATS → devices=${bluetoothDevices.size}, events/sec=$scanEventCount")
                    scanEventCount = 0
                    lastLogTime = now
                }

                val processingTime = SystemClock.elapsedRealtime() - startTime
                if (processingTime > 50) {
                    logger.info("SLOW_SCAN_PROCESS → ${processingTime}ms for ${device.address}")
                }

                if (bluetoothDevices.size == 1) {
                    hideScanLoaderWithMinimumDuration()
                }

                logger.info("DEVICE_ADDED → ${deviceName} (${device.address}) total=${bluetoothDevices.size}")

                updateUIWithDevice(device)

            } catch (e: SecurityException) {
                logger.debug("SecurityException in BLE scan: ${e.message}")
                handleMissingPermissions()
            }
        }
    }

    /**
     * Logs non-identifying BLE device metadata when [Manifest.permission.BLUETOOTH_CONNECT] is granted.
     *
     * @param device Discovered device.
     * @param name   Device name, if readable.
     * @param rssi   Signal strength from the scan callback.
     */
    private fun logDeviceDetails(device: BluetoothDevice, name: String?, rssi: Int) {
        if (ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            logger.debug("BLE scan found device: $name (${device.address}) RSSI: $rssi")
            logger.debug("Device details - Name: $name, Type: ${device.type}, BondState: ${device.bondState}")
            logger.info("BLE scan result: Device='$name', Address='${device.address}', RSSI=$rssi, Type=${device.type}")
        } else {
            logger.debug("BLUETOOTH_CONNECT permission not granted. Cannot log detailed device info.")
        }
    }

    /**
     * Returns the configured prefix used to filter SECORA devices during classic Bluetooth discovery.
     */
    private fun bleDiscoveryDeviceNamePrefix(): String =
        BluetoothStateManager.bleDeviceNameDiscoveryFilterPattern(requireContext())

    /**
     * Determines if the given device name matches the configured BLE discovery prefix
     * ([BluetoothStateManager.bleDeviceNameDiscoveryFilterPattern], from `bleParameterConfig.properties`).
     *
     * @param name The name of the Bluetooth device.
     * @return True if the name is non-null and starts with that prefix, false otherwise.
     */
    private fun isSecoraDevice(name: String?): Boolean {
        val prefix = bleDiscoveryDeviceNamePrefix()
        return name != null && name.startsWith(prefix)
    }

    /** Wearable already connected via Fission host before wallet was opened. */
    private fun isHostPreconnectedDevice(device: BluetoothDevice): Boolean =
        PayExternalLaunch.isHostSelectedDeviceAddress(device.address)

    private fun hostAddressesMatch(a: String?, b: String?): Boolean =
        PayExternalLaunch.addressesMatch(a, b)

    private fun resolveHostDeviceDisplayName(device: BluetoothDevice): String {
        return getSafeDeviceName(device)?.takeIf { it.isNotBlank() } ?: device.address
    }

    private fun hostConnectedMacMatchesRegisteredList(mac: String): Boolean {
        val protocol = BluetoothStateManager.activeProtocol ?: return false
        if (!protocol.isConnected || !hostAddressesMatch(protocol.bluetoothDevice.address, mac)) return false
        val chipSeId = BluetoothStateManager.hostChipSeId?.takeIf { it.isNotBlank() } ?: return false
        return distinctDevices.any { chipSeId.equals(it.seId?.trim(), ignoreCase = true) }
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun hostConnectedBluetoothDevice(): BluetoothDevice? {
        if (!PayExternalLaunch.isHostLaunch() || !hasBluetoothPermissions()) return null
        val mac = PayExternalLaunch.syncHostConnectedWearableFromFission().orEmpty().ifEmpty {
            StorageRepository.readString(PreferenceKey.SELECTED_DEVICE_ADDRESS).trim()
        }
        if (mac.isEmpty() || !BluetoothAdapter.checkBluetoothAddress(mac)) return null
        return try {
            bluetoothAdapter.getRemoteDevice(mac)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun replaceHostPreconnectedScanList(device: BluetoothDevice) {
        bluetoothDevices.removeAll { existing ->
            !hostAddressesMatch(existing.address, device.address)
        }
        if (bluetoothDevices.none { hostAddressesMatch(it.address, device.address) }) {
            bluetoothDevices.add(device)
        }
    }

  /**
     * Shows the Fission host's already-connected wearable in the add-device list without BLE scan.
     */
    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN])
    private fun presentHostPreconnectedDeviceIfNeeded() {
        if (!PayExternalLaunch.isHostLaunch()) return
        if (!hasBluetoothPermissions()) return
        if (!::bluetoothAdapter.isInitialized || !bluetoothAdapter.isEnabled) return

        val mac = PayExternalLaunch.syncHostConnectedWearableFromFission().orEmpty().ifEmpty {
            StorageRepository.readString(PreferenceKey.SELECTED_DEVICE_ADDRESS).trim()
        }
        if (mac.isEmpty() || !BluetoothAdapter.checkBluetoothAddress(mac)) return

        if (distinctDevices.isNotEmpty() && hostConnectedMacMatchesRegisteredList(mac)) {
            restoreRegisteredDeviceListUi()
            logger.info("Host launch: showing registered device list (${distinctDevices.size} device(s))")
            return
        }


        if (BluetoothStateManager.activeProtocol == null &&
            !BluetoothStateManager.isDeviceConnectedByAddress(mac)
        ) {
            logger.debug("Host preconnected: waiting for shared SECORA protocol for $mac")
            return
        }

        val device = try {
            bluetoothAdapter.getRemoteDevice(mac)
        } catch (e: IllegalArgumentException) {
            logger.debug("Host preconnected: invalid Bluetooth address $mac")
            return
        }

        if (isScanning) {
            try {
                stopBleScan()
            } catch (e: SecurityException) {
                logger.debug("SecurityException stopping scan for host device: ${e.message}")
            }
        }

        replaceHostPreconnectedScanList(device)
        BluetoothStateManager.alignHostConnectionToWearableMac(device.address)

        if (!hostPreconnectedUiPresented || !binding.swipeRefreshScan.isVisible || binding.swipeRefreshDevices.isVisible) {
            hostPreconnectedUiPresented = true
            binding.customBottom.root.visibility = View.GONE
            binding.tvNoDevice.visibility = View.GONE
            binding.tvCancel.visibility = View.GONE
            binding.swipeRefreshScan.visibility = View.VISIBLE
            binding.swipeRefreshDevices.visibility = View.GONE
            binding.rvScanDevices.visibility = View.VISIBLE
            binding.scanLoader.clProgressBar.visibility = View.GONE
            activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
        }

        if (!::deviceAdapter.isInitialized) {
            initializeDeviceAdapter()
        } else {
            publishSortedScanDeviceList()
        }
        clearScanEmptyStateMessage()
        logger.info(
            "Host preconnected device presented: ${resolveHostDeviceDisplayName(device)} (${device.address})"
        )
        refreshHostExitButtonIfNeeded()
    }

    private fun refreshHostExitButtonIfNeeded() {
        if (::activity.isInitialized) activity.refreshHostExitButton()
    }

    /** Switches from add-device scan UI back to the server registered device list. */
    private fun restoreRegisteredDeviceListUi() {
        if (!::binding.isInitialized) return
        binding.swipeRefreshScan.visibility = View.GONE
        binding.rvScanDevices.visibility = View.GONE
        binding.swipeRefreshDevices.visibility = View.VISIBLE
        binding.rvDevices.visibility = View.VISIBLE
        binding.tvCancel.visibility = View.GONE
        binding.customBottom.root.visibility = View.VISIBLE
        binding.customBottom.llActive.visibility = View.VISIBLE
        binding.customBottom.llPassive.visibility = View.GONE
        hostPreconnectedUiPresented = false
        refreshHostExitButtonIfNeeded()
    }

    private fun isBondedDevice(device: BluetoothDevice): Boolean =
        hasBluetoothPermissions() && device.bondState == BluetoothDevice.BOND_BONDED

    private fun isGattConnected(device: BluetoothDevice): Boolean {
        if (!hasBluetoothPermissions()) return false
        return try {
            val bluetoothManager =
                requireContext().getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            bluetoothManager.getConnectionState(device, BluetoothProfile.GATT) ==
                BluetoothProfile.STATE_CONNECTED
        } catch (_: SecurityException) {
            false
        }
    }

    private fun isConnectedScanDevice(device: BluetoothDevice): Boolean =
        BluetoothStateManager.isDeviceConnectedByAddress(device.address) || isGattConnected(device)

    private fun scanDeviceSortRank(device: BluetoothDevice): Int {
        val name = getSafeDeviceName(device)
        val nameMatch = isSecoraDevice(name) || isHostPreconnectedDevice(device)
        val bonded = isBondedDevice(device)
        val connected = isConnectedScanDevice(device)
        return when {
            bonded && connected && nameMatch -> 0
            bonded && connected -> 1
            bonded && nameMatch -> 2
            connected && nameMatch -> 3
            nameMatch -> 4
            bonded -> 5
            else -> 6
        }
    }

    private fun sortedScanDevices(): List<BluetoothDevice> =
        bluetoothDevices.sortedWith(
            compareBy<BluetoothDevice>({ scanDeviceSortRank(it) }, { getSafeDeviceName(it).orEmpty() })
        )

    private fun publishSortedScanDeviceList() {
        if (!::deviceAdapter.isInitialized) {
            initializeDeviceAdapter()
            return
        }
        deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
    }

    private fun registerHostConnectionListener() {
        if (!PayExternalLaunch.isHostLaunch()) return
        val listener = Runnable {
            if (!isAdded || !::binding.isInitialized || !hasBluetoothPermissions()) return@Runnable
            presentHostPreconnectedDeviceIfNeeded()
        }
        BluetoothStateManager.addOnConnectionStateChanged(listener)
        viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                BluetoothStateManager.removeOnConnectionStateChanged(listener)
            }
        })
    }

    /**
     * Resolves a display name from BLE advertisement data first, then bonded cache.
     * After unbond, [BluetoothDevice.getName] is often null until the name appears in the scan record.
     */
    private fun resolveDeviceNameFromScan(result: ScanResult): String? {
        val fromAdvertisement = sanitizeBleDeviceName(result.scanRecord?.deviceName)
        if (fromAdvertisement != null) return fromAdvertisement
        return sanitizeBleDeviceName(getSafeDeviceName(result.device))
    }

    /** Strips non-alphanumeric characters from BLE names (garbled advertisement bytes after unbond). */
    private fun sanitizeBleDeviceName(name: String?): String? {
        if (name.isNullOrBlank()) return null
        val cleaned = name.trim()
            .filter { it.isLetterOrDigit() || it == ' ' || it == '_' || it == '-' }
            .trim()
        return cleaned.takeIf { it.isNotEmpty() }
    }

    /** True when the scan record advertises the configured SECORA GATT service UUID. */
    private fun advertisesSecoraService(result: ScanResult): Boolean {
        val serviceUuidStr = BluetoothStateManager.bleServiceUuid(requireContext()).trim()
        if (serviceUuidStr.isEmpty()) return false
        val targetUuid = runCatching { UUID.fromString(serviceUuidStr) }.getOrNull() ?: return false
        val advertised = result.scanRecord?.serviceUuids?.toList() ?: return false
        return advertised.any { it.uuid == targetUuid }
    }

    /** Accepts SECORA wearables by advertised name or GATT service UUID (needed post-unbond). */
    private fun isSecoraScanResult(result: ScanResult): Boolean {
        if (isSecoraDevice(resolveDeviceNameFromScan(result))) return true
        return advertisesSecoraService(result)
    }

    /**
     * Updates the UI to reflect the new SECORA device.
     *
     * @param device The SECORA Bluetooth device.
     */
    private fun updateUIWithDevice(device: BluetoothDevice) {
        if (!bluetoothAdapter.isEnabled) {
            return
        }
        onUiThread {
            val deviceName = if (ContextCompat.checkSelfPermission(
                    activity, Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                device.name ?: return@onUiThread
            } else {
                return@onUiThread
            }

            deviceName.hashCode()
            clearScanEmptyStateMessage()

            if (!::deviceAdapter.isInitialized) {
                initializeDeviceAdapter()
            } else {
                scheduleAdapterUpdate()
            }
        }
    }

    /**
     * Initializes the Bluetooth device adapter and sets it to the RecyclerView.
     * Sets up the click listener to handle device selection and disconnection logic.
     */
    private fun initializeDeviceAdapter() {
        logger.debug("Initializing deviceAdapter for scan results")
        deviceAdapter = BluetoothScanAdapter { selectedDevice ->
            val bleDevice = bluetoothDevices.find { device ->
                device.address == selectedDevice.address
            } ?: return@BluetoothScanAdapter

            logger.debug("Selected device: ${getSafeDeviceName(bleDevice)}")
            handleDeviceSelection(bleDevice)
        }

        binding.rvScanDevices.adapter = deviceAdapter
        deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
        binding.swipeRefreshScan.visibility = View.VISIBLE
        binding.tvNoDevice.visibility = View.GONE
        logger.debug("Device adapter initialized and set to RecyclerView")
    }

    /**
     * Converts the discovered Bluetooth devices into UI models for the scan list. Devices without a name are
     * dropped, and the list is empty while the Bluetooth adapter is disabled.
     *
     * @return The list of [BluetoothDeviceUiModel] items to show.
     */
    private fun convertBluetoothDeviceToUiModel(): List<BluetoothDeviceUiModel> {
        return sortedScanDevices()
            .mapNotNull { device ->
                if (!bluetoothAdapter.isEnabled) return@mapNotNull null
                val name = when {
                    isHostPreconnectedDevice(device) -> resolveHostDeviceDisplayName(device)
                    else -> getSafeDeviceName(device)?.takeIf { isSecoraDevice(it) }
                } ?: return@mapNotNull null
                BluetoothDeviceUiModel(name = name, address = device.address)
            }
    }

    /**
     * Shows a scan empty-state message in the RecyclerView empty row.
     *
     * @param message Text to display when no scan devices are available.
     */
    private fun showScanEmptyStateMessage(message: String) {
        if (!::deviceAdapter.isInitialized) {
            initializeDeviceAdapter()
        }
        deviceAdapter.setEmptyStateMessage(message)
    }

    /**
     * Clears any custom scan empty-state message and falls back to default text.
     */
    private fun clearScanEmptyStateMessage() {
        if (::deviceAdapter.isInitialized) {
            deviceAdapter.setEmptyStateMessage(null)
        }
    }

    /**
     * Handles logic when a SECORA device is selected.
     *
     * @param selectedDevice The selected Bluetooth device.
     */
    private fun handleDeviceSelection(selectedDevice: BluetoothDevice) {

        dismissFragmentScanOverlay()
        if (ContextCompat.checkSelfPermission(
                activity, Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            logger.debug("BLUETOOTH_CONNECT permission not granted. Cannot handle device selection safely.")
            return
        }

        // Allow multiple simultaneous BLE connections: do not disconnect first device when user selects second.
        val selectedDeviceName = when {
            isHostPreconnectedDevice(selectedDevice) -> resolveHostDeviceDisplayName(selectedDevice)
            else -> sanitizeBleDeviceName(selectedDevice.name) ?: UNKNOWN_DEVICE
        }
        logger.debug("Showing connection dialog for device: $selectedDeviceName")
        customSuccessDialogScanResult(
            selectedDeviceName, selectedDeviceScanResult = selectedDevice
        )
    }

    /**
     * Launcher to handle the result of a Bluetooth enable request.
     */
    private var enableBluetoothLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                if (hasBluetoothPermissions()) {

                    try {
                        proceedWithScan()
                    } catch (e: SecurityException) {
                        logger.debug("SecurityException in enableBluetoothLauncher: ${e.message}")
                        showToast(BLUETOOTH_PERMISSION)
                        requestBluetoothPermissions()
                        binding.customBottom.llActive.visibility = View.VISIBLE
                        binding.customBottom.llPassive.visibility = View.GONE
                        binding.tvCancel.visibility = View.GONE
                        binding.tvNoDevice.visibility = View.VISIBLE
                        activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
                        showLoading(false)
                    }
                } else {
                    logger.debug("Bluetooth permissions not granted")
                    showToast(BLUETOOTH_PERMISSION)
                    requestBluetoothPermissions()
                    showLoading(false)
                }
            } else {
                showToast(resources.getString(R.string.bluetooth_is_required_to_scan_devices))
                showLoading(false)
            }
        }
    private var distinctDevices: List<PaymentDeviceList> = ArrayList()
    private var isLoading: Boolean = false
    private var bleProtocol: IWearable? = null

    /** Multiple BLE connections: address (normalized) -> protocol. Keeps first device connected when connecting second. */
    private val connectedBleProtocols = mutableMapOf<String, IWearable>()
    private var retryCount = 3
    private var suppressDeleteScriptLoaderHides: Boolean = false

    /**
     * Normalizes a BLE MAC for comparison (trim, uppercase, non-blank).
     *
     * @param addr Raw address from scan or preferences.
     */
    private fun normalizeAddress(addr: String?) = addr?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

    /** True after the Fission host pre-connected wearable is shown without BLE scan (2.1.0 host flow). */
    private var hostPreconnectedUiPresented = false

    private var selectedDeviceName: String? = null

    /**
     * Job for collecting events from EventBus.
     */
    private var eventCollectorJob: Job? = null
    private var resetWhenModelIsNotPresent: Boolean = false

    /**
     * After FCM device detach: drop this device from linked filters and refresh scan so only the
     * detached unit can reappear (other paired devices stay filtered if still linked on server).
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun handleDeviceDetachCompleted(event: AppEvent) {
        val detachedAddress = event.getStringExtra(BundleKey.DEVICE_BLE_ADDRESS).orEmpty()
        if (detachedAddress.isNotEmpty()) {
            linkedDeviceAddresses.removeIf {
                normalizeAddress(it) == normalizeAddress(detachedAddress)
            }
            logger.debug(
                "Device detach completed: removed $detachedAddress from linkedDeviceAddresses"
            )
        }
        distinctDevices = emptyList()
        binding.rvDevices.adapter = null
        refreshDeviceList()
        getDeviceList(requireContext(), showLoader = false)
    }

    /**
     * Handles refresh events received from EventBus.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private suspend fun handleRefreshEvent(event: AppEvent) {
        try {
            if (isAdded) {
                when (event.action) {
                    ACTION_LISTENER -> {
                        if (FcmSecureFlowCoordinator.isFlowInProgress()) {
                            logger.debug(
                                "AvailableDeviceFragment: skip ACTION_LISTENER clear during FCM detach/delete flow"
                            )
                            return
                        }

                        if (::activity.isInitialized && !activity.isFinishing) {
                            StorageRepository.clearAllLocalCardData(activity, clearUserNicknames = false)
                        }
                    }

                    ACTION_DEVICE_DETACH_COMPLETED -> {
                        handleDeviceDetachCompleted(event)
                    }

                    DEFAULT_CARD_CHANGE -> {
                        logger.debug("Default card changed - refreshing device list")
                        refreshDeviceList()
                    }
                }
            } else {
                logger.debug("AvailableDeviceFragment: Fragment not attached when event received")
            }
        } catch (e: Exception) {
            logger.debug("AvailableDeviceFragment: Error handling event: $e")
        }
    }

    /**
     * to handle fcm event if device is suspended or activated show dialog
     */
    fun handleSuspendActivationNotificationEvent(event: AppEvent) {
        val deviceName = event.getStringExtra(BundleKey.DEVICE_NAME)
        val msgType = event.getStringExtra(BundleKey.MSG_TYPE)
        if (msgType == DEVICE_SUSPEND_UPDATE) logger.debug("deviceStatus :: noti suspend") else logger.debug("deviceStatus :: noti Activated")
        val displayMsg = if (msgType == DEVICE_SUSPEND_UPDATE) getString(
            R.string.suspended_message,
            deviceName
        ) else getString(R.string.activated_message, deviceName)
        statusDialog(activity, displayMsg, {
            getDeviceList(activity)
        })
    }

    /**
     * Receiver to handle BLE connection state changes
     */
    private val connectionStateReceiver = object : BroadcastReceiver() {
        @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val extras = intent.extras ?: return

                    val device: BluetoothDevice? =
                        BundleCompat.getParcelable(
                            extras,
                            BluetoothDevice.EXTRA_DEVICE,
                            BluetoothDevice::class.java
                        )
                    device?.let {
                        if (hasBluetoothPermissions()) {
                            val deviceName = getSafeDeviceName(it)
                            logger.debug("deviceName which disconnected: $deviceName")
                            disconnectAndRemoveDevice(it.address)
                        } else {
                            logger.debug("BLUETOOTH_CONNECT permission not granted for disconnection handling")
                            showToast(BLUETOOTH_PERMISSION)
                            requestBluetoothPermissions()
                        }
                    }
                }

                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    when (state) {
                        BluetoothAdapter.STATE_OFF -> {
                            logger.debug("Bluetooth turned off, clearing device list")
                            stopBleScan()
                            bluetoothDevices.clear()
                            connectedBleProtocols.values.forEach {
                                disconnectProtocolAndRemoveFromState(it)
                            }
                            connectedBleProtocols.clear()
                            bleProtocol = null
                            BluetoothStateManager.clearAllConnectedDevices()
                            if (::deviceAdapter.isInitialized) {
                                deviceAdapter.submitList(emptyList())
                                showScanEmptyStateMessage(getString(R.string.no_secora_device_found))
                            }
                            // Refresh paired list so BLE icons turn black (BT is off).
                            binding.rvDevices.adapter?.notifyDataSetChanged()
                        }

                        BluetoothAdapter.STATE_ON -> {
                            logger.debug("Bluetooth turned on, refreshing device list")
                            refreshDeviceList()
                        }
                    }
                }
            }
        }
    }

    /**
     * BroadcastReceiver to handle discovered classic Bluetooth devices.
     * Filters for SECORA devices and updates the UI accordingly.
     */
    private val receiver = object : BroadcastReceiver() {

        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_FOUND -> if (ContextCompat.checkSelfPermission(
                        activity,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    handleBluetoothDeviceFound(intent)
                } else {
                    logger.debug("No BLUETOOTH_CONNECT permission when reading name")
                }
            }
        }
    }

    /**
     * Handles logic for when a Bluetooth device is found during classic scan.
     *
     * @param intent The broadcast intent containing Bluetooth device data.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun handleBluetoothDeviceFound(intent: Intent) {
        if (!hasBluetoothPermissions()) {
            handleMissingPermissions()
            return
        }

        val device = extractBluetoothDevice(intent) ?: return

        if (!hasBluetoothPermissions()) {
            handleMissingPermissions()
            return
        }

        val deviceName = device.name
        if (deviceName != null && deviceName.startsWith(bleDiscoveryDeviceNamePrefix())) {
            handleSecoraDeviceFound(device)
        } else {
            logger.info("Classic Bluetooth discovery found device: $deviceName (${device.address})")
        }
    }

    /**
     * Extracts the BluetoothDevice from the Intent in a backward-compatible way.
     *
     * @param intent The intent from ACTION_FOUND broadcast.
     * @return The extracted BluetoothDevice, or null if not found.
     */
    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        val extras = intent.extras ?: return null

        return BundleCompat.getParcelable(
            extras,
            BluetoothDevice.EXTRA_DEVICE,
            BluetoothDevice::class.java
        )
    }

    /**
     * Handles SECORA device detection, filtering, locking, and updating UI.
     *
     * @param device The Bluetooth device detected.
     */
    private fun handleSecoraDeviceFound(device: BluetoothDevice) {
        logger.info("Classic Bluetooth discovery found SECORA device: ${device.name} (${device.address})")

        bleLock.lock()
        if (ActivityCompat.checkSelfPermission(
                requireActivity(), Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            // TO DO: Consider calling
            //    ActivityCompat#requestPermissions
            // here to request the missing permissions, and then overriding
            //   public void onRequestPermissionsResult(int requestCode, String[] permissions,
            //                                          int[] grantResults)
            // to handle the case where the user grants the permission. See the documentation
            // for ActivityCompat#requestPermissions for more details.
            return
        }

        // Do not show already-linked devices in the scan list.
        if (linkedDeviceAddresses.any { normalizeAddress(it) == normalizeAddress(device.address) }) {
            logger.debug("Skipping linked device in classic discovery: ${device.address}")
            return
        }

        selectedDeviceName = device.name
        try {
            if (bluetoothDevices.none { it.address == device.address }) {
                bluetoothDevices.add(device)
                if (bluetoothDevices.size == 1) {
                    hideScanLoaderWithMinimumDuration()
                }
                logger.info("Added SECORA device from classic discovery: ${device.name} (Total: ${bluetoothDevices.size})")
                updateClassicBluetoothUI()
            } else {
                logger.debug("Device ${device.name} already in scan list, skipping")
            }
        } finally {
            bleLock.unlock()
        }
    }

    /**
     * Updates the UI after detecting a SECORA device via classic Bluetooth discovery.
     *
     * Clears the empty-state message, refreshes [deviceAdapter] with [bluetoothDevices],
     * and shows the scan list while hiding the no-device placeholder.
     */
    private fun updateClassicBluetoothUI() {
        requireActivity().runOnUiThread {
            clearScanEmptyStateMessage()
            if (::deviceAdapter.isInitialized) {
                deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
                logger.debug("Updated adapter after classic discovery")
            } else {
                initializeDeviceAdapter()
            }

            binding.swipeRefreshScan.visibility = View.VISIBLE
            binding.tvNoDevice.visibility = View.GONE
        }
    }

    /**
     * onCreateView method is used to inflate the layout for this fragment
     *
     * @param inflater The LayoutInflater object that can be used to inflate
     *                 any views in the fragment.
     * @param container If non-null, this is the parent view that the fragment’s
     *                  UI should be attached to.
     * @param savedInstanceState If non-null, this fragment is being re-constructed
     *                           from a previous saved state.
     * @return The root View for the fragment's UI, or null if no UI is needed.
     */
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        binding = FragmentWalletAvailableDeviceBinding.inflate(inflater, container, false)
        activity = requireActivity() as MainActivity
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
        binding.tvCancel.visibility = View.GONE

        // Start collecting events from EventBus
        eventCollectorJob = viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                EventBus.events.collect { event ->
                    if ((event.action == ACTION_LISTENER ||
                            event.action == DEFAULT_CARD_CHANGE ||
                            event.action == ACTION_DEVICE_DETACH_COMPLETED) &&
                        ContextCompat.checkSelfPermission(
                            requireContext(),
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        handleRefreshEvent(event)
                    } else if (event.action == ACTION_DEVICE_STATUS_UPDATE) {
                        handleSuspendActivationNotificationEvent(event)
                    }
                }
            }
        }
        return binding.root
    }

    /**
     * Called when the fragment view is created.
     * Sets up UI elements, user profile icon, Bluetooth launcher, and back-press behavior.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_SCAN)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        restorePairedDevices()
        initView()
        binding.tvTitle.text = getString(R.string.wearables)
        setupBackPressedHandler()
        registerBluetoothLauncher()
        statusMonitor.attach(viewLifecycleOwner, requireContext())
        registerHostConnectionListener()
        if (hasBluetoothPermissions()) {
            presentHostPreconnectedDeviceIfNeeded()
        }
    }

    /** Hand state last pushed to [WearableHandState], to avoid needless adapter refreshes. */
    /** Shared poller producing the wearable status that drives the per-row hand icon. */
    private val statusMonitor = WearableStatusMonitor(onUpdate = ::onWearableStatus)

    /**
     * Maps each polled [status] to the connected wearable's hand (off-body / on-body / verified,
     * hidden when unreachable) and refreshes the list only when it changes.
     */
    private fun onWearableStatus(status: WearableStatus) {
        val hand = when {
            status.unreachable -> WearableHandState.Hand.HIDDEN
            status.presence == BodyPresenceTracker.Presence.ON_BODY && status.verified ->
                WearableHandState.Hand.VERIFIED
            status.presence == BodyPresenceTracker.Presence.ON_BODY -> WearableHandState.Hand.ON_BODY
            status.presence == BodyPresenceTracker.Presence.OFF_BODY -> WearableHandState.Hand.OFF_BODY
            else -> WearableHandState.Hand.HIDDEN
        }
        publishHand(if (status.unreachable) null else CdcvmApi.activeDeviceId(), hand)
    }

    /** Stores the resolved hand and refreshes the list when the hand state changes. */
    private fun publishHand(seId: String?, hand: WearableHandState.Hand) {
        val previousHand = WearableHandState.handFor(seId)
        if (seId != null) {
            WearableHandState.update(seId, hand)
        }
        if (previousHand != hand && isAdded && ::binding.isInitialized) {
            binding.rvDevices.adapter?.notifyDataSetChanged()
        }
    }

    /**
     * Refreshes the toolbar profile icon through [MainActivity.refreshProfileIcon],
     * which shows it only while the user is logged in. Called from [onResume] only.
     */
    private fun refreshProfileIcon() {
        if (!::activity.isInitialized) return
        activity.refreshProfileIcon()
    }

    /**
     * Registers a back press callback to handle custom behavior when back is pressed.
     * If loading is not active, navigates back using [backExit].
     */
    private fun setupBackPressedHandler() {
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    binding.customBottom.root.visibility = View.VISIBLE
                    binding.customBottom.llActive.visibility = View.VISIBLE
                    binding.customBottom.llPassive.visibility = View.GONE
                    // Stop scanning if currently scanning
                    activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
                    StorageRepository.saveBoolean(PreferenceKey.BACK_PRESSED_FLAG, false)
                    refreshHostExitButtonIfNeeded()

                    if (isScanning) {
                        if (ContextCompat.checkSelfPermission(
                                activity,
                                Manifest.permission.BLUETOOTH_CONNECT
                            ) == PackageManager.PERMISSION_GRANTED
                        ) {
                            stopWearableScanCompletely()
                        } else {
                            logger.debug("No BLUETOOTH_CONNECT permission when scanning a device")
                            isScanning = false
                            dismissFragmentScanOverlay()
                            resetScanningUI()
                            return
                        }
                        resetScanningUI()
                        return
                    }
                    if (resetWhenModelIsNotPresent) {
                        resetWhenModelIsNotPresent = false
                        resetScanningUI()
                    }

                    if (!isLoading) backExit()
                }
            })
    }

    /**
     * Stops the ongoing BLE scan and resets all related scan state.
     *
     * This method clears the discovered Bluetooth devices list, updates the
     * adapter with an empty snapshot, resets the scanning UI, and marks
     * the scanning flag as inactive.
     *
     * Requires BLUETOOTH_SCAN permission to safely stop scanning operations.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_SCAN)
    private fun stopWearableScanCompletely() {
        dismissFragmentScanOverlay()
        stopBleScan()
        bluetoothDevices.clear()
        if (::deviceAdapter.isInitialized) {
            deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
            resetScanningUI()
        }
        isScanning = false
    }


    /**
     * Registers an activity result launcher to handle enabling Bluetooth.
     * Proceeds with BLE scan if successful, otherwise shows error.
     */
    private fun registerBluetoothLauncher() {
        enableBluetoothLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    binding.customBottom.llActive.visibility = View.GONE
                    binding.customBottom.llPassive.visibility = View.GONE
                    binding.tvCancel.visibility = View.GONE
                    activity.supportActionBar?.setDisplayHomeAsUpEnabled(true)
                    StorageRepository.saveBoolean(PreferenceKey.BACK_PRESSED_FLAG, true)
                    refreshHostExitButtonIfNeeded()
                    try {
                        proceedWithScan()
                    } catch (e: SecurityException) {
                        logger.debug("SecurityException in enableBluetoothLauncher: ${e.message}")
                        showToast(BLUETOOTH_PERMISSION)
                        requestBluetoothPermissions()
                        binding.customBottom.llActive.visibility = View.VISIBLE
                        binding.customBottom.llPassive.visibility = View.GONE
                        binding.tvCancel.visibility = View.GONE
                        binding.tvNoDevice.visibility = View.VISIBLE
                        activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
                        showLoading(false)
                    }
                } else {
                    showToast(resources.getString(R.string.bluetooth_is_required_to_scan_devices))
                    binding.customBottom.root.visibility = View.VISIBLE
                    binding.customBottom.llActive.visibility = View.VISIBLE
                    binding.customBottom.llPassive.visibility = View.GONE
                    binding.tvCancel.visibility = View.GONE
                    binding.tvNoDevice.visibility = View.VISIBLE
                    activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
                    showLoading(false)
                    restoreAddDeviceScreen()
                }
            }
    }

    /**
     * Initializes views and sets up listeners
     */
    private fun initView() {
        checkPermissions()
        initBluetooth()
        setupSwipeRefresh()
        displayDeviceStatusIfRequired({
            CoroutineScope(Dispatchers.IO).launch {
                getDeviceList(requireContext())
            }
        })

        val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
        ContextCompat.registerReceiver(
            requireContext(), receiver, filter,
            ContextCompat.RECEIVER_EXPORTED
        )

        // Register connection state receiver
        val connectionFilter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            requireContext(), connectionStateReceiver,
            connectionFilter, ContextCompat.RECEIVER_EXPORTED
        )

        binding.customBottom.btnScan.setOnClickListener {
            addBLuetoothDevice()
        }

        binding.customBottom.llActive.setOnClickListener {
            addBLuetoothDevice()
        }

        binding.customBottom.btnPassive.setOnClickListener {
            ensureNfcReadyThenRun {
                showLoading(binding.loadingIcon.customProgressBar, true)
                showNfcSheet(parentFragmentManager)
                NfcScriptExecutionTracker.onNfcScriptStarted()
                WearableSession.executeNfcOperation(
                    requireActivity(),
                    CPLC,
                    null,
                    null,
                    null,
                    this
                )
            }
        }
    }

    /**
     * Starts the add-wearable flow over Bluetooth. It checks that Bluetooth is supported and that the permissions
     * are granted, hides the bottom bar and cancel controls, then either asks the user to enable Bluetooth or starts
     * scanning.
     */
    private fun addBLuetoothDevice() {
        val bluetoothManager =
            requireContext().getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val bluetoothAdapter: BluetoothAdapter? = bluetoothManager.adapter
        if (bluetoothAdapter == null) {
            Toast.makeText(requireContext(), R.string.bluetooth_not_supported, Toast.LENGTH_SHORT).show()
            restoreAddDeviceScreen()
            return
        }

        if (!hasBluetoothPermissions()) {
            logger.debug("Add Bluetooth: Bluetooth permissions not granted")
            handleMissingPermissions()
            return
        }

        val hostMac = PayExternalLaunch.syncHostConnectedWearableFromFission().orEmpty().ifEmpty {
            StorageRepository.readString(PreferenceKey.SELECTED_DEVICE_ADDRESS).trim()
        }
        if (PayExternalLaunch.isHostLaunch() && hostMac.isNotBlank() &&
            (BluetoothStateManager.activeProtocol != null ||
                BluetoothStateManager.isDeviceConnectedByAddress(hostMac))
        ) {
            presentHostPreconnectedDeviceIfNeeded()
            return
        }

        binding.customBottom.root.visibility = View.GONE
        binding.tvNoDevice.visibility = View.GONE
        binding.tvCancel.visibility = View.GONE
        binding.customBottom.llActive.visibility = View.GONE
        binding.customBottom.llPassive.visibility = View.GONE
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
        StorageRepository.saveBoolean(PreferenceKey.BACK_PRESSED_FLAG, true)

        try {
            if (!bluetoothAdapter.isEnabled) {
                val enableBtIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
                enableBluetoothLauncher.launch(enableBtIntent)
            } else {
                proceedWithScan()
            }
        } catch (e: SecurityException) {
            logger.debug("SecurityException starting Bluetooth enable/scan: ${e.message}")
            handleMissingPermissions()
        }
    }

    /**
     * Displays a bottom sheet that allows the user to scan for nearby wearable devices
     * or cancel the operation.
     *
     * The bottom sheet is displayed only when the fragment is attached and its state
     * has not been saved. The screen title and bottom view are updated while the dialog
     * is open and restored when the dialog is dismissed, provided scanning is not active.
     */
    private fun showAddDeviceBottomSheet() {
        val device = hostConnectedBluetoothDevice()
            ?: BluetoothStateManager.activeProtocol?.bluetoothDevice
        if (device == null) {
            showBluetoothNotConnected(requireContext())
            return
        }
        val displayName = resolveHostDeviceDisplayName(device)
        customSuccessDialogScanResult(displayName, device)
    }

    /**
     * Sets the message shown on the device list when no wearable is added yet.
     *
     * The layout already starts with [R.string.to_pay_add_first_wearable]; this changes it while
     * the add-wearable bottom sheet is open and puts it back when the screen is restored.
     *
     * @param messageRes String resource of the message to show.
     */
    private fun setEmptyMessage(@StringRes messageRes: Int) {
        binding.tvEmptyMessage.text = getString(messageRes)
    }

    /**
     * Loads the wearable models onboarded for the OEM, once per screen. A failed load, or an empty list from the
     * backend, is not kept and is retried on the next scan.
     *
     * @return `null` when the models are loaded, otherwise the error message to show.
     * @throws CancellationException if the coroutine is cancelled.
     */
    private suspend fun loadWearableModels(): String? {
        if (areWearableModelsLoaded) return null
        return try {
            val sdkResult = WalletRepository.fetchWearableModels(requireContext().applicationContext)
            val models = sdkResult.response?.wearableModels.orEmpty()
            when {
                !sdkResult.isSuccess -> {
                    logger.error("WearableModels: fetch failed: ${sdkResult.errorMessage}")
                    sdkResult.errorMessage.ifBlank { getString(R.string.something_went_wrong) }
                }

                models.isEmpty() -> {
                    logger.error("WearableModels: no wearable models onboarded for the OEM")
                    getString(R.string.no_wearable_models_onboarded_for_oem)
                }

                else -> {
                    wearableModels = models
                    areWearableModelsLoaded = true
                    null
                }
            }
        } catch (err: CancellationException) {
            throw err
        } catch (err: Exception) {
            logger.error("WearableModels: fetch failed: ${err.message}")
            getString(R.string.something_went_wrong)
        }
    }

    /**
     * Fetches the Secure Element (SE) setup scripts required for the wearable
     * factory reset process.
     *
     * Performs the API request with the given application context, so it does not depend on the fragment
     * still being attached after registration navigates away.
     * Logs an error if the request fails or an exception occurs.
     *
     * Coroutine cancellation is propagated to preserve structured concurrency.
     *
     * Currently, logs the number of setup scripts received instead of the complete
     * response. The fetched scripts will be retained for execution during the
     * wearable factory reset process in a future implementation.
     *
     * @param context Application context used for the request.
     */
    private suspend fun fetchSetupScripts(context: Context) {
        try {
            val sdkResult = WalletRepository.fetchSetupScripts(context)

            if (!sdkResult.isSuccess) {
                logger.error("${Constants.SETUP_SCRIPT_FAILED} ${sdkResult.errorMessage}")
                return
            }

            val setupScripts = sdkResult.response?.setupScripts
            logger.debug("SetupScripts: Successfully fetched. Script count: ${setupScripts?.size ?: 0}")

        } catch (err: CancellationException) {
            throw err
        } catch (err: Exception) {
            logger.error("${Constants.SETUP_SCRIPT_FAILED} ${err.message}")
        }
    }

    /**
     * Brings the device list screen back to its idle state after the add-device flow
     * is cancelled or cannot continue.
     *
     * Shows the bottom action bar again, resets the screen and toolbar titles, hides the
     * back arrow and clears the back-pressed flag so the user can retry adding a wearable.
     */
    private fun restoreAddDeviceScreen() {
        if (!isAdded || !::binding.isInitialized) return

        binding.customBottom.root.visibility = View.VISIBLE
        binding.customBottom.llActive.visibility = View.VISIBLE
        binding.customBottom.llPassive.visibility = View.GONE
        binding.tvTitle.text = getString(R.string.wearables)
        setEmptyMessage(R.string.to_pay_add_first_wearable)

        if (::activity.isInitialized) {
            activity.setToolbarTitle(getString(R.string.wearables))
            activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
        }

        StorageRepository.saveBoolean(
            PreferenceKey.BACK_PRESSED_FLAG, false
        )
        refreshHostExitButtonIfNeeded()
    }

    /**
     * Sets up SwipeRefreshLayout for pull-to-refresh scan functionality.
     * When user pulls down on the scan device list, BLE scan restarts.
     */
    private fun setupSwipeRefresh() {
        binding.swipeRefreshScan.setColorSchemeResources(
            R.color.colorPrimary,
            R.color.colorAccent,
            R.color.tealGreen
        )

        binding.swipeRefreshScan.setOnChildScrollUpCallback { _, _ ->
            binding.rvScanDevices.visibility == View.VISIBLE &&
                binding.rvScanDevices.canScrollVertically(-1)
        }
        binding.swipeRefreshDevices.setColorSchemeResources(
            R.color.colorPrimary,
            R.color.colorAccent,
            R.color.tealGreen
        )
        binding.swipeRefreshScan.setOnRefreshListener {
            val isScanScreen = binding.swipeRefreshScan.visibility == View.VISIBLE &&
                binding.swipeRefreshDevices.visibility != View.VISIBLE
            if (isScanScreen) {
                logger.debug("Pull-to-refresh: scan screen → restarting BLE scan")
                refreshScanDevices()
            } else {
                logger.debug("Pull-to-refresh: device list screen (from scan swipe) → refreshing payment device list")
                lifecycleScope.launch(AppDispatchers.IO) { getDeviceList(activity) }
            }
        }

        binding.swipeRefreshDevices.setOnRefreshListener {
            logger.debug("Pull-to-refresh: device list screen → refreshing payment device list")
            lifecycleScope.launch(AppDispatchers.IO) { getDeviceList(activity) }
        }
    }

    /**
     * Clears the current scanned device list and restarts BLE scanning.
     * Called when user triggers pull-to-refresh.
     */
    private fun refreshScanDevices() {
        binding.swipeRefreshScan.isEnabled = true
        // Stop any ongoing scan first
        if (isScanning && hasBluetoothPermissions()) {
            try {
                stopBleScan()
            } catch (e: SecurityException) {
                logger.debug("SecurityException stopping scan: ${e.message}")
            }
        }

        // Clear existing scanned devices
        bluetoothDevices.clear()
        if (::deviceAdapter.isInitialized) {
            deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
        }
        clearScanEmptyStateMessage()

        // Start fresh scan
        if (hasBluetoothPermissions()) {
            startBleScan()
        }
        binding.swipeRefreshScan.isRefreshing = false
    }

    /**
     * Stops pull-to-refresh on both the device list and scan list swipe containers.
     */
    private fun stopAllSwipeRefreshing() {
        binding.swipeRefreshScan.isRefreshing = false
        binding.swipeRefreshDevices.isRefreshing = false
    }

    /**
     * Registers a payment device through the SDK and handles the server response.
     *
     * On successful registration, handles the registration response and initiates
     * fetching Secure Element (SE) setup scripts for later use during factory reset.
     *
     * If registration fails, handles the error response and performs the required
     * BLE disconnection and pairing cleanup when applicable.
     *
     * @param seId Secure Element ID of the device to register.
     * @param device Name of the device to register.
     * @param wearableDeviceModelId Wearable device model identifier associated with the device.
     * @param delinkFromDifferentUser Indicates whether the device needs to be
     * delinked from a different user before registration.
     */
    private fun registerDeviceApiCall(
        seId: String, device: String,
        wearableDeviceModelId: String = "",
        delinkFromDifferentUser: Boolean = false
    ) {
        val isNfcRegistrationAttempt = device.startsWith(Constants.NFC_DEVICE_MODEL, ignoreCase = true)
        if (!isNetworkAvailable(requireContext())) {
            showLoading(false)
            confirmDataDialog(getString(R.string.data_enable))
            return
        }

        val appContext = requireContext().applicationContext
        val portalWearableId = ConfiguredWalletIdentity.wearableId(appContext)
        val modelIdForRegister = portalWearableId.ifBlank { wearableDeviceModelId }
        lifecycleScope.launch {
            showRegistrationProgress(true)
            val sdkResult =
                WalletRepository.registerPaymentDevice(
                    context = activity,
                    seId = seId,
                    deviceName = device,
                    wearableDeviceModelId = modelIdForRegister
                )
            if (sdkResult.isSuccess &&
                sdkResult.statusMessage == CommonResponse.SUCCESS.response
            ) {
                handleRegisterResponse(sdkResult.statusMessage, seId, device, delinkFromDifferentUser)
                fetchSetupScripts(appContext)
                return@launch
            }
            if (sdkResult.isSuccess) {
                forceHideLoading()
                handleRegisterResponse(sdkResult.statusMessage, seId, device, delinkFromDifferentUser)
                return@launch
            }

            // Error case scenario: force clear blur/loader so dialog OK cannot leave a blocked overlay.
            forceHideLoading()
            handleSessionOrError(sdkResult.errorMessage) {
                if (!isNfcRegistrationAttempt && !isNFC()) {
                    safelyDisconnectBLE(seId)
                    clearGhostPairing(seId)
                    handleScanScreen()
                }
                statusDialog(activity, sdkResult.errorMessage)
            }
        }
    }

    /**
     * Handles SDK register response based on statusMessage value.
     */
    private suspend fun handleRegisterResponse(
        statusMessage: String, seId: String, device: String,
        delinkFromDifferentUser: Boolean = false
    ) {
        when (statusMessage) {
            CommonResponse.SUCCESS.response -> {
                handleSuccessState(seId, device, delinkFromDifferentUser)
            }

            else -> handleOtherErrors(statusMessage, seId, device)
        }
    }

    /**
     * Completes the device registration success path: persists the device name, stops scanning, refreshes UI, and loads pending tasks.
     *
     * @param seId The Secure Element ID for the registered device.
     * @param device Display name of the wearable to store in preferences.
     * @param delinkFromDifferentUser When true, skips the immediate pending-task fetch for delink flows.
     */
    private suspend fun handleSuccessState(
        seId: String,
        device: String,
        delinkFromDifferentUser: Boolean = false
    ) {
        StorageRepository.saveString(PreferenceKey.DEVICE_NAME, device)
        StorageRepository.saveString(
            registrationPairingGraceKey(seId),
            (System.currentTimeMillis() + 5 * 60_000L).toString()
        )
        val (response, confirmed) = confirmRegisteredDevice(seId)
        if (view == null) return

        forceHideLoading()
        dismissFragmentScanOverlay()
        if (isScanning && hasBluetoothPermissions()) {
            try {
                stopBleScan()
                logger.debug("Scan stopped - device registered successfully")
            } catch (e: SecurityException) {
                logger.debug("SecurityException stopping scan: ${e.message}")
            }
        }

        activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
        binding.apply {
            tvTitle.text = getString(R.string.wearables)
            tvCancel.visibility = View.GONE
            swipeRefreshScan.visibility = View.GONE
            customBottom.root.visibility = View.VISIBLE
            swipeRefreshDevices.visibility = View.VISIBLE
            customBottom.llActive.visibility = View.VISIBLE
            customBottom.llPassive.visibility = View.GONE
        }
        if (response != null) {
            onPaymentDevicesFetchSuccess(response, showLoader = false)
        }
        if (!confirmed) {
            logger.debug("Registration succeeded but the payment device list did not confirm the device")
            statusDialog(activity, getString(R.string.device_registration_pending_confirmation))
            BluetoothStateManager.syncSelectedDeviceConnection(seId)
            statusMonitor.requestPoll()
            return
        }

        clearDevice()
        if (!delinkFromDifferentUser) {
            fetchPendingTasks(seId, "", fromRegisterPaymentSuccess = true)
        }
        if (::activity.isInitialized && !activity.isFinishing) {
            StorageRepository.clearAllLocalCardData(activity, clearUserNicknames = false)
        }
        BluetoothStateManager.syncSelectedDeviceConnection(seId)
        statusMonitor.requestPoll()
        if (::activity.isInitialized && isAdded) {
            activity.setToolbarTitle(getString(R.string.wearables))
        }
    }

    /** Polls [WalletRepository.fetchPaymentDevices] until [seId] appears (2.1.0 registration confirm). */
    private suspend fun confirmRegisteredDevice(
        seId: String
    ): Pair<FetchPaymentDevicesResponse?, Boolean> {
        val context = requireContext().applicationContext
        var latestResponse: FetchPaymentDevicesResponse? = null
        for (retryDelay in listOf(0L, 1_000L, 2_000L, 4_000L)) {
            delay(retryDelay)
            val result = withTimeoutOrNull(5_000L) {
                WalletRepository.fetchPaymentDevices(context)
            } ?: continue
            val response = result.response ?: continue
            if (!result.isSuccess || response.statusMessage != CommonResponse.SUCCESS.response ||
                isResponseInvalid(response)
            ) {
                continue
            }

            latestResponse = response
            if (response.paymentDeviceLists.any { seId.equals(it.seId, ignoreCase = true) }) {
                return response to true
            }
        }
        return latestResponse to false
    }

    private fun registrationPairingGraceKey(seId: String) = "REGISTRATION_PAIRING_GRACE_$seId"

    /**
     * Handles non-success and non-token-expired server responses.
     */
    private fun handleOtherErrors(
        statusMessage: String?, seId: String, device: String
    ) {
        val isNfcRegistrationAttempt = device.startsWith(Constants.NFC_DEVICE_MODEL, ignoreCase = true)
        showLoading(true)

        if (statusMessage?.startsWith(Constants.DEVICE_LINKED_WITH_ANOTHER_USER_MESSAGE, true) == true) {
            val wearableAppInstanceId = extractWearableAppInstanceId(statusMessage)

            showDeLinkDialog(
                message = getString(R.string.text_delink_confirm_message),
                wearableAppInstanceId = wearableAppInstanceId,
                seId = seId,
                selectedDevice = device,
                connected = isNFC() || BluetoothStateManager.isConnected
            )
            return
        }

        if (!isNfcRegistrationAttempt && !isNFC()) {
            bleProtocol?.let { protocol ->
                WearableSession.disconnectBle(protocol)
            }

            clearGhostPairing(seId)
            handleScanScreen()
            resetWhenModelIsNotPresent = true
        }
        // In some sequential flows, hide calls can be suppressed; force clear to avoid stuck blur UI.
        forceHideLoading()
        statusDialog(requireActivity(), statusMessage)
    }

    /**
     * Extracts the wearable app instance id from a server error message, if available.
     *
     * The id is read from free text, so both the current ("wearableAppInstanceId = ") and the legacy
     * ("paymentAppInstanceId = ") spellings are accepted in case the backend message wording differs.
     */
    private fun extractWearableAppInstanceId(message: String?): String {
        if (message == null) return ""
        for (keyword in listOf("wearableAppInstanceId = ", "paymentAppInstanceId = ")) {
            val startIndex = message.indexOf(keyword)
            if (startIndex != -1) {
                return message.substring(startIndex + keyword.length).removeSuffix(")")
            }
        }
        return ""
    }

    /**
     * Checks required permissions
     */
    private fun checkPermissions() {
        if (!hasBluetoothPermissions() &&
            !StorageRepository.readBoolean(PreferenceKey.HAS_REQUESTED_NEARBY_DEVICES_PERMISSION)
        ) {
            requestBluetoothPermissions()
        }
    }

    /**
     * Initializes Bluetooth
     */
    private fun initBluetooth() {
        val bluetoothManager = requireActivity().getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter

        if (!requireContext().packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)) {
            Toast.makeText(requireContext(), R.string.bluetooth_not_supported, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Safely retrieves the device name with permission checks
     */
    private fun getSafeDeviceName(device: BluetoothDevice): String? {
        return if (hasBluetoothPermissions()) {
            try {
                device.name
            } catch (e: SecurityException) {
                logger.debug("SecurityException accessing device name: ${e.message}")
                null
            }
        } else {
            logger.debug("BLUETOOTH_CONNECT permission not granted for device name access")
            null
        }
    }

    /**
     * Starts Bluetooth discovery
     */
    private fun startDiscovery() {
        if (!hasBluetoothPermissions()) {
            logger.debug("Bluetooth scan permission not granted")
            showToast(BLUETOOTH_SCAN_PERMISSION_REQUIRED)
            requestBluetoothPermissions()
            showLoading(false)
            return
        }

        try {
            if (hasBluetoothPermissions() && bluetoothAdapter.isDiscovering) {
                bluetoothAdapter.cancelDiscovery()
            }
            activity.showLoading(false, "")
            isLoading = false
            activity.showScannerLoading(false)
            binding.swipeRefreshScan.visibility = View.VISIBLE
            binding.tvNoDevice.visibility = View.GONE
            startBleScan()
        } catch (e: SecurityException) {
            logger.debug("SecurityException in startDiscovery: ${e.message}")
            showToast(BLUETOOTH_PERMISSION)
            requestBluetoothPermissions()
            showLoading(false)
        }
    }

    /**
     * Starts the wearable device discovery.
     *
     * Checks the Bluetooth permissions, then loads the wearable models onboarded for the OEM before scanning. When
     * the models cannot be loaded, or the backend returns none, the scan does not start: an error is shown and the
     * screen returns to the device list, so a device is never rejected only because the list is missing.
     */
    private fun startBleScan() {
        startBleScanInternal()
    }

    /**
     * Initializes and starts BLE scanning to discover nearby wearable devices.
     *
     * Stops any existing scan, initializes the BLE scanner, checks for
     * already bonded devices, and starts BLE scanning with low-latency settings.
     * Classic Bluetooth discovery is also initiated when permitted.
     *
     * Stops scanning after the configured timeout and updates the device list
     * with the discovered devices.
     *
     * Handles Bluetooth permission and scanning-related exceptions.
     */
    private fun startBleScanInternal() {
        bluetoothDevices.clear()
        if (PayExternalLaunch.isHostLaunch()) {
            hostConnectedBluetoothDevice()?.let { replaceHostPreconnectedScanList(it) }
        } else {
            BluetoothStateManager.activeProtocol?.bluetoothDevice?.let { bluetoothDevices.add(it) }
        }
        deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
        hideScanLoaderWithMinimumDuration()
    }

    /**
     * Checks whether a wearable model is onboarded for the OEM, ignoring case and surrounding spaces.
     *
     * @param wearableDeviceModelId The wearable device model ID from the CPLC, in hexadecimal.
     * @return `true` if the model is in the list from the backend, `false` otherwise or when the ID is blank.
     */
    private fun isActiveDevice(wearableDeviceModelId: String): Boolean {
        val id = wearableDeviceModelId.trim()
        if (id.isEmpty()) return false
        val portalWearableId = ConfiguredWalletIdentity.wearableId(requireContext()).trim()
        if (portalWearableId.isNotBlank() && id.equals(portalWearableId, ignoreCase = true)) {
            return true
        }
        return wearableModels.any { it.wearableModelId?.trim().equals(id, ignoreCase = true) }
    }

    /**
     * Rejects a BLE device whose wearable model is not onboarded for the OEM.
     *
     * Disconnects it and removes it from the connected and scanned devices before anything about it is stored,
     * then returns to the device list and tells the user.
     *
     * @param device The connected Bluetooth device.
     */
    private fun rejectInactiveDevice(device: BluetoothDevice) {
        logger.debug("WearableModels: wearable model not onboarded, device rejected")
        setSecureState(SecureBLEState.UNPAIRED)
        try {
            disconnectAndRemoveDevice(device.address)
        } catch (e: SecurityException) {
            logger.debug("SecurityException disconnecting rejected device: ${e.message}")
            bleProtocol?.let { WearableSession.disconnectBle(it) }
        }
        bleProtocol = null
        showRegisteredDeviceUI()
        statusDialog(requireActivity(), getString(R.string.wearable_model_not_onboarded_for_oem)) {
            /* Stay on the device list. */
        }
    }

    /**
     * Stops BLE scan
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_SCAN)
    private fun stopBleScan() {
        binding.swipeRefreshScan.isRefreshing = false
        delayedScanRunnable?.let { handler.removeCallbacks(it) }
        delayedScanRunnable = null
        stopBleScanner()
        stopClassicDiscovery()
        isScanning = false
        noDeviceCheckpointRunnable?.let { handler.removeCallbacks(it) }
        noDeviceCheckpointRunnable = null
        scanRunnable?.let { handler.removeCallbacks(it) }
        scanRunnable = null
    }

    /**
     * Stops the BLE scanner if currently scanning.
     */
    private fun stopBleScanner() {
        if (!isScanning || bluetoothLeScanner == null || !hasBluetoothPermissions()) return
        try {
            bluetoothLeScanner?.stopScan(bleScanCallback)
            logger.info("BLE scan stopped")
        } catch (e: SecurityException) {
            logger.debug("SecurityException stopping BLE scan: ${e.message}")
        } catch (e: Exception) {
            logger.debug("Error stopping BLE scan: ${e.message}")
        }
    }

    /**
     * Starts classic Bluetooth discovery alongside BLE scan (registered via [receiver]).
     */


    /**
     * Stops classic Bluetooth discovery if currently discovering.
     */
    private fun stopClassicDiscovery() {
        val adapter = bluetoothAdapter

        // Explicit permission check required for Android 12+
        if (ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            logger.debug("BLUETOOTH_CONNECT permission not granted")
            return
        }

        if (!adapter.isDiscovering) return

        try {
            adapter.cancelDiscovery()
            logger.info("Classic Bluetooth discovery stopped")
        } catch (e: SecurityException) {
            logger.error("SecurityException stopping classic Bluetooth discovery:: $e")
        }
    }

    /**
     * Stops BLE scanning, and disconnects any
     * connected Bluetooth devices when the fragment is destroyed.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_SCAN)
    override fun onDestroy() {
        super.onDestroy()
        stopBleScan()
        bleLock.lock()
        try {
            connectedBleProtocols.values.forEach { disconnectProtocolAndRemoveFromState(it) }
            connectedBleProtocols.clear()
            bleProtocol = null
            logger.debug("Bluetooth disconnected in onDestroy: onDestroy")
        } finally {
            bleLock.unlock()
        }
        handler.removeCallbacksAndMessages(null)
    }

    /**
     * Registers Bluetooth UI state listener to refresh device list when connection state changes
     * (e.g. after reconnecting and cancelling delink confirmation).
     */
    override fun onStart() {
        super.onStart()
        BluetoothUiStateManager.register(requireContext(), connectionStateRefreshListener)
    }

    /** Unregisters the Bluetooth UI state listener registered in [onStart]. */
    override fun onStop() {
        super.onStop()
        BluetoothUiStateManager.unregister(connectionStateRefreshListener)
    }

    private val connectionStateRefreshListener: () -> Unit = {
        if (isAdded) {
            refreshDeviceListConnectionState()
        }
    }

    /**
     * Cleans up all BroadcastReceivers registered in onCreateView() to ensure proper
     * alignment with the Fragment view lifecycle.
     */
    override fun onDestroyView() {
        addDeviceSheet?.let { dialog ->
            dialog.setOnDismissListener(null)
            dialog.dismiss()
            addDeviceSheet = null
        }
        super.onDestroyView()

        try {
            requireContext().unregisterReceiver(receiver)
        } catch (e: IllegalArgumentException) {
            logger.noStackTraceLog("Receiver not registered during cleanup", e)
        }

        try {
            requireContext().unregisterReceiver(connectionStateReceiver)
        } catch (e: IllegalArgumentException) {
            logger.noStackTraceLog("ConnectionReceiver not registered during cleanup", e)
        }

        // Cancel event collection
        eventCollectorJob?.cancel()
        eventCollectorJob = null
    }

    /**
     * Controls the visibility of a loading indicator and updates the parent activity’s loading state.
     *
     * @param show `true` to display the loading indicator, `false` to hide it.
     */
    private fun showLoading(show: Boolean) {
        requireActivity().runOnUiThread {
            if (!show && FcmSecureFlowCoordinator.isLoaderHoldActive()) {
                logger.debug("Suppressing loader hide during FCM secure flow")
                return@runOnUiThread
            }
            if (suppressDeleteScriptLoaderHides && !show) {
                logger.debug("Suppressing loader hide while sequential delete scripts are in progress")
                return@runOnUiThread
            }
            isLoading = show
            activity.showLoading(
                show, if (show) getString(R.string.text_please_wait) else ""
            )
        }
    }

    /**
     * Uses pull-to-refresh on the device list when visible; otherwise falls back to the full-screen loader.
     */
    private fun showRegistrationProgress(show: Boolean) {
        requireActivity().runOnUiThread {
            if (!isAdded) return@runOnUiThread
            if (binding.swipeRefreshDevices.isVisible) {
                binding.swipeRefreshDevices.isRefreshing = show
                if (show) forceHideLoading()
            } else {
                showLoading(show)
            }
        }
    }

    /**
     * Always hides loader/blur immediately, bypassing suppression logic.
     */
    private fun forceHideLoading() {
        suppressDeleteScriptLoaderHides = false
        isLoading = false
        if (::binding.isInitialized) {
            binding.swipeRefreshDevices.isRefreshing = false
        }
        logger.debug("forceHideLoading: clearing loader/blur state")
        activity.showLoading(false, "")
    }

    /**
     * backExit method is used to go back to Home Fragment
     */
    private fun backExit() {
        val navController = findNavController()
        val currentId = navController.currentDestination?.id
        currentId?.let { navController.navigate(it) }
    }

    /**
     * Fetches the list of registered payment devices using the SDK API and updates the UI accordingly.
     * On success, the device list is shown and individual item interactions are configured.
     * On long press, device de-link API is triggered.
     *
     * @param context The context used for API call and preference storage.
     * @param showLoader When true, shows the full-screen loader; when false, uses pull-to-refresh only.
     */
    private fun getDeviceList(context: Context, showLoader: Boolean = true) {
        stopScanIfFetchingDeviceList()
        if (isLoginOlderThanSessionExpiryDuration()) {
            navigateToLoginScreen()
            return
        }

        if (showLoader) {
            showLoading(true)
            schedulePostRegisterLoaderSafetyHide()
        } else {
            clearPostRegisterLoaderSafetyHide()
            if (binding.swipeRefreshDevices.isVisible) {
                binding.swipeRefreshDevices.isRefreshing = true
            }
        }

        lifecycleScope.launch {
            val sdkResult = WalletRepository.fetchPaymentDevices(context = context)
            if (sdkResult.isSuccess) {
                sdkResult.response?.let { fetchPaymentDevicesResponse ->
                    onPaymentDevicesFetchSuccess(fetchPaymentDevicesResponse, showLoader)
                }
            } else {
                clearPostRegisterLoaderSafetyHide()
                showLoading(false)
                forceHideLoading()
                stopAllSwipeRefreshing()
                handleSessionOrError(sdkResult.errorMessage)
            }
        }
    }

    /**
     * Stops BLE and classic discovery before fetching the registered device list from the server.
     */
    private fun stopScanIfFetchingDeviceList() {
        if (isScanning && hasBluetoothPermissions()) {
            try {
                stopBleScan()
                logger.debug("Scan stopped - fetching device list")
            } catch (e: SecurityException) {
                logger.debug("SecurityException stopping scan: ${e.message}")
            }
        }
    }

    /**
     * Applies a successful fetchPaymentDevices response: updates linked addresses, list UI, and scan adapter.
     *
     * @param response   SDK response containing registered payment devices.
     * @param showLoader Whether the fetch was started with the full-screen loader.
     */
    private fun onPaymentDevicesFetchSuccess(response: FetchPaymentDevicesResponse, showLoader: Boolean = true) {
        stopFetchUiState(showLoader)
        stopAllSwipeRefreshing()
        if (isResponseInvalid(response)) {
            return
        }

        when (response.statusMessage) {
            CommonResponse.SUCCESS.response -> applySuccessfulPaymentDeviceListResponse(
                response,
                suppressUiActions = !showLoader
            )

        }

        refreshLinkedDeviceAddresses()
        refreshScanAdapterAfterFetch()
        if (hasBluetoothPermissions()) presentHostPreconnectedDeviceIfNeeded()
    }

    /**
     * Hides loaders and swipe-refresh indicators after a device-list fetch completes.
     *
     * @param showLoader Mirrors the flag passed to [getDeviceList].
     */
    private fun stopFetchUiState(showLoader: Boolean) {
        clearPostRegisterLoaderSafetyHide()
        binding.swipeRefreshDevices.isRefreshing = false
        if (showLoader) showLoading(false) else forceHideLoading()
    }

    /**
     * Schedules a safety timeout to hide the loader if registration or fetch hangs.
     *
     * @param timeoutMs Maximum time before the loader is force-hidden.
     */
    private fun schedulePostRegisterLoaderSafetyHide(timeoutMs: Long = 12000L) {
        clearPostRegisterLoaderSafetyHide()
        val runnable = Runnable {
            if (!isAdded) return@Runnable
            if (isLoading) {
                logger.debug("Post-register loader safety timeout reached; force hiding loader")
                forceHideLoading()
                stopAllSwipeRefreshing()
            }
        }
        postRegisterLoaderSafetyRunnable = runnable
        handler.postDelayed(runnable, timeoutMs)
    }

    /**
     * Cancels the post-register loader safety timeout when the flow completes normally.
     */
    private fun clearPostRegisterLoaderSafetyHide() {
        postRegisterLoaderSafetyRunnable?.let { handler.removeCallbacks(it) }
        postRegisterLoaderSafetyRunnable = null
    }

    /**
     * Rebuilds the in-memory set of BLE addresses for devices already linked on the server.
     */
    private fun refreshLinkedDeviceAddresses() {
        linkedDeviceAddresses.clear()
        distinctDevices.forEach { device ->
            device.seId?.let { seId ->
                val address = getBluetoothAddressForSeId(seId)
                if (address.isNotEmpty()) {
                    linkedDeviceAddresses.add(address)
                }
            }
        }
    }

    /**
     * Notifies the scan adapter after the linked-device list changes so bonded devices are filtered correctly.
     */
    private fun refreshScanAdapterAfterFetch() {
        if (!isNFC() && ::deviceAdapter.isInitialized) {
            try {
                removeLinkedDevicesFromList()
            } catch (e: Exception) {
                TODO("Not yet implemented")
            }
            requireActivity().runOnUiThread {
                deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
            }
        }
    }

    /**
     * Maps the SDK payment-device response into UI [PaymentDeviceList] items.
     *
     * @param response Successful fetchPaymentDevices response body.
     */
    private fun getListData(response: FetchPaymentDevicesResponse): List<PaymentDeviceList> {
        return response.paymentDeviceLists.distinctBy { it.seId?.trim()?.uppercase() }.map {
            PaymentDeviceList(
                seId = it.seId,
                wearableAppInstanceId = it.wearableAppInstanceId,
                deviceModel = it.deviceModel,
                walletAppInstanceId = it.walletAppInstanceId,
                deviceName = it.deviceName,
                wearableDeviceModelId = it.wearableDeviceModelId,
                data = ImageUtils.base64ToBitmap(it.deviceMediaContent?.data!!),
                status = it.status,
                codeChallenge = it.codeChallenge
            )
        }.also { devices ->
            devices.forEach { device ->
                DeviceDetachTargetResolver.savePaymentAppToSeIdMapping(
                    requireContext(),
                    device.wearableAppInstanceId,
                    device.seId.orEmpty()
                )
            }
        }
    }

    /**
     * Updates adapter data and visibility after a valid payment-device list is received.
     *
     * @param response Successful fetchPaymentDevices response body.
     */
    private fun applySuccessfulPaymentDeviceListResponse(
        response: FetchPaymentDevicesResponse,
        suppressUiActions: Boolean = false
    ) {
        logger.debug("Applying payment device list response. suppressUiActions=$suppressUiActions")
        distinctDevices = getListData(response);
        val serverSeIds = distinctDevices.mapNotNull { it.seId }.toSet()
        val localSeIds = getPairedSeIds()

        // Cache each device's backend codeChallenge (companion PIN sync) keyed by SE ID, so
        // CdcvmApi can pre-seed the local passcode challenge store on a phone that never ran
        // local UC-01 Setup for this device. Pure local storage — no BLE connection required.
        distinctDevices.forEach { device ->
            val seId = device.seId?.trim()
            val codeChallenge = device.codeChallenge?.trim()
            if (!seId.isNullOrEmpty() && !codeChallenge.isNullOrEmpty()) {
                StorageRepository.saveString(PreferenceKey.codeChallengeKey(seId), codeChallenge)
            }
        }

        localSeIds
            .filterNot { localSeId ->
                serverSeIds.any { it.equals(localSeId, ignoreCase = true) } ||
                    (StorageRepository.readString(registrationPairingGraceKey(localSeId))
                        .toLongOrNull() ?: 0L) > System.currentTimeMillis()
            }
            .forEach { localSeId ->
                logger.debug("Clearing stale local pairing for seId=$localSeId")
                clearGhostPairing(localSeId)
            }
        requireActivity().runOnUiThread {
            setupDeviceListUI()
        }
    }

    /**
     * Validates the payment device response structure to ensure required fields are not empty.
     *
     * @param response The response body from fetchPaymentDevices API.
     * @return True if the response is invalid; false otherwise.
     */
    private fun isResponseInvalid(response: FetchPaymentDevicesResponse): Boolean {
        return response.statusMessage.isNullOrEmpty() || (response.paymentDeviceLists.isNotEmpty() && response.paymentDeviceLists.any {
            it.seId.isNullOrEmpty() || it.deviceModel.isNullOrEmpty() || it.wearableAppInstanceId.isNullOrEmpty() || it.deviceName.isNullOrEmpty()
        })
    }

    /**
     * to handle wearable device item click event
     */
    private fun handleDeviceClickEvent(device: PaymentDeviceList) {
        logger.debug("deviceStatus :: on item clicked")
        if (isLoginOlderThanSessionExpiryDuration()) {
            navigateToLoginScreen()
            return
        }
        if (!isNetworkAvailable(requireContext())) {
            confirmDataDialog(getString(R.string.data_enable))
            return
        }

        logger.debug("deviceStatus :: status " + device.status)
        if (device.status?.isNotEmpty() == true
            && (device.status.toString().equals(CardStatus.SUSPENDED.toString(), ignoreCase = true))
        ) {
            statusDialog(activity, getString(R.string.suspended_message, device.deviceName));
            return
        }

        DeviceDetachTargetResolver.savePaymentAppToSeIdMapping(
            requireContext(),
            device.wearableAppInstanceId,
            device.seId.orEmpty()
        )
        StorageRepository.apply {
            saveString(
                PreferenceKey.PAYMENT_APP_INSTANCE_ID,
                device.wearableAppInstanceId.toString()
            )
            saveString(PreferenceKey.DEVICE_SE_ID, device.seId.toString())
            saveString(PreferenceKey.DEVICE_NAME, device.deviceName.toString())
            saveString(PreferenceKey.DEVICE_IMAGE, ImageUtils.bitmapToBase64(device.data!!))
            saveString(PreferenceKey.WEARABLE_MODEL_ID, device.wearableDeviceModelId.orEmpty())
            selectStoredBleAddress(device.seId.orEmpty())
        }
        CardListFragment.shouldForceApiRefresh = true

        val bundle = Bundle().apply {
            putString(BundleKey.PAYMENT_APP_INSTANCE_ID, device.wearableAppInstanceId)
            putString(BundleKey.DEVICE_NAME, device.deviceName)
            putString(
                BundleKey.WEARABLE_MODEL_ID,
                device.wearableDeviceModelId.orEmpty()
            )
            putBoolean(BundleKey.NAVIGATED_FROM_AVAILABLE_DEVICE, true)
        }

        findNavController().navigate(R.id.cardListFragment, bundle)
    }

    /**
     * Updates the UI with the fetched list of payment devices and sets click handlers.
     *
     * @param context The application or fragment context.
     * The valid response containing device list.
     */
    private fun setupDeviceListUI() {
        if (distinctDevices.isNotEmpty()) {
            updateDistinctListForAdapter()
            binding.tvNoDevice.visibility = View.GONE
            statusMonitor.requestPoll()
            binding.rvDevices.adapter =
                PaymentDeviceAdapter(distinctDevices, onItemClicked = { _, pos ->
                    handleDeviceClickEvent(distinctDevices[pos])
                }, onItemLongPress = { pos, deviceName ->
                    val device = distinctDevices[pos]
                    DeviceDetachTargetResolver.savePaymentAppToSeIdMapping(
                        requireContext(),
                        device.wearableAppInstanceId,
                        device.seId.orEmpty()
                    )

                    // Store selected device name (and seId) so background reconnect scan can match by name
                    StorageRepository.apply {
                        saveString(PreferenceKey.PAYMENT_APP_INSTANCE_ID, device.wearableAppInstanceId.toString())
                        saveString(PreferenceKey.DEVICE_SE_ID, device.seId.toString())
                        saveString(PreferenceKey.DEVICE_NAME, device.deviceName.toString())
                        saveString(PreferenceKey.WEARABLE_MODEL_ID, device.wearableDeviceModelId.orEmpty())
                    }

                    handleDeviceLongPressClickEvent(device, deviceName)
                }, onButtonClick = { _, pos ->
                    if (!isNetworkAvailable(requireContext())) {
                        confirmDataDialog(getString(R.string.data_enable))
                        return@PaymentDeviceAdapter
                    }

                    val device = distinctDevices[pos]
                    customSuccessDialog(
                        device.deviceModel.toString(), device.seId.toString(), isExisting = true
                    )
                })
        } else {
            // Important: clear old adapter data so stale rows are not shown when server returns empty list.
            binding.rvDevices.adapter = PaymentDeviceAdapter(
                emptyList(),
                onItemClicked = { _, _ -> },
                onItemLongPress = { _, _ -> },
                onButtonClick = { _, _ -> }
            )
            binding.swipeRefreshDevices.visibility = View.VISIBLE
            binding.tvNoDevice.visibility =
                if (hostPreconnectedUiPresented && bluetoothDevices.isNotEmpty()) View.GONE
                else View.VISIBLE
            if (hasBluetoothPermissions()) {
                presentHostPreconnectedDeviceIfNeeded()
            }
        }
    }

    /**
     * Updates the device list with accessibility status based on the current wallet association.
     *
     * Marks devices as accessible when multi-companion support is enabled or when the
     * device is associated with the active wallet.
     */
    private fun updateDistinctListForAdapter() {
        val walletId = StorageRepository.readString(key = PreferenceKey.WALLET_ID)

        distinctDevices = distinctDevices.map { device ->
            device.copy(
                isDeviceAccessible = Constants.IS_MULTI_COMPANION_ENABLED ||
                    device.walletAppInstanceId == walletId
            )
        }
    }

    /**
     * Handles long-press on a registered device: shows delink confirmation when BLE is connected or NFC is used.
     *
     * @param device     Registered payment device from the server list.
     * @param deviceName Display name shown in the delink dialog.
     */
    private fun handleDeviceLongPressClickEvent(device: PaymentDeviceList, deviceName: String) {
        if (!isNFC()) {
            customDeleteDialog(
                device.wearableAppInstanceId.toString(),
                device.seId.toString(),
                deviceName
            )
        } else {
            ensureNfcReadyThenRun {
                customDeleteDialog(
                    device.wearableAppInstanceId.toString(),
                    device.seId.toString(),
                    deviceName
                )
            }
        }
    }

    /**
     * Displays a custom confirmation dialog asking the user if they want to add the selected device.
     *
     * @param selectedDevice The name or identifier of the selected device.
     * @param seId The Secure Element (SE) ID associated with the device.
     * @param isExisting Indicates whether the device is already known in the system.
     */
    private fun customSuccessDialog(
        selectedDevice: String, seId: String, isExisting: Boolean
    ) {
        logger.debug("customSuccessDialog $isExisting selectedDevice $selectedDevice")
        if (activeDialog?.isShowing == true) return

        val dialogViewBinding = DialogCommonMessageBinding.inflate(layoutInflater)
        val alertDialog = AlertDialog.Builder(requireContext())
            .setView(dialogViewBinding.root)
            .create()
        activeDialog = alertDialog // Keep track of it

        dialogViewBinding.txtTitle.text = getString(R.string.dialog_title)
        dialogViewBinding.txtOK.text = getString(R.string.text_confirm)
        dialogViewBinding.txtCancel.text = getString(R.string.cancel)
        dialogViewBinding.txtMessage.text = getString(
            R.string.wants_to_add_device,
            selectedDevice
        )

        dialogViewBinding.txtCancel.setOnClickListener {
            alertDialog.dismiss()
        }
        dialogViewBinding.txtOK.setOnClickListener {
            if (!isNetworkAvailable(requireContext())) {
                showLoading(false)
                confirmDataDialog(getString(R.string.data_enable))
                return@setOnClickListener
            }
            alertDialog.dismiss()
            if (bleProtocol != null) {
                val wearableModelIdHex = StorageRepository.readString(PreferenceKey.WEARABLE_MODEL_ID)
                registerDeviceApiCall(
                    seId,
                    selectedDevice,
                    wearableModelIdHex
                )
            } else {
                CoroutineScope(AppDispatchers.MAIN).launch {
                    activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
                    getDeviceList(requireContext())
                    binding.tvCancel.visibility = View.GONE
                    binding.swipeRefreshScan.visibility = View.GONE
                    binding.swipeRefreshDevices.visibility = View.VISIBLE
                    binding.customBottom.llActive.visibility = View.VISIBLE
                    binding.customBottom.llPassive.visibility = View.GONE
                    showLoading(false)
                }
            }
        }

        alertDialog.setOnDismissListener {
            activeDialog = null
            showLoading(false)
        }
        alertDialog.showSecure()
    }

    /**
     * Displays a dialog to confirm adding a selected Bluetooth device and initiates connection.
     *
     * @param selectedDevice Name of the selected Bluetooth device.
     * @param selectedDeviceScanResult The selected Bluetooth device object.
     */
    private fun customSuccessDialogScanResult(
        selectedDevice: String, selectedDeviceScanResult: BluetoothDevice
    ) {
        val isExisting = false
        logger.debug("customSuccessDialogScanResult $isExisting selectedDevice $selectedDevice")
        if (activeDialog?.isShowing == true) return
        if (!hasBluetoothPermissions()) {
            handleMissingBluetoothPermission()
            return
        }

        if (!isNetworkAvailable(requireContext())) {
            confirmDataDialog(getString(R.string.data_enable))
            return
        }

        val dialog = buildConfirmationDialog(selectedDevice) { confirmed ->
            if (confirmed) {
                logger.info(
                    "PAIR_FLOW: USER_CONFIRMED → starting pairing for " +
                        "${selectedDeviceScanResult.address}"
                )
                activity.showLoading(true, getString(R.string.pairing_device))
                connectToDevice(selectedDevice, selectedDeviceScanResult, isExisting)
            } else {
                setSecureState(SecureBLEState.UNPAIRED)
            }
        }
        activeDialog = dialog
        dialog.setOnDismissListener { activeDialog = null }
        dialog.showSecure()
    }

    /**
     * Handles missing Bluetooth permission by logging and requesting it.
     */
    private fun handleMissingBluetoothPermission() {
        logger.debug("BLUETOOTH_CONNECT permission not granted")
        showToast(BLUETOOTH_PERMISSION)
        requestBluetoothPermissions()
        showLoading(false)
    }

    /**
     * Builds a confirmation dialog for adding a device.
     */
    private fun buildConfirmationDialog(
        selectedDevice: String, onResult: (confirmed: Boolean) -> Unit
    ): AlertDialog {
        val dialogViewBinding = DialogCommonMessageBinding.inflate(layoutInflater)
        val alertDialog = AlertDialog.Builder(requireContext())
            .setView(dialogViewBinding.root)
            .create()

        dialogViewBinding.txtTitle.text = getString(R.string.dialog_title)
        dialogViewBinding.txtMessage.text =
            getString(R.string.wants_to_add_device, selectedDevice)

        dialogViewBinding.txtOK.apply {
            text = getString(R.string.text_confirm)
            setOnClickListener {
                alertDialog.dismiss()
                onResult(true)
            }
        }

        dialogViewBinding.txtCancel.apply {
            text = getString(R.string.cancel)
            setOnClickListener {
                alertDialog.dismiss()
                onResult(false)
            }
        }

        alertDialog.setOnDismissListener {
            showLoading(false)
        }
        return alertDialog
    }

    /**
     * Connects to the selected Bluetooth device and initiates SEID fetch.
     */
    private fun connectToDevice(
        selectedDevice: String, selectedDeviceScanResult: BluetoothDevice, isExisting: Boolean
    ) {
        val protocol = BluetoothStateManager.reuseHostSharedLinkIfAvailable(selectedDeviceScanResult)
        if (protocol == null || !protocol.isConnected) {
            activity.showLoading(false, "")
            showBluetoothNotConnected(requireContext())
            return
        }
        lastConnectedDevice = selectedDeviceScanResult
        bleProtocol = protocol
        normalizeAddress(selectedDeviceScanResult.address)?.let { connectedBleProtocols[it] = protocol }
        secureBleState = SecureBLEState.PAIRING
        fetchSEIDFromDevice(protocol, selectedDeviceScanResult, selectedDevice, isExisting)
    }

    /**
     * Handles Bluetooth connection failure.
     */
    private fun handleConnectionFailure(device: BluetoothDevice, cause: Throwable) {
        requireActivity().runOnUiThread {
            val rootMessage = getRootCauseMessage(cause)
            val deviceName = getSafeDeviceName(device) ?: DEFAULT_DEVICE_NAME
            if (isMissingRequiredGattUuidError(cause)) {
                showBleCompatibilityDialog(deviceName)
            } else {
                showToast(getString(R.string.text_failed_to_connect, deviceName))
            }
            logger.debug("Connection failed: $rootMessage")
            showLoading(false)
        }
    }

    /**
     * Returns true if the failure chain includes the “missing required GATT UUIDs” error from the wearable SDK.
     *
     * @param throwable Root or wrapped error from BLE connect / GATT setup.
     */
    private fun isMissingRequiredGattUuidError(throwable: Throwable?): Boolean {
        var current = throwable
        while (current != null) {
            val message = current.message ?: ""
            if (message.contains(Constants.BLE_MISSING_REQUIRED_GATT_UUIDS, ignoreCase = true)) {
                return true
            }
            current = current.cause
        }
        return false
    }

    /**
     * Walks the cause chain and returns the last non-blank [Throwable.message], or `"unknown"`.
     *
     * @param throwable Any error from connection or script execution.
     */
    private fun getRootCauseMessage(throwable: Throwable?): String {
        var current = throwable
        var lastMessage = throwable?.message ?: "unknown"
        while (current != null) {
            if (!current.message.isNullOrBlank()) {
                lastMessage = current.message!!
            }
            current = current.cause
        }
        return lastMessage
    }

    /**
     * Shows a non-cancelable dialog when the peripheral does not expose the GATT UUIDs required by this app build.
     *
     * @param deviceName User-visible device label for the message body.
     */
    private fun showBleCompatibilityDialog(deviceName: String) {
        if (!isAdded) return
        val dialog = AlertDialog.Builder(requireContext())
            .setTitle(getString(R.string.text_secora_wallet))
            .setMessage(getString(R.string.ble_missing_required_uuids_message, deviceName))
            .setCancelable(false)
            .setPositiveButton(getString(R.string.ok)) { dialog, _ ->
                dialog.dismiss()
            }
            .create()

        dialog.setOnShowListener {
            val positiveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            positiveButton?.let { button ->
                (button.parent as? android.widget.LinearLayout)?.gravity = android.view.Gravity.CENTER_HORIZONTAL
                button.textAlignment = View.TEXT_ALIGNMENT_CENTER
            }
        }

        dialog.showSecure(keepWindowBackground = true)

        dialog.findViewById<TextView>(android.R.id.message)?.apply {
            gravity = android.view.Gravity.START
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
    }

    /**
     * Fetches the SEID from the device using a script and handles post-fetch logic.
     */
    private fun fetchSEIDFromDevice(
        protocol: IWearable, device: BluetoothDevice, selectedDevice: String, isExisting: Boolean
    ) {
        try {
            logger.debug("fetchSEIDFromDevice $isExisting selectedDevice $selectedDevice")
            // Create ScriptHandler instance and use fetchSEId method
            val scriptHandler = createScriptHandler()
            scriptHandler.setBleProtocol(protocol)

            scriptHandler.fetchSEId().handle { seId, throwable ->
                activity.runOnUiThread {
                    if (!isAdded || BluetoothStateManager.activeProtocol !== protocol) return@runOnUiThread
                    if (throwable != null || seId.isNullOrBlank()) {
                        logger.error("Payment chip identification failed for ${device.address}")


                        secureBleState = SecureBLEState.UNPAIRED
                        showToast("Could not read the payment chip. Please try again.")
                        showLoading(false)

                        
                    } else {
                        BluetoothStateManager.onHostChipSeIdRead(protocol, seId)
                        val wearableModelIdHex = StorageRepository.readString(PreferenceKey.WEARABLE_MODEL_ID)
                        onSEIDFetched(seId, device, selectedDevice, wearableModelIdHex)
                    }
                }
                null
            }
        } catch (e: Exception) {
            logger.debug("Error fetching SEID: ${e.message}")
            activity.runOnUiThread {
                    if (!isAdded || BluetoothStateManager.activeProtocol !== protocol) return@runOnUiThread
                showToast("SEID fetch error: ${e.message}")
                showLoading(false)
            }
            
        }
    }

    /**
     * Handles the logic after SEID is successfully fetched.
     */
    private fun onSEIDFetched(
        seId: String,
        device: BluetoothDevice,
        selectedDevice: String,
        wearableModelIdHex: String
    ) {
        lifecycleScope.launch {
            if (!PayExternalLaunch.isHostLaunch()) {
                val modelLoadError = loadWearableModels()
                if (modelLoadError != null) {
                    withContext(Dispatchers.Main) {
                        forceHideLoading()
                        statusDialog(requireActivity(), modelLoadError)
                    }
                    return@launch
                }
                if (!isActiveDevice(wearableModelIdHex)) {
                    withContext(Dispatchers.Main) {
                        rejectInactiveDevice(device)
                    }
                    return@launch
                }
            }
            withContext(Dispatchers.Main) {
                completeSeidFetchedRegistration(seId, device, selectedDevice, wearableModelIdHex)
            }
        }
    }

    private fun completeSeidFetchedRegistration(
        seId: String,
        device: BluetoothDevice,
        selectedDevice: String,
        wearableModelIdHex: String
    ) {
        secureBleState = SecureBLEState.PAIRED_CONNECTED

        val deviceAddress = try {
            device.address
        } catch (e: SecurityException) {
            logger.debug("Failed to get device address: ${e.message}")
            ""
        }

        storeDeviceInfo(deviceAddress, seId)
        addPairedDevice(seId, deviceAddress)
        bleProtocol?.let { normalizeAddress(deviceAddress)?.let { key -> connectedBleProtocols[key] = it } }
        BluetoothStateManager.syncSelectedDeviceConnection(seId)
        StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID).takeIf { it.isNotBlank() }
            ?.let { pid ->
                DeviceDetachTargetResolver.savePaymentAppToSeIdMapping(requireContext(), pid, seId)
            }

        binding.swipeRefreshScan.visibility = View.GONE
        if (bleProtocol != null || BluetoothStateManager.activeProtocol != null) {
            registerDeviceApiCall(seId, selectedDevice, wearableModelIdHex)
        } else {
            showRegisteredDeviceUI()
        }
    }

    /**
     * Saves selected device info to preferences.
     */
    private fun storeDeviceInfo(deviceAddress: String, seId: String) {
        StorageRepository.saveString(PreferenceKey.SELECTED_DEVICE_ADDRESS, deviceAddress)
        StorageRepository.saveString(PreferenceKey.DEVICE_SE_ID, seId)
    }

    /**
     * Shows the UI when device is already registered.
     */
    private fun showRegisteredDeviceUI() {
        with(binding) {
            swipeRefreshScan.visibility = View.GONE
            swipeRefreshDevices.visibility = View.VISIBLE
            tvCancel.visibility = View.GONE
            customBottom.root.visibility = View.VISIBLE
            customBottom.llActive.visibility = View.VISIBLE
            customBottom.llPassive.visibility = View.GONE
        }
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
        statusMonitor.requestPoll()
        getDeviceList(requireContext())
        showLoading(false)
    }

    /**
     * Shows a confirmation dialog to delete (de-link) a registered payment device.
     *
     * @param wearableAppInstanceId The unique ID of the wearable app instance.
     * @param seId The Secure Element Identifier of the device.
     * @param selectedDevice The name of the device to be shown in the dialog.
     */
    private fun customDeleteDialog(
        wearableAppInstanceId: String, seId: String, selectedDevice: String?
    ) {
        val dialogViewBinding = DialogCommonMessageBinding.inflate(layoutInflater)
        val alertDialog = AlertDialog.Builder(requireContext())
            .setView(dialogViewBinding.root)
            .create()
        setupDeleteDialogUI(dialogViewBinding, selectedDevice)

        dialogViewBinding.txtOK.setOnClickListener {

            if (!isNetworkAvailable(requireContext())) {
                alertDialog.dismiss()
                confirmDataDialog(getString(R.string.data_enable))
                return@setOnClickListener
            }
            alertDialog.dismiss()
            showLoading(true)
            if (!isNFC())
                handleDeleteDeviceRequest(wearableAppInstanceId, seId, selectedDevice)
            else
                handleDeleteDeviceRequestNFC(wearableAppInstanceId, seId, selectedDevice)
        }

        dialogViewBinding.txtCancel.setOnClickListener {
            alertDialog.dismiss()
            showLoading(false)
            refreshDeviceListConnectionState()
        }
        alertDialog.showSecure()
    }

    /**
     * Refreshes the device list adapter so BLE connection status (green/black icon) is updated.
     * Call when connection state changes (e.g. after reconnecting and cancelling delink).
     */
    private fun refreshDeviceListConnectionState() {
        if (isAdded && binding.rvDevices.isVisible) {
            binding.rvDevices.adapter?.notifyDataSetChanged()
        }
    }

    /**
     * Configures the UI of the delete confirmation dialog.
     */
    private fun setupDeleteDialogUI(dialogBinding: DialogCommonMessageBinding, selectedDevice: String?) {
        dialogBinding.txtTitle.text = getString(R.string.dialog_title)
        dialogBinding.txtMessage.text = getString(R.string.de_link_device, selectedDevice)
        dialogBinding.txtOK.text = getString(R.string.text_confirm)
        dialogBinding.txtCancel.text = getString(R.string.cancel)
    }

    /**
     * Handles the logic to perform API call for deleting the device.
     */
    private fun handleDeleteDeviceRequest(
        wearableAppInstanceId: String, seId: String, selectedDevice: String?
    ) {
        if (!isNetworkAvailable(requireContext())) {
            showLoading(false)
            confirmDataDialog(getString(R.string.data_enable))
            return
        }

        ManualDeviceDelinkGate.markManualDelinkCompleted(seId, wearableAppInstanceId)

        if (!isTargetDeviceBleConnected(seId)) {
            removePaymentDeviceWithoutBle(
                wearableAppInstanceId = wearableAppInstanceId,
                seId = seId,
                onSuccess = { response ->
                    handleDeviceDeleteSuccess(
                        response = response,
                        seId = seId,
                        selectedDevice = selectedDevice
                    )
                }
            )
            return
        }

        removePaymentDeviceWithBle(
            wearableAppInstanceId = wearableAppInstanceId,
            seId = seId,
            onSuccess = { response ->
                handleDeviceDeleteSuccess(
                    response = response,
                    seId = seId,
                    selectedDevice = selectedDevice
                )
            }
        )
    }

    /**
     * Initiates device deletion over NFC: removePaymentDevice and follow-up delete scripts.
     *
     * @param wearableAppInstanceId Wearable app instance ID for the delink API.
     * @param seId                   Secure element ID of the device.
     * @param selectedDevice         Display name for success and error dialogs.
     */
    private fun handleDeleteDeviceRequestNFC(
        wearableAppInstanceId: String, seId: String, selectedDevice: String?
    ) {
        if (!isNetworkAvailable(requireContext())) {
            showLoading(false)
            confirmDataDialog(getString(R.string.data_enable))
            return
        }

        runWhenDeviceReady(
            onReady = {

                lifecycleScope.launch {
                    suppressDeleteScriptLoaderHides = false
                    activity.showLoading(true, getString(R.string.text_please_wait))

                    val sdkResult = WalletRepository.removePaymentDevice(
                        context = activity,
                        seId = seId,
                        wearableAppInstanceId = wearableAppInstanceId,
                        deviceConnected = true
                    )
                    if (sdkResult.isSuccess) {
                        sdkResult.response?.let { removePaymentDeviceResponse ->
                            handleDeviceDeleteSuccess(
                                response = removePaymentDeviceResponse,
                                seId = seId,
                                selectedDevice = selectedDevice
                            )
                        }
                    } else {
                        showLoading(false)
                        handleSessionOrError(sdkResult.errorMessage)
                    }
                }

            },
            onFailed = {
            })
    }

    /**
     * Handles success response from delete device API call.
     */
    private fun handleDeviceDeleteSuccess(response: RemovePaymentDeviceResponse, seId: String, selectedDevice: String?) {
        val statusMessage = response.statusMessage
        if (statusMessage.isNullOrEmpty()) {
            logger.debug("RemovePaymentDeviceResponse statusMessage is null/empty; hiding loader")
            statusDialog(
                requireActivity(), getString(R.string.something_went_wrong)
            )
            forceHideLoading()
            return
        }

        requireActivity().runOnUiThread {
            when (statusMessage) {
                CommonResponse.SUCCESS.response -> {
                    if (!isNFC())
                        processSuccessfulDeviceDelete(response, seId, selectedDevice)
                    else
                        processSuccessfulDeviceDeleteNFC(response, seId, selectedDevice)
                }

                else -> {
                    showLoading(false)
                    deLinkDialog(requireContext(), statusMessage)
                }
            }
        }
    }

    /**
     * Processes logic after a successful device deletion.
     */
    private fun processSuccessfulDeviceDelete(
        response: RemovePaymentDeviceResponse, seId: String, selectedDevice: String?
    ) {
        val wearableAppInstanceId = StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID).trim()
            .takeIf { it.isNotEmpty() }
        ManualDeviceDelinkGate.markManualDelinkCompleted(
            seId,
            wearableAppInstanceId
        )

        val address = getBluetoothAddressForSeId(seId)
        if (address.isNotEmpty()) {
            linkedDeviceAddresses.remove(address)
            logger.info("Delinked device removed from linkedDeviceAddresses: $address")
        }

        bluetoothDevices.clear()
        if (::deviceAdapter.isInitialized) {
            deviceAdapter.submitList(emptyList())
        }

        lifecycleScope.launch {
            if (::activity.isInitialized && !activity.isFinishing) {
                StorageRepository.clearAllLocalCardData(activity, clearUserNicknames = false)
            }
        }

        val deleteScripts = response.deleteScriptList

        if (deleteScripts.isEmpty() || shouldSkipDeleteScriptsForDisconnectedBle(seId)) {
            val message =
                getString(R.string.device_delinked_successfully, selectedDevice)
            deLinkDialog(requireContext(), message)
            suppressDeleteScriptLoaderHides = false
            showLoading(false)
            resetCvmThenCompleteDelinkBleCleanup(seId)
        } else {
            if (hasBluetoothPermissions()) {
                try {
                    executeDeleteScriptsSequentially(deleteScripts, seId, selectedDevice ?: "")
                } catch (e: SecurityException) {
                    PendingDeleteScriptExecutionGate.end(seId)
                    logger.debug("SecurityException during script execution: ${e.message}")
                    showLoading(false)
                }
            } else {
                logger.debug("Bluetooth permissions missing for script execution")
                showLoading(false)
            }
        }
    }

    /**
     * Post-delete cleanup for NFC delink: local prefs, BLE disconnect, and device list refresh.
     *
     * @param response       Successful deleteDevice SDK response.
     * @param seId           Secure element ID of the removed device.
     * @param selectedDevice Display name for user-facing messages.
     */
    private fun processSuccessfulDeviceDeleteNFC(
        response: RemovePaymentDeviceResponse, seId: String, selectedDevice: String?
    ) {
        val wearableAppInstanceId =
            StorageRepository.readString(PreferenceKey.PAYMENT_APP_INSTANCE_ID).trim().takeIf { it.isNotEmpty() }
        ManualDeviceDelinkGate.markManualDelinkCompleted(
            seId,
            wearableAppInstanceId
        )

        if (::deviceAdapter.isInitialized) {
            deviceAdapter.submitList(emptyList())
        }

        lifecycleScope.launch {
            if (::activity.isInitialized && !activity.isFinishing) {
                StorageRepository.clearAllLocalCardData(activity, clearUserNicknames = false)
            }
        }

        val deleteScripts = response.deleteScriptList
        if (deleteScripts.isEmpty()) {
            val message =
                getString(R.string.device_delinked_successfully, selectedDevice)
            deLinkDialog(requireContext(), message)
            suppressDeleteScriptLoaderHides = false
            showLoading(false)
        } else {
            try {
                executeDeleteScriptsSequentially(deleteScripts, seId, selectedDevice ?: "")
            } catch (e: SecurityException) {
                PendingDeleteScriptExecutionGate.end(seId)
                logger.debug("SecurityException during script execution: ${e.message}")
                showLoading(false)
            }
        }
    }

    /**
     * Disconnects BLE and resets state safely with lock.
     * @param seId Optional SE ID; when provided and [removeBond] is true, also removes the system bond (unpair).
     * @param removeBond When true and [seId] has a known address, calls SDK removeBond after disconnect (e.g. on delink).
     */
    private fun safelyDisconnectBLE(seId: String, removeBond: Boolean = false) {
        val deviceAddress = getBluetoothAddressForSeId(seId)
        bleLock.lock()
        try {
            val didDisconnect = when {
                !hasBluetoothPermissions() || deviceAddress.isBlank() -> fallbackProtocolDisconnect()
                !hasBluetoothConnectPermission() -> false
                else -> disconnectUsingAddress(seId, deviceAddress, removeBond)
            }
            finalizeSafelyDisconnect(didDisconnect)
        } catch (e: Exception) {
            logger.debug("Exception during BLE disconnection: ${e.message}")
        } finally {
            bleLock.unlock()
        }
    }

    /**
     * Returns whether [Manifest.permission.BLUETOOTH_CONNECT] is granted for disconnect and bond removal.
     */
    private fun hasBluetoothConnectPermission(): Boolean {
        return ActivityCompat.checkSelfPermission(
            requireActivity(),
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Disconnects the active GATT protocol when address-based disconnect is unavailable.
     */
    private fun fallbackProtocolDisconnect(): Boolean {
        logger.debug("BLE permission denied or address null. Falling back to protocol disconnect.")
        bleProtocol?.let { disconnectProtocolAndRemoveFromState(it) }
        return true
    }

    /**
     * Disconnects BLE for [seId] using [deviceAddress] and optionally removes the system bond.
     *
     * @param seId           Secure element ID of the device.
     * @param deviceAddress  BLE MAC used for disconnect and bond removal.
     * @param removeBond     When true, unpairs the device after disconnect (manual delink).
     */
    private fun disconnectUsingAddress(seId: String, deviceAddress: String, removeBond: Boolean): Boolean {
        if (!BluetoothAdapter.checkBluetoothAddress(deviceAddress)) {
            logger.debug(
                "Invalid BLE address derived for seId=$seId. deviceAddress=$deviceAddress. " +
                    "Falling back to protocol disconnect."
            )
            return fallbackProtocolDisconnect()
        }

        disconnectAndRemoveDevice(deviceAddress)
        disconnectActiveProtocolForAddress(deviceAddress)

        return true
    }

    /**
     * Disconnects [BluetoothStateManager.activeProtocol] when it targets [deviceAddress].
     * ScriptHandler stores the active GATT session there and may not mirror it in [connectedBleProtocols].
     */
    private fun disconnectActiveProtocolForAddress(deviceAddress: String) {
        val active = BluetoothStateManager.activeProtocol ?: return
        if (normalizeAddress(active.bluetoothDevice.address) != normalizeAddress(deviceAddress)) return
        BluetoothStateManager.disconnectActiveProtocol()
        clearFragmentBleStateForAddress(deviceAddress)
    }

    /**
     * Full post-delink BLE cleanup: disconnect GATT, unbond, and clear local pairing prefs.
     * Matches the FCM device-detach path so the wearable can advertise again for scanning.
     */
    private fun completeManualDelinkBleCleanup(seId: String) {
        val addressHint = getBluetoothAddressForSeId(seId)
        DeviceDetachBleCleanup.cleanup(requireContext(), seId, addressHint)
        clearFragmentBleStateForAddress(addressHint)
        logger.info("Manual delink BLE cleanup completed for seId=$seId address=$addressHint")
    }

    /**
     * Resets the wearable CVM, then runs [completeManualDelinkBleCleanup].
     *
     * The reset needs the BLE link and the stored SE ID, and the cleanup removes both, so the reset
     * has to finish first. The reset is sent over the active BLE connection, so it only runs when that
     * connection is to [seId]; otherwise the cleanup runs straight away. The cleanup always runs, also
     * when the reset fails or the fragment is closed while it is running.
     *
     * @param seId Secure element ID of the delinked wearable.
     */
    private fun resetCvmThenCompleteDelinkBleCleanup(seId: String) {
        val addressHint = getBluetoothAddressForSeId(seId)
        val activeAddress = normalizeAddress(BluetoothStateManager.activeProtocol?.bluetoothDevice?.address)
        if (!isTargetDeviceBleConnected(seId) || activeAddress == null || activeAddress != normalizeAddress(addressHint)) {
            logger.debug("Delink: wearable CVM reset skipped, $seId is not the active BLE connection")
            completeManualDelinkBleCleanup(seId)
            return
        }
        val appContext = requireContext().applicationContext
        lifecycleScope.launch {
            try {
                val outcome = CdcvmApi.resetWearable(appContext, deviceName = seId)
                logger.debug("Delink: wearable CVM reset - ${outcome.describe()}")
            } finally {
                if (isAdded) {
                    completeManualDelinkBleCleanup(seId)
                } else {
                    DeviceDetachBleCleanup.cleanup(appContext, seId, addressHint)
                }
            }
        }
    }

    /** Clears fragment-local protocol references for [deviceAddress] after disconnect/unbond. */
    private fun clearFragmentBleStateForAddress(deviceAddress: String) {
        if (deviceAddress.isBlank()) return
        val key = normalizeAddress(deviceAddress) ?: return
        bleLock.lock()
        try {
            connectedBleProtocols.remove(key)
            if (bleProtocol?.bluetoothDevice?.address?.let { normalizeAddress(it) == key } == true) {
                bleProtocol = connectedBleProtocols.values.firstOrNull()
            }
        } finally {
            bleLock.unlock()
        }
    }

    /**
     * Removes the Android Bluetooth bond for [deviceAddress] when connect permission is granted.
     *
     * @param deviceAddress BLE MAC of the paired wearable.
     */


    /**
     * Refreshes the device list UI after [safelyDisconnectBLE] completes.
     *
     * @param didDisconnect Whether a disconnect or bond removal was attempted.
     */
    private fun finalizeSafelyDisconnect(didDisconnect: Boolean) {
        if (!didDisconnect) return
        bleProtocol = null
        logger.debug("Bluetooth safely disconnected")
    }

    /**
     * deLinkDialog function displays a custom dialog to inform the user with a message.
     * It prevents dialog display if the activity is finishing.
     * On OK button click, it dismisses the dialog and launches a coroutine to fetch the device list.
     */
    fun deLinkDialog(activity: Context, message: String?) {
        requireActivity().runOnUiThread {
            if (!(activity as Activity).isFinishing) {
                val dialogViewBinding = DialogCommonMessageBinding.inflate(layoutInflater)
                val alertDialog = Dialog(requireContext()).apply {
                    requestWindowFeature(Window.FEATURE_NO_TITLE)
                    setContentView(dialogViewBinding.root)
                    setCancelable(false)
                }

                dialogViewBinding.txtTitle.text = getString(R.string.dialog_title)
                dialogViewBinding.txtMessage.text = message
                dialogViewBinding.txtCancel.visibility = View.GONE

                dialogViewBinding.txtOK.setOnClickListener {
                    alertDialog.dismiss()
                    CoroutineScope(Dispatchers.IO).launch {
                        getDeviceList(requireContext())
                    }
                    showLoading(true)
                }
                alertDialog.setOnDismissListener {
                    showLoading(true)
                }
                alertDialog.showSecure()
            }
        }
    }

    /**
     * Displays a non-cancelable dialog notifying the user that the card or device
     * is linked to another user or account, and handles the de-linking flow.
     *
     * @param message The message to display inside the dialog.
     * @param wearableAppInstanceId ID of the wearable app instance to be de-linked.
     * @param seId Secure Element ID.
     * @param selectedDevice The name or ID of the selected Bluetooth device.
     * @param connected Whether the device is currently connected.
     */
    private fun showDeLinkDialog(
        message: String?, wearableAppInstanceId: String, seId: String, selectedDevice: String?, connected: Boolean
    ) {
        requireActivity().runOnUiThread {
            val activity = activity as Activity
            if (activity.isFinishing) return@runOnUiThread

            val dialogViewBinding = DialogCommonMessageBinding.inflate(layoutInflater)
            val alertDialog = Dialog(requireContext()).apply {
                requestWindowFeature(Window.FEATURE_NO_TITLE)
                setContentView(dialogViewBinding.root)
                setCancelable(false)
            }
            alertDialog.apply {
                dialogViewBinding.txtTitle.text = getString(R.string.dialog_title)
                dialogViewBinding.txtMessage.text = message
                dialogViewBinding.txtOK.text = getString(R.string.text_proceed)
                dialogViewBinding.txtCancel.apply {
                    visibility = View.VISIBLE
                    setOnClickListener {
                        dismiss()
                        showLoading(false)
                        handleScanScreen()
                    }
                }
                dialogViewBinding.txtOK.setOnClickListener {
                    StorageRepository.saveString(PreferenceKey.DEVICE_NAME, selectedDevice.toString())
                    if (!isNFC())
                        onOkClicked(alertDialog, wearableAppInstanceId, seId, selectedDevice)
                    else
                        onOkNFCClicked(alertDialog, wearableAppInstanceId, seId, selectedDevice, connected)
                }
                showSecure()
            }
        }
    }

    /**
     * Handles UI reset and device list refresh when returning to the Scan screen.
     *
     * - Rebuilds linked device addresses to ensure recently reconnected devices
     *   (e.g., before Cancel action) are treated as linked.
     * - Removes already linked devices from the scan list.
     * - Updates adapter with the filtered device list.
     * - Resets UI state: shows scan loader, title, cancel option,
     *   and prepares RecyclerView for fresh scan results.
     */
    private fun handleScanScreen() {
        // Rebuild so device just reconnected (before Cancel) is treated as linked and excluded from scan list
        if (!isNFC()) {
            rebuildLinkedDeviceAddresses()
            removeLinkedDevicesFromList()
            if (::deviceAdapter.isInitialized) {
                deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
            }
        }
        binding.tvNoDevice.visibility = View.GONE
        showScanningToolbar()
        binding.scanLoader.tvBt.visibility = View.VISIBLE
        binding.tvCancel.visibility = View.GONE
        binding.swipeRefreshDevices.visibility = View.GONE
        binding.swipeRefreshScan.visibility = View.VISIBLE
    }

    /**
     * Returns true when the target wearable is connected over BLE for script execution.
     *
     * @param seId Secure element ID of the device being delinked or updated.
     */
    private fun isTargetDeviceBleConnected(seId: String): Boolean =
        BluetoothStateManager.isDeviceConnected(seId, requireContext())

    /**
     * Delete scripts require an active BLE session; skip them when the target device is not connected.
     *
     * @param seId Secure element ID of the device being delinked.
     * @return `true` for non-NFC flows when BLE is not connected to [seId].
     */
    private fun shouldSkipDeleteScriptsForDisconnectedBle(seId: String): Boolean =
        !isNFC() && !isTargetDeviceBleConnected(seId)

    /**
     * Calls removePaymentDevice when BLE is not connected.
     *
     * @param wearableAppInstanceId Wearable app instance ID for the delink API.
     * @param seId                   Secure element ID of the device.
     * @param onSuccess              Invoked with the SDK response when removal succeeds.
     * @param onComplete             Invoked after the API call finishes (success or failure).
     */
    private fun removePaymentDeviceWithoutBle(
        wearableAppInstanceId: String,
        seId: String,
        onSuccess: (RemovePaymentDeviceResponse) -> Unit,
        onComplete: () -> Unit = {}
    ) {
        lifecycleScope.launch {
            suppressDeleteScriptLoaderHides = false
            activity.showLoading(true, getString(R.string.text_please_wait))
            val sdkResult = WalletRepository.removePaymentDevice(
                context = activity,
                seId = seId,
                wearableAppInstanceId = wearableAppInstanceId,
                deviceConnected = false
            )
            onComplete()
            if (sdkResult.isSuccess) {
                sdkResult.response?.let(onSuccess)
            } else {
                showLoading(false)
                handleSessionOrError(sdkResult.errorMessage)
            }
        }
    }

    /**
     * Calls removePaymentDevice when the target device is connected.
     * Falls back to [removePaymentDeviceWithoutBle] when the BLE connection cannot be used.
     *
     * @param wearableAppInstanceId Wearable app instance ID for the delink API.
     * @param seId                   Secure element ID of the device.
     * @param onSuccess              Invoked with the SDK response when removal succeeds.
     */
    private fun removePaymentDeviceWithBle(
        wearableAppInstanceId: String,
        seId: String,
        onSuccess: (RemovePaymentDeviceResponse) -> Unit
    ) {
        suppressDeleteScriptLoaderHides = false
        activity.showLoading(true, getString(R.string.text_please_wait))

        runWhenDeviceReady(
            onReady = {
                lifecycleScope.launch {
                    val sdkResult = WalletRepository.removePaymentDevice(
                        context = activity,
                        seId = seId,
                        wearableAppInstanceId = wearableAppInstanceId,
                        deviceConnected = true
                    )
                    if (sdkResult.isSuccess) {
                        sdkResult.response?.let(onSuccess)
                    } else {
                        showLoading(false)
                        handleSessionOrError(sdkResult.errorMessage)
                    }
                }
            },
            onFailed = {
                removePaymentDeviceWithoutBle(
                    wearableAppInstanceId = wearableAppInstanceId,
                    seId = seId,
                    onSuccess = onSuccess
                )
            },
            allowReconnectPrompt = false
        )
    }

    /**
     * Handles Proceed on the de-link dialog for BLE devices.
     * Calls removePaymentDevice with or without BLE based on current connection state.
     *
     * @param alertDialog            De-link confirmation dialog to dismiss.
     * @param wearableAppInstanceId   Wearable app instance ID for the delink API.
     * @param seId                     Secure element ID of the device.
     * @param selectedDevice           Display name used in post-delink success handling.
     */
    private fun onOkClicked(
        alertDialog: Dialog,
        wearableAppInstanceId: String,
        seId: String,
        selectedDevice: String?
    ) {
        alertDialog.dismiss()

        if (!isNetworkAvailable(requireContext())) {
            showLoading(false)
            confirmDataDialog(getString(R.string.data_enable))
            return
        }

        if (!isTargetDeviceBleConnected(seId)) {
            ManualDeviceDelinkGate.markManualDelinkCompleted(seId, wearableAppInstanceId)
            removePaymentDeviceWithoutBle(
                wearableAppInstanceId = wearableAppInstanceId,
                seId = seId,
                onSuccess = { response ->
                    forceHideLoading()
                    handleRemoveDeviceSuccess(response, seId, selectedDevice)
                },
                onComplete = { forceHideLoading() }
            )
            return
        }

        ManualDeviceDelinkGate.markManualDelinkCompleted(seId, wearableAppInstanceId)
        removePaymentDeviceWithBle(
            wearableAppInstanceId = wearableAppInstanceId,
            seId = seId,
            onSuccess = { response ->
                forceHideLoading()
                handleRemoveDeviceSuccess(response, seId, selectedDevice)
            }
        )
    }

    /**
     * Handles the OK button click event in the dialog.
     */
    private fun onOkNFCClicked(
        alertDialog: Dialog, wearableAppInstanceId: String, seId: String, selectedDevice: String?, connected: Boolean
    ) {
        alertDialog.dismiss()
        if (!isNetworkAvailable(requireContext())) {
            showLoading(false)
            confirmDataDialog(getString(R.string.data_enable))
            return
        }

        runWhenDeviceReady(
            onReady = {
                lifecycleScope.launch {
                    suppressDeleteScriptLoaderHides = false
                    activity.showLoading(true, getString(R.string.text_please_wait))

                    val sdkResult = WalletRepository.removePaymentDevice(
                        context = activity,
                        seId = seId,
                        wearableAppInstanceId = wearableAppInstanceId,
                        deviceConnected = connected
                    )
                    forceHideLoading()

                    if (sdkResult.isSuccess) {
                        sdkResult.response?.let { removePaymentDeviceResponse ->
                            handleRemoveDeviceSuccess(removePaymentDeviceResponse, seId, selectedDevice)
                        }
                    } else {
                        handleSessionOrError(sdkResult.errorMessage)
                    }
                }

            },
            onFailed = {
            })

    }

    /**
     * Handles the successful response from removePaymentDevice.
     */
    private fun handleRemoveDeviceSuccess(
        response: RemovePaymentDeviceResponse, seId: String, selectedDevice: String?
    ) {

        activity.runOnUiThread {
            val status = response.statusMessage
            if (status.isNullOrEmpty()) {
                logger.debug("RemovePaymentDeviceResponse statusMessage is null/empty")
                return@runOnUiThread
            }

            if (status == CommonResponse.SUCCESS.response) {
                processSuccessfulRemovalForAnotherUser(response, seId, selectedDevice)
            } else {
                deLinkDialog(requireContext(), status)
            }
        }
    }

    /**
     * Processes the response when removal was successful.
     */
    private fun processSuccessfulRemovalForAnotherUser(
        response: RemovePaymentDeviceResponse, seId: String, selectedDevice: String?
    ) {
        val digitizeRef = response.deleteScriptList.firstOrNull()?.digitizationReferenceNumber

        if (secureBleState == SecureBLEState.GHOST_PAIRED) {
            logger.debug("Old phone detected (GHOST_PAIRED) — skipping re-registration")
            return
        }

        if (response.deleteScriptList.isEmpty() || shouldSkipDeleteScriptsForDisconnectedBle(seId)) {
            logger.debug("deleteScriptList empty or BLE disconnected, skipping per-script execution")
            val message =
                getString(R.string.device_delinked_successfully, selectedDevice)
            deLinkDialog(requireContext(), message)
            handlePostDelinkTasks(seId, digitizeRef, selectedDevice)

            val wearableModelIdHex = StorageRepository.readString(PreferenceKey.WEARABLE_MODEL_ID)
            registerDeviceApiCall(
                seId,
                selectedDevice.toString(),
                wearableModelIdHex
            )
        } else {
            executeScriptsOrShowPermissionError(response, seId, selectedDevice)
        }
    }

    /**
     * Executes delete scripts if permissions are available, otherwise shows error.
     */
    private fun executeScriptsOrShowPermissionError(
        response: RemovePaymentDeviceResponse, seId: String, selectedDevice: String?
    ) {
        if (hasBluetoothPermissions()) {
            try {
                executeDeleteScriptsSequentially(
                    response.deleteScriptList, seId, selectedDevice ?: "",
                    suppressPostDelinkActions = false,
                    delinkFromDifferentUser = true
                )
            } catch (e: SecurityException) {
                logger.debug("SecurityException during script execution: ${e.message}")
                showLoading(false)
                deLinkDialog(
                    requireContext(), "Permission denied. Please grant Bluetooth permissions and try again."
                )
            }
        } else {
            logger.debug("Bluetooth permissions not available for script execution")
            showLoading(false)
            deLinkDialog(
                requireContext(), "Bluetooth permissions required. Please grant permissions and try again."
            )
        }
    }

    /**
     * Runs post de-linking tasks such as registering device API calls.
     */
    private fun handlePostDelinkTasks(seId: String, digitizeRef: String?, selectedDevice: String?) {
        fetchPendingTasks(seId, digitizeRef ?: "")
        registerDeviceApiCall(
            seId,
            selectedDevice ?: "",
            StorageRepository.readString(PreferenceKey.WEARABLE_MODEL_ID)
        )
    }

    /**
     * Initiates Bluetooth scanning for available devices.
     *
     * This method handles permission checks, view updates, and the Bluetooth discovery process.
     * It ensures that discovery is properly restarted and the UI reflects scanning status.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_SCAN)
    private fun proceedWithScan() {
        bluetoothDevices.clear()
        clearScanEmptyStateMessage()
        binding.rvScanDevices.visibility = View.INVISIBLE
        binding.scanLoader.clProgressBar.visibility = View.VISIBLE
        if (::deviceAdapter.isInitialized) {
            deviceAdapter.submitList(emptyList())
        }

        isLoading = true
        if (!checkAndRequestBluetoothPermissions()) return

        cancelOngoingDiscovery()
        updateUiForScanning()
        handler.postDelayed({
            requireActivity().runOnUiThread {
                prepareForNewScan()
                startDiscovery()
                logger.debug("Scan started immediately")
            }
        }, 100) // Minimal delay for UI smoothness
    }

    /**
     * Checks if the app has the required Bluetooth permissions.
     * If not, it requests them and stops the scanning process.
     *
     * @return true if permissions are granted, false otherwise
     */
    private fun checkAndRequestBluetoothPermissions(): Boolean {
        if (!hasBluetoothPermissions()) {
            logger.info("BluetoothScan Bluetooth scan permission not granted")
            showToast(BLUETOOTH_SCAN_PERMISSION_REQUIRED)
            requestBluetoothPermissions()
            showLoading(false)
            return false
        }
        return true
    }

    /**
     * Cancels any ongoing Bluetooth discovery, if running and permitted.
     */
    private fun cancelOngoingDiscovery() {
        dismissFragmentScanOverlay()
        val bluetoothManager = requireContext().getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val bluetoothAdapter = bluetoothManager.adapter
        if (ContextCompat.checkSelfPermission(
                requireContext(), Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            if (bluetoothAdapter?.isDiscovering == true) {
                try {
                    if (hasBluetoothPermissions()) {
                        bluetoothAdapter.cancelDiscovery()
                    }
                } catch (e: SecurityException) {
                    logger.debug("SecurityException canceling discovery: ${e.message}")
                    showToast(BLUETOOTH_PERMISSION)
                    requestBluetoothPermissions()
                    showLoading(false)
                }
            }
        } else {
            logger.debug("BLUETOOTH_SCAN permission not granted — cannot cancel discovery")
            requestBluetoothPermissions()
        }
    }

    /**
     * Hides the fragment BLE scan overlay (spinner + "Scanning…" / BT hint), clears pending
     * scan-loader callbacks, and dismisses the activity-level scanner overlay if shown.
     * (Standalone `view.isGone` without assignment is a no-op; this used to leave the overlay stuck after back.)
     */
    private fun dismissFragmentScanOverlay() {
        noDeviceCheckpointRunnable?.let { handler.removeCallbacks(it) }
        noDeviceCheckpointRunnable = null
        scanLoaderSessionToken++
        if (!::binding.isInitialized) return
        binding.scanLoader.clProgressBar.isGone = true
        binding.scanLoader.tvBt.visibility = View.GONE
        binding.scanLoader.progressBar.visibility = View.VISIBLE
        binding.scanLoader.ivScanAnimation.visibility = View.GONE
        if (::activity.isInitialized) {
            activity.showScannerLoading(false)
        }
    }

    /**
     * Shows the "Available devices" toolbar title with the back arrow while scanning.
     */
    private fun showScanningToolbar() {
        if (!::activity.isInitialized) return
        activity.setToolbarTitle(getString(R.string.available_devices))
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(true)
        refreshHostExitButtonIfNeeded()
    }

    /**
     * Shows the "Add wearable" toolbar title without the back arrow once scanning is over,
     * while the scan results are on screen.
     */
    private fun showAddWearableToolbar() {
        if (!::activity.isInitialized) return
        activity.setToolbarTitle(getString(R.string.add_wearable))
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
        refreshHostExitButtonIfNeeded()
    }

    /**
     * Updates the UI to show that scanning is in progress.
     */
    private fun updateUiForScanning() {
        requireActivity().runOnUiThread {
            binding.tvNoDevice.visibility = View.GONE
            showScanningToolbar()
            binding.scanLoader.tvBt.visibility = View.VISIBLE
            binding.tvCancel.visibility = View.GONE
            binding.swipeRefreshDevices.visibility = View.GONE
            binding.swipeRefreshScan.visibility = View.VISIBLE
            logger.debug("Loader shown for scan")
        }
    }

    /**
     * Shows the scan loader and animation and starts a new loader session. It also schedules a check that logs when
     * no SECORA device has been found after the no-device checkpoint delay.
     */
    private fun beginScanSectionLoading() {
        scanLoaderSessionToken++
        val currentSession = scanLoaderSessionToken
        scanLoaderStartTimeMs = SystemClock.elapsedRealtime()
        binding.scanLoader.clProgressBar.visibility = View.VISIBLE
        binding.scanLoader.tvBt.visibility = View.GONE
        binding.rvScanDevices.visibility = View.INVISIBLE
        binding.scanLoader.progressBar.visibility = View.GONE
        binding.scanLoader.ivScanAnimation.visibility = View.VISIBLE

        binding.scanLoader.ivScanAnimation.apply {
            visibility = View.VISIBLE

            Glide.with(this@AvailableDeviceFragment)
                .asGif()
                .load(R.drawable.scan_device)
                .into(this)
        }
        clearScanEmptyStateMessage()
        applyScanBackgroundBlur(true)
        noDeviceCheckpointRunnable?.let { handler.removeCallbacks(it) }
        noDeviceCheckpointRunnable = Runnable {
            if (!isAdded || currentSession != scanLoaderSessionToken || bluetoothDevices.isNotEmpty()) return@Runnable
            logger.info(
                "No SECORA device after ${scanNoDeviceCheckpointMs}ms; keep scanning for remaining timeout window"
            )
            binding.scanLoader.clProgressBar.visibility = View.VISIBLE
        }
        handler.postDelayed(noDeviceCheckpointRunnable!!, scanNoDeviceCheckpointMs)
    }

    /**
     * Hides the scan loader once it has been visible for at least the minimum duration, so the animation does not
     * flash. The delayed hide is ignored if a newer loader session has started or the fragment is detached.
     */
    private fun hideScanLoaderWithMinimumDuration() {
        val currentSession = scanLoaderSessionToken
        val elapsed = SystemClock.elapsedRealtime() - scanLoaderStartTimeMs
        val remaining = (scanLoaderMinVisibleMs - elapsed).coerceAtLeast(0L)
        handler.postDelayed({
            if (!isAdded || currentSession != scanLoaderSessionToken) return@postDelayed
            binding.scanLoader.clProgressBar.visibility = View.GONE
            binding.rvScanDevices.visibility = View.VISIBLE
            clearScanEmptyStateMessage()
            applyScanBackgroundBlur(false)
        }, remaining)
    }

    /**
     * Hides the scan loader and shows the 'no SECORA device found' empty-state message after the scan has timed out.
     */
    private fun showNoDeviceFoundAfterTimeout() {
        if (!isAdded) return
        binding.scanLoader.clProgressBar.visibility = View.GONE
        binding.rvScanDevices.visibility = View.VISIBLE
        applyScanBackgroundBlur(false)
        binding.swipeRefreshScan.isRefreshing = false
        binding.swipeRefreshScan.isEnabled = true
        showScanEmptyStateMessage(getString(R.string.no_secora_device_found))
    }

    /**
     * Turns the blur effect on the scan list container on or off.
     *
     * @param enabled true to apply the blur, false to remove it.
     */
    private fun applyScanBackgroundBlur(enabled: Boolean) {
        binding.swipeRefreshScan.setRenderEffect(
            if (enabled) RenderEffect.createBlurEffect(28f, 28f, Shader.TileMode.CLAMP) else null
        )
    }

    /**
     * Resets the UI to normal state when scanning is stopped.
     */
    private fun resetScanningUI() {
        requireActivity().runOnUiThread {
            dismissFragmentScanOverlay()
            showLoading(false)
            binding.tvCancel.visibility = View.GONE
            binding.swipeRefreshScan.visibility = View.GONE
            binding.rvScanDevices.visibility = View.VISIBLE
            clearScanEmptyStateMessage()
            applyScanBackgroundBlur(false)
            binding.customBottom.root.visibility = View.VISIBLE
            binding.customBottom.llActive.visibility = View.VISIBLE
            binding.customBottom.llPassive.visibility = View.GONE
            showAddWearableToolbar()

            binding.swipeRefreshDevices.visibility = View.VISIBLE
            if (distinctDevices.isEmpty()) {
                binding.tvNoDevice.visibility = View.VISIBLE
            }

            logger.debug("Scanning UI reset to normal state")
            StorageRepository.saveBoolean(PreferenceKey.BACK_PRESSED_FLAG, false)
            refreshHostExitButtonIfNeeded()
        }
    }

    /**
     * Prepares the device list and UI before initiating a new Bluetooth scan.
     */
    private fun prepareForNewScan() {
        bluetoothList.clear()
        rebuildLinkedDeviceAddresses()
        if (hasBluetoothPermissions()) {
            try {
                removeDisconnectedDevices()
                removeLinkedDevicesFromList()
            } catch (e: SecurityException) {
                logger.debug("SecurityException in removeDisconnectedDevices: ${e.message}")
                showToast(BLUETOOTH_PERMISSION)
                requestBluetoothPermissions()
            }
        } else {
            logger.debug("BLUETOOTH_CONNECT permission not granted for removeDisconnectedDevices")
            showToast(BLUETOOTH_PERMISSION)
            requestBluetoothPermissions()
        }

        if (::deviceAdapter.isInitialized) {
            deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
        }
    }

    /**
     * Removes linked/paired devices from the scan list so they do not appear as "available"
     * (e.g. after reconnect from BaseFragment or after power-cycling the device).
     */
    private fun removeLinkedDevicesFromList() {
        if (linkedDeviceAddresses.isEmpty()) return
        val before = bluetoothDevices.size
        bluetoothDevices.removeAll { device ->
            linkedDeviceAddresses.any { normalizeAddress(it) == normalizeAddress(device.address) }
        }
        if (bluetoothDevices.size != before) {
            logger.debug("Removed ${before - bluetoothDevices.size} linked device(s) from scan list")
        }
    }

    /**
     * Stops scanning when fragment is paused to save battery and resources.
     */
    override fun onPause() {
        super.onPause()
        if (isScanning) {
            if (ContextCompat.checkSelfPermission(
                    activity,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                stopBleScan()
            } else {
                logger.debug("No BLUETOOTH_CONNECT permission when scanning a device")
            }
            logger.debug("Scanning stopped in onPause")
        }
    }

    /**
     * Called when the Fragment becomes visible to the user and actively running.
     *
     * Rebuilds linked-device filters and refreshes the visible device list.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    override fun onResume() {
        super.onResume()
        refreshProfileIcon()
        // Rebuild linked-device scan filter from storage
        rebuildLinkedDeviceAddresses()

        // The tap-to-navigate flow overwrites DEVICE_SE_ID with the tapped device — even if the
        // user tapped a disconnected one to open its CardList. On return, that stale pref makes
        // the status monitor poll the disconnected device, report unreachable, and clear
        // WearableHandState — hiding the hand for the connected device too. Restore the pref to
        // whichever device in the list is actually BLE-connected before the monitor's next poll.
        restoreActiveSeIdToConnectedDevice()

        refreshDeviceList()
        if (hasBluetoothPermissions()) {
            presentHostPreconnectedDeviceIfNeeded()
        }
    }

    /**
     * If [PreferenceKey.DEVICE_SE_ID] no longer names a BLE-connected wearable but the list holds
     * one that is, switches the pref back to that connected device and requests an immediate poll
     * so the on-body / off-body icon reflects the still-connected device.
     */
    private fun restoreActiveSeIdToConnectedDevice() {
        val context = context ?: return
        val currentSeId = StorageRepository.readString(PreferenceKey.DEVICE_SE_ID)
        if (currentSeId.isNotBlank()
            && BluetoothStateManager.isDeviceConnected(currentSeId, context)
        ) {
            StorageRepository.selectStoredBleAddress(currentSeId, onlyIfNoneSelected = true)
            return
        }
        val connected = distinctDevices.firstOrNull { device ->
            !device.seId.isNullOrBlank()
                && BluetoothStateManager.isDeviceConnected(device.seId, context)
        } ?: return
        val seId = connected.seId.orEmpty()
        if (seId.isBlank() || seId == currentSeId) return
        StorageRepository.saveString(PreferenceKey.DEVICE_SE_ID, seId)
        StorageRepository.selectStoredBleAddress(seId)
        statusMonitor.requestPoll()
    }

    /**
     * Proceeds with BLE connection after any necessary cleanup.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun proceedWithBleConnection(
        device: BluetoothDevice,
        deviceName: String,
        seId: String,
    ) {
        BluetoothStateManager.connectBleDevice(requireContext(), device).thenApplyAsync { protocol ->
            bleProtocol = protocol
            BluetoothStateManager.setActiveProtocol(protocol)
            normalizeAddress(device.address)?.let { connectedBleProtocols[it] = protocol }
            BluetoothStateManager.addConnectedDevice(device.address, seId)
            logger.debug("BLE connection successful for device: $deviceName")
            handler.postDelayed({
                requireActivity().runOnUiThread {
                    showLoading(false)
                    customSuccessDialog(
                        deviceName, seId, false
                    )
                    verifyAfterConnect()
                }
            }, 2500)
            null
        }.exceptionally { cause ->
            requireActivity().runOnUiThread {
                showLoading(false)
                val rootMessage = getRootCauseMessage(cause)
                if (isMissingRequiredGattUuidError(cause)) {
                    showBleCompatibilityDialog(deviceName)
                } else {
                    showToast("Failed to connect to $deviceName: $rootMessage")
                }
                logger.debug("BLE connection failed: $rootMessage")
                bleProtocol?.let { protocol ->
                    WearableSession.disconnectBle(protocol)
                }
                bleProtocol = null
            }
            null
        }
    }

    /**
     * Fetches any pending card-related tasks (e.g., suspend/delete operations) from the backend.
     *
     * This method chooses between two API calls depending on whether the
     * digitization reference number is available.
     *
     * @param seId The Secure Element ID of the connected device.
     * @param digitizeRef The digitization reference number of the card. If empty or "null", an alternate API is used.
     * The name or ID of the selected Bluetooth device (optional).
     */
    private fun fetchPendingTasks(
        seId: String,
        digitizeRef: String,
        fromRegisterPaymentSuccess: Boolean = false
    ) {
        if (!fromRegisterPaymentSuccess) {
            activity.showLoading(true, getString(R.string.text_please_wait))
        }

        val safeDigitizeRef = digitizeRef.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        val callback = if (digitizeRef.isNotEmpty()) {
            createPendingTaskCallback(seId, fromRegisterPaymentSuccess)
        } else {
            createPendingTaskCallbackScript(seId, fromRegisterPaymentSuccess)
        }
        runWhenDeviceReady(
            onReady = {
                handleFetchPendingTasksFlow(seId, safeDigitizeRef, callback)
            },
            onFailed = {

            })
    }

    /**
     * Requests the pending task from the wallet backend.
     *
     * @param seId The Secure Element ID of the connected device.
     * @param safeDigitizeRef Digitization reference if present; otherwise `null` so the API uses the script-based path.
     * @param callback [UiCallback] that handles loading state and pending-task response processing.
     */
    private fun handleFetchPendingTasksFlow(
        seId: String,
        safeDigitizeRef: String?,
        callback: UiCallback
    ) {
        WalletRepository.fetchPendingTasks(
            context = activity,
            seId = seId,
            digitizationReferenceNumber = safeDigitizeRef,
            callback = callback
        )
    }

    /**
     * Creates a [UiCallback] instance for handling pending task API responses.
     *
     * This callback handles both success and error responses,
     * manages loading UI state and processes the response accordingly.
     *
     * @param seId The Secure Element ID of the connected device.
     * @return A configured [UiCallback] instance.
     */
    private fun createPendingTaskCallback(
        seId: String,
        fromRegisterPaymentSuccess: Boolean = false
    ): UiCallback {
        return createPendingTaskUiCallback(seId, fromRegisterPaymentSuccess)
    }

    /**
     * Builds the [UiCallback] used for pending-task requests. Success and error results are forwarded to
     * [onPendingTaskSuccess] and [onPendingTaskError].
     *
     * @param seId The Secure Element ID of the connected device.
     * @param fromRegisterPaymentSuccess true when the request is made right after a payment registration, in which
     *     case the loading indicator is not shown.
     * @return The configured [UiCallback].
     */
    private fun createPendingTaskUiCallback(
        seId: String,
        fromRegisterPaymentSuccess: Boolean
    ): UiCallback {
        return object : UiCallback {
            override fun <T : Any?> onSuccess(ret: T) {
                super.onSuccess(ret)
                onPendingTaskSuccess(ret, seId, fromRegisterPaymentSuccess)
            }

            override fun <T : Any?> onError(ret: T) {
                onPendingTaskError(ret, fromRegisterPaymentSuccess)
            }
        }
    }

    /**
     * Handles a successful pending-task response. It ignores responses without a status message and otherwise passes
     * the response to [handlePendingTaskResponseStatus] on the UI thread. The loader is hidden early when there is
     * nothing to process.
     *
     * @param ret The response object, expected to be a [FetchPendingTasksResponse].
     * @param seId The Secure Element ID of the connected device.
     * @param fromRegisterPaymentSuccess true when called after a payment registration, in which case the loading
     *     indicator is not shown.
     */
    private fun <T : Any?> onPendingTaskSuccess(
        ret: T,
        seId: String,
        fromRegisterPaymentSuccess: Boolean
    ) {
        showPendingTaskLoadingIfNeeded(fromRegisterPaymentSuccess)
        isLoading = true
        val response = ret as? FetchPendingTasksResponse
        if (response == null || response.statusMessage.isNullOrEmpty()) {
            hidePendingTaskLoadingIfNeeded(fromRegisterPaymentSuccess)
            isLoading = false
            return
        }
        if (response.deleteScriptList.isEmpty()) {
            hidePendingTaskLoadingIfNeeded(fromRegisterPaymentSuccess)
            isLoading = false
        }
        activity.runOnUiThread {
            handlePendingTaskResponseStatus(response, seId, fromRegisterPaymentSuccess)
        }
    }

    /**
     * Handles a failed pending-task request by hiding the loader, resetting the loading flag and passing the error
     * text to [handleSessionOrError].
     *
     * @param ret The error payload, expected to be a String.
     * @param fromRegisterPaymentSuccess true when called after a payment registration, in which case the loading
     *     indicator is not shown.
     */
    private fun <T : Any?> onPendingTaskError(ret: T, fromRegisterPaymentSuccess: Boolean) {
        hidePendingTaskLoadingIfNeeded(fromRegisterPaymentSuccess)
        isLoading = false
        val error = ret as? String ?: ""
        handleSessionOrError(error)
    }

    /**
     * Shows the full-screen loading indicator unless the request comes from the payment registration flow.
     *
     * @param fromRegisterPaymentSuccess true when called after a payment registration, in which case nothing is
     *     shown.
     */
    private fun showPendingTaskLoadingIfNeeded(fromRegisterPaymentSuccess: Boolean) {
        if (!fromRegisterPaymentSuccess) {
            activity.showLoading(true, "")
        }
    }

    /**
     * Hides the full-screen loading indicator unless the request comes from the payment registration flow.
     *
     * @param fromRegisterPaymentSuccess true when called after a payment registration, in which case nothing is
     *     changed.
     */
    private fun hidePendingTaskLoadingIfNeeded(fromRegisterPaymentSuccess: Boolean) {
        if (!fromRegisterPaymentSuccess) {
            activity.showLoading(false, "")
        }
    }

    /**
     * Acts on the status of a pending-task response. A success status starts processing of the delete scripts. Any
     * other status is logged and the loader is hidden.
     *
     * @param response The pending-task response.
     * @param seId The Secure Element ID of the connected device.
     * @param fromRegisterPaymentSuccess true when called after a payment registration, in which case the loading
     *     indicator is not shown.
     */
    private fun handlePendingTaskResponseStatus(
        response: FetchPendingTasksResponse,
        seId: String,
        fromRegisterPaymentSuccess: Boolean
    ) {
        when (response.statusMessage) {
            CommonResponse.SUCCESS.response -> handlePendingTaskSuccessStatus(
                response.deleteScriptList,
                seId,
                fromRegisterPaymentSuccess
            )

            else -> {
                logger.info("Status message: ${response.statusMessage}")
                hidePendingTaskLoadingIfNeeded(fromRegisterPaymentSuccess)
                isLoading = false
            }
        }
    }

    /**
     * Runs the delete scripts returned by a successful pending-task response one after another. If the list is empty
     * nothing is executed, and a SecurityException during execution ends the pending-delete-script gate for the
     * device.
     *
     * @param deleteList The delete scripts to execute.
     * @param seId The Secure Element ID of the connected device.
     * @param fromRegisterPaymentSuccess true when called after a payment registration, in which case the loading
     *     indicator is not shown and post-delink actions are suppressed.
     */
    private fun handlePendingTaskSuccessStatus(
        deleteList: List<DeleteScriptResponse>,
        seId: String,
        fromRegisterPaymentSuccess: Boolean
    ) {
        if (deleteList.isEmpty()) {
            logger.debug("deleteScriptList empty, skipping per-script acknowledge")
            logger.info("deleteList is empty:  ")
            hidePendingTaskLoadingIfNeeded(fromRegisterPaymentSuccess)
            return
        }
        try {
            executeDeleteScriptsSequentially(
                deleteList,
                seId,
                "",
                suppressPostDelinkActions = fromRegisterPaymentSuccess
            )
        } catch (e: SecurityException) {
            PendingDeleteScriptExecutionGate.end(seId)
            logger.debug("SecurityException during script execution: ${e.message}")
            if (!fromRegisterPaymentSuccess) {
                showLoading(false)
            }
        }
    }

    /**
     * Creates a [UiCallback] instance for handling pending task API responses.
     *
     * This callback handles both success and error responses,
     * manages loading UI state and processes the response accordingly.
     *
     * @param seId The Secure Element ID of the connected device.
     * @return A configured [UiCallback] instance.
     */
    private fun createPendingTaskCallbackScript(
        seId: String,
        fromRegisterPaymentSuccess: Boolean = false
    ): UiCallback {
        return createPendingTaskUiCallback(seId, fromRegisterPaymentSuccess)
    }

    /**
     * Acknowledges a pending task for a card with backend confirmation.
     *
     * @param seId Secure Element ID of the connected device.
     * @param scriptId Script identifier from backend indicating the operation to acknowledge.
     * @param digitizeRef Digitization reference of the card.
     *
     * Shows loading indicator while processing.
     * Handles success and error responses with appropriate UI updates.
     */
    private fun acknowledgePendingTask(
        seId: String,
        scriptId: Int,
        digitizeRef: String,
        suppressUiActions: Boolean = false,
        delinkFromDifferentUser: Boolean = false
    ) {
        if (!suppressUiActions) {
            activity.showLoading(true, getString(R.string.text_please_wait))
        }

        lifecycleScope.launch {
            if (activity.isFinishing) return@launch
            val sdkResult = WalletRepository.acknowledgePendingTask(
                context = activity,
                seId = seId,
                scriptId = scriptId.toLong(),
                digitizationReferenceNumber = digitizeRef
            )
            if (sdkResult.isSuccess) {
                sdkResult.response?.let { acknowledgePendingTaskResponse ->
                    handleAcknowledgeSuccess(acknowledgePendingTaskResponse, suppressUiActions, delinkFromDifferentUser)
                }
            } else {
                handleAcknowledgeError(suppressUiActions)
                handleSessionOrError(sdkResult.errorMessage)
            }
        }
    }

    /**
     * Handles success response from acknowledgePendingTask.
     * Runs on UI thread and updates UI accordingly.
     */
    private fun handleAcknowledgeSuccess(
        response: AcknowledgePendingTaskResponse,
        suppressUiActions: Boolean = false,
        delinkFromDifferentUser: Boolean = false
    ) {
        if (response.statusMessage.isNullOrEmpty()) {
            if (!suppressUiActions) {
                runOnUiAndHideLoading()
            }
            return
        }

        if (suppressUiActions) {
            logger.debug("Acknowledge success with UI suppression enabled")
            return
        }

        requireActivity().runOnUiThread {
            activity.showLoading(false, "")
            when (response.statusMessage) {
                CommonResponse.SUCCESS.response -> {
                    if (!delinkFromDifferentUser) {
                        refreshDeviceListSafe()
                        logger.debug("Delink operation completed successfully, refreshing device list")
                    }
                }

                else -> {
                    logger.info("Status message: ${response.statusMessage}")
                }
            }
        }
    }

    /** Handles error response from acknowledgePendingTask by hiding loading indicator */
    private fun handleAcknowledgeError(suppressUiActions: Boolean = false) {
        if (!suppressUiActions) {
            activity.showLoading(false, "")
        }
    }

    /** Runs on UI thread and hides loading indicator */
    private fun runOnUiAndHideLoading() {
        activity.showLoading(false, "")
    }

    /** Safely refreshes the Bluetooth device list with permission and exception checks */
    private fun refreshDeviceListSafe() {
        try {
            if (hasBluetoothPermissions()) {
                refreshDeviceList()
            } else {
                logger.debug("Bluetooth permissions not available for device list refresh")
            }
        } catch (e: SecurityException) {
            logger.debug("SecurityException during device list refresh: ${e.message}")
        } catch (e: Exception) {
            logger.debug("Error refreshing device list after delink: ${e.message}")
        }
    }

    /**
     * Verifies the device after a successful BLE connection.
     *
     * - Updates logs with verification progress.
     * - With the active [bleProtocol].
     * - On success, stores the SCP11 certificate and proceeds.
     * - On failure, handles the error gracefully and disconnects if necessary.
     */
    private fun verifyAfterConnect() {
        bleLock.lock()
        try {
            if (!hasBluetoothPermissions()) {
                logger.debug("Bluetooth permissions missing, cannot verify device")
                showToast(BLUETOOTH_PERMISSION)
                requestBluetoothPermissions()
                showLoading(false)
                return
            }
        } finally {
            bleLock.unlock()
        }
    }

    /**
     * Checks whether all required Bluetooth permissions are granted.
     * Uses different permission sets depending on the Android version.
     */
    private fun hasBluetoothPermissions(): Boolean {
        val permissions = arrayOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN
        )
        return permissions.all {
            ContextCompat.checkSelfPermission(
                requireContext(), it
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * Requests Bluetooth-related permissions from the user.
     * Handles version-specific permission sets for Android 12+ and below.
     */
    private fun requestBluetoothPermissions() {
        val permissions = arrayOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN
        )

        if (isNearbyDevicesPermissionPermanentlyDenied(permissions)) {
            showNearbyDevicesPermissionSettingsDialog()
            return
        }

        StorageRepository.saveBoolean(PreferenceKey.HAS_REQUESTED_NEARBY_DEVICES_PERMISSION, true)
        // BLUETOOTH_ADVERTISE is only used by the exclusive-claim lock (optional, same Nearby devices group).
        ActivityCompat.requestPermissions(
            requireActivity(),
            permissions + Manifest.permission.BLUETOOTH_ADVERTISE,
            1001
        )
    }

    /**
     * Android reports `false` from shouldShowRequestPermissionRationale both before the first
     * request and after repeated denials. The stored request flag distinguishes those states.
     */
    private fun isNearbyDevicesPermissionPermanentlyDenied(permissions: Array<String>): Boolean =
        StorageRepository.readBoolean(PreferenceKey.HAS_REQUESTED_NEARBY_DEVICES_PERMISSION) &&
            permissions.any { permission ->
                ContextCompat.checkSelfPermission(requireContext(), permission) != PackageManager.PERMISSION_GRANTED &&
                    !shouldShowRequestPermissionRationale(permission)
            }

    /**
     * Dialog to show the user that NearBy devices permission is required to scan and connect.
     */
    private fun showNearbyDevicesPermissionSettingsDialog() {
        statusDialog(
            requireActivity(),
            getString(R.string.nearby_devices_permission_settings_message)
        ) {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", requireContext().packageName, null)
            )
            startActivity(intent)
        }
    }

    /**
     * Displays a short Toast message on the screen.
     * Safely handles nullable message inputs.
     */
    override fun showToast(message: String?) {
        Toast.makeText(requireContext(), message ?: "", Toast.LENGTH_SHORT).show()
    }

    /**
     * Decodes a Base64-encoded JSON string into a byte array.
     * Handles nested Base64 layers and verifies JSON format.
     * Returns null if decoding fails.
     */
    private fun extractJsonBytes(scriptData: String): ByteArray? {
        return try {
            if (scriptData.isEmpty()) {
                logger.debug("scriptData is null or empty")
                return null
            }

            ScriptDataParser.decodeToJsonBytes(scriptData)?.also {
                val decodedString = String(it, Charsets.UTF_8)
                logger.debug("Decoded scriptData -> $decodedString")
            }

        } catch (e: Exception) {
            logger.noStackTraceLog("ExtractJsonBytes ", e)
            null
        }
    }

    /**
     * Checks if a device is actually available and not already connected or turned off
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun isDeviceAvailable(device: BluetoothDevice): Boolean {
        return try {
            // Check if device is already in our connected list (centralized in BluetoothStateManager)
            if (BluetoothStateManager.isDeviceConnectedByAddress(device.address)) {
                logger.debug("Device ${device.name} is already in connected list, skipping")
                return false
            }

            // Check bond state - device can be available if bonded OR if discovered during scan
            val bondState = device.bondState
            val isBonded = bondState == BluetoothDevice.BOND_BONDED
            val isBonding = bondState == BluetoothDevice.BOND_BONDING
            val isBondNone = bondState == BluetoothDevice.BOND_NONE
            logger.debug("Device ${device.name} bond state: $bondState (BOND_BONDED=${BluetoothDevice.BOND_BONDED}), isBonded: $isBonded, isBonding: $isBonding, isBondNone: $isBondNone")

            // Device is available if:
            // 1. It's bonded (already paired)
            // 2. It's discovered during scan (BOND_NONE) - we can try to connect and pair
            // 3. It's currently bonding
            if (!isBonded && !isBondNone && !isBonding) {
                logger.debug("Device ${device.name} is in unknown bond state, skipping")
                return false
            }

            // Check connection state
            val isConnected = try {
                val bluetoothManager = requireContext().getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
                val connectionState = bluetoothManager.getConnectionState(device, BluetoothProfile.GATT)
                val connected = connectionState == BluetoothProfile.STATE_CONNECTED
                logger.debug("Device ${device.name} connection state: $connectionState (STATE_CONNECTED=${BluetoothProfile.STATE_CONNECTED}), isConnected: $connected")
                connected
            } catch (e: SecurityException) {
                logger.debug("Cannot check connection state for ${device.name}: ${e.message}")
                false
            }

            // Device is available if:
            // 1. It's bonded and not connected, OR
            // 2. It's discovered during scan (BOND_NONE) and not connected, OR
            // 3. It's currently bonding and not connected
            val isAvailable = !isConnected
            logger.debug("Device ${device.name} availability check: isBonded=$isBonded, isBondNone=$isBondNone, isBonding=$isBonding, isConnected=$isConnected, isAvailable=$isAvailable")
            isAvailable
        } catch (e: Exception) {
            logger.debug("Error checking device availability for ${device.name}: ${e.message}")
            false
        }
    }

    /**
     * Properly disconnects and removes a device from the connected list
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun disconnectAndRemoveDevice(deviceAddress: String) {
        bleLock.lock()
        logger.debug("Device disconnected: $deviceAddress")
        try {
            val key = normalizeAddress(deviceAddress)
            val protocolToDisconnect = key?.let { connectedBleProtocols[it] } ?: bleProtocol?.takeIf {
                normalizeAddress(it.bluetoothDevice.address) == key
            }
            protocolToDisconnect?.let { protocol ->
                if (BluetoothStateManager.activeProtocol === protocol) {
                    BluetoothStateManager.setActiveProtocol(null)
                }
                try {
                    WearableSession.disconnectBle(protocol)
                    logger.debug("Disconnected BLE protocol for device: $deviceAddress")
                } catch (e: Exception) {
                    logger.debug("Error disconnecting BLE protocol: ${e.message}")
                }
                if (key != null) connectedBleProtocols.remove(key)
                else connectedBleProtocols.entries.removeIf { it.value == protocol }
            } ?: disconnectActiveProtocolForAddress(deviceAddress)
            if (bleProtocol?.bluetoothDevice?.address?.let { normalizeAddress(it) == key } == true) {
                bleProtocol = connectedBleProtocols.values.firstOrNull()
            }

            // Remove only this device from connected set (others stay green)
            BluetoothStateManager.removeConnectedDevice(deviceAddress)

            // Remove from bluetooth devices list
            val iterator = bluetoothDevices.iterator()
            while (iterator.hasNext()) {
                val device = iterator.next()
                if (device.address == deviceAddress) {
                    logger.debug("Removing device from scan list: ${device.name}")
                    iterator.remove()
                    break
                }
            }

            // Update UI
            if (::deviceAdapter.isInitialized) {
                deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
            }

            // Refresh paired devices list after a short post so BluetoothStateManager state is final
            // (global BluetoothStateReceiver may run after this); then BLE icon (green/black) is correct per device.
            handler.post {
                binding.rvDevices.adapter?.notifyDataSetChanged()
            }
        } finally {
            bleLock.unlock()
        }
    }

    /**
     * Refreshes the device list by checking bonded devices and updating UI
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun refreshDeviceList() {
        removeDisconnectedDevices()
        checkBondedDevices()
        if (::deviceAdapter.isInitialized) {
            deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
        }
    }

    /**
     * Removes disconnected devices from the scan list
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun removeDisconnectedDevices() {
        logger.debug("removeDisconnectedDevices called - checking ${bluetoothDevices.size} devices")
        val iterator = bluetoothDevices.iterator()
        while (iterator.hasNext()) {
            val device = iterator.next()
            if (device.bondState == BluetoothDevice.BOND_BONDED) {
                logger.debug("Bonded device kept in scan list: ${getSafeDeviceName(device)} (${device.address})")
                continue
            }
            val deviceName = getSafeDeviceName(device)
            logger.debug("Checking device availability: $deviceName (${device.address})")
            if (!isDeviceAvailable(device)) {
                logger.debug("Removing disconnected device: $deviceName")
                iterator.remove()
                BluetoothStateManager.removeConnectedDevice(device.address)
            } else {
                logger.debug("Device $deviceName is available, keeping in list")
            }
        }
        logger.debug("After removal - ${bluetoothDevices.size} devices remain")
        if (::deviceAdapter.isInitialized) {
            deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
        }
    }

    /**
     * Checks bonded devices and adds available ones to the scan list
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun checkBondedDevices() {
        if (PayExternalLaunch.isHostLaunch()) {
            hostConnectedBluetoothDevice()?.let { replaceHostPreconnectedScanList(it) }
            return
        }
        BluetoothStateManager.activeProtocol?.bluetoothDevice?.let { device ->
            if (device !in bluetoothDevices) bluetoothDevices.add(device)
        }
    }

    /**
     * Adds a bonded device to the scan list if it is a SECORA device that is not already linked or listed and is
     * currently available.
     *
     * @param device The bonded Bluetooth device to check.
     */
    private fun processBondedSecoraDeviceIfEligible(device: BluetoothDevice) {
        if (device.name?.startsWith(bleDiscoveryDeviceNamePrefix()) != true) return

        logger.debug("Checking bonded SECORA device: ${device.name} (${device.address})")
        // Do not pre-seed linked devices into the scan list.
        if (linkedDeviceAddresses.any { normalizeAddress(it) == normalizeAddress(device.address) }) {
            logger.debug("Skipping linked bonded device: ${device.address}")
            return
        }

        if (bluetoothDevices.any { it.address == device.address }) {
            logger.debug("Bonded device ${device.name} already in scan list")
            return
        }

        logger.debug("Checking availability for bonded device: ${device.name}")
        if (isDeviceAvailable(device)) {
            bluetoothDevices.add(device)
            logger.debug("Added bonded device to scan list: ${device.name}")
        } else {
            logger.debug("Bonded device ${device.name} is not available")
        }
    }

    /**
     * Extracts scriptData from a script item using reflection
     * @param scriptItem The script item object
     * @return The scriptData string or null if not found
     */
    private fun getScriptDataFromItem(scriptItem: Any): String? {
        return when (scriptItem) {
            is DeleteScriptList -> scriptItem.scriptData
            is DeleteScriptResponse -> scriptItem.scriptData
            is DeleteScript -> scriptItem.scriptData
            is ScriptItem -> scriptItem.scriptData
            else -> null
        }
    }

    /**
     * Executes delete scripts sequentially (one after another)
     * @param deleteScriptList List of scripts to execute
     * @param seId The Secure Element ID
     * @param selectedDevice The selected device name
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun executeDeleteScriptsSequentially(
        deleteScriptList: List<Any>,
        seId: String,
        selectedDevice: String,
        suppressPostDelinkActions: Boolean = false,
        delinkFromDifferentUser: Boolean = false,
    ) {
        if (deleteScriptList.isEmpty()) {
            logger.debug("No scripts to execute")
            return
        }

        if (!PendingDeleteScriptExecutionGate.tryBegin(seId)) {
            logger.debug(
                "Pending delete scripts already running for seId=$seId; skipping duplicate execution"
            )
            if (!suppressPostDelinkActions) {
                showLoading(false)
            }
            return
        }

        logger.debug("Starting sequential execution of ${deleteScriptList.size} scripts")

        if (!suppressPostDelinkActions) {
            activity.showLoading(true, getString(R.string.text_deleting_card))
        }

        // Log each script item for debugging
        deleteScriptList.forEachIndexed { index, scriptItem ->
            val scriptData = getScriptDataFromItem(scriptItem)
            logger.debug("Script ${index + 1}: scriptData length = ${scriptData?.length ?: 0}")
        }

        // Track script results
        val scriptResults = mutableListOf<Boolean>()
        // Start with the first script
        val delinkOptions = DelinkOptions(
            suppressPostDelinkActions = suppressPostDelinkActions,
            delinkFromDifferentUser = delinkFromDifferentUser
        )
        executeNextScript(
            deleteScriptList,
            0,
            seId,
            selectedDevice,
            0,
            scriptResults,
            delinkOptions
        )
    }

    /**
     * Executes a list of scripts sequentially with retry logic and BLE connection management.
     *
     * @param deleteScriptList List of scripts to execute.
     * @param currentIndex Current script index to execute.
     * @param seId Secure Element ID.
     * @param selectedDevice Selected device name.
     * @param retryCount Retry attempt count for the current script (default is 0).
     * @param scriptResults Mutable list tracking success/failure of scripts.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun executeNextScript(
        deleteScriptList: List<Any>,
        currentIndex: Int,
        seId: String,
        selectedDevice: String,
        retryCount: Int = 0,
        scriptResults: MutableList<Boolean>,
        delinkOptions: DelinkOptions
    ) {
        // Check if all scripts processed
        if (currentIndex >= deleteScriptList.size) {
            finalizeScriptExecution(
                scriptResults,
                seId,
                selectedDevice,
                delinkOptions.suppressPostDelinkActions,
                delinkOptions.delinkFromDifferentUser
            )
            return
        }

        val scriptItem = deleteScriptList[currentIndex]
        val attemptText = if (retryCount == 0) Constants.FIRST_ATTEMPT else Constants.RETRY_ATTEMPT
        logger.debug("Executing script ${currentIndex + 1}/${deleteScriptList.size} ($attemptText)")

        if (!isNFC()) {
            performBleCleanup(currentIndex) {
                val context = ScriptExecutionContext(
                    deleteScriptList = deleteScriptList,
                    currentIndex = currentIndex,
                    seId = seId,
                    selectedDevice = selectedDevice,
                    retryCount = retryCount,
                    scriptResults = scriptResults,
                    suppressPostDelinkActions = delinkOptions.suppressPostDelinkActions,
                    delinkFromDifferentUser = delinkOptions.delinkFromDifferentUser
                )
                executeScriptAfterCleanup(
                    scriptItem,
                    context
                )
            }
        } else
            executeScriptAfterCleanupNfc(
                scriptItem,
                ScriptExecutionContext(
                    deleteScriptList = deleteScriptList,
                    currentIndex = currentIndex,
                    seId = seId,
                    selectedDevice = selectedDevice,
                    retryCount = retryCount,
                    scriptResults = scriptResults,
                    suppressPostDelinkActions = delinkOptions.suppressPostDelinkActions,
                    delinkFromDifferentUser = delinkOptions.delinkFromDifferentUser
                )
            )
    }

    /**
     * Continues script execution after BLE cleanup is complete.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun executeScriptAfterCleanup(
        scriptItem: Any,
        context: ScriptExecutionContext
    ) {
        val scriptData = getScriptDataFromItem(scriptItem)
        if (scriptData == null) {
            handleScriptFailureAndContinue(context)
            return
        }

        val attemptText =
            if (context.retryCount == 0) Constants.FIRST_ATTEMPT else Constants.RETRY_ATTEMPT
        logger.debug("Script ${context.currentIndex + 1}: Processing scriptData (${scriptData.length} chars) - $attemptText")
        logger.debug("Script ${context.currentIndex + 1}: scriptData preview = ${scriptData.take(50)}...")

        val jsonBytes = extractJsonBytes(scriptData)
        if (jsonBytes == null) {
            handleScriptFailureAndContinue(context)
            return
        }

        StorageRepository.saveString(PreferenceKey.INSTALL_SCRIPT, jsonBytes.contentToString())
        val scriptHandler = createScriptHandler(context.suppressPostDelinkActions)

        scriptHandler.deleteScriptOnTarget(context.seId, jsonBytes, clearDefaultCard = true).thenAccept { success ->
            StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)

            if (success) {
                handleScriptSuccess(context)
            } else {
                handleRetryOrFailure(context)
            }
        }.exceptionally { throwable ->
            StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)
            handleException(throwable, context)
            null
        }
    }

    /**
     * Finalize after all scripts completed:
     * - Show dialog with results
     * - Disconnect BLE safely
     * - Refresh device list
     * - Update pending task
     */
    private fun finalizeScriptExecution(
        scriptResults: List<Boolean>,
        seId: String,
        selectedDevice: String,
        suppressPostDelinkActions: Boolean = false,
        delinkFromDifferentUser: Boolean = false
    ) {
        PendingDeleteScriptExecutionGate.end(seId)
        logger.debug("All scripts completed. Results: $scriptResults $seId")
        if (!suppressPostDelinkActions) {
            activity.showLoading(true, "")
        }

        val successfulScripts = scriptResults.count { it }
        val totalScripts = scriptResults.size
        val delinkSucceeded = successfulScripts == totalScripts
        val message = if (successfulScripts == totalScripts) {
            getString(R.string.device_delinked_successfully, selectedDevice)
        } else {
            "Script execution completed. $successfulScripts out of $totalScripts scripts succeeded. Some scripts were not able to delete."
        }

        if (!suppressPostDelinkActions) {
            deLinkDialog(requireContext(), message)
        }

        if (!delinkFromDifferentUser && delinkSucceeded && !suppressPostDelinkActions) {
            val addressForLinkedRemoval = getBluetoothAddressForSeId(seId)
            if (addressForLinkedRemoval.isNotEmpty()) {
                linkedDeviceAddresses.remove(addressForLinkedRemoval)
            }
            resetCvmThenCompleteDelinkBleCleanup(seId)
        } else if (!delinkFromDifferentUser && !suppressPostDelinkActions) {
            val address = getBluetoothAddressForSeId(seId)
            BluetoothStateManager.removeConnectedDevice(address)
            safelyDisconnectBLE(seId, removeBond = true)
        }

        if (delinkFromDifferentUser) {
            registerDeviceApiCall(
                seId = seId,
                device = selectedDevice,
                wearableDeviceModelId = StorageRepository.readString(PreferenceKey.WEARABLE_MODEL_ID),
                delinkFromDifferentUser = delinkFromDifferentUser
            )
        } else {
            safelyRefreshDeviceList()
        }

    }

    /** Performs BLE cleanup with error handling before each script execution */
    private fun performBleCleanup(currentIndex: Int, onComplete: () -> Unit) {
        try {
            logger.debug("Preparing BLE state before script ${currentIndex + 1}")
            // IMPORTANT:
            // Do NOT disconnect here. Disconnecting triggers ACTION_ACL_DISCONNECTED and the
            // `BluetoothStateReceiver` log/state update, which makes the UI show "disconnected"
            // *before* delete scripts are executed. We only disconnect after all scripts finish
            // in `finalizeScriptExecution()`.
            handler.postDelayed({ onComplete() }, 1000)
        } catch (e: Exception) {
            logger.debug("Error during BLE cleanup before script ${currentIndex + 1}: ${e.message}")
            onComplete() // Continue even if cleanup fails
        }
    }

    /** Handles a failed script extraction or JSON parse, logs failure and continues */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun handleScriptFailureAndContinue(
        context: ScriptExecutionContext
    ) {
        logger.debug("Failed to extract script data or JSON for script ${context.currentIndex + 1}, marking as failed and continuing")
        context.scriptResults.add(false)
        val delinkOptions = DelinkOptions(
            suppressPostDelinkActions = context.suppressPostDelinkActions,
            delinkFromDifferentUser = context.delinkFromDifferentUser
        )
        executeNextScript(
            context.deleteScriptList,
            context.currentIndex + 1,
            context.seId,
            context.selectedDevice,
            0,
            context.scriptResults,
            delinkOptions
        )
    }

    /** Creates and returns a new ScriptHandler instance */
    private fun createScriptHandler(suppressPostDelinkActions: Boolean = false): ScriptHandler {
        return ScriptHandler(
            requireContext(), object : ScriptHandler.Callbacks {
                override fun showLoading(show: Boolean, msg: String) {
                    if (!suppressPostDelinkActions) {
                        this@AvailableDeviceFragment.showLoading(show)
                    }
                }

                override fun showToast(message: String) {
                    if (!suppressPostDelinkActions) {
                        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
                    }
                }

                override fun updateLogs(message: String) {
                    logger.debug("ScriptHandler$message")
                }
            })
    }

    /**
     * Acknowledges the successful execution of a specific delete script
     * @param scriptItem The script item that was successfully executed
     * @param seId The Secure Element ID
     */
    private fun acknowledgeScriptSuccess(
        scriptItem: Any,
        seId: String,
        suppressUiActions: Boolean = false,
        delinkFromDifferentUser: Boolean = false
    ) {
        try {
            val scriptId = getScriptIdFromItem(scriptItem)
            val digitizationRef = getDigitizationRefFromItem(scriptItem)

            if (scriptId != null && digitizationRef != null) {
                logger.debug("Acknowledging successful script execution: scriptId=$scriptId, digitizationRef=$digitizationRef")
                acknowledgePendingTask(
                    seId = seId,
                    scriptId = scriptId,
                    digitizeRef = digitizationRef,
                    suppressUiActions = suppressUiActions,
                    delinkFromDifferentUser = delinkFromDifferentUser
                )
            } else {
                logger.debug("Could not extract scriptId or digitizationRef from script item")
            }
        } catch (e: Exception) {
            logger.debug("Error acknowledging script success: ${e.message}")
        }
    }

    /**
     * Extracts scriptId from a script item using reflection
     * @param scriptItem The script item object
     * @return The scriptId or null if not found
     */
    private fun getScriptIdFromItem(scriptItem: Any): Int? {
        return when (scriptItem) {
            is DeleteScriptList -> scriptItem.scriptId
            is ScriptExecutionResults -> scriptItem.scriptId
            is DeleteScriptResponse -> scriptItem.scriptId
            is DeleteScript -> scriptItem.scriptId
            else -> null
        }
    }

    /**
     * Extracts digitizationReferenceNumber from a script item using reflection
     * @param scriptItem The script item object
     * @return The digitizationReferenceNumber or null if not found
     */
    private fun getDigitizationRefFromItem(scriptItem: Any): String? {
        return when (scriptItem) {
            is DeleteScriptList -> scriptItem.digitizationReferenceNumber
            is ScriptExecutionResults -> scriptItem.digitizationReferenceNumber
            is DeleteScriptResponse -> scriptItem.digitizationReferenceNumber
            is DeleteScript -> scriptItem.digitizationReferenceNumber
            else -> null
        }
    }

    /** Handles script success: records result, updates task, proceeds to next script */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun handleScriptSuccess(
        context: ScriptExecutionContext
    ) {
        logger.debug("Script ${context.currentIndex + 1} executed successfully")
        context.scriptResults.add(true)

        val scriptItem = context.deleteScriptList[context.currentIndex]
        acknowledgeScriptSuccess(
            scriptItem,
            context.seId,
            suppressUiActions = context.suppressPostDelinkActions,
            delinkFromDifferentUser = context.delinkFromDifferentUser
        )
        val delinkOptions = DelinkOptions(
            suppressPostDelinkActions = context.suppressPostDelinkActions,
            delinkFromDifferentUser = context.delinkFromDifferentUser
        )
        executeNextScript(
            context.deleteScriptList,
            context.currentIndex + 1,
            context.seId,
            context.selectedDevice,
            0,
            context.scriptResults,
            delinkOptions
        )
    }

    /**
     * Handles retries or failure after a script execution attempt
     * Retries once if allowed, else marks failure and continues.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun handleRetryOrFailure(
        context: ScriptExecutionContext
    ) {
        if (context.retryCount == 0) {
            logger.debug("Script ${context.currentIndex + 1} failed on first attempt, retrying...")
            val delinkOptions = DelinkOptions(
                suppressPostDelinkActions = context.suppressPostDelinkActions,
                delinkFromDifferentUser = context.delinkFromDifferentUser
            )
            executeNextScript(
                context.deleteScriptList,
                context.currentIndex,
                context.seId,
                context.selectedDevice,
                1,
                context.scriptResults,
                delinkOptions
            )
        } else {
            logger.debug("Script ${context.currentIndex + 1} failed on retry attempt or no retries left, marking as failed and continuing")
            context.scriptResults.add(false)
            val delinkOptions = DelinkOptions(
                suppressPostDelinkActions = context.suppressPostDelinkActions,
                delinkFromDifferentUser = context.delinkFromDifferentUser
            )
            executeNextScript(
                context.deleteScriptList,
                context.currentIndex + 1,
                context.seId,
                context.selectedDevice,
                0,
                context.scriptResults,
                delinkOptions
            )
        }
    }

    /**
     * Handles exceptions thrown during script execution:
     * - Cleans up BLE if specific connection errors occur
     * - Retries once if possible, else records failure and continues
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun handleException(
        throwable: Throwable,
        context: ScriptExecutionContext
    ) {
        logger.debug("Script ${context.currentIndex + 1} execution failed with exception: ${throwable.message} (attempt ${context.retryCount + 1})")

        val errorMessage = throwable.message?.lowercase() ?: ""
        val isBleConnectionError =
            errorMessage.contains("too many register gatt interface") || errorMessage.contains("connection") || errorMessage.contains(
                "timeout"
            ) || errorMessage.contains("status=133")

        if (isBleConnectionError) {
            logger.debug("BLE connection error detected for script ${context.currentIndex + 1}, performing cleanup")
            try {
                bleProtocol?.let { disconnectProtocolAndRemoveFromState(it) }
                bleProtocol = null
            } catch (e: SecurityException) {
                logger.error("SecurityException during BLE cleanup: ${e.message}")
            } catch (e: IllegalStateException) {
                logger.error("IllegalStateException during BLE cleanup: ${e.message}")
            } catch (e: Exception) {
                logger.error("Unexpected error during BLE cleanup: ${e.message}")
                bleProtocol?.let { disconnectProtocolAndRemoveFromState(it) }
                bleProtocol = null
            }
            // Non-blocking delay for BLE cleanup, then continue with retry logic
            handler.postDelayed({
                continueAfterExceptionCleanup(context)
            }, 2000)
            return
        }

        continueAfterExceptionCleanup(context)
    }

    /**
     * Continues execution after exception cleanup delay.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun continueAfterExceptionCleanup(
        context: ScriptExecutionContext
    ) {
        val delinkOptions = DelinkOptions(
            suppressPostDelinkActions = context.suppressPostDelinkActions,
            delinkFromDifferentUser = context.delinkFromDifferentUser
        )
        if (context.retryCount == 0) {
            logger.debug("Script ${context.currentIndex + 1} failed with exception on first attempt, retrying...")
            executeNextScript(
                context.deleteScriptList,
                context.currentIndex,
                context.seId,
                context.selectedDevice,
                1,
                context.scriptResults,
                delinkOptions
            )
        } else {
            logger.debug("Script ${context.currentIndex + 1} failed with exception on retry attempt, marking as failed and continuing")
            context.scriptResults.add(false)
            executeNextScript(
                context.deleteScriptList,
                context.currentIndex + 1,
                context.seId,
                context.selectedDevice,
                0,
                context.scriptResults,
                delinkOptions
            )
        }
    }

    /** Refresh device list with permission check and error handling */
    private fun safelyRefreshDeviceList() {
        try {
            logger.debug("Refreshing device list")
            if (hasBluetoothPermissions()) {
                refreshDeviceList()
            } else {
                logger.debug("Bluetooth permissions not available for device list refresh")
            }
        } catch (e: SecurityException) {
            logger.debug("SecurityException during device list refresh: ${e.message}")
        } catch (e: Exception) {
            logger.debug("Error refreshing device list: ${e.message}")
        }
    }

    /**
     * Executes the given action on a background (IO) thread.
     */
    private fun background(action: suspend () -> Unit) {
        lifecycleScope.launch { action() }
    }

    /**
     * Executes the given action on the main (UI) thread.
     */
    private fun onUiThread(action: () -> Unit) {
        lifecycleScope.launch(AppDispatchers.MAIN) { action() }
    }

    /**
     * Updates the current Secure BLE state and logs the state transition.
     *
     * This method centralizes SecureBLEState changes to ensure
     * consistent logging and controlled state mutation.
     *
     * @param state The new SecureBLEState to transition to.
     */
    private fun setSecureState(state: SecureBLEState) {
        logger.debug("SecureBLEState: $secureBleState → $state")
        secureBleState = state
    }

    /**
     * Removes the stored pairing data for a device whose pairing should no longer be kept. It tries to remove the
     * BLE bond when Bluetooth permissions are granted and then deletes the stored SE ID and address. Does nothing
     * when the SE ID is empty.
     *
     * @param seId The Secure Element ID of the device, or null.
     */
    private fun clearGhostPairing(seId: String?) {
        if (seId.isNullOrEmpty()) return
        removePairedDevice(seId)
        logger.debug("GHOST_PAIRING_CLEARED seId=$seId")
    }

    /**
     * Returns all paired SE IDs stored locally.
     */
    private fun getPairedSeIds(): Set<String> {
        val raw = StorageRepository.readString(PreferenceKey.PAIRED_SE_IDS)

        if (raw.isNullOrBlank()) return emptySet()

        return raw.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    /**
     * Adds a newly paired device (SEID + BLE address).
     */
    private fun addPairedDevice(seId: String, deviceAddress: String) {
        val set = getPairedSeIds().toMutableSet()
        set.add(seId)

        StorageRepository.saveString(PreferenceKey.PAIRED_SE_IDS, set.joinToString(","))
        StorageRepository.saveString(PreferenceKey.bleAddressKey(seId), deviceAddress)
        logger.info("PAIRED_DEVICE_ADDED seId=$seId address=$deviceAddress")
    }

    /**
     * Removes a paired device completely.
     */
    private fun removePairedDevice(seId: String) {
        val set = getPairedSeIds().toMutableSet()
        set.remove(seId)

        StorageRepository.saveString(PreferenceKey.PAIRED_SE_IDS, set.joinToString(","))
        StorageRepository.clearString(PreferenceKey.bleAddressKey(seId))
        StorageRepository.clearString(registrationPairingGraceKey(seId))
        // Drop the cached backend codeChallenge too — a stale value from before this
        // pairing was removed must never be re-seeded into a future re-pairing's Verify.
        StorageRepository.clearString(PreferenceKey.codeChallengeKey(seId))
        logger.info("PAIRED_DEVICE_REMOVED seId=$seId")
    }

    /**
     * Reads the stored paired SE IDs and logs them. It does not change any state.
     */
    private fun restorePairedDevices() {
        val paired = getPairedSeIds()
        logger.info("Restored paired devices: $paired")
    }

    /**
     * Reads the BLE address that was stored for a paired device.
     *
     * @param seId The Secure Element ID of the paired device.
     * @return The stored Bluetooth address, or an empty string if none is stored.
     */
    private fun getBluetoothAddressForSeId(seId: String): String {
        return StorageRepository.readString(key = PreferenceKey.bleAddressKey(seId))
    }

    /** Removes the device address from BluetoothStateManager. Catches SecurityException and logs. */
    private fun removeFromBluetoothStateSafely(address: String?) {
        if (address.isNullOrBlank()) return
        try {
            BluetoothStateManager.removeConnectedDevice(address)
        } catch (e: SecurityException) {
            logger.debug("SecurityException removing from BluetoothStateManager: ${e.message}")
        }
    }

    /** Disconnects the BLE protocol and removes its address from BluetoothStateManager. Logs any exception. */
    private fun disconnectProtocolAndRemoveFromState(protocol: IWearable) {
        removeFromBluetoothStateSafely(protocol.bluetoothDevice.address ?: "")
        if (BluetoothStateManager.activeProtocol === protocol) {
            BluetoothStateManager.setActiveProtocol(null)
        }
        try {
            WearableSession.disconnectBle(protocol)
        } catch (e: Exception) {
            logger.debug("Exception disconnecting BLE device: ${e.message}")
        }
    }

    /**
     * Fills the linked device address list from the locally stored paired devices. If the list already has entries,
     * for example from the server, it is left unchanged.
     */
    private fun rebuildLinkedDeviceAddresses() {
        if (linkedDeviceAddresses.isNotEmpty()) {
            logger.debug("Keeping existing linkedDeviceAddresses (server-driven) = $linkedDeviceAddresses")
            return
        }

        val pairedSeIds = getPairedSeIds()
        pairedSeIds.forEach { seId ->
            val address = getBluetoothAddressForSeId(seId)
            if (address.isNotEmpty()) {
                linkedDeviceAddresses.add(address)
            }
        }

        logger.debug("Rebuilt linkedDeviceAddresses = $linkedDeviceAddresses")
    }

    /**
     * Handles the CPLC data read over NFC: persists the OEM data, normalizes the SE id and tag id, closes the NFC
     * sheet and, when an SE id is available, registers the device with the backend.
     *
     * @param seid SE identifier read from the wearable.
     * @param tagId NFC tag identifier.
     * @param icTypeHex IC type from the CPLC, in hex.
     * @param oemIdHex OEM id from the CPLC, in hex.
     * @param seGroupIdHex SE group id from the CPLC, in hex.
     * @param wearableModelIdHex Wearable model id, in hex.
     */
    override fun onSeidDetected(
        seid: String?,
        tagId: String?,
        icTypeHex: String?,
        oemIdHex: String?,
        seGroupIdHex: String?,
        wearableModelIdHex: String?
    ) {
        persistCplcOemData(icTypeHex, oemIdHex, seGroupIdHex)
        val (normalizedSeId, normalizedTagId) =
            handleNfcCplcCallback(seid, tagId, icTypeHex, oemIdHex, seGroupIdHex, wearableModelIdHex)

        this.tagId = normalizedTagId

        // Hide BottomSheet
        hideNfcSheet()
        NfcScriptExecutionTracker.onNfcScriptFinished()
        if (normalizedSeId.isNotBlank()) {
            registerDeviceApiCall(
                normalizedSeId,
                Constants.NFC_DEVICE_MODEL + " " + normalizedTagId,
                StorageRepository.readString(PreferenceKey.WEARABLE_MODEL_ID)
            )
        }
    }

    /** Logs the lengths of each exchanged APDU and its response; no UI update is made. */
    override fun onApduProgress(apdu: String, response: String) {
        logger.debug("APDU exchanged (reqLen=${apdu.length}, respLen=${response.length})")
    }

    /** Called when the NFC script execution completes; only logs the completion. */
    override fun onSuccess(responseItems: MutableList<ApduResponsesItem>?, completed: Boolean) {
        logger.debug("NFC Execution completed")
    }

    /** Called when the NFC script execution fails; marks the NFC script as finished and hides the NFC sheet. */
    override fun onError(error: String) {
        NfcScriptExecutionTracker.onNfcScriptFinished()
        hideNfcSheet()
    }

    /**
     * Runs a delete script over NFC after the previous NFC session was cleaned up. It extracts the JSON bytes from
     * the script item and stores them, shows the NFC sheet and runs the NFC operation. On completion the next script
     * is processed, and on error the script is retried or marked failed.
     *
     * @param scriptItem The script item holding the script data.
     * @param context The execution context with the script list, the current index and the retry count.
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun executeScriptAfterCleanupNfc(
        scriptItem: Any,
        context: ScriptExecutionContext
    ) {
        val scriptData = getScriptDataFromItem(scriptItem)
        if (scriptData == null) {
            handleScriptFailureAndContinue(context)
            return
        }
        val attemptText =
            if (context.retryCount == 0) Constants.FIRST_ATTEMPT else Constants.RETRY_ATTEMPT
        logger.debug("Script ${context.currentIndex + 1}: Processing scriptData (${scriptData.length} chars) - $attemptText")
        logger.debug("Script ${context.currentIndex + 1}: scriptData preview = ${scriptData.take(50)}...")

        val jsonBytes = extractJsonBytes(scriptData)
        if (jsonBytes == null) {
            handleScriptFailureAndContinue(context)
            return
        }

        StorageRepository.saveString(PreferenceKey.INSTALL_SCRIPT, jsonBytes.contentToString())

        showNfcSheet(parentFragmentManager)
        NfcScriptExecutionTracker.onNfcScriptStarted()
        WearableSession.executeNfcOperation(
            requireActivity(),
            DELETE_SCRIPT_CLEAR_DEFAULT,
            jsonBytes,
            null,
            null,
            object : ScriptExecutionCallback {
                override fun onSeidDetected(
                    seid: String?,
                    tagId: String?,
                    icTypeHex: String?,
                    oemIdHex: String?,
                    seGroupIdHex: String?,
                    wearableModelIdHex: String?
                ) {
                    persistCplcOemData(icTypeHex, oemIdHex, seGroupIdHex)
                    handleNfcCplcCallback(seid, tagId, icTypeHex, oemIdHex, seGroupIdHex, wearableModelIdHex)
                }

                override fun onApduProgress(request: String?, response: String?) {
                    logger.debug("APDU exchanged (reqLen=${request?.length ?: 0}, respLen=${response?.length ?: 0})")
                }

                @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
                override fun onSuccess(
                    responseItems: MutableList<ApduResponsesItem>?,
                    completed: Boolean
                ) {
                    if (!completed) {
                        logger.debug("Cleanup NFC progress callback received, waiting for completion")
                        return
                    }
                    NfcScriptExecutionTracker.onNfcScriptFinished()
                    StorageRepository.clearString(key = PreferenceKey.INSTALL_SCRIPT)
                    hideNfcSheet()
                    handleScriptSuccess(context)
                }

                @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
                override fun onError(error: String) {
                    logger.debug("onError: $error")
                    NfcScriptExecutionTracker.onNfcScriptFinished()
                    handleRetryOrFailure(context)
                }
            },
            deleteTargetSeId = context.seId
        )
        showLoading(false)
    }

    /**
     * Refreshes the scan list adapter with the current devices, delayed by 500 ms. Calls made while an update is
     * already pending are ignored, and updates that take longer than 100 ms are logged.
     */
    private fun scheduleAdapterUpdate() {
        if (isUpdateScheduled) return

        isUpdateScheduled = true
        val start = SystemClock.elapsedRealtime()

        scanUpdateHandler.postDelayed({
            if (::deviceAdapter.isInitialized) {
                deviceAdapter.submitList(list = convertBluetoothDeviceToUiModel())
            }

            val duration = SystemClock.elapsedRealtime() - start
            if (duration > 100) {
                logger.info("UI_UPDATE_SLOW → ${duration}ms for ${bluetoothDevices.size} devices")
            }

            isUpdateScheduled = false
        }, 500)
    }

    /**
     * Stores the OEM ID and the SE type and group that were read from the CPLC data. Nothing is stored if any value
     * is blank, and the SE type and group are not stored when the OEM ID does not match the configured wallet OEM.
     *
     * @param icTypeHex IC type as a hex string, or null.
     * @param oemIdHex OEM ID as a hex string, or null.
     * @param seGroupIdHex SE group ID as a hex string, or null.
     */
    private fun persistCplcOemData(icTypeHex: String?, oemIdHex: String?, seGroupIdHex: String?) {
        val normalizedIcTypeHex = icTypeHex.orEmpty()
        val normalizedOemIdHex = oemIdHex.orEmpty()
        val normalizedSeGroupIdHex = seGroupIdHex.orEmpty()
        if (normalizedOemIdHex.isBlank() || normalizedIcTypeHex.isBlank() || normalizedSeGroupIdHex.isBlank()) {
            return
        }
        StorageRepository.saveString(PreferenceKey.CPLC_LAST_FETCHED_OEM_ID, normalizedOemIdHex)
        if (isConfiguredWalletOemMismatch(requireContext().applicationContext, normalizedOemIdHex)) {
            logger.info("Skipping CPLC OEM persistence due to OEM mismatch. fetchedOemId=$normalizedOemIdHex")
            return
        }

        StorageRepository.apply {
            saveString(PreferenceKey.CPLC_OEM_ID, normalizedOemIdHex)
            saveString(PreferenceKey.CPLC_SE_TYPE_GROUP, "$normalizedIcTypeHex-$normalizedSeGroupIdHex")
        }
    }

    /**
     * Display wearable device status if device is activated/suspended.
     */
    fun displayDeviceStatusIfRequired(onOkAction: (() -> Unit)? = null) {
        val deviceName = arguments?.getString(ACTION_DEVICE_STATUS_UPDATE)
        if (deviceName.isNullOrEmpty()) {
            if (onOkAction != null) {
                onOkAction()
            }
            return;
        }
        logger.debug("deviceStatus :: available device fragment display suspended");
        statusDialog(activity, getString(R.string.suspended_message, deviceName), onOkAction)
    }

    /**
     * Resets the wearable CVM through [CdcvmApi.resetCvm] and logs the outcome.
     */
    private fun clearDevice() {
                lifecycleScope.launch {
                    val outcome = CdcvmApi.resetWearable(requireContext())
                    logger.debug("Wearable settings: clear device - ${outcome.describe()}")
                }

    }
}
