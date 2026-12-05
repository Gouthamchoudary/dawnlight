package com.dawnlight.smartalarm.sleep

/** The four sleep classes used across the app, in model-output order. */
enum class SleepStage {
    WAKE, LIGHT, DEEP, REM;

    companion object {
        val COUNT = entries.size
    }
}

/** Raw sensor summary for one 30-second epoch. */
data class EpochSummary(
    /** Wall-clock start of the epoch, epoch-millis. */
    val startMillis: Long,
    /** Mean absolute deviation of the acceleration magnitude, in milli-g. Null when no motion samples arrived. */
    val activityMg: Float?,
    /** Mean heart rate over the epoch in bpm. Null when unavailable (permission, off-wrist, sensor gap). */
    val heartRate: Float?,
)

const val EPOCH_MILLIS = 30_000L
