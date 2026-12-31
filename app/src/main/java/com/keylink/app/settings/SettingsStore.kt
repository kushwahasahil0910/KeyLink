package com.keylink.app.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Mode { BLUETOOTH, WIFI }

val SHORTCUT_NAMES = listOf("Ctrl+C", "Ctrl+V", "Ctrl+X", "Ctrl+Z", "Ctrl+A", "Alt+Tab", "Ctrl+Shift+Esc")

data class Settings(
    val dark: Boolean = true,
    val haptics: Boolean = true,
    val keySound: Boolean = false,
    val mouseSensitivity: Float = 1f,
    val scrollSensitivity: Float = 1f,
    val naturalScroll: Boolean = true,
    val autoReconnect: Boolean = true,
    val preferredMode: Mode = Mode.WIFI,
    val functionRow: Boolean = true,
    val navigationKeys: Boolean = true,
    val keyHeight: Float = 1f,
    val shortcuts: Set<String> = SHORTCUT_NAMES.toSet(),
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val settings = state.asStateFlow()

    private fun load(): Settings {
        val d = Settings()
        return Settings(
            dark = prefs.getBoolean("dark", d.dark),
            haptics = prefs.getBoolean("haptics", d.haptics),
            keySound = prefs.getBoolean("keySound", d.keySound),
            mouseSensitivity = prefs.getFloat("mouse", d.mouseSensitivity),
            scrollSensitivity = prefs.getFloat("scroll", d.scrollSensitivity),
            naturalScroll = prefs.getBoolean("natural", d.naturalScroll),
            autoReconnect = prefs.getBoolean("reconnect", d.autoReconnect),
            preferredMode = Mode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: d.preferredMode,
            functionRow = prefs.getBoolean("fnRow", d.functionRow),
            navigationKeys = prefs.getBoolean("navKeys", d.navigationKeys),
            keyHeight = prefs.getFloat("keyHeight", d.keyHeight),
            shortcuts = prefs.getStringSet("shortcuts", null)?.toSet() ?: d.shortcuts,
        )
    }

    fun update(change: (Settings) -> Settings) {
        val s = change(state.value)
        state.value = s
        prefs.edit()
            .putBoolean("dark", s.dark).putBoolean("haptics", s.haptics).putBoolean("keySound", s.keySound)
            .putFloat("mouse", s.mouseSensitivity).putFloat("scroll", s.scrollSensitivity)
            .putBoolean("natural", s.naturalScroll).putBoolean("reconnect", s.autoReconnect)
            .putString("mode", s.preferredMode.name).putBoolean("fnRow", s.functionRow)
            .putBoolean("navKeys", s.navigationKeys).putFloat("keyHeight", s.keyHeight)
            .putStringSet("shortcuts", s.shortcuts)
            .apply()
    }
}
