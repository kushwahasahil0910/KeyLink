package com.keylink.app

import android.content.Context
import com.keylink.app.bluetooth.BluetoothScanner
import com.keylink.app.connection.ConnectionManager
import com.keylink.app.data.DeviceStore
import com.keylink.app.data.SavedDevice
import com.keylink.app.settings.Mode
import com.keylink.app.settings.SettingsStore
import com.keylink.app.wifi.Discovery

/** Process-wide objects, so a connection survives activity recreation. */
class Graph private constructor(context: Context) {
    val settings = SettingsStore(context)
    val devices = DeviceStore(context)
    val connection = ConnectionManager(context, devices, settings)
    val discovery = Discovery(context)
    val scanner = BluetoothScanner(context) { device ->
        connection.connect(SavedDevice(Mode.BLUETOOTH, device.address, device.address))
    }

    companion object {
        @Volatile private var instance: Graph? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: Graph(context.applicationContext).also { instance = it }
        }
    }
}
