package com.dawnlight.smartalarm.service

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dawnlight.smartalarm.DawnlightApp
import com.dawnlight.smartalarm.R
import com.dawnlight.smartalarm.alarm.AlarmMath
import com.dawnlight.smartalarm.alarm.AlarmScheduler
import com.dawnlight.smartalarm.alarm.Occurrence
import com.dawnlight.smartalarm.alarm.Reliability
import com.dawnlight.smartalarm.data.AppStore
import com.dawnlight.smartalarm.data.SessionStore
import com.dawnlight.smartalarm.data.SleepSession
import com.dawnlight.smartalarm.sleep.EPOCH_MILLIS
import com.dawnlight.smartalarm.sleep.EpochSummary
import com.dawnlight.smartalarm.sleep.SleepAnalyzer
import com.dawnlight.smartalarm.sleep.SleepStage
import com.dawnlight.smartalarm.sleep.SmartWakeEngine
import com.dawnlight.smartalarm.sleep.WakeDecision
import com.dawnlight.smartalarm.sleep.WakeReason
import com.dawnlight.smartalarm.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Foreground service that samples wrist motion (25 Hz) and heart rate, scores every 30-second
 * epoch with [SleepAnalyzer], and rings the alarm through [AlarmRingService] at the best moment
 * inside the upcoming smart window.
 */
class SleepTrackingService : Service(), SensorEventListener {

    data class Status(
        val running: Boolean = false,
        val since: Long = 0L,
        val manual: Boolean = false,
        val stage: SleepStage? = null,
        val epochs: Int = 0,
        val heartRate: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var sensorManager: SensorManager
    private lateinit var sensorThread: HandlerThread
    private var wakeLock: PowerManager.WakeLock? = null

    private val lock = Any()
    private val buckets = TreeMap<Long, Bucket>()
    @Volatile private var offBody = false

    private var analyzer: SleepAnalyzer? = null
    private var engine: SmartWakeEngine? = null
    private var modelVersion = ""
    private var startedAt = 0L
    private var nextEpochStart = 0L
    private var manual = false
    private var hrSensorActive = false
    private var finished = false
    private var lastCheckpointSize = 0
    private var activeOccurrence: Occurrence? = null

    private class Bucket {
        var mags = FloatArray(800)
        var n = 0
        var hrSum = 0.0
        var hrCount = 0
        var offBodySeen = false
        fun addMag(v: Float) {
            if (n == mags.size) mags = mags.copyOf(n * 2)
            mags[n++] = v
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                finishSession(null, null, null)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_FINISH -> {
                val reason = intent.getStringExtra(EXTRA_REASON)?.let { runCatching { WakeReason.valueOf(it) }.getOrNull() }
                finishSession(System.currentTimeMillis(), reason, null)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val wantManual = intent?.getBooleanExtra(EXTRA_MANUAL, false) ?: false
        if (!startInForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (analyzer == null) begin(wantManual) else if (wantManual) manual = true
        publish()
        return START_STICKY
    }

    private fun startInForeground(): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        true
    } catch (e: Exception) {
        // E.g. ForegroundServiceStartNotAllowedException when started from the background without an exemption.
        Log.e(TAG, "Cannot start tracking in foreground", e)
        false
    }

    private fun begin(manualStart: Boolean) {
        manual = manualStart
        finished = false
        lastCheckpointSize = 0
        SessionStore.get(this).recoverInterrupted() // a night cut short by a restart or kill
        Reliability.log(this, "tracking started (manual=$manualStart)")
        startedAt = System.currentTimeMillis()
        nextEpochStart = (startedAt / EPOCH_MILLIS + 1) * EPOCH_MILLIS
        val app = application as DawnlightApp
        val settings = AppStore.get(this).current.settings
        modelVersion = app.sleepModel.spec.version
        analyzer = SleepAnalyzer(app.sleepModel, settings.baselineHr, settings.baselineHrScale)
        engine = SmartWakeEngine(settings.sensitivity)

        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dawnlight:tracking")
            .apply { acquire(MAX_SESSION_MILLIS) }

        sensorManager = getSystemService(SensorManager::class.java)
        sensorThread = HandlerThread("dawnlight-sensors").apply { start() }
        val handler = Handler(sensorThread.looper)
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensorManager.registerListener(this, it, ACCEL_PERIOD_US, BATCH_LATENCY_US, handler)
        }
        if (hasHeartRatePermission(this)) {
            sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)?.let {
                hrSensorActive = sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, BATCH_LATENCY_US, handler)
            }
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, 0, handler)
        }

