package com.dawnlight.smartalarm.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.dawnlight.smartalarm.R
import com.dawnlight.smartalarm.data.SleepSession
import com.dawnlight.smartalarm.sleep.EPOCH_MILLIS
import com.dawnlight.smartalarm.sleep.SleepStage
import com.dawnlight.smartalarm.ui.Format
import com.dawnlight.smartalarm.ui.theme.Dawn
import kotlin.math.abs

/** Vertical order of stages in the hypnogram, top to bottom (clinical convention). */
private val LEVEL = mapOf(SleepStage.WAKE to 0, SleepStage.REM to 1, SleepStage.LIGHT to 2, SleepStage.DEEP to 3)

@Composable
fun ReportScreen(session: SleepSession?) {
    val context = LocalContext.current
    ListScreen {
        item { Header(stringResource(R.string.report_title)) }
        if (session == null || session.epochs.isEmpty()) {
            item { BodyText(stringResource(R.string.report_empty)) }
            return@ListScreen
        }
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                val wakeAt = session.wakeAt ?: session.end
                Text(
                    stringResource(R.string.report_woke_at, Format.clock(context, wakeAt)),
                    style = MaterialTheme.typography.titleMedium,
                    color = Dawn.Sunrise,
                )
                session.wakeStage?.let {
                    Text(
                        stringResource(R.string.report_wake_stage, Format.stage(context, it)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Dawn.stageColor(it),
                    )
                }
                session.wakeReason?.let {
                    Text(Format.reason(context, it), style = MaterialTheme.typography.bodySmall, color = Dawn.TextDim, textAlign = TextAlign.Center)
                }
                session.alarmTarget?.let { target ->
                    val diff = ((wakeAt - target) / 60_000).toInt()
                    Text(
                        when {
                            diff < 0 -> stringResource(R.string.report_early, abs(diff))
                            diff > 0 -> stringResource(R.string.report_late, diff)
                            else -> stringResource(R.string.report_on_time)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Dawn.TextDim,
                    )
                }
            }
        }
        item {
            Hypnogram(
                session,
                Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(16.dp))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            )
        }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                val total = session.epochs.size.toFloat()
                listOf(SleepStage.WAKE, SleepStage.REM, SleepStage.LIGHT, SleepStage.DEEP).forEach { stage ->
                    val n = session.epochs.count { it.stage == stage }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 1.dp)) {
                        Spacer(Modifier.size(8.dp).background(Dawn.stageColor(stage), CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(Format.stage(context, stage), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                        Text(
                            "${Format.duration(n * EPOCH_MILLIS)} · ${(100 * n / total).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = Dawn.TextDim,
                        )
                    }
                }
            }
        }
        item {
            val hrs = session.epochs.mapNotNull { it.hr }
            BodyText(
                stringResource(R.string.report_tracked, Format.duration(session.end - session.start)) + "\n" +
                    if (hrs.isNotEmpty()) stringResource(R.string.report_avg_hr, hrs.sorted()[hrs.size / 10].toInt())
                    else stringResource(R.string.report_no_hr),
            )
        }
    }
}

@Composable
fun Hypnogram(session: SleepSession, modifier: Modifier = Modifier) {
    val epochs = session.epochs
    Canvas(modifier) {
        if (epochs.isEmpty()) return@Canvas
        val t0 = epochs.first().t
        val t1 = maxOf(epochs.last().t + EPOCH_MILLIS, session.deadline ?: 0L, session.wakeAt ?: 0L)
        val span = (t1 - t0).coerceAtLeast(1).toFloat()
        fun x(t: Long) = (t - t0) / span * size.width
        val rowH = size.height / 4f

        // Smart window band
        if (session.windowStart != null && session.deadline != null) {
            drawRoundRect(
                color = Dawn.Sunrise.copy(alpha = 0.12f),
                topLeft = Offset(x(session.windowStart), 0f),
                size = Size(x(session.deadline) - x(session.windowStart), size.height),
                cornerRadius = CornerRadius(6f, 6f),
            )
        }
        // Stage blocks
        var i = 0
        while (i < epochs.size) {
            val stage = epochs[i].stage
            var j = i
            while (j + 1 < epochs.size && epochs[j + 1].stage == stage) j++
            val level = LEVEL.getValue(stage)
            val left = x(epochs[i].t)
            val right = x(epochs[j].t + EPOCH_MILLIS)
            drawRoundRect(
                color = Dawn.stageColor(stage),
                topLeft = Offset(left, level * rowH + rowH * 0.18f),
                size = Size((right - left).coerceAtLeast(1.5f), rowH * 0.64f),
                cornerRadius = CornerRadius(4f, 4f),
            )
            i = j + 1
        }
        // Wake moment
        session.wakeAt?.let {
            drawLine(
                color = Color.White,
                start = Offset(x(it), 0f),
                end = Offset(x(it), size.height),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)),
            )
        }
    }
}
