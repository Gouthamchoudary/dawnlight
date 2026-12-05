package com.dawnlight.smartalarm.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * End-to-end check of features → model → HMM → decision on a synthetic night whose
 * ground-truth stages we control.
 */
class SmartWakeSimulationTest {
    private val model = SleepStageModel.fromJson(File("src/main/assets/sleep_model.json").readText())

    private fun synth(stage: SleepStage, rnd: Random): Pair<Float, Float> = when (stage) {
        SleepStage.DEEP -> (1.5f + rnd.nextFloat()) to (52f + rnd.nextFloat() * 1.5f)
        SleepStage.LIGHT -> (3f + rnd.nextFloat() * 4f).let { if (rnd.nextFloat() < 0.15f) 20f else it } to (57f + rnd.nextFloat() * 3f)
        SleepStage.REM -> (2f + rnd.nextFloat() * 1.5f) to (61f + rnd.nextFloat() * 8f)
        SleepStage.WAKE -> (60f + rnd.nextFloat() * 80f) to (70f + rnd.nextFloat() * 6f)
    }

    /** Runs a schedule of (stage, minutes); window = the last [windowEpochs] epochs. */
    private fun run(schedule: List<Pair<SleepStage, Int>>, windowEpochs: Int, seed: Int = 7): Pair<Int, WakeDecision>? {
        val rnd = Random(seed)
        val analyzer = SleepAnalyzer(model)
        val engine = SmartWakeEngine(Sensitivity.BALANCED)
        val truth = schedule.flatMap { (s, min) -> List(min * 2) { s } }
        val total = truth.size
        val windowStart = total - windowEpochs
        truth.forEachIndexed { i, stage ->
            val (act, hr) = synth(stage, rnd)
            val step = analyzer.process(EpochSummary(i * EPOCH_MILLIS, act, hr), (total - i) / 120f)
            val progress = if (i >= windowStart) (i - windowStart).toFloat() / windowEpochs else -1f
            engine.onEpoch(step.posterior, act, step.hrTrend, progress)?.let { return i to it.copy(stage = stage) }
        }
        return null
    }

    @Test fun doesNotWakeDuringDeepSleepButCatchesFollowingLightSleep() {
        // Window opens while the user is in deep sleep, light sleep follows 10 min later.
        val schedule = listOf(
            SleepStage.LIGHT to 40, SleepStage.DEEP to 40, SleepStage.LIGHT to 30, SleepStage.REM to 20,
            SleepStage.DEEP to 20, SleepStage.LIGHT to 20,
        )
        val result = run(schedule, windowEpochs = 60)
        assertNotNull(result)
        val (_, decision) = result!!
        assertTrue("woke in ${decision.stage}", decision.stage != SleepStage.DEEP)
    }

    @Test fun neverTriggersBeforeWindow() {
        val schedule = listOf(SleepStage.LIGHT to 60, SleepStage.WAKE to 10, SleepStage.DEEP to 60)
        // Window is the final 20 min of deep sleep: there is no good moment, the hard deadline must handle it.
        assertNull(run(schedule, windowEpochs = 40))
    }

    @Test fun waitsForWarmUpBeforeDeciding() {
        val e = SmartWakeEngine(Sensitivity.EAGER)
        val awake = floatArrayOf(0.95f, 0.05f, 0f, 0f)
        repeat(SmartWakeEngine.WARMUP_EPOCHS - 1) { assertNull(e.onEpoch(awake, 100f, 1f, 0.5f)) }
        assertNotNull(e.onEpoch(awake, 100f, 1f, 0.5f))
    }

    @Test fun thresholdRelaxesAcrossWindow() {
        val e = SmartWakeEngine(Sensitivity.BALANCED)
        assertTrue(e.threshold(0f) > e.threshold(1f))
        assertEquals(e.threshold(1f), e.threshold(5f), 1e-6f)
    }
}
