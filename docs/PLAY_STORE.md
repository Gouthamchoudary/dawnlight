# Publishing Dawnlight on Google Play

## 1. One-time setup

1. **Package name.** `com.dawnlight.smartalarm` is permanent once published. Change
   `applicationId` / `namespace` in `app/build.gradle.kts` first if you want your own
   (e.g. `io.github.<you>.dawnlight`).
2. **Upload key.**
   ```powershell
   & "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   ```
   Create `keystore.properties` in the repo root (git-ignored):
   ```properties
   storeFile=upload.jks
   storePassword=…
   keyAlias=upload
   keyPassword=…
   ```
   Enrol in **Play App Signing** when creating the app. Back up `upload.jks` somewhere safe.
3. **Model.** Run `python ml/train.py --install` so the release ships the data-trained model.

## 2. Build

```powershell
.\gradlew.bat bundleRelease
```
Output: `app/build/outputs/bundle/release/app-release.aab`. Or push a tag `v1.0.0` and let the
GitHub Actions `release` job build it (add the four `DAWNLIGHT_*` secrets).

## 3. Play Console

* **Create app** → App, Free. Then *Advanced settings → Form factors → add Wear OS*; Wear-only
  apps are uploaded to the Wear OS track.
* **Store listing** — texts are in `fastlane/metadata/android/en-US/`. Wear OS needs at least one
  **square 384×384** screenshot per form factor (no device frames, no transparent background) and a
  512×512 icon. Capture screenshots with
  `adb exec-out screencap -p > shot.png` on the watch or a Wear OS emulator.
* **Privacy policy URL** — host `docs/PRIVACY.md` (e.g. GitHub Pages or the GitHub file URL).
* **App content declarations**
  * *Data safety*: no data collected, no data shared (all processing on-device). Heart rate is
    accessed but not collected (it never leaves the device).
  * *Health apps declaration*: category "sleep management"; not a medical device.
  * *Health permissions* (Android 16+ `READ_HEART_RATE`, `READ_HEALTH_DATA_IN_BACKGROUND`):
    justify as sleep-stage estimation for the smart alarm.
  * *Exact alarms*: the app uses `USE_EXACT_ALARM` — eligible as a core **alarm clock** app.
  * *Full-screen intent*: eligible as an **alarm** app.
  * *Foreground service types*: `health` — sleep monitoring the user started or scheduled;
    `systemExempted` — ringing an alarm (allowed for exact-alarm holders). Provide a short video
    of each (start sleep tracking; alarm ringing).
  * Content rating questionnaire, target audience (18+ recommended), ads: none.
* **Testing** — new personal developer accounts must run a *closed test with ≥ 12 testers for
  14 days* before production access.
* **Wear OS quality review** — the app is standalone (`com.google.android.wearable.standalone`),
  uses Wear Compose Material 3, supports round screens, rotary scrolling and swipe-to-dismiss.

## 4. Each release

1. Bump `versionCode` / `versionName` in `app/build.gradle.kts`.
2. Add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.
3. `.\gradlew.bat testDebugUnitTest lintRelease bundleRelease`
4. Upload to the Wear OS track (internal → closed → production).
