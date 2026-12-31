package com.keylink.app.ui.screens

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.keylink.app.Graph
import com.keylink.app.connection.ConnectionState
import com.keylink.app.data.SavedDevice
import com.keylink.app.settings.Mode
import com.keylink.app.ui.components.Panel
import com.keylink.app.ui.components.StatusLine
import com.keylink.core.Crypto
import com.keylink.core.DEFAULT_PORT
import com.keylink.core.PairingLink

private val bluetoothPermissions = if (Build.VERSION.SDK_INT >= 31) {
    arrayOf(
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.BLUETOOTH_ADVERTISE,
    )
} else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

@Composable
fun ConnectScreen(graph: Graph, done: () -> Unit) {
    val state by graph.connection.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(graph.settings.settings.value.preferredMode) }

    // Leave once a connection started from this screen succeeds.
    val wasConnected = remember { graph.connection.state.value is ConnectionState.Connected }
    LaunchedEffect(state) { if (!wasConnected && state is ConnectionState.Connected) done() }

    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab.ordinal) {
            Mode.entries.forEach {
                Tab(selected = tab == it, onClick = { tab = it }, text = { Text(if (it == Mode.WIFI) "Wi-Fi" else "Bluetooth") })
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusLine(state)
            if (tab == Mode.WIFI) WifiTab(graph) else BluetoothTab(graph)
        }
    }
}

@Composable
private fun WifiTab(graph: Graph) {
    val receivers by graph.discovery.receivers.collectAsStateWithLifecycle()
    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf(DEFAULT_PORT.toString()) }
    var code by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        graph.discovery.start()
        onDispose { graph.discovery.stop() }
    }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        val text = result.contents ?: return@rememberLauncherForActivityResult
        val link = PairingLink.parse(text)
        if (link == null) problem = "That is not a KeyLink pairing code"
        else {
            problem = null
            graph.connection.pair(link.hosts, link.port, link.fingerprint, link.code, link.name)
        }
    }

    Button(
        onClick = {
            scan.launch(
                ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    .setPrompt("Scan the code shown by KeyLink Receiver").setBeepEnabled(false).setOrientationLocked(false)
            )
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Scan pairing QR code") }

    Panel {
        Text("Receivers on this network", fontWeight = FontWeight.SemiBold)
        if (receivers.isEmpty()) Text("Searching…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        receivers.forEach { found ->
            Column(
                Modifier.fillMaxWidth().clickable {
                    host = found.host
                    port = found.port.toString()
                    problem = "Enter the code shown on ${found.service}, then tap Pair"
                }.padding(vertical = 8.dp),
            ) {
                Text(found.service)
                Text("${found.host}:${found.port}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
        }
    }
    Panel {
        Text("Pair by address", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            host, { host = it.trim() }, label = { Text("IP address") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        OutlinedTextField(
            port, { port = it.filter(Char::isDigit).take(5) }, label = { Text("Port") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        OutlinedTextField(
            code, { code = it.uppercase().take(9) }, label = { Text("8-character pairing code") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = {
            val number = port.toIntOrNull()
            problem = when {
                !PairingLink.isLocalAddress(host) -> "Enter a local IP address such as 192.168.1.20"
                number == null || number !in 1..65535 -> "Enter a valid port"
                Crypto.normalizeCode(code).length != 8 -> "Enter the 8-character code"
                else -> {
                    graph.connection.pair(listOf(host), number, null, Crypto.normalizeCode(code), host)
                    null
                }
            }
        }) { Text("Pair") }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp) }
    }
}

@Composable
private fun BluetoothTab(graph: Graph) {
    val found by graph.scanner.devices.collectAsStateWithLifecycle()
    val scanning by graph.scanner.isScanning.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<String?>(null) }
    var granted by remember { mutableStateOf(0) }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        granted++
        message = if (result.values.all { it }) null
        else "Permission denied. Allow it in Android Settings > Apps > KeyLink > Permissions."
        if (result.values.all { it }) graph.connection.bluetooth.register()
    }
    val visible = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    LaunchedEffect(Unit) { permissions.launch(bluetoothPermissions) }
    DisposableEffect(Unit) { onDispose { graph.scanner.stop() } }

    Text(
        "To pair a new computer or TV: keep this screen open, tap Make discoverable, then add a Bluetooth " +
            "device on that host and choose this phone. If it was paired before KeyLink was installed, remove it on both sides first.",
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            graph.connection.bluetooth.register()
            runCatching {
                visible.launch(
                    Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                        .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
                )
            }.onFailure { message = "Turn Bluetooth on and allow the Nearby devices permission" }
        }) { Text("Make discoverable") }
        OutlinedButton(onClick = { message = graph.scanner.start() }, enabled = !scanning) {
            Text(if (scanning) "Scanning…" else "Scan")
        }
    }
    message?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }

    val bonded = remember(granted, found) { graph.connection.bluetooth.bondedDevices() }
    Panel {
        Text("Paired devices", fontWeight = FontWeight.SemiBold)
        if (bonded.isEmpty()) Text("None yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
        bonded.forEach { device ->
            val name = runCatching { device.name }.getOrNull() ?: device.address
            Text(
                name,
                Modifier.fillMaxWidth().clickable {
                    graph.connection.connect(SavedDevice(Mode.BLUETOOTH, name, device.address))
                }.padding(vertical = 10.dp),
            )
        }
    }
    Panel {
        Text("Nearby", fontWeight = FontWeight.SemiBold)
        found.filter { !it.bonded }.forEach { device ->
            Text(device.name, Modifier.fillMaxWidth().clickable { graph.scanner.pair(device.address) }.padding(vertical = 10.dp))
        }
    }
}
