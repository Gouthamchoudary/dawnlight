package com.dawnlight.smartalarm.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimePicker
import com.dawnlight.smartalarm.R
import com.dawnlight.smartalarm.alarm.AlarmMath
import com.dawnlight.smartalarm.data.Alarm
import com.dawnlight.smartalarm.data.WindowMode
import com.dawnlight.smartalarm.ui.Format
import com.dawnlight.smartalarm.ui.theme.Dawn
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun EditAlarmScreen(
    alarm: Alarm,
    isNew: Boolean,
    onChange: (Alarm) -> Unit,
    onPickTime: () -> Unit,
    onPickWindow: () -> Unit,
    onPickDays: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    ListScreen(edgeIcon = R.drawable.ic_check, edgeLabel = stringResource(R.string.save), onEdge = onSave) {
        item { Header(stringResource(if (isNew) R.string.new_alarm else R.string.edit_alarm)) }
        item {
            FilledTonalButton(
                onClick = onPickTime,
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_alarm) },
                secondaryLabel = { Text(stringResource(R.string.time)) },
                label = {
                    val ampm = Format.amPm(context, alarm.hour)
                    Text(
                        Format.clock(context, alarm.hour, alarm.minute) + if (ampm.isEmpty()) "" else " $ampm",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
            )
        }
        item {
            FilledTonalButton(
                onClick = onPickWindow,
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_waves, Dawn.Aqua) },
                label = { Text(stringResource(R.string.wake_window)) },
                secondaryLabel = { Text(Format.window(context, alarm)) },
            )
        }
        item {
            FilledTonalButton(
                onClick = onPickDays,
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_repeat, Dawn.Lavender) },
                label = { Text(stringResource(R.string.repeat)) },
                secondaryLabel = { Text(Format.days(context, alarm.days)) },
            )
        }
        item {
            SwitchButton(
                checked = alarm.vibrate,
                onCheckedChange = { onChange(alarm.copy(vibrate = it)) },
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_vibration, Dawn.TextDim) },
                label = { Text(stringResource(R.string.vibration)) },
            )
        }
        item {
            SwitchButton(
                checked = alarm.sound,
                onCheckedChange = { onChange(alarm.copy(sound = it)) },
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_volume, Dawn.TextDim) },
                label = { Text(stringResource(R.string.sound)) },
            )
        }
        item {
            FilledTonalButton(
                onClick = {
                    val options = listOf(5, 9, 10, 15)
                    onChange(alarm.copy(snoozeMinutes = options[(options.indexOf(alarm.snoozeMinutes) + 1) % options.size]))
                },
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_snooze, Dawn.TextDim) },
                label = { Text(stringResource(R.string.snooze_label)) },
                secondaryLabel = { Text(stringResource(R.string.minutes_short, alarm.snoozeMinutes)) },
            )
        }
        if (!isNew) {
            item {
                OutlinedButton(
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth(),
                    icon = { ButtonIcon(R.drawable.ic_delete, MaterialTheme.colorScheme.error) },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    label = { Text(stringResource(R.string.delete)) },
                )
            }
        }
    }
}

@Composable
fun TimePickerScreen(alarm: Alarm, onPicked: (LocalTime) -> Unit) {
    // The picker draws its own "Hour / Minute" heading at the top; hide the clock so they don't overlap.
    ScreenScaffold(timeText = {}) {
        TimePicker(initialTime = LocalTime.of(alarm.hour, alarm.minute), onTimePicked = onPicked)
    }
}

private val WINDOW_SIZES = listOf(0, 10, 15, 20, 30, 45)

@Composable
fun WindowScreen(alarm: Alarm, onChange: (Alarm) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    ListScreen(edgeIcon = R.drawable.ic_check, edgeLabel = stringResource(R.string.done), onEdge = onDone) {
        item { Header(stringResource(R.string.wake_window)) }
        item {
            val occ = AlarmMath.occurrenceFor(alarm, 0L)
            val base = LocalTime.of(alarm.hour, alarm.minute)
            val start = base.minusMinutes((occ.target - occ.windowStart) / 60_000)
            val end = base.plusMinutes((occ.deadline - occ.target) / 60_000)
            BodyText(
                if (alarm.isSmart) stringResource(
                    R.string.window_explain,
                    Format.clock(context, start.hour, start.minute),
                    Format.clock(context, end.hour, end.minute),
                ) else stringResource(R.string.window_explain_exact, Format.clock(context, alarm.hour, alarm.minute)),
                color = Dawn.Sunrise,
            )
        }
        WINDOW_SIZES.forEach { size ->
            item {
                RadioButton(
                    selected = alarm.windowMinutes == size,
                    onSelect = { onChange(alarm.copy(windowMinutes = size)) },
                    modifier = Modifier.fillMaxWidth(),
                    secondaryLabel = if (size == 0) ({ Text(stringResource(R.string.window_exact_sub)) }) else null,
                    label = {
                        Text(if (size == 0) stringResource(R.string.window_exact) else stringResource(R.string.window_minutes, size))
                    },
                )
            }
        }
        if (alarm.isSmart) {
            item { Header(stringResource(R.string.window_mode_header)) }
            item {
                RadioButton(
                    selected = alarm.windowMode == WindowMode.BEFORE,
                    onSelect = { onChange(alarm.copy(windowMode = WindowMode.BEFORE)) },
                    modifier = Modifier.fillMaxWidth(),
                    secondaryLabel = { Text(stringResource(R.string.window_mode_before_sub)) },
                    label = { Text(stringResource(R.string.window_mode_before)) },
                )
            }
            item {
                RadioButton(
                    selected = alarm.windowMode == WindowMode.AROUND,
                    onSelect = { onChange(alarm.copy(windowMode = WindowMode.AROUND)) },
                    modifier = Modifier.fillMaxWidth(),
                    secondaryLabel = { Text(stringResource(R.string.window_mode_around_sub)) },
                    label = { Text(stringResource(R.string.window_mode_around)) },
                )
            }
        }
    }
}

@Composable
fun DaysScreen(alarm: Alarm, onChange: (Alarm) -> Unit, onDone: () -> Unit) {
    ListScreen(edgeIcon = R.drawable.ic_check, edgeLabel = stringResource(R.string.done), onEdge = onDone) {
        item { Header(stringResource(R.string.days_header)) }
        item {
            FilledTonalButton(
                onClick = { onChange(alarm.copy(days = setOf(1, 2, 3, 4, 5))) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.weekdays)) },
            )
        }
        item {
            FilledTonalButton(
                onClick = { onChange(alarm.copy(days = (1..7).toSet())) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.every_day)) },
            )
        }
        (1..7).forEach { day ->
            item {
                CheckboxButton(
                    checked = day in alarm.days,
                    onCheckedChange = { checked ->
                        onChange(alarm.copy(days = if (checked) alarm.days + day else alarm.days - day))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(DayOfWeek.of(day).getDisplayName(TextStyle.FULL, Locale.getDefault())) },
                )
            }
        }
    }
}
