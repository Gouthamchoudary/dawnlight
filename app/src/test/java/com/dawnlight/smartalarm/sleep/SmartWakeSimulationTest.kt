package com.dawnlight.smartalarm.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * End-to-end check of features → model → HMM → decision on a synthetic night whose
 * ground-truth stages we control.
 */
class SmartWakeSimulationTest {
    private val model = SleepStageModel.fromJson(File("src/main/assets/sleep_model.json").readText())

    /**
     * Synthetic epochs calibrated to per-stage statistics of the real PSG dataset (ml/, Walch 2019):
     * asleep, wrist motion sits near the ~1 mg sensor floor in every stage (light/REM have a few more
     * small twitches); what separates deep sleep is a very *steady* heart rate, REM a *variable* one.
     */
    private fun synth(stage: SleepStage, rnd: java.util.Random): Pair<Float, Float> {
        val u = rnd.nextFloat()
        return when (stage) {
            SleepStage.DEEP -> (1.0f + 0.4f * u) to (56f + 0.5f * rnd.nextGaussian().toFloat())
            SleepStage.LIGHT -> (if (u < 0.1f) 3f + 3f * rnd.nextFloat() else 1.0f + 0.8f * u) to (56f + 2.5f * rnd.nextGaussian().toFloat())
            SleepStage.REM -> (if (u < 0.1f) 2f + 2f * rnd.nextFloat() else 1.0f + 0.9f * u) to (59f + 4f * rnd.nextGaussian().toFloat())
            SleepStage.WAKE -> (20f + 100f * u) to (66f + 4f * rnd.nextGaussian().toFloat())
        }
    }

    /** Runs a schedule of (stage, minutes); window = the last [windowEpochs] epochs. */
    private fun run(schedule: List<Pair<SleepStage, Int>>, windowEpochs: Int, seed: Int = 7): Pair<Int, WakeDecision>? {
        val rnd = java.util.Random(seed.toLong())
        val analyzer = SleepAnalyzer(model)
        val engine = SmartWakeEngine(Sensitivity.BALANCED)
        val truth = schedule.flatMap { (s, min) -> List(min * 2) { s } }
        val total = truth.size
        val windowStart = total - windowEpochs
        truth.forEachIndexed { i, stage ->
            val (act, hr) = synth(stage, rnd)
            val step = analyzer.process(EpochSummary(i * EPOCH_MILLIS, act, hr), (total - i) / 120f)
            val progress = if (i >= windowStart) (i - windowStart).toFloat() / windowEpochs else -1f
            engine.onEpoch(step.posterior, act, step.features, progress)?.let { return i to it.copy(stage = stage) }
        }
        return null
    }

    @Test fun doesNotWakeDuringDeepSleepButCatchesFollowingLightSleep() {
        // Window opens while the user is in deep sleep, light sleep follows 10 min later.
        val schedule = listOf(
            SleepStage.LIGHT to 40, SleepStage.DEEP to 40, SleepStage.LIGHT to 30, SleepStage.REM to 20,
            SleepStage.DEEP to 20, SleepStage.LIGHT to 20,
        )
        for (seed in 1..10) {
            val result = run(schedule, windowEpochs = 60, seed = seed)
            assertNotNull("seed $seed never woke", result)
            val (_, decision) = result!!
            assertTrue("seed $seed woke in ${decision.stage}", decision.stage != SleepStage.DEEP)
        }
    }

    @Test fun neverTriggersBeforeWindow() {
        val schedule = listOf(SleepStage.LIGHT to 60, SleepStage.WAKE to 10, SleepStage.DEEP to 60)
        // Window is the final 20 min of deep sleep: there is no good moment, the hard deadline must handle it.
        val fired = (1..10).mapNotNull { seed -> run(schedule, windowEpochs = 40, seed = seed)?.let { seed } }
        assertTrue("fired in deep sleep for seeds $fired", fired.isEmpty())
    }

    @Test fun waitsForWarmUpBeforeDeciding() {
        val e = SmartWakeEngine(Sensitivity.EAGER)
        val awake = floatArrayOf(0.95f, 0.05f, 0f, 0f)
        repeat(SmartWakeEngine.WARMUP_EPOCHS - 1) { assertNull(e.onEpoch(awake, 100f, null, 0.5f)) }
        assertNotNull(e.onEpoch(awake, 100f, null, 0.5f))
    }

    @Test fun thresholdRelaxesAcrossWindow() {
        val e = SmartWakeEngine(Sensitivity.BALANCED)
        assertTrue(e.threshold(0f) > e.threshold(1f))
        assertEquals(e.threshold(1f), e.threshold(5f), 1e-6f)
    }
}
