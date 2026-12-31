package com.keylink.app.ui.screens

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.keylink.app.Graph
import com.keylink.app.ui.components.HoldButton
import com.keylink.app.ui.components.StatusLine
import com.keylink.app.ui.components.rememberFeedback
import com.keylink.core.Accumulator
import com.keylink.core.Buttons
import com.keylink.core.Finger
import com.keylink.core.Gesture
import com.keylink.core.GestureEngine
import com.keylink.core.InputEvent
import com.keylink.core.click
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

@Composable
fun TouchpadScreen(graph: Graph) {
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val state by graph.connection.state.collectAsStateWithLifecycle()
    val current by rememberUpdatedState(settings)
    val feedback by rememberUpdatedState(rememberFeedback(settings))
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val engine = remember { GestureEngine() }
    val movement = remember { Accumulator() }
    val wheel = remember { Accumulator() }
    val link = graph.connection

    fun perform(gestures: List<Gesture>) = gestures.forEach { g ->
        when (g) {
            is Gesture.Move -> {
                // Gentle acceleration: fast swipes travel further.
                val gain = current.mouseSensitivity * (1.4f + (hypot(g.dx, g.dy) / 12f).coerceAtMost(1.6f))
                movement.add(g.dx * gain, g.dy * gain)
                movement.drain()?.let { (x, y) -> link.send(InputEvent.MouseMove(x, y)) }
            }
            is Gesture.Scroll -> {
                val direction = if (current.naturalScroll) 1f else -1f
                val step = current.scrollSensitivity * direction / 24f
                wheel.add(-g.dx * step, g.dy * step)
                wheel.drain()?.let { (h, v) -> link.send(InputEvent.Scroll(v.coerceIn(-50, 50), h.coerceIn(-50, 50))) }
            }
            is Gesture.Click -> { feedback(); link.click(g.button) }
            Gesture.DragStart -> link.send(InputEvent.ButtonDown(Buttons.LEFT))
            Gesture.DragEnd -> link.send(InputEvent.ButtonUp(Buttons.LEFT))
            Gesture.LongPress ->
                if (current.haptics) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    DisposableEffect(Unit) { onDispose { engine.cancel(); link.send(InputEvent.ReleaseAll) } }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusLine(state)
        Box(
            Modifier.weight(1f).fillMaxWidth().clip(MaterialTheme.shapes.large)
                .background(
                    Brush.verticalGradient(
                        listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceContainerHighest)
                    )
                )
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                .pointerInput(Unit) {
                    var timer: Job? = null
                    var down = 0
                    try {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val fingers = event.changes.filter { it.pressed }
                                    .map { Finger(it.id.value, it.position.x / density, it.position.y / density) }
                                event.changes.forEach { it.consume() }
                                if (down == 0 && fingers.size == 1) timer = scope.launch {
                                    delay(engine.longPressMs + 10)
                                    perform(engine.tick(SystemClock.uptimeMillis()))
                                }
                                if (fingers.size != 1) timer?.cancel()
                                down = fingers.size
                                perform(engine.frame(event.changes.first().uptimeMillis, fingers))
                            }
                        }
                    } finally {
                        timer?.cancel()
                        perform(engine.cancel())
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Tap: click · Hold: right click · Hold and move: drag\nTwo fingers: scroll, tap for right click\nThree-finger tap: middle click",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, textAlign = TextAlign.Center,
            )
        }
        Row(Modifier.fillMaxWidth().height(64.dp)) {
            listOf("Left" to Buttons.LEFT, "Middle" to Buttons.MIDDLE, "Right" to Buttons.RIGHT).forEach { (name, button) ->
                HoldButton(
                    name, Modifier.weight(if (button == Buttons.MIDDLE) 0.6f else 1f).fillMaxHeight(),
                    onPress = { feedback(); link.send(InputEvent.ButtonDown(button)) },
                    onRelease = { link.send(InputEvent.ButtonUp(button)) },
                )
            }
        }
        Row(Modifier.fillMaxWidth().height(48.dp)) {
            HoldButton(
                "Double click", Modifier.weight(1f).fillMaxHeight(),
                onPress = { feedback(); link.click(Buttons.LEFT); link.click(Buttons.LEFT) }, onRelease = {},
            )
        }
        Text("Cursor speed", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            settings.mouseSensitivity, { v -> graph.settings.update { it.copy(mouseSensitivity = v) } },
            valueRange = 0.3f..3f,
        )
    }
}
