package com.dawnlight.smartalarm.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SleepModelTest {
    private val model = SleepStageModel.fromJson(File("src/main/assets/sleep_model.json").readText())

    @Test fun shippedModelLoadsAndTransitionsAreStochastic() {
        model.transitions.forEach { row -> assertEquals(1f, row.sum(), 1e-3f) }
        assertEquals(1f, model.priors.sum(), 1e-3f)
    }

    @Test fun predictionsAreProbabilities() {
        val p = model.predict(FloatArray(FeatureExtractor.FEATURE_COUNT) { 0.3f })
        assertEquals(1f, p.sum(), 1e-4f)
        assertTrue(p.all { it in 0f..1f })
    }

    @Test fun movementLooksAwakeStillnessLooksAsleep() {
        val moving = floatArrayOf(4.5f, 4.0f, 0f, 1.5f, 1f, 1f, 1f, 0.2f)
        val still = floatArrayOf(1.0f, 1.0f, 1f, -1.2f, 0.2f, -0.2f, 1f, 0.8f)
        assertTrue(model.predict(moving)[SleepStage.WAKE.ordinal] > 0.5f)
        assertTrue(model.predict(still)[SleepStage.WAKE.ordinal] < 0.1f)
        assertTrue(model.predict(still)[SleepStage.DEEP.ordinal] > model.predict(moving)[SleepStage.DEEP.ordinal])
    }

    @Test fun featureExtractorSkipsEpochsWithoutMotion() {
        val fx = FeatureExtractor()
        assertNull(fx.next(EpochSummary(0, null, 60f), 4f))
        assertNotNull(fx.next(EpochSummary(0, 3f, 60f), 4f))
    }

    @Test fun featureExtractorIsRobustToMissingHeartRate() {
        val fx = FeatureExtractor()
        val f = fx.next(EpochSummary(0, 3f, null), 4f)!!
        assertEquals(0f, f[3]); assertEquals(0f, f[6])
    }

    @Test fun hrZReflectsDeviationFromRunningMedian() {
        val fx = FeatureExtractor()
        repeat(30) { fx.next(EpochSummary(it * EPOCH_MILLIS, 2f, 55f + (it % 3)), 4f) }
        val high = fx.next(EpochSummary(31 * EPOCH_MILLIS, 2f, 75f), 4f)!!
        assertTrue("hr_z=${high[3]}", high[3] > 2f)
    }

    @Test fun hmmSmoothsSingleOutliers() {
        val hmm = HmmFilter(model.transitions, model.priors, floatArrayOf(0f, 0f, 1f, 0f))
        repeat(10) { hmm.step(floatArrayOf(0.02f, 0.18f, 0.75f, 0.05f)) }
        // One noisy epoch claiming WAKE should not flip a confident deep-sleep state.
        val p = hmm.step(floatArrayOf(0.6f, 0.3f, 0.05f, 0.05f))
        assertTrue("deep=${p[2]}", p[SleepStage.DEEP.ordinal] > p[SleepStage.WAKE.ordinal])
    }
}
