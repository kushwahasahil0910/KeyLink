package com.keylink.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.keylink.app.BuildConfig
import com.keylink.app.Graph
import com.keylink.app.settings.Mode
import com.keylink.app.settings.SHORTCUT_NAMES
import com.keylink.app.ui.components.Panel

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, change)
    }
}

@Composable
private fun Level(label: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    Text("$label: ${"%.1f".format(value)}×")
    Slider(value, change, valueRange = range)
}

@Composable
fun SettingsScreen(graph: Graph) {
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val devices by graph.devices.devices.collectAsStateWithLifecycle()
    val store = graph.settings

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Panel {
            Toggle("Dark theme", s.dark) { v -> store.update { it.copy(dark = v) } }
            Toggle("Haptic feedback", s.haptics) { v -> store.update { it.copy(haptics = v) } }
            Toggle("Keyboard sound", s.keySound) { v -> store.update { it.copy(keySound = v) } }
        }
        Panel {
            Level("Mouse sensitivity", s.mouseSensitivity, 0.3f..3f) { v -> store.update { it.copy(mouseSensitivity = v) } }
            Level("Scroll sensitivity", s.scrollSensitivity, 0.3f..3f) { v -> store.update { it.copy(scrollSensitivity = v) } }
            Toggle("Natural scrolling", s.naturalScroll) { v -> store.update { it.copy(naturalScroll = v) } }
        }
        Panel {
            Text("Keyboard layout", fontWeight = FontWeight.SemiBold)
            Toggle("Function key row", s.functionRow) { v -> store.update { it.copy(functionRow = v) } }
            Toggle("Navigation key row", s.navigationKeys) { v -> store.update { it.copy(navigationKeys = v) } }
            Level("Key height", s.keyHeight, 0.7f..1.5f) { v -> store.update { it.copy(keyHeight = v) } }
            Text("Shortcut buttons", color = MaterialTheme.colorScheme.onSurfaceVariant)
            SHORTCUT_NAMES.forEach { name ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(name in s.shortcuts, { on ->
                        store.update { it.copy(shortcuts = if (on) it.shortcuts + name else it.shortcuts - name) }
                    })
                    Text(name)
                }
            }
        }
        Panel {
            Toggle("Auto reconnect", s.autoReconnect) { v -> store.update { it.copy(autoReconnect = v) } }
            Text("Preferred connection")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Mode.entries.forEach { mode ->
                    FilterChip(
                        s.preferredMode == mode, { store.update { it.copy(preferredMode = mode) } },
                        label = { Text(if (mode == Mode.WIFI) "Wi-Fi" else "Bluetooth") },
                    )
                }
            }
        }
        Panel {
            Text("Saved devices", fontWeight = FontWeight.SemiBold)
            if (devices.isEmpty()) Text("None", color = MaterialTheme.colorScheme.onSurfaceVariant)
            devices.forEach { device ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(device.name, Modifier.weight(1f))
                    TextButton(onClick = { graph.connection.disconnect(); graph.devices.forget(device.id) }) { Text("Forget") }
                }
            }
        }
        Panel {
            Text("About KeyLink", fontWeight = FontWeight.SemiBold)
            Text("Your phone as a keyboard and mouse over Bluetooth or your local network. No accounts, no analytics, no cloud.")
            Text("Version ${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
