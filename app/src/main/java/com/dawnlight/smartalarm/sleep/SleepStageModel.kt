package com.dawnlight.smartalarm.sleep

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.exp

/**
 * Multinomial logistic regression over [FeatureExtractor] features, plus the HMM parameters
 * used by [HmmFilter]. Parameters are loaded from `assets/sleep_model.json`, which is produced
 * by `ml/train.py` (see ml/README.md). A physiology-informed default ships with the app.
 */
@Serializable
data class SleepModelSpec(
    val version: String,
    val source: String,
    val features: List<String>,
    val classes: List<String>,
    /** Standardisation applied before the linear layer: (x - mean) / scale. */
    val mean: List<Float>,
    val scale: List<Float>,
    /** [class][feature] weights. */
    val weights: List<List<Float>>,
    val bias: List<Float>,
    /** Class frequencies in training data; used to turn posteriors into HMM likelihoods. */
    val priors: List<Float>,
    /** Row-stochastic 30-s transition matrix [from][to]. */
    val transitions: List<List<Float>>,
)

class SleepStageModel(val spec: SleepModelSpec) {
    private val k = SleepStage.COUNT
    private val n = FeatureExtractor.FEATURE_COUNT

    init {
        require(spec.features == FeatureExtractor.FEATURE_NAMES) {
            "Model features ${spec.features} do not match extractor ${FeatureExtractor.FEATURE_NAMES}"
        }
        require(spec.classes == SleepStage.entries.map { it.name }) { "Unexpected class order ${spec.classes}" }
        require(spec.weights.size == k && spec.weights.all { it.size == n })
        require(spec.bias.size == k && spec.priors.size == k && spec.mean.size == n && spec.scale.size == n)
        require(spec.transitions.size == k && spec.transitions.all { it.size == k })
    }

    private val w = Array(k) { c -> FloatArray(n) { spec.weights[c][it] } }
    private val b = FloatArray(k) { spec.bias[it] }
    private val mu = FloatArray(n) { spec.mean[it] }
    private val sd = FloatArray(n) { spec.scale[it].takeIf { s -> s > 1e-6f } ?: 1f }
    val priors = FloatArray(k) { spec.priors[it] }
    val transitions = Array(k) { r -> FloatArray(k) { spec.transitions[r][it] } }

    /** P(stage | features) for the current epoch alone. */
    fun predict(x: FloatArray): FloatArray {
        val logits = FloatArray(k) { c ->
            var z = b[c]
            for (i in 0 until n) z += w[c][i] * ((x[i] - mu[i]) / sd[i])
            z
        }
        return softmax(logits)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun fromJson(text: String): SleepStageModel = SleepStageModel(json.decodeFromString(SleepModelSpec.serializer(), text))

        fun softmax(z: FloatArray): FloatArray {
            val m = z.max()
            val e = FloatArray(z.size) { exp(z[it] - m) }
            val s = e.sum()
            for (i in e.indices) e[i] /= s
            return e
        }
    }
}
