package com.infineon.secora.wallet.domain.wearable.ble

import android.bluetooth.BluetoothDevice
import com.infineon.secora.iwearable.IWearable

/**
 * Resolves the peripheral for an [IWearable] (IFX BLE adapter, Fission ODM shared link, etc.).
 * Uses reflection so the Fission host [IWearable] implementation does not require Infineon BLE SDK types.
 */
fun IWearable.resolveBluetoothDevice(): BluetoothDevice? {
    return try {
        val method = javaClass.getMethod("getBluetoothDevice")
        method.invoke(this) as? BluetoothDevice
    } catch (_: ReflectiveOperationException) {
        null
    }
}
internal val IWearable.bluetoothDevice: BluetoothDevice
    get() = requireNotNull(resolveBluetoothDevice())
