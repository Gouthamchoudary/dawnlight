package com.dawnlight.smartalarm.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.dawnlight.smartalarm.R
import com.dawnlight.smartalarm.service.AlarmRingService
import com.dawnlight.smartalarm.ui.theme.Dawn
import com.dawnlight.smartalarm.ui.theme.DawnlightTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Full-screen alarm UI, shown over the lock screen. */
class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                AlarmRingService.ringing.collect { if (it == null) finish() }
            }
        }
        setContent {
            DawnlightTheme {
                RingScreen(
                    onDismiss = { AlarmRingService.dismiss(this) },
                    onSnooze = { AlarmRingService.snooze(this) },
                )
            }
        }
    }
}

@Composable
private fun RingScreen(onDismiss: () -> Unit, onSnooze: () -> Unit) {
    val context = LocalContext.current
    val ring by AlarmRingService.ringing.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1_000); now = System.currentTimeMillis() } }

    val pulse = rememberInfiniteTransition(label = "pulse")
    val glow by pulse.animateFloat(
        initialValue = 0.55f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glow",
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Dawn.Night),
        contentAlignment = Alignment.Center,
    ) {
        // Rising-sun glow from the bottom edge.
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2, size.height * 1.05f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Dawn.SunriseDeep.copy(alpha = 0.55f * glow), Dawn.Sunrise.copy(alpha = 0.18f * glow), Dawn.Night.copy(alpha = 0f)),
                    center = center,
                    radius = size.width * 0.95f,
                ),
                radius = size.width * 0.95f,
                center = center,
            )
            drawCircle(
                color = Dawn.Sunrise.copy(alpha = 0.25f * glow),
                radius = size.minDimension / 2 - 3.dp.toPx(),
                style = Stroke(width = 2.dp.toPx()),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.good_morning), style = MaterialTheme.typography.labelMedium, color = Dawn.Sunrise)
            Text(Format.clock(context, now), style = MaterialTheme.typography.numeralMedium, color = Dawn.Text)
            ring?.let { r ->
                val line = buildString {
                    append(Format.reason(context, r.reason))
                    if (r.label.isNotBlank()) append("\n").append(r.label)
                }
                Text(line, style = MaterialTheme.typography.bodySmall, color = Dawn.TextDim, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = onSnooze, modifier = Modifier.size(52.dp)) {
                    Icon(painterResource(R.drawable.ic_snooze), contentDescription = stringResource(R.string.snooze_label))
                }
                FilledIconButton(onClick = onDismiss, modifier = Modifier.size(60.dp)) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.dismiss))
                }
            }
        }
    }
}
