# Dawnlight ML pipeline

Trains the on-watch sleep-stage model from public polysomnography (PSG) data and exports
`app/src/main/assets/sleep_model.json`.

## Data

[Walch et al., *Sleep* 2019](https://doi.org/10.1093/sleep/zsz180) recorded 31 people wearing an
Apple Watch (raw accelerometer + PPG heart rate) during a lab night scored by PSG. The dataset is
published on PhysioNet: [sleep-accel 1.0.0](https://physionet.org/content/sleep-accel/1.0.0/).
`train.py` downloads it in parallel from PhysioNet's AWS Open Data mirror
(`physionet-open.s3.amazonaws.com`, ~2.2 GB of text) to `ml/data/` (git-ignored). Check the PhysioNet page for its licence and
cite the paper if you redistribute a model.

## Run

```bash
cd ml
python -m venv .venv
.venv\Scripts\activate        # Windows  (macOS/Linux: source .venv/bin/activate)
pip install -r requirements.txt
python train.py --install     # evaluates with subject-wise CV, then writes the app asset
```

## Model

| Stage | What | Why |
|---|---|---|
| Features | 8 causal features per 30-s epoch (`features.py` ≡ `FeatureExtractor.kt`) | Activity (mean abs. deviation of acceleration magnitude), 5-min activity, stillness duration, night-normalised HR, HR variability, HR trend, HR availability, time-to-alarm |
| Classifier | Multinomial logistic regression (prior-calibrated, so the HMM can divide the priors out) | Tiny, interpretable, runs in microseconds on a watch; within a few points of RF/NN in Walch et al. |
| Smoothing | Hybrid HMM forward filter with learned 30-s transition matrix | Sleep stages persist and follow each other in a structured way; filtering removes single-epoch noise without needing future data |
| Augmentation | Every night is duplicated with heart rate removed | The same model degrades gracefully to motion-only if the HR permission is denied or the sensor drops out |

Reported metrics: accuracy, Cohen's κ, per-class recall, and the alarm-relevant
**deep-sleep rate among "safe to wake" epochs** — the probability that the app would ring during
deep sleep.

If you change a feature, change it in **both** `features.py` and `FeatureExtractor.kt`, then retrain.
