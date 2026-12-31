package com.keylink.app.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.keylink.app.Graph
import com.keylink.app.R
import com.keylink.app.ui.screens.ConnectScreen
import com.keylink.app.ui.screens.HomeScreen
import com.keylink.app.ui.screens.KeyboardScreen
import com.keylink.app.ui.screens.SettingsScreen
import com.keylink.app.ui.screens.SplashScreen
import com.keylink.app.ui.screens.TouchpadScreen
import com.keylink.app.ui.theme.KeyLinkTheme

enum class Screen(val title: String, val icon: Int) {
    HOME("Home", R.drawable.ic_home),
    KEYBOARD("Keyboard", R.drawable.ic_keyboard),
    MOUSE("Mouse", R.drawable.ic_mouse),
    SETTINGS("Settings", R.drawable.ic_settings),
    CONNECT("Connect", 0),
}

@Composable
fun KeyLinkRoot(graph: Graph) {
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    var splash by rememberSaveable { mutableStateOf(true) }
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    val snackbar = remember { SnackbarHostState() }
    val activity = LocalContext.current as Activity

    LaunchedEffect(Unit) { graph.connection.notices.collect { snackbar.showSnackbar(it) } }
    DisposableEffect(screen) {
        activity.requestedOrientation =
            if (screen == Screen.KEYBOARD) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose { }
    }

    KeyLinkTheme(settings.dark) {
        if (splash) {
            SplashScreen { splash = false }
            return@KeyLinkTheme
        }
        BackHandler(screen != Screen.HOME) { screen = Screen.HOME }
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (screen != Screen.KEYBOARD) NavigationBar {
                    Screen.entries.filter { it != Screen.CONNECT }.forEach {
                        NavigationBarItem(
                            selected = screen == it,
                            onClick = { screen = it },
                            icon = { Icon(painterResource(it.icon), contentDescription = it.title) },
                            label = { Text(it.title) },
                        )
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                Crossfade(screen, label = "screen") {
                    when (it) {
                        Screen.HOME -> HomeScreen(graph) { next -> screen = next }
                        Screen.CONNECT -> ConnectScreen(graph) { screen = Screen.HOME }
                        Screen.KEYBOARD -> KeyboardScreen(graph) { next -> screen = next }
                        Screen.MOUSE -> TouchpadScreen(graph)
                        Screen.SETTINGS -> SettingsScreen(graph)
                    }
                }
            }
        }
    }
}
