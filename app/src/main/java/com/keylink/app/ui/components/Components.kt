package com.keylink.app.ui.components

import android.media.AudioManager
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keylink.app.connection.ConnectionState
import com.keylink.app.settings.Settings
import com.keylink.app.ui.theme.Success

@Composable
fun rememberFeedback(settings: Settings): () -> Unit {
    val view = LocalView.current
    val audio = LocalContext.current.getSystemService(AudioManager::class.java)
    return {
        if (settings.haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (settings.keySound) audio.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, -1f)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Card(
    modifier = modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }

@Composable
fun StatusLine(state: ConnectionState, modifier: Modifier = Modifier) {
    val (color, text) = when (state) {
        is ConnectionState.Connected -> Success to "Connected to ${state.name}"
        is ConnectionState.Connecting -> MaterialTheme.colorScheme.primary to "Connecting to ${state.name}…"
        is ConnectionState.Failed -> MaterialTheme.colorScheme.error to state.message
        ConnectionState.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant to "Not connected. Input is not being sent."
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(text, color = color, fontSize = 13.sp)
    }
}

/** A button that reports finger down and finger up separately. */
@Composable
fun HoldButton(
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    fontSize: TextUnit = 13.sp,
    onPress: () -> Unit,
    onRelease: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val press by rememberUpdatedState(onPress)
    val release by rememberUpdatedState(onRelease)
    val colors = MaterialTheme.colorScheme
    val background: Color = when {
        active -> colors.primary
        pressed -> colors.primaryContainer
        else -> colors.surfaceContainerHighest
    }
    Box(
        modifier
            .padding(2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    press()
                    try {
                        do {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            change?.consume()
                        } while (change != null && change.pressed)
                    } finally {
                        pressed = false
                        release()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, fontSize = fontSize, fontWeight = FontWeight.Medium, maxLines = 1, textAlign = TextAlign.Center,
            color = if (active) colors.onPrimary else colors.onSurface,
        )
    }
}
