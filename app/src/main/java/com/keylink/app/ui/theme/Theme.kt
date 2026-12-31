package com.keylink.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val Accent = Color(0xFF6C8CFF)
val Accent2 = Color(0xFF9B7BFF)
val Success = Color(0xFF35D49A)
val Danger = Color(0xFFFF647C)

private val Dark = darkColorScheme(
    primary = Accent, onPrimary = Color(0xFF0B0D12), secondary = Accent2,
    primaryContainer = Color(0xFF27305A), onPrimaryContainer = Color(0xFFF5F7FF),
    secondaryContainer = Color(0xFF27305A), onSecondaryContainer = Color(0xFFF5F7FF),
    background = Color(0xFF0B0D12), onBackground = Color(0xFFF5F7FF),
    surface = Color(0xFF0B0D12), onSurface = Color(0xFFF5F7FF),
    surfaceVariant = Color(0xFF141821), onSurfaceVariant = Color(0xFF9299AA),
    surfaceContainer = Color(0xFF141821), surfaceContainerHigh = Color(0xFF1B202B),
    surfaceContainerHighest = Color(0xFF232937), outline = Color(0xFF2C3342), error = Danger,
)

private val Light = lightColorScheme(
    primary = Color(0xFF3F5FD6), secondary = Color(0xFF6E4FD0),
    primaryContainer = Color(0xFFDCE3FF), onPrimaryContainer = Color(0xFF12214F),
    secondaryContainer = Color(0xFFDCE3FF), onSecondaryContainer = Color(0xFF12214F),
    background = Color(0xFFF5F6FA), surface = Color(0xFFF5F6FA),
    surfaceVariant = Color(0xFFFFFFFF), onSurfaceVariant = Color(0xFF5B6273),
    surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHighest = Color(0xFFE7E9F2),
    error = Color(0xFFC02C46),
)

@Composable
fun KeyLinkTheme(dark: Boolean, content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (dark) Dark else Light,
    shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp)),
    content = content,
)
