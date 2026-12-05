package com.dawnlight.smartalarm.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dawnlight.smartalarm.service.AlarmRingService
import com.dawnlight.smartalarm.service.SleepTrackingService
import com.dawnlight.smartalarm.sleep.WakeReason

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        when (intent.action) {
            AlarmScheduler.ACTION_RING -> {
                val reason = intent.getStringExtra(AlarmScheduler.EXTRA_REASON)
                    ?.let { runCatching { WakeReason.valueOf(it) }.getOrNull() } ?: WakeReason.EXACT
                val deadline = intent.getLongExtra(AlarmScheduler.EXTRA_DEADLINE, 0L)
                val target = intent.getLongExtra(AlarmScheduler.EXTRA_TARGET, 0L)
                AlarmRingService.start(context, alarmId, reason, stage = null, target = target.takeIf { it > 0 })
                if (reason != WakeReason.SNOOZE && deadline > 0) AlarmScheduler.markHandled(context, alarmId, deadline)
            }
            AlarmScheduler.ACTION_START_TRACKING -> SleepTrackingService.start(context, manual = false)
        }
    }
}
