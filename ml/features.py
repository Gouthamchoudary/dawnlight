"""Feature extraction — a line-by-line mirror of app/.../sleep/FeatureExtractor.kt.

Keep the two in sync. Every feature is causal (uses only current and past epochs), so the
model trained here behaves identically when run live on the watch.
"""
from __future__ import annotations

import math
from collections import deque
from dataclasses import dataclass

import numpy as np

FEATURE_NAMES = ["act", "act_win", "still", "hr_z", "hr_var", "hr_trend", "hr_present", "night_left"]
CLASSES = ["WAKE", "LIGHT", "DEEP", "REM"]
EPOCH_SECONDS = 30
WINDOW = 10
MAX_STILL = 60
ACTIVE_MG = 12.0
MIN_HR_EPOCHS = 20
MIN_SCALE = 2.0
DEFAULT_SCALE = 4.0
MIN_ACCEL_SAMPLES = 100


def activity_mg(magnitudes_g: np.ndarray) -> float | None:
    """Mean absolute deviation of the acceleration magnitude, in milli-g."""
    if magnitudes_g.size < MIN_ACCEL_SAMPLES:
        return None
    return float(np.mean(np.abs(magnitudes_g - magnitudes_g.mean())) * 1000.0)


def _median(values: list[float]) -> float:
    s = sorted(values)
    n = len(s)
    if n == 0:
        return 0.0
    m = n // 2
    return s[m] if n % 2 == 1 else (s[m - 1] + s[m]) / 2.0


def _std(values) -> float:
    v = list(values)
    if len(v) < 2:
        return 0.0
    mean = sum(v) / len(v)
    return math.sqrt(sum((x - mean) ** 2 for x in v) / len(v))


@dataclass
class FeatureExtractor:
    baseline_median: float | None = None
    baseline_scale: float | None = None

    def __post_init__(self):
        self.activity: deque[float] = deque(maxlen=WINDOW)
        self.hr_recent: deque[float] = deque(maxlen=WINDOW)
        self.hr_all: list[float] = []
        self.epochs_since_active = MAX_STILL

    def hr_stats(self):
        if len(self.hr_all) >= MIN_HR_EPOCHS:
            med = _median(self.hr_all)
            mad = _median([abs(h - med) for h in self.hr_all])
            return med, max(1.4826 * mad, MIN_SCALE)
        if self.baseline_median is not None and self.baseline_scale is not None:
            return self.baseline_median, max(self.baseline_scale, MIN_SCALE)
        if self.hr_all:
            return _median(self.hr_all), DEFAULT_SCALE
        return None

    def next(self, act: float | None, hr: float | None, hours_until_target: float):
        if act is None:
            return None
        self.activity.append(act)
        self.epochs_since_active = 0 if act > ACTIVE_MG else min(self.epochs_since_active + 1, MAX_STILL)
        if hr is not None:
            self.hr_all.append(hr)
            self.hr_recent.append(hr)

        f = [0.0] * len(FEATURE_NAMES)
        f[0] = math.log1p(act)
        f[1] = math.log1p(sum(self.activity) / len(self.activity))
        f[2] = self.epochs_since_active / MAX_STILL
        stats = self.hr_stats()
        if hr is not None and stats is not None:
            median, scale = stats
            f[3] = float(np.clip((hr - median) / scale, -5, 5))
            f[4] = float(np.clip(_std(self.hr_recent) / scale, 0, 5))
            if len(self.hr_recent) >= 4:
                lst = list(self.hr_recent)
                last = sum(lst[-2:]) / 2
                prev_part = lst[:-2][-8:]
                prev = sum(prev_part) / len(prev_part)
                f[5] = float(np.clip((last - prev) / scale, -5, 5))
            f[6] = 1.0
        f[7] = float(np.clip(hours_until_target, 0, 8)) / 8.0
        return f
