package com.infineon.secora.wallet.domain.wearable.ble

import android.bluetooth.BluetoothDevice
import com.infineon.secora.iwearable.IWearable

/**
 * Resolves the peripheral for an [IWearable] (IFX BLE adapter, Fission ODM shared link, etc.).
 * Uses reflection so the Fission host path does not need to load [com.infineon.secora.ble.SecoraBleAdapter]
 * at link-resolve time (that AAR is still required for standalone Infineon BLE connect).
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
