package com.dawnlight.smartalarm.sleep

import kotlinx.serialization.Serializable

@Serializable
enum class Sensitivity { GENTLE, BALANCED, EAGER }

@Serializable
enum class WakeReason { LIGHT_SLEEP, REM_EXIT, AROUSAL, ALREADY_AWAKE, DEADLINE, EXACT, SNOOZE, TEST }

data class WakeDecision(val reason: WakeReason, val stage: SleepStage)

/**
 * Decides, epoch by epoch, whether *now* is a good moment to wake the user.
 *
 * Grounding:
 *  - Sleep inertia is strongest after awakening from slow-wave (N3, "deep") sleep and weakest
 *    from N1/N2 ("light") sleep; REM awakenings sit in between (Tassi & Muzet 2000; Hilditch &
 *    McHill 2019). We therefore score  wake + light at full weight, REM partially, deep at zero.
 *  - Spontaneous movement bursts after a still period mark micro-arousals / stage transitions,
 *    the moment actigraphy-based smart alarms target.
 *  - The acceptance threshold relaxes linearly across the window (an "urgency" schedule), so the
 *    alarm prefers an excellent moment early but accepts a good one late. The hard deadline is
 *    always enforced separately by AlarmManager, so a missed decision can never skip the alarm.
 */
class SmartWakeEngine(private val sensitivity: Sensitivity = Sensitivity.BALANCED) {
    private var qualifying = 0
    private var awakeRun = 0
    private var observed = 0
    private var sinceDeepSignature = Int.MAX_VALUE
    private val recentActivity = ArrayDeque<Float>()

    /**
     * @param posterior HMM-filtered stage probabilities (WAKE, LIGHT, DEEP, REM), or null if no data this epoch.
     * @param activityMg current epoch activity, or null.
     * @param features  this epoch's [FeatureExtractor] vector, or null.
     * @param progress  0 at window start … 1 at deadline; < 0 before the window.
     */
    fun onEpoch(posterior: FloatArray?, activityMg: Float?, features: FloatArray?, progress: Float): WakeDecision? {
        val hasHr = features != null && features[6] > 0.5f
        val hrTrend = if (hasHr) features!![5] else null
        // Physiological guard: a very steady heart rate while lying still is the signature of deep
        // (slow-wave) sleep. In the PSG data this blocks 60% of deep epochs but only 23% of light and
        // 5% of REM epochs, so it costs little and protects against classifier mistakes.
        val steadyNow = hasHr && features!![4] < STEADY_HR_VAR && features[2] >= 0.5f
        if (posterior != null) sinceDeepSignature = if (steadyNow) 0 else (sinceDeepSignature + 1).coerceAtMost(1000)
        // Look back: a deep-sleep signature anywhere in the last 2 minutes blocks a wake.
        val deepSignature = sinceDeepSignature < DEEP_LOOKBACK
        val wasStill = recentActivity.size >= 4 && recentActivity.takeLast(4).all { it < FeatureExtractor.ACTIVE_MG }
        if (activityMg != null) {
            recentActivity.addLast(activityMg)
            while (recentActivity.size > 12) recentActivity.removeFirst()
        }
        if (posterior == null) {
            qualifying = 0
            return null
        }
        observed++
        val pWake = posterior[SleepStage.WAKE.ordinal]
        val pLight = posterior[SleepStage.LIGHT.ordinal]
        val pDeep = posterior[SleepStage.DEEP.ordinal]
        val pRem = posterior[SleepStage.REM.ordinal]

        awakeRun = if (pWake >= 0.7f) awakeRun + 1 else 0
        val score = pWake + pLight + REM_WEIGHT * pRem
        val threshold = threshold(progress)
        qualifying = if (score >= threshold && pDeep < MAX_DEEP && !deepSignature) qualifying + 1 else 0

        if (progress < 0f || progress > 1f) return null
        // Warm-up: never decide on the first few minutes of data (the HMM has not settled yet).
        if (observed < WARMUP_EPOCHS) return null

        // 1. Already awake for a minute: ring now, there is nothing to protect.
        if (awakeRun >= 2) return WakeDecision(WakeReason.ALREADY_AWAKE, SleepStage.WAKE)

        // 2. Natural arousal: a clear movement burst after stillness, heart rate rising (or unknown).
        val burst = activityMg != null && activityMg >= AROUSAL_MG && wasStill
        if (burst && pDeep < MAX_DEEP && !deepSignature && (hrTrend == null || hrTrend > 0.5f)) {
            return WakeDecision(WakeReason.AROUSAL, if (pRem > pLight) SleepStage.REM else SleepStage.LIGHT)
        }

        // 3. Sustained light-sleep (or REM-exit) evidence.
        if (qualifying >= CONSECUTIVE) {
            val stage = SleepStage.entries[posterior.indices.maxBy { posterior[it] }]
            val reason = if (stage == SleepStage.REM) WakeReason.REM_EXIT else WakeReason.LIGHT_SLEEP
            return WakeDecision(reason, if (stage == SleepStage.DEEP) SleepStage.LIGHT else stage)
        }
        return null
    }

    fun threshold(progress: Float): Float {
        val (start, end) = when (sensitivity) {
            Sensitivity.GENTLE -> 0.88f to 0.65f
            Sensitivity.BALANCED -> 0.80f to 0.55f
            Sensitivity.EAGER -> 0.70f to 0.45f
        }
        val p = progress.coerceIn(0f, 1f)
        return start + (end - start) * p
    }

    companion object {
        const val REM_WEIGHT = 0.6f
        const val MAX_DEEP = 0.2f
        const val AROUSAL_MG = 40f
        const val CONSECUTIVE = 2
        /** hr_var below this (robust units) with stillness ≥ 0.5 = deep-sleep signature. */
        const val STEADY_HR_VAR = 0.3f
        const val DEEP_LOOKBACK = 4
        /** 3 minutes of valid epochs before any smart decision. */
        const val WARMUP_EPOCHS = 6
    }
}
