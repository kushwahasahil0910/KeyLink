package com.keylink.app.ui.screens

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.keylink.app.Graph
import com.keylink.app.connection.ConnectionState
import com.keylink.app.settings.Mode
import com.keylink.app.ui.Screen
import com.keylink.app.ui.components.Panel
import com.keylink.app.ui.components.StatusLine
import com.keylink.app.ui.theme.Accent
import com.keylink.app.ui.theme.Accent2

@Composable
private fun rememberWifiConnected(): Boolean {
    val manager = LocalContext.current.getSystemService(ConnectivityManager::class.java)
    var connected by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val networks = mutableSetOf<Network>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { networks += network; connected = true }
            override fun onLost(network: Network) { networks -= network; connected = networks.isNotEmpty() }
        }
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        manager.registerNetworkCallback(request, callback)
        onDispose { manager.unregisterNetworkCallback(callback) }
    }
    return connected
}

@Composable
fun HomeScreen(graph: Graph, open: (Screen) -> Unit) {
    val state by graph.connection.state.collectAsStateWithLifecycle()
    val devices by graph.devices.devices.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val wifi = rememberWifiConnected()
    val bluetooth = graph.connection.bluetooth

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "KeyLink", fontSize = 32.sp, fontWeight = FontWeight.Bold,
            style = TextStyle(brush = Brush.linearGradient(listOf(Accent, Accent2))),
        )
        Panel {
            StatusLine(state)
            Text(
                "Bluetooth: " + when {
                    !bluetooth.supported -> "not available"
                    bluetooth.enabled -> "on"
                    else -> "off"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
            )
            Text(
                "Wi-Fi: " + if (wifi) "connected" else "not connected",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { open(Screen.CONNECT) }) { Text("Connect Device") }
                if (state is ConnectionState.Connected || state is ConnectionState.Connecting) {
                    OutlinedButton(onClick = graph.connection::disconnect) { Text("Disconnect") }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = { open(Screen.KEYBOARD) }, modifier = Modifier.weight(1f).height(72.dp)) { Text("Keyboard") }
            FilledTonalButton(onClick = { open(Screen.MOUSE) }, modifier = Modifier.weight(1f).height(72.dp)) { Text("Mouse") }
        }
        Panel {
            Text("Preferred connection", fontWeight = FontWeight.SemiBold)
            Row {
                Mode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.preferredMode == mode,
                        onClick = { graph.settings.update { it.copy(preferredMode = mode) } },
                        label = { Text(if (mode == Mode.WIFI) "Wi-Fi" else "Bluetooth") },
                    )
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
        Panel {
            Text("Recent devices", fontWeight = FontWeight.SemiBold)
            if (devices.isEmpty()) Text("Devices you connect to appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            devices.take(4).forEach { device ->
                Column(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable { graph.connection.connect(device) }.padding(12.dp),
                ) {
                    Text(device.name)
                    Text(
                        if (device.mode == Mode.WIFI) "Wi-Fi · ${device.address}" else "Bluetooth",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp,
                    )
                }
            }
        }
    }
}
