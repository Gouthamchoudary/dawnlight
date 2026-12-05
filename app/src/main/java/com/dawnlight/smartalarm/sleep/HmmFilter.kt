package com.dawnlight.smartalarm.sleep

/**
 * Forward (filtering) pass of a 4-state hidden Markov model over sleep stages.
 *
 * Per-epoch classifiers are noisy; real sleep has strong temporal structure (deep sleep does
 * not jump straight to REM, stages persist for minutes). The filter combines the classifier
 * output with that structure:
 *
 *   predicted(s) = Σ_r posterior(r) · T[r][s]
 *   posterior(s) ∝ predicted(s) · P(s | x) / prior(s)
 *
 * Dividing by the class prior converts the discriminative output into a scaled likelihood
 * (the "hybrid" HMM approach used in speech recognition and sleep staging).
 */
class HmmFilter(
    private val transitions: Array<FloatArray>,
    private val priors: FloatArray,
    initial: FloatArray = floatArrayOf(0.7f, 0.3f, 0f, 0f),
) {
    private val k = priors.size
    var posterior: FloatArray = normalize(initial.copyOf())
        private set

    /** Advances one epoch. Pass null when the epoch had no usable data: the state just diffuses. */
    fun step(classifierProbs: FloatArray?): FloatArray {
        val predicted = FloatArray(k)
        for (r in 0 until k) for (s in 0 until k) predicted[s] += posterior[r] * transitions[r][s]
        if (classifierProbs != null) {
            for (s in 0 until k) {
                val likelihood = classifierProbs[s] / priors[s].coerceAtLeast(1e-3f)
                predicted[s] *= likelihood
            }
        }
        // A small floor keeps the filter able to recover from confident mistakes.
        for (s in 0 until k) predicted[s] = predicted[s].coerceAtLeast(1e-4f)
        posterior = normalize(predicted)
        return posterior.copyOf()
    }

    private fun normalize(p: FloatArray): FloatArray {
        val sum = p.sum()
        if (sum <= 0f) return FloatArray(k) { 1f / k }
        for (i in p.indices) p[i] /= sum
        return p
    }
}
