package com.dawnlight.smartalarm.ui

import android.content.Context
import android.text.format.DateFormat
import com.dawnlight.smartalarm.R
import com.dawnlight.smartalarm.alarm.AlarmMath
import com.dawnlight.smartalarm.data.Alarm
import com.dawnlight.smartalarm.sleep.SleepStage
import com.dawnlight.smartalarm.sleep.WakeReason
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

object Format {
    private fun pattern(context: Context) = if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm"

    fun clock(context: Context, hour: Int, minute: Int): String =
        LocalTime.of(hour, minute).format(DateTimeFormatter.ofPattern(pattern(context)))

    /** AM/PM suffix, or empty in 24-hour mode. */
    fun amPm(context: Context, hour: Int): String =
        if (DateFormat.is24HourFormat(context)) "" else if (hour < 12) "AM" else "PM"

    fun clock(context: Context, millis: Long): String {
        val t = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        val suffix = amPm(context, t.hour).let { if (it.isEmpty()) "" else " $it" }
        return clock(context, t.hour, t.minute) + suffix
    }

    fun days(context: Context, days: Set<Int>): String = when {
        days.isEmpty() -> context.getString(R.string.once)
        days.size == 7 -> context.getString(R.string.every_day)
        days == setOf(1, 2, 3, 4, 5) -> context.getString(R.string.weekdays)
        days == setOf(6, 7) -> context.getString(R.string.weekends)
        else -> days.sorted().joinToString(" ") {
            DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(2)
        }
    }

    fun window(context: Context, alarm: Alarm): String {
        if (!alarm.isSmart) return context.getString(R.string.exact)
        val occ = AlarmMath.occurrenceFor(alarm, 0L)
        val base = LocalTime.of(alarm.hour, alarm.minute)
        val start = base.minusMinutes((occ.target - occ.windowStart) / 60_000)
        val end = base.plusMinutes((occ.deadline - occ.target) / 60_000)
        return context.getString(
            R.string.smart_window,
            clock(context, start.hour, start.minute),
            clock(context, end.hour, end.minute),
        )
    }

    fun duration(millis: Long): String {
        val m = (millis / 60_000).coerceAtLeast(0)
        return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
    }

    fun stage(context: Context, stage: SleepStage): String = context.getString(
        when (stage) {
            SleepStage.WAKE -> R.string.stage_wake
            SleepStage.LIGHT -> R.string.stage_light
            SleepStage.DEEP -> R.string.stage_deep
            SleepStage.REM -> R.string.stage_rem
        },
    )

    fun reason(context: Context, reason: WakeReason): String = context.getString(
        when (reason) {
            WakeReason.LIGHT_SLEEP -> R.string.reason_light
            WakeReason.REM_EXIT -> R.string.reason_rem
            WakeReason.AROUSAL -> R.string.reason_arousal
            WakeReason.ALREADY_AWAKE -> R.string.reason_awake
            WakeReason.DEADLINE -> R.string.reason_deadline
            WakeReason.EXACT -> R.string.reason_exact
            WakeReason.SNOOZE -> R.string.reason_snooze
            WakeReason.TEST -> R.string.reason_test
        },
    )
}
