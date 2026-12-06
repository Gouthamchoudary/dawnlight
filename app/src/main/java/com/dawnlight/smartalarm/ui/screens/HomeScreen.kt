package com.dawnlight.smartalarm.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SplitSwitchButton
import androidx.wear.compose.material3.Text
import com.dawnlight.smartalarm.R
import com.dawnlight.smartalarm.alarm.AlarmMath
import com.dawnlight.smartalarm.alarm.Reliability
import com.dawnlight.smartalarm.data.Alarm
import com.dawnlight.smartalarm.data.AppData
import com.dawnlight.smartalarm.service.SleepTrackingService
import com.dawnlight.smartalarm.ui.Format
import com.dawnlight.smartalarm.ui.theme.Dawn
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    data: AppData,
    tracking: SleepTrackingService.Status,
    onAdd: () -> Unit,
    onEdit: (Alarm) -> Unit,
    onToggle: (Alarm, Boolean) -> Unit,
    onSleepToggle: () -> Unit,
    onReport: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { delay(30_000); now = System.currentTimeMillis() }
    }
    val next = AlarmMath.nextOf(data.alarms, now)
    val missed by Reliability.missed.collectAsState()

    ListScreen(edgeIcon = R.drawable.ic_add, edgeLabel = stringResource(R.string.add_alarm), onEdge = onAdd) {
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp)) {
                if (next != null) {
                    val alarm = data.alarms.first { it.id == next.alarmId }
                    Text(
                        text = Format.clock(context, alarm.hour, alarm.minute),
                        style = MaterialTheme.typography.numeralMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = Format.window(context, alarm),
                        style = MaterialTheme.typography.labelSmall,
                        color = Dawn.Sunrise,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = if (next.windowStart > now) stringResource(R.string.in_duration, Format.duration(next.windowStart - now))
                        else stringResource(R.string.window_open),
                        style = MaterialTheme.typography.labelSmall,
                        color = Dawn.TextDim,
                    )
                } else {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, color = Dawn.Sunrise)
                    Text(stringResource(R.string.home_none_scheduled), style = MaterialTheme.typography.labelSmall, color = Dawn.TextDim)
                }
            }
        }
        missed?.let { m ->
            item {
                Card(
                    onClick = { Reliability.dismissMissed(context) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Text(
                        stringResource(R.string.missed_alarm_title, Format.clock(context, m.deadline)),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        stringResource(R.string.missed_alarm_text),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
        item {
            if (tracking.running) {
                Card(
                    onClick = onSleepToggle,
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ButtonIcon(R.drawable.ic_moon, Dawn.Lavender)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(stringResource(R.string.tracking_active), style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(R.string.tracking_since, Format.clock(context, tracking.since)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            tracking.stage?.let { stage ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Spacer(Modifier.size(8.dp).background(Dawn.stageColor(stage), CircleShape))
                                    Spacer(Modifier.width(4.dp))
                                    Text(Format.stage(context, stage), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            } else {
                FilledTonalButton(
                    onClick = onSleepToggle,
                    modifier = Modifier.fillMaxWidth(),
                    icon = { ButtonIcon(R.drawable.ic_moon, Dawn.Lavender) },
                    secondaryLabel = { Text(stringResource(R.string.sleep_now_sub)) },
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    label = { Text(stringResource(R.string.sleep_now)) },
                )
            }
        }
        if (data.alarms.isEmpty()) {
            item { BodyText(stringResource(R.string.home_empty)) }
        }
        data.alarms.forEach { alarm ->
            item(key = alarm.id) {
                SplitSwitchButton(
                    checked = alarm.enabled,
                    onCheckedChange = { onToggle(alarm, it) },
                    toggleContentDescription = Format.clock(context, alarm.hour, alarm.minute),
                    onContainerClick = { onEdit(alarm) },
                    modifier = Modifier.fillMaxWidth(),
                    secondaryLabel = {
                        Text(
                            "${Format.window(context, alarm)}\n${Format.days(context, alarm.days)}",
                            maxLines = 2,
                        )
                    },
                    label = {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(Format.clock(context, alarm.hour, alarm.minute), style = MaterialTheme.typography.titleLarge)
                            val ampm = Format.amPm(context, alarm.hour)
                            if (ampm.isNotEmpty()) Text(ampm, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 3.dp))
                        }
                    },
                )
            }
        }
        item {
            FilledTonalButton(
                onClick = onReport,
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_insights, Dawn.Aqua) },
                label = { Text(stringResource(R.string.last_night)) },
            )
        }
        item {
            FilledTonalButton(
                onClick = onSettings,
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_settings, Dawn.TextDim) },
                label = { Text(stringResource(R.string.settings)) },
            )
        }
    }
}