        scope.launch {
            while (isActive) {
                delay(TICK_MILLIS)
                try {
                    tick()
                } catch (e: Exception) {
                    Log.e(TAG, "tick failed", e)
                }
            }
        }
    }

    // ---- Sensors -------------------------------------------------------------------------

    override fun onSensorChanged(event: SensorEvent) {
        val wall = System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000
        val epoch = wall / EPOCH_MILLIS * EPOCH_MILLIS
        synchronized(lock) {
            if (epoch < nextEpochStart) return // already scored, or before the session started
            val b = buckets.getOrPut(epoch) { Bucket() }
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> {
                    val (x, y, z) = event.values
                    b.addMag(sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH)
                }
                Sensor.TYPE_HEART_RATE -> {
                    val bpm = event.values[0]
                    if (event.accuracy != SensorManager.SENSOR_STATUS_NO_CONTACT && bpm in 30f..220f) {
                        b.hrSum += bpm
                        b.hrCount++
                    }
                }
                Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT -> {
                    offBody = event.values[0] == 0f
                    if (offBody) b.offBodySeen = true
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    // ---- Epoch processing ----------------------------------------------------------------

    private fun tick() {
        val now = System.currentTimeMillis()
        val analyzer = analyzer ?: return
        val engine = engine ?: return
        val store = AppStore.get(this)
        val occ = AlarmMath.nextSmartOf(store.current.alarms, now)
        activeOccurrence = occ

        // Nothing to wake for and not a manual night: stop quietly.
        if (occ == null && !manual) {
            finishSession(null, null, null)
            stopSelf()
            return
        }
        if (now - startedAt > MAX_SESSION_MILLIS) {
            finishSession(null, null, null)
            stopSelf()
            return
        }

        while (nextEpochStart + EPOCH_MILLIS + GRACE_MILLIS <= now) {
            val summary = synchronized(lock) {
                val b = buckets.remove(nextEpochStart)
                summarize(nextEpochStart, b)
            }
            val epochEnd = nextEpochStart + EPOCH_MILLIS
            nextEpochStart = epochEnd
            val hoursLeft = occ?.let { (it.target - epochEnd) / 3_600_000f } ?: 4f
            val step = analyzer.process(summary, hoursLeft)
            val progress = occ?.let { if (it.windowStart <= now) it.progress(now) else -1f } ?: -1f
            val decision = engine.onEpoch(step.posterior, summary.activityMg, step.features, progress)
            publish(step.record.stage)
            if (decision != null && occ != null) {
                trigger(occ, decision)
                return
            }
        }
        checkpointIfDue(analyzer)
    }

    /** Persist the night every few minutes so a watch restart or process kill does not lose it. */
    private fun checkpointIfDue(analyzer: SleepAnalyzer) {
        val size = analyzer.records.size
        if (size - lastCheckpointSize < CHECKPOINT_EPOCHS) return
        try {
            val records = analyzer.records.toList()
            val occ = activeOccurrence
            SessionStore.get(this).saveCheckpoint(
                SleepSession(
                    start = startedAt,
                    end = records.last().t + EPOCH_MILLIS,
                    epochs = records,
                    alarmTarget = occ?.target,
                    windowStart = occ?.windowStart,
                    deadline = occ?.deadline,
                    wakeStage = records.last().stage,
                    modelVersion = modelVersion,
                ),
            )
            lastCheckpointSize = size
        } catch (e: Exception) {
            Log.w(TAG, "checkpoint failed", e)
        }
    }

    private fun summarize(start: Long, b: Bucket?): EpochSummary {
        if (b == null || b.offBodySeen || offBody) return EpochSummary(start, null, null)
        val activity = if (b.n >= MIN_ACCEL_SAMPLES) {
            var mean = 0.0
            for (i in 0 until b.n) mean += b.mags[i]
            mean /= b.n
            var dev = 0.0
            for (i in 0 until b.n) dev += abs(b.mags[i] - mean)
            (dev / b.n * 1000.0).toFloat()
        } else null
        val hr = if (b.hrCount > 0) (b.hrSum / b.hrCount).toFloat() else null
        return EpochSummary(start, activity, hr)
    }

    private fun trigger(occ: Occurrence, decision: WakeDecision) {
        Log.i(TAG, "Smart wake: ${decision.reason} in ${decision.stage}")
        AlarmRingService.start(this, occ.alarmId, decision.reason, decision.stage, occ.target)
        AlarmScheduler.markHandled(this, occ.alarmId, occ.deadline)
        finishSession(System.currentTimeMillis(), decision.reason, decision.stage)
        stopSelf()
    }

    @Synchronized
    private fun finishSession(wakeAt: Long?, reason: WakeReason?, stage: SleepStage?) {
        if (finished) return
        finished = true
        val analyzer = analyzer ?: return
        Reliability.log(this, "tracking finished: ${reason ?: "stopped"}, ${analyzer.records.size} epochs")
        val records = analyzer.records.toList()
        if (records.size >= MIN_EPOCHS_TO_SAVE) {
            val occ = activeOccurrence
            SessionStore.get(this).save(
                SleepSession(
                    start = startedAt,
                    end = System.currentTimeMillis(),
                    epochs = records,
                    alarmTarget = occ?.target,
                    windowStart = occ?.windowStart,
                    deadline = occ?.deadline,
                    wakeAt = wakeAt,
                    wakeReason = reason,
                    wakeStage = stage ?: records.lastOrNull()?.stage,
                    modelVersion = modelVersion,
                ),
            )
        }
        SessionStore.get(this).clearCheckpoint()
        // Learn a personal night-time heart-rate baseline (exponential moving average across nights).
        val hrEpochs = records.count { it.hr != null }
        val stats = analyzer.hrStats()
        if (hrEpochs >= 60 && stats != null) {
            AppStore.get(this).updateSettings { s ->
                val (median, scale) = stats
                s.copy(
                    baselineHr = s.baselineHr?.let { it * 0.7f + median * 0.3f } ?: median,
                    baselineHrScale = s.baselineHrScale?.let { it * 0.7f + scale * 0.3f } ?: scale,
                )
            }
        }
    }

    override fun onDestroy() {
        finishSession(null, null, null)
        scope.cancel()
        if (::sensorManager.isInitialized) sensorManager.unregisterListener(this)
        if (::sensorThread.isInitialized) sensorThread.quitSafely()
        wakeLock?.let { if (it.isHeld) it.release() }
        _status.value = Status()
        super.onDestroy()
    }

    // ---- UI state & notification -----------------------------------------------------

    private fun publish(stage: SleepStage? = status.value.stage) {
        _status.value = Status(
            running = true,
            since = startedAt,
            manual = manual,
            stage = stage,
            epochs = analyzer?.records?.size ?: 0,
            heartRate = hrSensorActive,
        )
    }

    private fun buildNotification(): Notification {
        val occ = AlarmMath.nextSmartOf(AppStore.get(this).current.alarms, System.currentTimeMillis())
        val fmt = DateFormat.getTimeInstance(DateFormat.SHORT)
        val text = occ?.let { getString(R.string.notif_tracking_window, fmt.format(Date(it.windowStart)), fmt.format(Date(it.deadline))) }
            ?: getString(R.string.notif_tracking_night)
        val open = PendingIntent.getActivity(this, 10, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 11, Intent(this, SleepTrackingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, DawnlightApp.CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_moon)
            .setContentTitle(getString(R.string.notif_tracking_title))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .addAction(R.drawable.ic_stop, getString(R.string.notif_stop), stop)
            .build()
    }

    companion object {
        private const val TAG = "SleepTracking"
        private const val NOTIFICATION_ID = 2
        private const val ACTION_STOP = "com.dawnlight.smartalarm.tracking.STOP"
        private const val ACTION_FINISH = "com.dawnlight.smartalarm.tracking.FINISH"
        private const val EXTRA_MANUAL = "manual"
        private const val EXTRA_REASON = "reason"

        private const val ACCEL_PERIOD_US = 40_000           // 25 Hz
        private const val BATCH_LATENCY_US = 10_000_000      // deliver in 10 s batches
        private const val TICK_MILLIS = 5_000L
        private const val GRACE_MILLIS = 12_000L             // wait for batched samples before scoring an epoch
        private const val MIN_ACCEL_SAMPLES = 100
        private const val MIN_EPOCHS_TO_SAVE = 20
        private const val CHECKPOINT_EPOCHS = 10             // every 5 minutes
        private const val MAX_SESSION_MILLIS = 14 * 3_600_000L

        private val _status = MutableStateFlow(Status())
        val status: StateFlow<Status> get() = _status

        fun hasHeartRatePermission(context: Context): Boolean {
            val perm = if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS
            return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }

        fun start(context: Context, manual: Boolean) {
            try {
                ContextCompat.startForegroundService(
                    context, Intent(context, SleepTrackingService::class.java).putExtra(EXTRA_MANUAL, manual),
                )
            } catch (e: Exception) {
                Log.e(TAG, "Could not start tracking; the hard alarm still rings at the deadline", e)
            }
        }

        fun stop(context: Context) {
            if (!status.value.running) return
            context.startService(Intent(context, SleepTrackingService::class.java).setAction(ACTION_STOP))
        }

        /** Called when the alarm rings for another reason (deadline/exact) so the night is saved. */
        fun finish(context: Context, reason: WakeReason) {
            if (!status.value.running) return
            try {
                context.startService(
                    Intent(context, SleepTrackingService::class.java).setAction(ACTION_FINISH).putExtra(EXTRA_REASON, reason.name),
                )
            } catch (e: Exception) {
                Log.w(TAG, "finish failed", e)
            }
        }
    }
}
