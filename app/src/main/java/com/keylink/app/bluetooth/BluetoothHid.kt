package com.keylink.app.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.keylink.core.HidDescriptor
import com.keylink.core.HidState
import com.keylink.core.InputEvent
import java.util.concurrent.Executors

/** Every call is guarded by [hasPermission]. */
@SuppressLint("MissingPermission")
class BluetoothHid(private val context: Context, private val listener: Listener) {
    interface Listener {
        fun onConnecting(device: BluetoothDevice)
        fun onConnected(device: BluetoothDevice)
        fun onDisconnected(device: BluetoothDevice)
        fun onError(message: String)
    }

    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val executor = Executors.newSingleThreadExecutor()
    private val state = HidState()
    private var proxy: BluetoothHidDevice? = null
    private var requested = false
    @Volatile private var registered = false
    @Volatile private var host: BluetoothDevice? = null
    @Volatile private var pending: BluetoothDevice? = null

    val supported get() = adapter != null
    val enabled get() = adapter?.isEnabled == true

    fun hasPermission() = Build.VERSION.SDK_INT < 31 ||
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun bondedDevices(): List<BluetoothDevice> =
        if (hasPermission()) adapter?.bondedDevices?.toList().orEmpty() else emptyList()

    fun device(address: String): BluetoothDevice? = try {
        adapter?.getRemoteDevice(address)
    } catch (e: IllegalArgumentException) {
        null
    }

    /** Register the HID keyboard and mouse. Android drops this when the app leaves the foreground. */
    fun register(): Boolean {
        val bt = adapter ?: return fail("This phone has no Bluetooth")
        if (!hasPermission()) return fail("Allow the Nearby devices permission to use Bluetooth")
        if (!bt.isEnabled) return fail("Turn Bluetooth on")
        val current = proxy
        if (current != null) {
            if (!registered) registerApp(current)
            return true
        }
        if (requested) return true
        requested = bt.getProfileProxy(context, serviceListener, BluetoothProfile.HID_DEVICE)
        return requested || fail(UNSUPPORTED)
    }

    private fun fail(message: String): Boolean {
        listener.onError(message)
        return false
    }

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, service: BluetoothProfile) {
            val hid = service as? BluetoothHidDevice ?: return
            proxy = hid
            registerApp(hid)
        }

        override fun onServiceDisconnected(profile: Int) {
            proxy = null; registered = false; requested = false
            host?.let(listener::onDisconnected)
            host = null
        }
    }

    private fun registerApp(hid: BluetoothHidDevice) {
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "KeyLink", "KeyLink keyboard and mouse", "KeyLink",
            BluetoothHidDevice.SUBCLASS1_COMBO, HidDescriptor.bytes,
        )
        if (!hid.registerApp(sdp, null, null, executor, callback)) {
            fail("$UNSUPPORTED Another HID app may also be holding the Bluetooth keyboard role.")
        }
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, isRegistered: Boolean) {
            registered = isRegistered
            if (isRegistered) pending?.let { connect(it) }
            else host?.let { host = null; listener.onDisconnected(it) }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTING -> listener.onConnecting(device)
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device; pending = null
                    listener.onConnected(device)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (host?.address == device.address) host = null
                    listener.onDisconnected(device)
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val hid = proxy ?: return
            if (type == BluetoothHidDevice.REPORT_TYPE_INPUT && id.toInt() == HidDescriptor.KEYBOARD_ID) {
                hid.replyReport(device, type, id, state.keyboardReport().data)
            } else {
                hid.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ)
            }
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            proxy?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS) // keyboard LEDs
        }
    }

    fun connect(device: BluetoothDevice) {
        pending = device
        if (!register()) return
        val hid = proxy
        if (hid == null || !registered) return // continues in onAppStatusChanged
        listener.onConnecting(device)
        if (!hid.connect(device)) {
            pending = null
            fail("Could not start the connection. Unpair on both devices and pair again with KeyLink open.")
        }
    }

    fun send(event: InputEvent): Boolean {
        val reports = state.reports(event)
        val hid = proxy ?: return false
        val target = host ?: return false
        return reports.all { hid.sendReport(target, it.id, it.data) }
    }

    fun disconnect() {
        pending = null
        val target = host ?: return
        send(InputEvent.ReleaseAll)
        proxy?.disconnect(target)
        host = null
    }

    private companion object {
        const val UNSUPPORTED =
            "This phone does not offer the Bluetooth HID Device profile (some manufacturers disable it). Use Wi-Fi instead."
    }
}
