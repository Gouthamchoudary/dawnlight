<div align="center">

<img src="docs/assets/icon.png" width="112" alt="Dawnlight icon" />

# Dawnlight — Smart Wake Alarm for Wear OS

**Wake in light sleep, not deep sleep.**
A science-based smart alarm that runs entirely on your watch.

[![Android CI](https://github.com/Gouthamchoudary/dawnlight/actions/workflows/android.yml/badge.svg)](https://github.com/Gouthamchoudary/dawnlight/actions/workflows/android.yml)
![Wear OS 3+](https://img.shields.io/badge/Wear%20OS-3%2B-4C5BD4)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-B9A8FF)
![License: MIT](https://img.shields.io/badge/license-MIT-FFB37A)

</div>

<p align="center">
  <a href="docs/Dawnlight_launch.mp4">
    <img src="docs/assets/launch-preview.gif" width="640" alt="Dawnlight launch video — click to play with sound" />
  </a>
  <br/>
  <sub>▶ <a href="docs/Dawnlight_launch.mp4"><b>Watch the 44-second launch video with sound</b></a></sub> &nbsp;·&nbsp; <sub>📄 <a href="docs/Dawnlight_deck.pdf"><b>Read the 10-slide deck</b></a></sub>
</p>

<p align="center">
  <img src="docs/assets/screen-home.png" width="180" alt="Home" />
  <img src="docs/assets/screen-edit.png" width="180" alt="Alarm editor" />
  <img src="docs/assets/screen-tracking.png" width="180" alt="Live tracking" />
  <img src="docs/assets/screen-ring.png" width="180" alt="Smart wake" />
</p>

---

Set **7:00 with a 20-minute window** and Dawnlight wakes you somewhere between 6:40 and 7:00, at
the moment you are lightest asleep. Need to be up at exactly 6:00? Choose **Exact** and it behaves
like a normal alarm. You can also let the window straddle the time (**± mode**: 6:50–7:10).

## Features

- 🌅 **Smart wake windows** — 10, 15, 20, 30 or 45 min; *only earlier* or *either side (±)*
- ⏰ **Exact alarms** when precision matters
- 🧠 **On-watch sleep staging** — motion + heart rate → logistic-regression classifier → hidden Markov model
- 🛡️ **Never skips an alarm** — a hard `AlarmClock` alarm always fires at the end of the window
- 📈 **Last-night hypnogram** — your stages, the window and the exact wake moment
- 🫀 **Personal baseline** — learns your night-time heart rate across nights
- 🌊 **Gentle wake** — vibration and sound ramp up over 45 s
- 🔁 Repeat days, snooze, vibration / sound toggles, next-alarm **tile**
- 🔒 **Private** — no internet permission, no account; all data stays on the watch

## How it decides

```
 wrist motion (25 Hz) ─┐
                       ├─► 30-s epoch features ─► classifier ─► HMM filter ─► P(wake, light, deep, REM)
 heart rate ───────────┘                                                         │
                                                                                 ▼
             inside the window: ring at the first good moment  ◄── SmartWakeEngine
             (light sleep · end of REM · natural stir · already awake; never deep sleep)
             end of window: ring anyway  ◄── AlarmManager.setAlarmClock
```

Waking from deep (slow-wave) sleep causes the worst grogginess — *sleep inertia* — while light
sleep causes the least. Full write-up with references: **[docs/SCIENCE.md](docs/SCIENCE.md)**.
System design: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**.

## Build & install

Requirements: Android Studio (Ladybug or newer, provides JDK 21) or JDK 17+, Android SDK 36.

```powershell
git clone https://github.com/Gouthamchoudary/dawnlight.git
cd dawnlight
.\gradlew.bat testDebugUnitTest assembleDebug
```

Install on a watch connected over ADB (Wi-Fi debugging or USB):

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

On first launch, grant **Notifications**, **Heart rate**, **Background heart rate** and
**Full-screen alarm**. Then add an alarm and either let Dawnlight start monitoring automatically
(40 min before the window, configurable) or tap **Going to sleep** to track the whole night.

Tested on a OnePlus Watch 2R (Wear OS 5 / Android 14). Works on any Wear OS 3+ watch with an
accelerometer; heart rate is optional but strongly improves accuracy.

## The model

The shipped model is trained on real polysomnography (Walch et al. 2019, 31 lab nights) and
evaluated on nights it never saw:

| Stage you are woken in | Awake | Light | Deep | REM |
|---|---|---|---|---|
| Plain alarm | 29 % | 39 % | 3 % | 29 % |
| **Dawnlight** | 16 % | **55 %** | **0 %** | 29 % |

Details, staging accuracy and caveats in [docs/SCIENCE.md](docs/SCIENCE.md#results-subject-wise-5-fold-cross-validation-31-nights-25-538-epochs).
To retrain (downloads ~2.2 GB from PhysioNet's AWS mirror):

```powershell
cd ml
python -m venv .venv; .venv\Scripts\activate
pip install -r requirements.txt
python train.py --install
```

See [ml/README.md](ml/README.md).

## Why not read OnePlus Health / Google Fit / Health Connect?

Those apps compute sleep stages *after* the night and sync them later; third-party apps cannot read
live sleep stages from them on the watch. A smart alarm has to decide in real time, so Dawnlight
reads the raw sensors itself — the same approach every serious smart-alarm app uses. (A phone
companion that imports past nights from Health Connect for personalisation is on the roadmap.)

## Project layout

```
app/src/main/java/com/dawnlight/smartalarm/
  sleep/     features, model, HMM, wake engine (pure Kotlin, unit-tested)
  alarm/     occurrence maths, scheduler, receivers
  service/   SleepTrackingService (FGS health), AlarmRingService (FGS systemExempted)
  ui/        Wear Compose Material 3 screens and theme
  tile/      next-alarm tile
ml/          training pipeline (Python)
docs/        science, architecture, privacy policy, Play Store guide
fastlane/    store listing text
```

## Publishing

Step-by-step Play Console checklist (signing, Wear OS track, declarations for health
permissions, exact alarms, full-screen intents, foreground service types):
**[docs/PLAY_STORE.md](docs/PLAY_STORE.md)**. Privacy policy: [docs/PRIVACY.md](docs/PRIVACY.md).

## Roadmap

- Phone companion: Health Connect import of past nights for personal cycle-length priors
- Watch-face complication
- On-device fine-tuning of the classifier from your own nights
- Localisation

## Acknowledgements

- Walch, Huang, Forger & Goldstein — *Sleep stage prediction with raw acceleration and
  photoplethysmography heart rate data derived from a consumer wearable device*, Sleep 2019, and
  their open dataset and [sleep_classifiers](https://github.com/ojwalch/sleep_classifiers) code,
  which inspired the feature design.
- Cole & Kripke (1992) for the actigraphy foundations.
- Material Symbols icons (Apache 2.0).

## Disclaimer

Dawnlight is not a medical device and is not intended to diagnose, treat or prevent any condition.

## License

[MIT](LICENSE)
