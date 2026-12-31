package com.keylink.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AssistChip
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.keylink.app.Graph
import com.keylink.app.settings.SHORTCUT_NAMES
import com.keylink.app.ui.Screen
import com.keylink.app.ui.components.HoldButton
import com.keylink.app.ui.components.StatusLine
import com.keylink.app.ui.components.rememberFeedback
import com.keylink.core.KeyboardController
import com.keylink.core.Keys
import com.keylink.core.Latch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class Cap(
    val label: String,
    val key: Int,
    val width: Float = 1f,
    val fnLabel: String? = null,
    val fnKey: Int = key,
)

private val FN = Cap("Fn", -1)

private fun letters(s: String) = s.map { Cap(it.toString(), Keys.letter(it)) }

private val functionRow = listOf(Cap("Esc", Keys.ESC)) + (1..12).map { Cap("F$it", Keys.function(it)) }

private val mainRows: List<List<Cap>> = listOf(
    listOf(Cap("`", Keys.GRAVE)) +
        "1234567890".mapIndexed { i, c -> Cap(c.toString(), Keys.digit(c), fnLabel = "F${i + 1}", fnKey = Keys.function(i + 1)) } +
        listOf(
            Cap("-", Keys.MINUS, fnLabel = "F11", fnKey = Keys.function(11)),
            Cap("=", Keys.EQUAL, fnLabel = "F12", fnKey = Keys.function(12)),
            Cap("⌫", Keys.BACKSPACE, 1.8f, "Del", Keys.DELETE),
        ),
    listOf(Cap("Tab", Keys.TAB, 1.5f)) + letters("QWERTYUIOP") +
        listOf(Cap("[", Keys.LBRACKET), Cap("]", Keys.RBRACKET), Cap("\\", Keys.BACKSLASH, 1.3f)),
    listOf(Cap("Caps", Keys.CAPS, 1.8f)) + letters("ASDFGHJKL") +
        listOf(Cap(";", Keys.SEMICOLON), Cap("'", Keys.QUOTE), Cap("Enter", Keys.ENTER, 2f)),
    listOf(Cap("Shift", Keys.SHIFT, 2.3f)) + letters("ZXCVBNM") +
        listOf(Cap(",", Keys.COMMA), Cap(".", Keys.PERIOD), Cap("/", Keys.SLASH), Cap("Shift", Keys.RSHIFT, 2.3f)),
    listOf(
        Cap("Ctrl", Keys.CTRL, 1.4f), FN, Cap("Win", Keys.WIN, 1.2f), Cap("Alt", Keys.ALT, 1.2f),
        Cap("Space", Keys.SPACE, 5f), Cap("Alt", Keys.RALT), Cap("Menu", Keys.MENU), Cap("Ctrl", Keys.RCTRL, 1.4f),
        Cap("←", Keys.LEFT, fnLabel = "Home", fnKey = Keys.HOME),
        Cap("↑", Keys.UP, fnLabel = "PgUp", fnKey = Keys.PAGE_UP),
        Cap("↓", Keys.DOWN, fnLabel = "PgDn", fnKey = Keys.PAGE_DOWN),
        Cap("→", Keys.RIGHT, fnLabel = "End", fnKey = Keys.END),
    ),
)

private val navigationRow = listOf(
    Cap("Insert", Keys.INSERT), Cap("Delete", Keys.DELETE), Cap("Home", Keys.HOME),
    Cap("End", Keys.END), Cap("PgUp", Keys.PAGE_UP), Cap("PgDn", Keys.PAGE_DOWN),
)

private val shortcutKeys = listOf(
    listOf(Keys.CTRL, Keys.C), listOf(Keys.CTRL, Keys.V), listOf(Keys.CTRL, Keys.X), listOf(Keys.CTRL, Keys.Z),
    listOf(Keys.CTRL, Keys.A), listOf(Keys.ALT, Keys.TAB), listOf(Keys.CTRL, Keys.SHIFT, Keys.ESC),
)

@Composable
fun KeyboardScreen(graph: Graph, open: (Screen) -> Unit) {
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val state by graph.connection.state.collectAsStateWithLifecycle()
    val feedback = rememberFeedback(settings)
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var fn by remember { mutableStateOf(false) }
    val controller = remember { KeyboardController(graph.connection) }
    // The key actually sent for each finger, so releasing is right even if Fn changed meanwhile.
    val sent = remember { mutableStateMapOf<String, Int>() }
    val repeats = remember { HashMap<String, Job>() }

    DisposableEffect(Unit) {
        controller.onChange = { version++ }
        onDispose { repeats.values.forEach(Job::cancel); controller.releaseAll() }
    }

    @Composable
    fun RowScope.KeyCap(cap: Cap, id: String) {
        val modifierKey = cap.key >= 0 && Keys.isModifier(cap.key)
        version // recompose when latches change
        val active = if (cap === FN) fn else modifierKey && controller.isActive(cap.key)
        val label = when {
            fn && cap.fnLabel != null -> cap.fnLabel
            modifierKey && controller.latch(cap.key) == Latch.LOCKED -> "${cap.label} •"
            else -> cap.label
        }
        HoldButton(
            label, Modifier.weight(cap.width).fillMaxHeight(), active, fontSize = 12.sp,
            onPress = {
                feedback()
                when {
                    cap === FN -> fn = !fn
                    modifierKey -> controller.modifierDown(cap.key)
                    else -> {
                        val key = if (fn) cap.fnKey else cap.key
                        sent[id] = key
                        controller.keyDown(key)
                        if (!graph.connection.hostRepeats && key != Keys.CAPS) repeats[id] = scope.launch {
                            delay(450)
                            while (true) { controller.repeat(key); delay(45) }
                        }
                        Unit
                    }
                }
            },
            onRelease = {
                if (modifierKey) controller.modifierUp(cap.key)
                else if (cap !== FN) {
                    repeats.remove(id)?.cancel()
                    sent.remove(id)?.let(controller::keyUp)
                }
            },
        )
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { open(Screen.HOME) }) { Text("‹ Home") }
            StatusLine(state, Modifier.weight(1f))
            TextButton(onClick = { open(Screen.MOUSE) }) { Text("Mouse") }
        }
        if (settings.shortcuts.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SHORTCUT_NAMES.forEachIndexed { i, name ->
                    if (name in settings.shortcuts) AssistChip(
                        onClick = { feedback(); controller.combo(shortcutKeys[i]) },
                        label = { Text(name) },
                    )
                }
            }
        }
        val rows = buildList {
            if (settings.functionRow) add(functionRow)
            if (settings.navigationKeys) add(navigationRow)
            addAll(mainRows)
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val natural = maxHeight / rows.size
            val rowHeight = natural * settings.keyHeight
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = settings.keyHeight > 1f),
                verticalArrangement = Arrangement.Bottom,
            ) {
                rows.forEachIndexed { r, row ->
                    Row(Modifier.fillMaxWidth().height(rowHeight)) {
                        row.forEachIndexed { c, cap -> KeyCap(cap, "$r:$c:${cap.label}") }
                    }
                }
            }
        }
    }
}
