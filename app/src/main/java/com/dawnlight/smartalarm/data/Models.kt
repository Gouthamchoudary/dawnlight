package com.dawnlight.smartalarm.data

import com.dawnlight.smartalarm.sleep.EpochRecord
import com.dawnlight.smartalarm.sleep.Sensitivity
import com.dawnlight.smartalarm.sleep.SleepStage
import com.dawnlight.smartalarm.sleep.WakeReason
import kotlinx.serialization.Serializable

@Serializable
enum class WindowMode {
    /** Window ends at the set time: never wakes you later. */
    BEFORE,
    /** Window spans the set time ± size. */
    AROUND,
}

@Serializable
data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val label: String = "",
    val enabled: Boolean = true,
    /** ISO day-of-week values (1 = Monday … 7 = Sunday). Empty = one-shot. */
    val days: Set<Int> = emptySet(),
    /** 0 = exact alarm. */
    val windowMinutes: Int = 20,
    val windowMode: WindowMode = WindowMode.BEFORE,
    val vibrate: Boolean = true,
    val sound: Boolean = true,
    val snoozeMinutes: Int = 9,
    /** Occurrences whose deadline is ≤ this instant have already rung. */
    val handledUntil: Long = 0L,
) {
    val isSmart: Boolean get() = windowMinutes > 0
}

@Serializable
data class Settings(
    val preRollMinutes: Int = 40,
    val sensitivity: Sensitivity = Sensitivity.BALANCED,
    val onboardingDone: Boolean = false,
    /** Personal night-time HR baseline, learned across nights. */
    val baselineHr: Float? = null,
    val baselineHrScale: Float? = null,
)

@Serializable
data class AppData(
    val alarms: List<Alarm> = emptyList(),
    val settings: Settings = Settings(),
    val nextId: Int = 1,
)

@Serializable
data class SleepSession(
    val start: Long,
    val end: Long,
    val epochs: List<EpochRecord>,
    val alarmTarget: Long? = null,
    val windowStart: Long? = null,
    val deadline: Long? = null,
    val wakeAt: Long? = null,
    val wakeReason: WakeReason? = null,
    val wakeStage: SleepStage? = null,
    val modelVersion: String = "",
    /** True when the night was cut short (watch restarted or app killed) and recovered from a checkpoint. */
    val interrupted: Boolean = false,
)
