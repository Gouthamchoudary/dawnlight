package com.dawnlight.smartalarm

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import com.dawnlight.smartalarm.alarm.Reliability
import com.dawnlight.smartalarm.sleep.SleepStageModel

class DawnlightApp : Application() {

    /** The sleep-stage model, loaded once from assets. */
    val sleepModel: SleepStageModel by lazy {
        assets.open(MODEL_ASSET).bufferedReader().use { SleepStageModel.fromJson(it.readText()) }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALARM, getString(R.string.channel_alarm), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null) // the ring service plays sound and vibration itself, with a gentle ramp
                enableVibration(false)
                setBypassDnd(true)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_TRACKING, getString(R.string.channel_tracking), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
        try {
            sleepModel
        } catch (e: Exception) {
            Log.e("DawnlightApp", "Sleep model failed to load", e)
        }
        // Whenever the process starts: recover an interrupted night, catch a missed alarm, re-arm everything.
        Reliability.recoverOnStart(this, "process")
    }

    companion object {
        const val CHANNEL_ALARM = "alarm"
        const val CHANNEL_TRACKING = "tracking"
        const val MODEL_ASSET = "sleep_model.json"
    }
}
