package com.keylink.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keylink.app.ui.theme.Accent
import com.keylink.app.ui.theme.Accent2
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(done: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        delay(250)
        done()
    }
    val line = MaterialTheme.colorScheme.onBackground
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Two links slide together and join.
        Canvas(Modifier.size(160.dp, 80.dp)) {
            val p = progress.value
            val radius = size.height * 0.28f
            val gap = size.width * (0.42f - 0.18f * p)
            val stroke = Stroke(width = 8.dp.toPx())
            drawCircle(Accent, radius, Offset(center.x - gap, center.y), style = stroke)
            drawCircle(Accent2, radius, Offset(center.x + gap, center.y), style = stroke)
            val half = (gap - radius * 0.5f) * p
            drawLine(line, Offset(center.x - half, center.y), Offset(center.x + half, center.y), 8.dp.toPx(), StrokeCap.Round)
        }
        Text("KeyLink", fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = line.copy(alpha = progress.value))
    }
}
