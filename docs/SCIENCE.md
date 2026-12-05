# The science behind Dawnlight

## 1. Why *when* you wake matters

Sleep cycles through stages roughly every 80–110 minutes: light NREM (N1/N2), deep slow-wave
sleep (N3), and REM. Deep sleep dominates the first third of the night; REM periods grow longer
toward morning.

Waking up produces **sleep inertia** — grogginess and impaired thinking that can last from minutes
to over an hour. Its severity depends strongly on the stage you are woken from:

* Awakening from **slow-wave (N3) sleep** produces the strongest and longest inertia.
* Awakening from **N1/N2** produces the least.
* **REM** awakenings fall in between; dream recall is high but performance is usually closer to N2
  than to N3.

References: Tassi & Muzet, *Sleep inertia*, Sleep Med Rev 2000;4(4):341–353 ·
Hilditch & McHill, *Sleep inertia: current insights*, Nat Sci Sleep 2019;11:155–165.

So the goal is: **inside the window you allow, never ring in deep sleep; prefer light sleep,
the end of a REM period, or a spontaneous micro-arousal.** Dawnlight weights the stages for its
"good moment" score as: awake 1.0 · light 1.0 · REM 0.6 · deep 0.

## 2. What a watch can sense

Polysomnography (EEG) is the gold standard. A wrist device sees two proxies:

| Signal | Light sleep | Deep sleep | REM | Awake |
|---|---|---|---|---|
| Wrist movement | occasional small movements | very still | still (muscle atonia), brief twitches | frequent, large |
| Heart rate | near night median | lowest, very regular | higher, irregular | high, rising |

Actigraphy alone separates sleep from wake well (Cole et al., *Sleep* 1992;15(5):461–469) but
struggles with stages. Adding PPG heart rate significantly improves staging (Walch et al.,
*Sleep* 2019;42(12):zsz180).

## 3. The pipeline on the watch

1. **Sampling.** Accelerometer at 25 Hz and optical heart rate, delivered in 10-s batches.
2. **Epochs.** Every 30 s (the PSG standard) Dawnlight computes 8 causal features — see
   [`FeatureExtractor.kt`](../app/src/main/java/com/dawnlight/smartalarm/sleep/FeatureExtractor.kt).
   Heart rate is normalised against your *own* running night median, robust to outliers, and
   seeded by a personal baseline learned over previous nights.
3. **Classifier.** Multinomial logistic regression → P(wake, light, deep, REM).
4. **Temporal model.** A hybrid hidden-Markov forward filter combines the classifier with a
   learned stage-transition matrix (stages persist; deep sleep rarely jumps to REM), removing
   single-epoch noise without needing future data.
5. **Decision.** [`SmartWakeEngine`](../app/src/main/java/com/dawnlight/smartalarm/sleep/SmartWakeEngine.kt)
   rings when any of these holds inside the window:
   * you have clearly been awake for a minute;
   * a natural arousal: a movement burst after ≥ 2 min of stillness, with heart rate rising;
   * the "good moment" score has exceeded a threshold for two consecutive epochs **and**
     P(deep) < 0.2.

   A physiological guard vetoes all of these if the last 2 minutes contained the deep-sleep
   signature — a very steady heart rate while lying still. In the PSG data that signature covers 60 %
   of deep-sleep epochs but only 23 % of light and 5 % of REM epochs, so it protects against classifier
   mistakes at little cost.

   The threshold relaxes linearly across the window (0.80 → 0.55 for *Balanced*), so Dawnlight
   holds out for an excellent moment early and accepts a good one late.
6. **Guarantee.** Independently, `AlarmManager.setAlarmClock` fires at the end of the window.
   If the watch is off-wrist, sensors fail or no good moment occurs, you still wake on time.

## 4. Training

[`ml/train.py`](../ml/train.py) trains the classifier and transition matrix on the PhysioNet
*sleep-accel* dataset (Walch et al. 2019, 31 PSG-scored nights) with subject-wise
cross-validation and a heart-rate-dropout augmentation so the same model works motion-only.
It reports the metric that matters for an alarm: *how often an epoch judged "safe to wake" is
actually deep sleep.*

### Results (subject-wise 5-fold cross-validation, 31 nights, 25 538 epochs)

| | Accuracy | Cohen's κ | Light recall | Deep recall | REM recall |
|---|---|---|---|---|---|
| Hand-set prior (v0.1) | 32 % | 0.18 | 0 % | 85 % | 73 % |
| **Trained, heart rate + motion** (shipped) | **54 %** | **0.33** | 47 % | 70 % | 60 % |
| Trained, motion only (no HR permission) | 40 % | 0.19 | 28 % | 65 % | 50 % |

Four-class staging from a wrist is hard; κ ≈ 0.3 is in line with published consumer-wearable
results. The alarm only needs the easier question "is now a bad moment?".

**Smart-alarm replay** — the full engine run on each *unseen* night with a 30-minute window ending
at the end of the recording:

| Stage you are woken in | Awake | Light | Deep | REM |
|---|---|---|---|---|
| Plain alarm at the set time | 29 % | 39 % | **3 %** | 29 % |
| Dawnlight (HR + motion) | 16 % | **55 %** | **0 %** | 29 % |
| Dawnlight (motion only) | 16 % | 52 % | 0 % | 32 % |

Dawnlight fired inside the window on 97 % of nights, on average 16 minutes before the set time.
Caveat: these are 31 lab nights. Deep sleep is already rare at the end of a night, so the absolute
gain over a plain alarm is modest on average; it matters most on the mornings you would otherwise
be pulled out of deep sleep.

**A calibration lesson.** The first training run reached only κ = 0.18 because the classifier was
class-balanced *and* the HMM divided by class priors — correcting twice and suppressing light
sleep entirely. The hybrid HMM needs prior-calibrated posteriors; `train.py` now trains without
balancing (or exports uniform priors with `--balanced`).

## 5. Limitations (honest ones)

* Wrist-based staging is an estimate: consumer wearables typically reach roughly 60–70 %
  four-class epoch accuracy against PSG, worse for distinguishing light vs REM. The alarm only
  needs the coarser question "deep or not", which is easier.
* Training data comes from one lab night per person on a different watch model; personal
  baselines reduce, but do not eliminate, the domain gap.
* Dawnlight is not a medical device.
