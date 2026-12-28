// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import com.infineon.secora.wallet.data.local.StorageRepository
import com.infineon.secora.wallet.data.local.preference.PreferenceKey
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.utils.constants.BundleKey
import com.infineon.secora.iwearable.IOdmSharedLink
import java.util.Locale

/**
 * ���� demo ����ҳ�� Fission SDK ���ɨ��/���Ӻ󣬴��� MAC ����֧��ģ��ʱ���νӲ㡣
 *
 * Fission �� BLE ���ֲ��Ͽ���SECORA �߹��� GATT��������ע�� [BluetoothStateManager.registerHostProtocol]��
 * Titan / LA66 ��ɰ�һ�£�**��һ�� Fission GATT**����ֹӢ���� [com.infineon.secora.ble.SecoraBleSDK] �� `connectGatt`��
 */
object PayExternalLaunch {

    private const val FISSION_BLE_MANAGE_CLASS = "com.fission.wear.sdk.v2.FissionSdkBleManage"

    const val EXTRA_PRECONNECTED = "pay_external_preconnected"
    const val EXTRA_FISSION_BLE_CONNECTED = "pay_fission_ble_connected"
    const val EXTRA_HOST_SECORA_READY = "pay_host_secora_ready"

    private val logger = getApplicationLogger("PayExternalLaunch")

    fun copyLaunchExtras(from: Intent?, to: Intent) {
        if (from == null) {
            return
        }
        val mac = from.getStringExtra(BundleKey.DEVICE_BLE_ADDRESS)?.trim().orEmpty()
        if (mac.isEmpty()) {
            return
        }
        to.putExtra(BundleKey.DEVICE_BLE_ADDRESS, mac)
        to.putExtra(EXTRA_PRECONNECTED, from.getBooleanExtra(EXTRA_PRECONNECTED, true))
        to.putExtra(EXTRA_FISSION_BLE_CONNECTED, from.getBooleanExtra(EXTRA_FISSION_BLE_CONNECTED, false))
        to.putExtra(EXTRA_HOST_SECORA_READY, from.getBooleanExtra(EXTRA_HOST_SECORA_READY, false))
        from.getStringExtra(BundleKey.DEVICE_NAME)?.takeIf { it.isNotBlank() }?.let {
            to.putExtra(BundleKey.DEVICE_NAME, it)
        }
    }

