# Architecture

```mermaid
flowchart LR
    subgraph OS[Android / Wear OS]
        AM[AlarmManager]
        SM[SensorManager<br/>accel 25 Hz · HR · off-body]
    end
    UI[Compose UI<br/>MainActivity] --> Store[(AppStore<br/>alarms + settings)]
    Store --> Sched[AlarmScheduler]
    Sched -- "setAlarmClock(deadline)" --> AM
    Sched -- "setExactAndAllowWhileIdle(window − pre-roll)" --> AM
    AM -- START_TRACKING --> Track[SleepTrackingService<br/>FGS type=health]
    AM -- RING (deadline / exact) --> Ring
    SM --> Track
    Track --> Analyzer[SleepAnalyzer<br/>features → LR → HMM]
    Analyzer --> Engine[SmartWakeEngine]
    Engine -- best moment --> Ring[AlarmRingService<br/>FGS type=systemExempted]
    Ring --> RingUI[RingActivity<br/>full-screen]
    Track --> Sessions[(SessionStore<br/>hypnograms)]
    Store --> Tile[NextAlarmTileService]
```

## Reliability rules

* **The hard alarm is always armed.** Every enabled alarm has a `setAlarmClock` at its deadline.
  Smart triggering only ever moves the ring *earlier*; when it fires it marks the occurrence handled
  (`Alarm.handledUntil`) and reschedules, which moves the hard alarm on to the next occurrence.
* **Double rings are impossible.** `AlarmRingService` ignores a second start while ringing.
* **Reboots / time changes / updates** re-register everything (`BootReceiver`).
* **No data ≠ wrong data.** Off-wrist or sensor gaps produce empty epochs; the engine then never
  triggers and the deadline wins.
* **Battery.** Monitoring runs only from `pre-roll` minutes before the window (default 40) unless
  the user taps *Going to sleep*. Sensors are batched; a partial wake-lock keeps epoch timing exact.

## Package map

| Package | Responsibility |
|---|---|
| `sleep` | Pure Kotlin, unit-tested: features, model, HMM, decision engine |
| `alarm` | Occurrence maths (DST-safe), scheduling, receivers |
| `service` | Tracking and ringing foreground services |
| `data` | JSON persistence (atomic writes) |
| `ui` | Wear Compose Material 3 screens, theme, ring activity |
| `tile` | ProtoLayout tile |
