package com.keylink.app.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class FoundDevice(val name: String, val address: String, val bonded: Boolean)

@SuppressLint("MissingPermission")
class BluetoothScanner(private val context: Context, private val onBonded: (BluetoothDevice) -> Unit) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val found = MutableStateFlow<List<FoundDevice>>(emptyList())
    private val scanning = MutableStateFlow(false)
    val devices = found.asStateFlow()
    val isScanning = scanning.asStateFlow()
    private var registered = false
    private var wanted: String? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.action == android.bluetooth.BluetoothAdapter.ACTION_DISCOVERY_FINISHED) {
                scanning.value = false
                return
            }
            val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
            if (!allowed()) return
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val name = device.name ?: return
                    if (found.value.none { it.address == device.address }) {
                        found.value += FoundDevice(name, device.address, device.bondState == BluetoothDevice.BOND_BONDED)
                    }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED ->
                    if (device.bondState == BluetoothDevice.BOND_BONDED && device.address == wanted) {
                        wanted = null
                        onBonded(device)
                    }
            }
        }
    }

    private fun allowed(): Boolean {
        val needed = if (Build.VERSION.SDK_INT >= 31) {
            listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        return needed.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    private fun listen() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(android.bluetooth.BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        registered = true
    }

    /** Returns an error message, or null if scanning started. */
    fun start(): String? {
        val bt = adapter ?: return "This phone has no Bluetooth"
        if (!allowed()) return "Allow the requested permissions to scan"
        if (!bt.isEnabled) return "Turn Bluetooth on"
        if (scanning.value) return null
        listen()
        found.value = emptyList()
        scanning.value = bt.startDiscovery()
        return if (scanning.value) null else "Scan could not start. On Android 11 and older, turn Location on."
    }

    /** Pair first if needed; [onBonded] runs once the system pairing completes. */
    fun pair(address: String) {
        val bt = adapter ?: return
        if (!allowed()) return
        listen()
        bt.cancelDiscovery()
        scanning.value = false
        val device = bt.getRemoteDevice(address)
        if (device.bondState == BluetoothDevice.BOND_BONDED) onBonded(device)
        else { wanted = address; device.createBond() }
    }

    fun stop() {
        if (allowed()) adapter?.cancelDiscovery()
        scanning.value = false
        if (registered && wanted == null) { context.unregisterReceiver(receiver); registered = false }
    }
}
