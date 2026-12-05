package com.dawnlight.smartalarm.alarm

import com.dawnlight.smartalarm.data.Alarm
import com.dawnlight.smartalarm.data.WindowMode
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** One concrete ring of an alarm. All values are epoch-millis. */
data class Occurrence(
    val alarmId: Int,
    /** The time the user picked. */
    val target: Long,
    /** Earliest moment the smart alarm may ring. Equals [deadline] for exact alarms. */
    val windowStart: Long,
    /** Latest moment: the alarm always rings by now. */
    val deadline: Long,
) {
    val isSmart: Boolean get() = windowStart < deadline

    /** 0 at window start … 1 at deadline. */
    fun progress(now: Long): Float =
        if (!isSmart) 1f else (now - windowStart).toFloat() / (deadline - windowStart).toFloat()
}

object AlarmMath {
    /**
     * The earliest occurrence of [alarm] whose deadline is after both [now] and the alarm's
     * handledUntil marker. Handles DST via [ZonedDateTime].
     */
    fun nextOccurrence(alarm: Alarm, now: Long, zone: ZoneId = ZoneId.systemDefault()): Occurrence? {
        if (!alarm.enabled) return null
        val after = maxOf(now, alarm.handledUntil)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        for (offset in -1L..8L) {
            val date = today.plusDays(offset)
            if (alarm.days.isNotEmpty() && date.dayOfWeek.value !in alarm.days) continue
            val target = ZonedDateTime.of(date, java.time.LocalTime.of(alarm.hour, alarm.minute), zone)
            val occ = occurrenceFor(alarm, target.toInstant().toEpochMilli())
            if (occ.deadline > after) return occ
        }
        return null
    }

    fun occurrenceFor(alarm: Alarm, target: Long): Occurrence {
        val w = alarm.windowMinutes * 60_000L
        return when {
            w == 0L -> Occurrence(alarm.id, target, target, target)
            alarm.windowMode == WindowMode.BEFORE -> Occurrence(alarm.id, target, target - w, target)
            else -> Occurrence(alarm.id, target, target - w, target + w)
        }
    }

    /** Soonest upcoming occurrence across alarms (by deadline). */
    fun nextOf(alarms: List<Alarm>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Occurrence? =
        alarms.mapNotNull { nextOccurrence(it, now, zone) }.minByOrNull { it.deadline }

    /** Soonest upcoming *smart* occurrence (by window start), used by the tracker. */
    fun nextSmartOf(alarms: List<Alarm>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Occurrence? =
        alarms.mapNotNull { nextOccurrence(it, now, zone) }.filter { it.isSmart }.minByOrNull { it.windowStart }
}
