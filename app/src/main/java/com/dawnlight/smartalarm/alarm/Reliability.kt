package com.dawnlight.smartalarm.alarm

import android.content.Context
import android.util.Log
import com.dawnlight.smartalarm.data.AppStore
import com.dawnlight.smartalarm.data.SessionStore
import com.dawnlight.smartalarm.service.AlarmRingService
import com.dawnlight.smartalarm.sleep.WakeReason
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Guards against the watch restarting (or the system killing the app) while an alarm is armed.
 *
 * Every time an alarm is registered with the OS its deadline is remembered. When the app next
 * starts, an armed deadline that passed without the alarm being handled means the alarm never
 * rang. If that was only minutes ago it rings now; otherwise it is surfaced on the home screen.
 * Interrupted sleep tracking is also recovered from its checkpoint.
 */
object Reliability {
    private const val TAG = "Reliability"
    private const val PREFS = "reliability"
    private const val LOG_FILE = "reliability.log"
    private const val LOG_LINES = 60
    private const val MISSED_GRACE_MILLIS = 5 * 60_000L
    private const val LATE_RING_MILLIS = 20 * 60_000L

    data class Missed(val alarmId: Int, val deadline: Long)

    private val _missed = MutableStateFlow<Missed?>(null)
    val missed: StateFlow<Missed?> get() = _missed

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun noteArmed(context: Context, alarmId: Int, deadline: Long) {
        prefs(context).edit().putLong("armed_$alarmId", deadline).apply()
    }

    fun clearArmed(context: Context, alarmId: Int) {
        prefs(context).edit().remove("armed_$alarmId").apply()
    }

    fun dismissMissed(context: Context) {
        prefs(context).edit().remove("missed_alarm").remove("missed_deadline").apply()
        _missed.value = null
    }

    /** Call when the process starts (app launch, boot, alarm broadcast). Safe to call repeatedly. */
    fun recoverOnStart(context: Context, source: String) {
        val app = context.applicationContext
        log(app, "start: $source")
        try {
            SessionStore.get(app).recoverInterrupted()
        } catch (e: Exception) {
            Log.e(TAG, "session recovery failed", e)
        }
        try {
            detectMissed(app)
        } catch (e: Exception) {
            Log.e(TAG, "missed-alarm check failed", e)
        }
        try {
            AlarmScheduler.rescheduleAll(app)
        } catch (e: Exception) {
            Log.e(TAG, "reschedule failed", e)
        }
        val p = prefs(app)
        if (p.contains("missed_alarm")) _missed.value = Missed(p.getInt("missed_alarm", 0), p.getLong("missed_deadline", 0L))
    }

    private fun detectMissed(app: Context) {
        val now = System.currentTimeMillis()
        val p = prefs(app)
        for (alarm in AppStore.get(app).current.alarms) {
            val armed = p.getLong("armed_${alarm.id}", 0L)
            if (armed == 0L || armed > now - MISSED_GRACE_MILLIS || alarm.handledUntil >= armed) continue
            log(app, "MISSED alarm ${alarm.id} (deadline ${stamp(armed)})")
            p.edit().putInt("missed_alarm", alarm.id).putLong("missed_deadline", armed).remove("armed_${alarm.id}").apply()
            if (now - armed <= LATE_RING_MILLIS) {
                val reason = if (alarm.isSmart) WakeReason.DEADLINE else WakeReason.EXACT
                AlarmRingService.start(app, alarm.id, reason, stage = null, target = null)
                AlarmScheduler.markHandled(app, alarm.id, armed)
                log(app, "late ring started for alarm ${alarm.id}")
            }
        }
    }

    @Synchronized
    fun log(context: Context, message: String) {
        try {
            val file = File(context.applicationContext.filesDir, LOG_FILE)
            val lines = if (file.exists()) file.readLines().takeLast(LOG_LINES - 1) else emptyList()
            file.writeText((lines + "${stamp(System.currentTimeMillis())} $message").joinToString("\n") + "\n")
        } catch (e: Exception) {
            Log.w(TAG, "log failed", e)
        }
    }

    private fun stamp(millis: Long): String =
        SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(millis))
}
