package com.keylink.app.connection

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.Build
import com.keylink.app.bluetooth.BluetoothHid
import com.keylink.app.data.DeviceStore
import com.keylink.app.data.SavedDevice
import com.keylink.app.settings.Mode
import com.keylink.app.settings.SettingsStore
import com.keylink.app.wifi.WifiClient
import com.keylink.core.Credential
import com.keylink.core.InputEvent
import com.keylink.core.InputSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val name: String) : ConnectionState
    data class Connected(val name: String, val mode: Mode, val platform: String) : ConnectionState
    data class Failed(val message: String) : ConnectionState
}

/**
 * Owns the active transport. All mutable state is confined to one serial dispatcher, so input
 * keeps its order and the UI thread never waits on Bluetooth or the network.
 */
class ConnectionManager(
    context: Context,
    private val devices: DeviceStore,
    private val settings: SettingsStore,
) : InputSink {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val mutableState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state = mutableState.asStateFlow()
    private val mutableNotices = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val notices = mutableNotices.asSharedFlow()

    private var wifi: WifiClient? = null
    private var target: SavedDevice? = null
    private var retry: Job? = null
    private var attempts = 0
    private var moveX = 0
    private var moveY = 0
    private var flush: Job? = null

    /** Bluetooth hosts repeat held keys themselves; Windows SendInput does not. */
    val hostRepeats get() = (state.value as? ConnectionState.Connected)?.mode == Mode.BLUETOOTH

    val bluetooth: BluetoothHid = BluetoothHid(context.applicationContext, object : BluetoothHid.Listener {
        override fun onConnecting(device: BluetoothDevice) {
            scope.launch { mutableState.value = ConnectionState.Connecting(nameOf(device)) }
        }

        override fun onConnected(device: BluetoothDevice) {
            scope.launch {
                wifi?.close(); wifi = null
                attempts = 0
                val saved = SavedDevice(Mode.BLUETOOTH, nameOf(device), device.address)
                target = saved
                devices.remember(saved)
                mutableState.value = ConnectionState.Connected(saved.name, Mode.BLUETOOTH, "bluetooth")
            }
        }

        override fun onDisconnected(device: BluetoothDevice) {
            scope.launch {
                if (target?.mode == Mode.BLUETOOTH && target?.address == device.address) {
                    lost("Bluetooth disconnected")
                }
            }
        }

        override fun onError(message: String) {
            scope.launch {
                if (wifi == null) mutableState.value = ConnectionState.Failed(message)
                else mutableNotices.tryEmit(message)
            }
        }
    })

    @SuppressLint("MissingPermission")
    private fun nameOf(device: BluetoothDevice): String =
        (if (bluetooth.hasPermission()) device.name else null) ?: device.address

    fun connect(device: SavedDevice) {
        scope.launch {
            drop()
            attempts = 0
            target = device
            open(device)
        }
    }

    /** First-time Wi-Fi pairing, from a QR code (fingerprint known) or a typed code. */
    fun pair(hosts: List<String>, port: Int, fingerprint: String?, code: String, name: String) {
        scope.launch {
            drop()
            target = null
            mutableState.value = ConnectionState.Connecting(name)
            openWifi(hosts, port, fingerprint, Credential.Code(code), name)
        }
    }

    private fun open(device: SavedDevice) {
        mutableState.value = ConnectionState.Connecting(device.name)
        if (device.mode == Mode.BLUETOOTH) {
            val remote = bluetooth.device(device.address)
            if (remote == null) mutableState.value = ConnectionState.Failed("Unknown Bluetooth device")
            else {
                bluetooth.connect(remote)
                retry = scope.launch {
                    delay(15_000)
                    if (mutableState.value is ConnectionState.Connecting) lost("The Bluetooth host did not answer")
                }
            }
        } else {
            openWifi(device.address.split(','), device.port, device.fingerprint, Credential.Token(device.token), device.name)
        }
    }

    private fun openWifi(hosts: List<String>, port: Int, fingerprint: String?, credential: Credential, name: String) {
        val host = hosts.firstOrNull() ?: return
        val listener = object : WifiClient.Listener {
            override fun onReady(client: WifiClient, serverName: String, platform: String, fingerprint: String, newToken: String?) {
                scope.launch {
                    if (wifi !== client) return@launch
                    attempts = 0
                    val token = newToken ?: (credential as? Credential.Token)?.token ?: return@launch
                    val saved = SavedDevice(
                        Mode.WIFI, serverName, (listOf(host) + hosts.drop(1)).joinToString(","), port, fingerprint, token,
                    )
                    target = saved
                    devices.remember(saved)
                    mutableState.value = ConnectionState.Connected(serverName, Mode.WIFI, platform)
                }
            }

            override fun onNotice(client: WifiClient, message: String) {
                mutableNotices.tryEmit(message)
            }

            override fun onClosed(client: WifiClient, code: String, message: String) {
                scope.launch {
                    if (wifi !== client) return@launch
                    wifi = null
                    val wasConnected = mutableState.value is ConnectionState.Connected
                    when {
                        // A QR code can list several adapters; try the next one.
                        code == "network" && !wasConnected && hosts.size > 1 ->
                            openWifi(hosts.drop(1), port, fingerprint, credential, name)
                        code == "network" && target != null -> lost(message)
                        else -> {
                            target = null
                            mutableState.value = ConnectionState.Failed(message)
                        }
                    }
                }
            }
        }
        wifi = WifiClient(scope, host, port, fingerprint, credential, Build.MODEL, listener).also { it.open() }
    }

    private fun lost(message: String) {
        retry?.cancel()
        val device = target
        if (device == null || !settings.settings.value.autoReconnect || attempts >= MAX_ATTEMPTS) {
            mutableState.value = ConnectionState.Failed(message)
            return
        }
        val wait = 1000L shl attempts.coerceAtMost(3)
        attempts++
        mutableState.value = ConnectionState.Connecting("${device.name} (retry $attempts of $MAX_ATTEMPTS)")
        retry = scope.launch {
            delay(wait)
            open(device)
        }
    }

    private fun drop() {
        retry?.cancel()
        flush?.cancel(); flush = null; moveX = 0; moveY = 0
        wifi?.close(); wifi = null
        bluetooth.disconnect()
    }

    fun disconnect() {
        scope.launch {
            target = null
            drop()
            mutableState.value = ConnectionState.Disconnected
        }
    }

    /** Android unregisters the HID app in the background; restore it when the app returns. */
    fun resume() {
        scope.launch {
            val device = target
            if (device?.mode == Mode.BLUETOOTH && bluetooth.hasPermission() &&
                mutableState.value !is ConnectionState.Connected
            ) {
                retry?.cancel()
                attempts = 0
                open(device)
            }
        }
    }

    fun autoConnect() {
        val saved = devices.devices.value
        val device = saved.firstOrNull { it.mode == settings.settings.value.preferredMode } ?: saved.firstOrNull() ?: return
        if (!settings.settings.value.autoReconnect || state.value != ConnectionState.Disconnected) return
        if (device.mode == Mode.BLUETOOTH && (!bluetooth.hasPermission() || !bluetooth.enabled)) return
        connect(device)
    }

    override fun send(event: InputEvent) {
        scope.launch {
            if (event is InputEvent.MouseMove) {
                // Merge touch samples into at most one packet every 8 ms.
                moveX += event.dx
                moveY += event.dy
                if (flush == null) flush = scope.launch {
                    delay(8)
                    flush = null
                    flushMove()
                }
            } else {
                flush?.cancel(); flush = null
                flushMove()
                transmit(event)
            }
        }
    }

    private fun flushMove() {
        if (moveX == 0 && moveY == 0) return
        val x = moveX.coerceIn(-2000, 2000)
        val y = moveY.coerceIn(-2000, 2000)
        moveX = 0; moveY = 0
        transmit(InputEvent.MouseMove(x, y))
    }

    private fun transmit(event: InputEvent) {
        val connected = mutableState.value as? ConnectionState.Connected ?: return
        if (connected.mode == Mode.BLUETOOTH) bluetooth.send(event) else wifi?.send(event)
    }

    private companion object { const val MAX_ATTEMPTS = 6 }
}
