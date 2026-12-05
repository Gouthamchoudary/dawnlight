package com.dawnlight.smartalarm.alarm

import com.dawnlight.smartalarm.data.Alarm
import com.dawnlight.smartalarm.data.WindowMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class AlarmMathTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    @Test fun beforeWindowEndsAtTarget() {
        val alarm = Alarm(id = 1, hour = 7, minute = 0, windowMinutes = 20, windowMode = WindowMode.BEFORE)
        val occ = AlarmMath.nextOccurrence(alarm, at(2026, 12, 6, 22, 0), zone)!!
        assertEquals(at(2026, 12, 7, 7, 0), occ.target)
        assertEquals(at(2026, 12, 7, 6, 40), occ.windowStart)
        assertEquals(at(2026, 12, 7, 7, 0), occ.deadline)
    }

    @Test fun aroundWindowIsSymmetric() {
        val alarm = Alarm(id = 1, hour = 7, minute = 0, windowMinutes = 10, windowMode = WindowMode.AROUND)
        val occ = AlarmMath.nextOccurrence(alarm, at(2026, 12, 6, 22, 0), zone)!!
        assertEquals(at(2026, 12, 7, 6, 50), occ.windowStart)
        assertEquals(at(2026, 12, 7, 7, 10), occ.deadline)
    }

    @Test fun exactAlarmHasNoWindow() {
        val alarm = Alarm(id = 1, hour = 6, minute = 0, windowMinutes = 0)
        val occ = AlarmMath.nextOccurrence(alarm, at(2026, 12, 6, 22, 0), zone)!!
        assertEquals(occ.target, occ.windowStart)
        assertEquals(occ.target, occ.deadline)
        assertTrue(!occ.isSmart)
    }

    @Test fun insideAroundWindowAfterTargetStillCurrent() {
        val alarm = Alarm(id = 1, hour = 7, minute = 0, windowMinutes = 10, windowMode = WindowMode.AROUND)
        val occ = AlarmMath.nextOccurrence(alarm, at(2026, 12, 7, 7, 5), zone)!!
        assertEquals(at(2026, 12, 7, 7, 0), occ.target)
    }

    @Test fun handledOccurrenceIsSkipped() {
        val alarm = Alarm(id = 1, hour = 7, minute = 0, windowMinutes = 20, handledUntil = 0)
        val now = at(2026, 12, 7, 6, 50)
        val first = AlarmMath.nextOccurrence(alarm, now, zone)!!
        val next = AlarmMath.nextOccurrence(alarm.copy(handledUntil = first.deadline), now, zone)!!
        assertEquals(at(2026, 12, 8, 7, 0), next.target)
    }

    @Test fun repeatDaysAreRespected() {
        // 2026-12-11 is a Friday; weekday alarm should jump to Monday 14th.
        val alarm = Alarm(id = 1, hour = 7, minute = 0, days = setOf(1, 2, 3, 4, 5))
        val occ = AlarmMath.nextOccurrence(alarm, at(2026, 12, 11, 9, 0), zone)!!
        assertEquals(at(2026, 12, 14, 7, 0), occ.target)
    }

    @Test fun disabledAlarmHasNoOccurrence() {
        assertNull(AlarmMath.nextOccurrence(Alarm(id = 1, hour = 7, minute = 0, enabled = false), at(2026, 12, 6, 22, 0), zone))
    }

    @Test fun progressRunsZeroToOne() {
        val occ = Occurrence(1, target = 1_000_000, windowStart = 0, deadline = 1_000_000)
        assertEquals(0f, occ.progress(0), 1e-6f)
        assertEquals(0.5f, occ.progress(500_000), 1e-6f)
        assertEquals(1f, occ.progress(1_000_000), 1e-6f)
    }
}
