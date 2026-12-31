package com.keylink.receiver.ui

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.keylink.core.DEFAULT_PORT
import com.keylink.receiver.accessibility.RemoteInputService
import com.keylink.receiver.network.ReceiverHub
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hub = ReceiverHub.get(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF6C8CFF), background = Color(0xFF0B0D12), onBackground = Color(0xFFF5F7FF),
                    onSurfaceVariant = Color(0xFF9299AA), error = Color(0xFFFF647C),
                )
            ) { ReceiverScreen(hub) }
        }
    }

    @Composable
    private fun ReceiverScreen(hub: ReceiverHub) {
        val status by hub.status.collectAsStateWithLifecycle()
        var accessible by remember { mutableStateOf(false) }
        var paired by remember { mutableStateOf(hub.pairedNames) }
        val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

        LaunchedEffect(Unit) {
            if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            while (true) {
                accessible = RemoteInputService.instance != null
                paired = hub.pairedNames
                // Drop the code from the screen once it is used or expires.
                if (hub.status.value.pairingCode != null && hub.pairing.current() == null) hub.openPairing()
                delay(1000)
            }
        }

        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding()
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val text = MaterialTheme.colorScheme.onBackground
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            Text("KeyLink Receiver", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = text)
            Text(
                when {
                    !accessible -> "Step 1: turn on KeyLink Receiver in Accessibility settings"
                    status.peer != null -> "Controlled by ${status.peer}"
                    status.running -> "Waiting for a controller"
                    else -> "Receiver is off"
                },
                color = if (status.peer != null) Color(0xFF35D49A) else text,
            )
            status.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            if (!accessible) {
                Text(
                    "Android requires your permission before an app may tap, swipe or type for you. " +
                        "KeyLink uses it only for commands from phones you pair here. If the switch is greyed out, " +
                        "open App info for KeyLink Receiver, then allow restricted settings from the menu.",
                    color = muted,
                )
                Button(onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                    Text("Open Accessibility settings")
                }
            } else if (!status.running) {
                Button(onClick = { hub.enabled = true; RemoteInputService.instance?.startReceiver() }) { Text("Start receiving") }
            } else {
                Text("${hub.localAddresses().joinToString().ifEmpty { "No local network" }}   port $DEFAULT_PORT", color = muted)
                Button(onClick = hub::openPairing) { Text("Pair a controller") }
                status.pairingCode?.let { code ->
                    val qr = remember(code) { hub.pairingLink(code)?.let { qrBitmap(it.encode()) } }
                    qr?.let { Image(it.asImageBitmap(), contentDescription = "Pairing QR code", Modifier.size(260.dp)) }
                    Text("${code.take(4)} ${code.drop(4)}", fontSize = 30.sp, color = MaterialTheme.colorScheme.primary)
                    Text("Scan the QR or type this code in KeyLink. Single use, 5 minutes.", color = muted)
                }
                if (status.peer != null) OutlinedButton(onClick = { hub.disconnect() }) { Text("Disconnect") }
                OutlinedButton(onClick = { hub.enabled = false; RemoteInputService.instance?.stopReceiver() }) {
                    Text("Stop receiving")
                }
            }

            if (paired.isNotEmpty()) {
                Text("Paired: ${paired.joinToString()}", color = muted)
                OutlinedButton(onClick = { hub.forgetAll(); paired = emptyList() }) { Text("Forget all") }
            }
            Text(
                "Limits set by Android: apps cannot inject keys system-wide. Typing works in text fields, a drag " +
                    "happens when you let go, and some apps, lock screens and TV launchers ignore simulated input. " +
                    "For Android TV, Bluetooth mode in KeyLink usually works better and needs no receiver.",
                color = muted, fontSize = 12.sp,
            )
        }
    }

    private fun qrBitmap(content: String): Bitmap {
        val size = 600
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size) { i ->
            if (matrix[i % size, i / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }
}
