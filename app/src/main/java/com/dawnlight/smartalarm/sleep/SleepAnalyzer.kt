package com.dawnlight.smartalarm.sleep

import kotlinx.serialization.Serializable

@Serializable
data class EpochRecord(
    val t: Long,
    val stage: SleepStage,
    /** Posterior probabilities WAKE, LIGHT, DEEP, REM. */
    val p: List<Float>,
    val act: Float? = null,
    val hr: Float? = null,
)

/** Feature extraction → classifier → HMM, for one night. */
class SleepAnalyzer(
    private val model: SleepStageModel,
    baselineHrMedian: Float? = null,
    baselineHrScale: Float? = null,
) {
    private val features = FeatureExtractor(baselineHrMedian, baselineHrScale)
    private val hmm = HmmFilter(model.transitions, model.priors)
    val records = ArrayList<EpochRecord>()

    data class Step(val record: EpochRecord, val posterior: FloatArray?, val hrTrend: Float?)

    fun process(epoch: EpochSummary, hoursUntilTarget: Float): Step {
        val x = features.next(epoch, hoursUntilTarget)
        val probs = x?.let { model.predict(it) }
        val posterior = hmm.step(probs)
        val stage = SleepStage.entries[posterior.indices.maxBy { posterior[it] }]
        val rec = EpochRecord(epoch.startMillis, stage, posterior.toList(), epoch.activityMg, epoch.heartRate)
        records.add(rec)
        val hrTrend = if (x != null && x[6] > 0.5f) x[5] else null
        return Step(rec, if (x != null) posterior else null, hrTrend)
    }

    fun hrStats(): Pair<Float, Float>? = features.hrStats()
}
