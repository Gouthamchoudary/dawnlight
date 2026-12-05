package com.dawnlight.smartalarm.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dawnlight.smartalarm.DawnlightApp
import com.dawnlight.smartalarm.R
import com.dawnlight.smartalarm.alarm.AlarmScheduler
import com.dawnlight.smartalarm.data.AppStore
import com.dawnlight.smartalarm.sleep.SleepStage
import com.dawnlight.smartalarm.sleep.WakeReason
import com.dawnlight.smartalarm.ui.RingActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Rings the alarm: full-screen activity, gently ramping vibration and (optionally) sound.
 * Runs as a `systemExempted` foreground service, which Android allows for apps holding the
 * exact-alarm permission so that alarms keep going in the background.
 */
class AlarmRingService : Service() {

    data class Ringing(
        val alarmId: Int,
        val label: String,
        val reason: WakeReason,
        val stage: SleepStage?,
        val target: Long?,
        val startedAt: Long,
        val snoozeMinutes: Int,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var rampJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISMISS -> { stopRinging(); return START_NOT_STICKY }
            ACTION_SNOOZE -> {
                _ringing.value?.let { AlarmScheduler.scheduleSnooze(this, it.alarmId, it.snoozeMinutes) }
                stopRinging()
                return START_NOT_STICKY
            }
        }
        val alarmId = intent?.getIntExtra(EXTRA_ALARM_ID, -1) ?: -1
        val reason = intent?.getStringExtra(EXTRA_REASON)?.let { runCatching { WakeReason.valueOf(it) }.getOrNull() } ?: WakeReason.EXACT
        val stage = intent?.getStringExtra(EXTRA_STAGE)?.let { runCatching { SleepStage.valueOf(it) }.getOrNull() }
        val target = intent?.getLongExtra(EXTRA_TARGET, 0L)?.takeIf { it > 0 }

        if (_ringing.value != null) {
            // Already ringing (e.g. the hard deadline raced a smart trigger): keep the current ring.
            startInForeground()
            return START_NOT_STICKY
        }
        val alarm = AppStore.get(this).alarm(alarmId)
        _ringing.value = Ringing(
            alarmId = alarmId,
            label = alarm?.label.orEmpty(),
            reason = reason,
            stage = stage,
            target = target,
            startedAt = System.currentTimeMillis(),
            snoozeMinutes = alarm?.snoozeMinutes ?: 9,
        )
        if (!startInForeground()) {
            _ringing.value = null
            stopSelf()
            return START_NOT_STICKY
        }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dawnlight:ring")
            .apply { acquire(MAX_RING_MILLIS + 60_000) }

        if (reason == WakeReason.DEADLINE || reason == WakeReason.EXACT || reason == WakeReason.SNOOZE) {
            SleepTrackingService.finish(this, reason)
        }
        try {
            startActivity(Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w(TAG, "Direct activity start blocked; relying on full-screen intent", e)
        }
        startRamp(vibrate = alarm?.vibrate ?: true, sound = alarm?.sound ?: true)
        return START_NOT_STICKY
    }

    private fun startInForeground(): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        true
    } catch (e: Exception) {
        Log.e(TAG, "Cannot start ring service in foreground", e)
        false
    }

    /** Vibration and volume rise over ~45 s: easier on the nervous system than an instant blast. */
    private fun startRamp(vibrate: Boolean, sound: Boolean) {
        if (vibrate) {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java).defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
            }
        }
        if (sound) player = createPlayer()
        rampJob = scope.launch {
            val levels = intArrayOf(70, 120, 180, 255)
            for ((i, amp) in levels.withIndex()) {
                vibrator?.let { vibrate(it, amp) }
                player?.let { p ->
                    val v = (i + 1f) / levels.size
                    runCatching { p.setVolume(v * v, v * v) }
                }
                delay(STEP_MILLIS)
            }
            delay(MAX_RING_MILLIS - levels.size * STEP_MILLIS)
            stopRinging() // silence after 10 minutes so the battery is not drained
        }
    }

    private fun vibrate(v: Vibrator, amplitude: Int) {
        val timings = longArrayOf(0, 450, 250, 450, 1100)
        val effect = if (v.hasAmplitudeControl()) {
            VibrationEffect.createWaveform(timings, intArrayOf(0, amplitude, 0, amplitude, 0), 0)
        } else {
            VibrationEffect.createWaveform(timings, 0)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    private fun createPlayer(): MediaPlayer? {
        val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: return null
        return try {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                setDataSource(this@AlarmRingService, uri)
                isLooping = true
                setVolume(0.05f, 0.05f)
                prepare()
                start()
            }
        } catch (e: Exception) {
            Log.w(TAG, "No alarm sound available, vibration only", e)
            null
        }
    }

    private fun stopRinging() {
        rampJob?.cancel()
        vibrator?.cancel()
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        _ringing.value = null
        wakeLock?.let { if (it.isHeld) it.release() }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (_ringing.value != null) stopRinging()
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val ring = _ringing.value
        val full = PendingIntent.getActivity(
            this, 20, Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismiss = PendingIntent.getService(this, 21, Intent(this, AlarmRingService::class.java).setAction(ACTION_DISMISS), PendingIntent.FLAG_IMMUTABLE)
        val snooze = PendingIntent.getService(this, 22, Intent(this, AlarmRingService::class.java).setAction(ACTION_SNOOZE), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, DawnlightApp.CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(getString(R.string.good_morning))
            .setContentText(ring?.label?.ifBlank { null } ?: getString(R.string.notif_alarm_title))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .setOngoing(true)
            .addAction(R.drawable.ic_snooze, getString(R.string.snooze_label), snooze)
            .addAction(R.drawable.ic_check, getString(R.string.dismiss), dismiss)
            .build()
    }

    companion object {
        private const val TAG = "AlarmRing"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_RING = "com.dawnlight.smartalarm.ring.START"
        private const val ACTION_DISMISS = "com.dawnlight.smartalarm.ring.DISMISS"
        private const val ACTION_SNOOZE = "com.dawnlight.smartalarm.ring.SNOOZE"
        private const val EXTRA_ALARM_ID = "alarm_id"
        private const val EXTRA_REASON = "reason"
        private const val EXTRA_STAGE = "stage"
        private const val EXTRA_TARGET = "target"
        private const val STEP_MILLIS = 15_000L
        private const val MAX_RING_MILLIS = 10 * 60_000L

        private val _ringing = MutableStateFlow<Ringing?>(null)
        val ringing: StateFlow<Ringing?> = _ringing.asStateFlow()

        fun start(context: Context, alarmId: Int, reason: WakeReason, stage: SleepStage?, target: Long?) {
            val intent = Intent(context, AlarmRingService::class.java).setAction(ACTION_RING)
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_REASON, reason.name)
                .putExtra(EXTRA_TARGET, target ?: 0L)
            stage?.let { intent.putExtra(EXTRA_STAGE, it.name) }
            ContextCompat.startForegroundService(context, intent)
        }

        fun dismiss(context: Context) =
            context.startService(Intent(context, AlarmRingService::class.java).setAction(ACTION_DISMISS))

        fun snooze(context: Context) =
            context.startService(Intent(context, AlarmRingService::class.java).setAction(ACTION_SNOOZE))
    }
}
