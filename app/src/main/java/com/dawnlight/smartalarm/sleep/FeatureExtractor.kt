package com.dawnlight.smartalarm.sleep

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Turns a stream of [EpochSummary] into model features. Strictly causal: every feature
 * only uses the current and past epochs, so live inference matches offline training.
 *
 * Feature definitions are mirrored 1:1 in `ml/features.py`. If you change anything here,
 * change it there and retrain.
 *
 *  0 act        ln(1 + activity), activity = mean |a - mean(a)| of the acceleration magnitude in milli-g
 *  1 act_win    ln(1 + mean activity over the last 10 epochs)       (5 min)
 *  2 still      epochs since activity > ACTIVE_MG, capped at 60, / 60 (0..1, 30 min)
 *  3 hr_z       (hr - running median) / robust scale, clipped ±5
 *  4 hr_var     std of the last 10 HR epochs / robust scale, clipped 0..5
 *  5 hr_trend   (mean of last 2 HR epochs - mean of previous 8) / robust scale, clipped ±5
 *  6 hr_present 1 if this epoch has a heart rate, else 0
 *  7 night_left hours until the alarm target (end of recording in training), clipped 0..8, / 8
 */
class FeatureExtractor(
    private val baselineHrMedian: Float? = null,
    private val baselineHrScale: Float? = null,
) {
    private val activity = ArrayDeque<Float>()
    private val hrRecent = ArrayDeque<Float>()
    private val hrAll = ArrayList<Float>()
    private var epochsSinceActive = MAX_STILL
    private var cachedStats: Pair<Float, Float>? = null

    /** Returns the feature vector, or null if the epoch carries no motion data (it is then skipped). */
    fun next(epoch: EpochSummary, hoursUntilTarget: Float): FloatArray? {
        val act = epoch.activityMg ?: return null
        activity.addLast(act)
        while (activity.size > WINDOW) activity.removeFirst()
        epochsSinceActive = if (act > ACTIVE_MG) 0 else min(epochsSinceActive + 1, MAX_STILL)

        val hr = epoch.heartRate
        if (hr != null) {
            hrAll.add(hr)
            cachedStats = null
            hrRecent.addLast(hr)
            while (hrRecent.size > WINDOW) hrRecent.removeFirst()
        }

        val f = FloatArray(FEATURE_COUNT)
        f[0] = ln(1f + act)
        f[1] = ln(1f + activity.average().toFloat())
        f[2] = epochsSinceActive / MAX_STILL.toFloat()

        val stats = hrStats()
        if (hr != null && stats != null) {
            val (median, scale) = stats
            f[3] = ((hr - median) / scale).coerceIn(-5f, 5f)
            f[4] = (std(hrRecent) / scale).coerceIn(0f, 5f)
            f[5] = if (hrRecent.size >= 4) {
                val list = hrRecent.toList()
                val last = list.takeLast(2).average().toFloat()
                val prev = list.dropLast(2).takeLast(8).average().toFloat()
                ((last - prev) / scale).coerceIn(-5f, 5f)
            } else 0f
            f[6] = 1f
        }
        f[7] = hoursUntilTarget.coerceIn(0f, 8f) / 8f
        return f
    }

    /** Running robust HR statistics: (median, 1.4826 * MAD floored at MIN_SCALE). */
    fun hrStats(): Pair<Float, Float>? {
        cachedStats?.let { return it }
        val baseline = if (baselineHrMedian != null && baselineHrScale != null) {
            baselineHrMedian to max(baselineHrScale, MIN_SCALE)
        } else null
        val result = when {
            hrAll.size >= MIN_HR_EPOCHS -> {
                val sorted = hrAll.sorted()
                val median = median(sorted)
                val mad = median(hrAll.map { abs(it - median) }.sorted())
                median to max(1.4826f * mad, MIN_SCALE)
            }
            baseline != null -> baseline
            hrAll.isNotEmpty() -> {
                val median = median(hrAll.sorted())
                median to DEFAULT_SCALE
            }
            else -> null
        }
        cachedStats = result
        return result
    }

    companion object {
        const val FEATURE_COUNT = 8
        val FEATURE_NAMES = listOf("act", "act_win", "still", "hr_z", "hr_var", "hr_trend", "hr_present", "night_left")
        const val WINDOW = 10
        const val MAX_STILL = 60
        const val ACTIVE_MG = 12f
        const val MIN_HR_EPOCHS = 20
        const val MIN_SCALE = 2f
        const val DEFAULT_SCALE = 4f

        fun median(sorted: List<Float>): Float {
            if (sorted.isEmpty()) return 0f
            val m = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[m] else (sorted[m - 1] + sorted[m]) / 2f
        }

        fun std(values: Collection<Float>): Float {
            if (values.size < 2) return 0f
            val mean = values.average()
            val v = values.sumOf { (it - mean) * (it - mean) } / values.size
            return sqrt(v).toFloat()
        }
    }
}