    fun markHostLaunchFromIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_PRECONNECTED, false) == true) {
            StorageRepository.saveBoolean(PreferenceKey.HOST_LAUNCH_ACTIVE, true)
        }
    }

    fun isHostLaunch(): Boolean =
        StorageRepository.readBoolean(PreferenceKey.HOST_LAUNCH_ACTIVE)

    /**
     * True when the wallet must not open a second Infineon BLE GATT (Fission host / embed).
     * Matches legacy Titan behaviour: payment SECORA rides on [FissionSdkBleManage] only.
     */
    fun usesFissionSharedBleTransport(): Boolean =
        true

    fun addressesMatch(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        fun canonical(value: String) =
            value.trim().uppercase(Locale.US).replace(":", "").replace("-", "")
        return canonical(a) == canonical(b)
    }

    /** MAC of the wearable passed in from the Fission host demo. */
    fun isHostSelectedDeviceAddress(address: String?): Boolean {
        if (!isHostLaunch() || address.isNullOrBlank()) return false
        return addressesMatch(
            StorageRepository.readString(PreferenceKey.SELECTED_DEVICE_ADDRESS),
            address
        )
    }

    /**
     * Fission SDK may emit transient ACL disconnect/reconnect while refreshing GATT.
     * Wallet must not tear down the shared SECORA channel for the host-selected wearable.
     */
    fun shouldIgnoreHostAclDisconnect(address: String?): Boolean = isHostSelectedDeviceAddress(address)

    fun handleIfNeeded(activity: AppCompatActivity, intent: Intent?) {
        enableSharedBleTransportIfFissionConnected(intent)
        if (intent == null || !intent.getBooleanExtra(EXTRA_PRECONNECTED, false)) {
            return
        }

        val intentMac = intent.getStringExtra(BundleKey.DEVICE_BLE_ADDRESS)?.trim()?.uppercase(Locale.US).orEmpty()
            .takeIf { it.isNotEmpty() && BluetoothAdapter.checkBluetoothAddress(it) }

        val mac = syncHostConnectedWearableFromFission(intentMac)
        if (mac.isNullOrEmpty()) {
            logger.debug("ExternalLaunch : invalid MAC after host sync (intent=$intentMac)")
            return
        }

        val deviceName = intent.getStringExtra(BundleKey.DEVICE_NAME)?.trim().orEmpty()
        if (deviceName.isNotEmpty() && addressesMatch(mac, intentMac)) {
            StorageRepository.saveString(PreferenceKey.DEVICE_NAME, deviceName)
        }
        logger.debug("ExternalLaunch : preconnected device mac=$mac name=$deviceName")

        if (intent.getBooleanExtra(EXTRA_HOST_SECORA_READY, false)
            && BluetoothStateManager.activeProtocol != null
        ) {
            logger.debug("ExternalLaunch : host SECORA protocol already registered, skip payment GATT")
            return
        }

        if (!intent.getBooleanExtra(EXTRA_FISSION_BLE_CONNECTED, false)) {
            logger.debug("ExternalLaunch : host Fission BLE not marked connected, skip payment GATT")
            return
        }

        logger.debug("ExternalLaunch : waiting for host to register shared SECORA protocol")
    }

    /**
     * Aligns wallet prefs with the wearable Fission SDK is actually connected to.
     * Intent MAC is a hint only; live GATT connection wins when it disagrees (e.g. user switched watches).
     */
    fun syncHostConnectedWearableFromFission(intentMac: String? = null): String? {
        val stored = StorageRepository.readString(PreferenceKey.SELECTED_DEVICE_ADDRESS).trim()
            .uppercase(Locale.US)
            .takeIf { it.isNotEmpty() && BluetoothAdapter.checkBluetoothAddress(it) }

        if (!isHostLaunch() && !isFissionSdkBleConnected()) {
            return stored
        }

        val fissionMac = resolveFissionConnectedMac()
        val intentCanonical = intentMac?.trim()?.uppercase(Locale.US)
            ?.takeIf { it.isNotEmpty() && BluetoothAdapter.checkBluetoothAddress(it) }

        val resolved = when {
            fissionMac != null && intentCanonical != null && !addressesMatch(fissionMac, intentCanonical) -> {
                logger.debug(
                    "ExternalLaunch : intent MAC $intentCanonical differs from Fission $fissionMac, using Fission"
                )
                fissionMac
            }
            fissionMac != null -> fissionMac
            intentCanonical != null -> intentCanonical
            else -> stored
        } ?: return null

        val macChanged = stored == null || !addressesMatch(stored, resolved)
        if (macChanged || stored == null) {
            StorageRepository.saveString(PreferenceKey.SELECTED_DEVICE_ADDRESS, resolved)
        }
        if (macChanged) {
            val connectedName = resolveFissionConnectedDeviceName()
            if (!connectedName.isNullOrBlank()) {
                StorageRepository.saveString(PreferenceKey.DEVICE_NAME, connectedName)
            } else {
                StorageRepository.saveString(PreferenceKey.DEVICE_NAME, "")
            }
            BluetoothStateManager.alignHostConnectionToWearableMac(resolved)
            logger.debug("ExternalLaunch : host wearable switched to mac=$resolved name=$connectedName")
        }
        return resolved
    }

    fun releaseSharedHostChannel() {
        val protocol = BluetoothStateManager.activeProtocol
        if (protocol is IOdmSharedLink) {
            protocol.releaseSharedTransport()
        }
        BluetoothStateManager.setActiveProtocol(null)
    }

    fun exitToHost(activity: AppCompatActivity) {
        logger.debug("ExternalLaunch : exit to Fission host demo")
        releaseSharedHostChannel()
        StorageRepository.saveBoolean(PreferenceKey.HOST_LAUNCH_ACTIVE, false)
        activity.finish()
    }

    /**
     * Closes the wallet UI after a failed login (or back from login) without releasing the host's
     * shared SECORA channel or clearing [PreferenceKey.HOST_LAUNCH_ACTIVE].
     */
    fun finishWalletKeepingHostBle(activity: AppCompatActivity) {
        logger.debug("ExternalLaunch : finish wallet UI, keep host BLE")
        activity.finish()
    }

    /**
     * When Fission SDK is on the classpath and main BLE is already connected, force host/shared mode
     * so Infineon 2.3.x wallet code never starts [SecoraBleSDK] connect.
     */
    fun enableSharedBleTransportIfFissionConnected(intent: Intent?) {
        markHostLaunchFromIntent(intent)
        val intentMac = intent?.getStringExtra(BundleKey.DEVICE_BLE_ADDRESS)?.trim()?.uppercase(Locale.US)
            ?.takeIf { it.isNotEmpty() && BluetoothAdapter.checkBluetoothAddress(it) }

        if (!isHostLaunch() && isFissionSdkBleConnected()) {
            StorageRepository.saveBoolean(PreferenceKey.HOST_LAUNCH_ACTIVE, true)
        }
        if (!isHostLaunch() && !isFissionSdkBleConnected()) return

        val mac = syncHostConnectedWearableFromFission(intentMac)
        if (mac.isNullOrEmpty()) return
        logger.debug("ExternalLaunch : Fission BLE active, shared transport only for mac=$mac")
    }

    private fun isFissionSdkBleConnected(): Boolean =
        runCatching {
            val clazz = Class.forName(FISSION_BLE_MANAGE_CLASS)
            val instance = clazz.getMethod("getInstance").invoke(null) ?: return false
            clazz.getMethod("isConnected").invoke(instance) as Boolean
        }.getOrDefault(false)

    private fun resolveFissionConnectedMac(): String? {
        invokeFissionBleManageStringGetter("getConnectedMacAddress")?.let { return it }
        return runCatching {
            val clazz = Class.forName(FISSION_BLE_MANAGE_CLASS)
            val instance = clazz.getMethod("getInstance").invoke(null) ?: return null
            val device =
                clazz.getMethod("getConnectedBleDevice").invoke(instance) as? android.bluetooth.BluetoothDevice
            device?.address?.trim()?.uppercase(Locale.US)?.takeIf { BluetoothAdapter.checkBluetoothAddress(it) }
        }.getOrNull()
    }

    private fun invokeFissionBleManageStringGetter(methodName: String): String? =
        runCatching {
            val clazz = Class.forName(FISSION_BLE_MANAGE_CLASS)
            val instance = clazz.getMethod("getInstance").invoke(null) ?: return null
            val value = clazz.getMethod(methodName).invoke(instance) as? String
            value?.trim()?.uppercase(Locale.US)?.takeIf { BluetoothAdapter.checkBluetoothAddress(it) }
        }.getOrNull()

    private fun resolveFissionConnectedDeviceName(): String? =
        runCatching {
            val clazz = Class.forName(FISSION_BLE_MANAGE_CLASS)
            val instance = clazz.getMethod("getInstance").invoke(null) ?: return null
            val device =
                clazz.getMethod("getConnectedBleDevice").invoke(instance) as? android.bluetooth.BluetoothDevice
            device?.name?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
}
