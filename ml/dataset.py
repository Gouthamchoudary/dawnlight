"""Loader for the Walch et al. (2019) PhysioNet dataset
"Motion and heart rate from a wrist-worn wearable and labeled sleep from polysomnography" (v1.0.0).
https://physionet.org/content/sleep-accel/1.0.0/

Expected layout under ml/data/sleep-accel/:
    motion/<id>_acceleration.txt   "t x y z"   (seconds from PSG start, g units)
    heart_rate/<id>_heartrate.txt  "t,bpm"
    labels/<id>_labeled_sleep.txt  "t stage"   (-1 unscored, 0 wake, 1-4 NREM, 5 REM)
"""
from __future__ import annotations

import io
import shutil
import urllib.request
import zipfile
from pathlib import Path

import numpy as np

from features import EPOCH_SECONDS, FeatureExtractor, activity_mg

DATA_DIR = Path(__file__).parent / "data" / "sleep-accel"
ZIP_URL = ("https://physionet.org/static/published-projects/sleep-accel/"
           "motion-and-heart-rate-from-a-wrist-worn-wearable-and-labeled-sleep-from-polysomnography-1.0.0.zip")

# PSG label -> app class index (WAKE, LIGHT, DEEP, REM)
LABEL_MAP = {0: 0, 1: 1, 2: 1, 3: 2, 4: 2, 5: 3}


def download():
    if (DATA_DIR / "labels").exists():
        return
    print(f"Downloading dataset (~a few hundred MB) from PhysioNet…\n  {ZIP_URL}")
    DATA_DIR.parent.mkdir(parents=True, exist_ok=True)
    with urllib.request.urlopen(ZIP_URL) as r:
        buf = io.BytesIO(r.read())
    with zipfile.ZipFile(buf) as z:
        root = z.namelist()[0].split("/")[0]
        z.extractall(DATA_DIR.parent)
    shutil.move(str(DATA_DIR.parent / root), str(DATA_DIR))


def subjects() -> list[str]:
    return sorted(p.name.split("_")[0] for p in (DATA_DIR / "labels").glob("*_labeled_sleep.txt"))


def _load(path: Path, sep=None) -> np.ndarray:
    return np.loadtxt(path, delimiter=sep)


def subject_epochs(sid: str, drop_hr: bool = False):
    """Returns (X, y) for one night: features per labeled epoch, causally computed."""
    labels = _load(DATA_DIR / "labels" / f"{sid}_labeled_sleep.txt")
    accel = _load(DATA_DIR / "motion" / f"{sid}_acceleration.txt")
    hr = _load(DATA_DIR / "heart_rate" / f"{sid}_heartrate.txt", sep=",")

    mag = np.sqrt((accel[:, 1:4] ** 2).sum(axis=1))
    at = accel[:, 0]
    ht, hv = hr[:, 0], hr[:, 1]
    end = labels[:, 0].max() + EPOCH_SECONDS

    fx = FeatureExtractor()
    X, y = [], []
    for t, stage in labels:
        lo, hi = t, t + EPOCH_SECONDS
        i0, i1 = np.searchsorted(at, [lo, hi])
        act = activity_mg(mag[i0:i1])
        h0, h1 = np.searchsorted(ht, [lo, hi])
        bpm = None if drop_hr or h1 <= h0 else float(hv[h0:h1].mean())
        feats = fx.next(act, bpm, (end - hi) / 3600.0)
        if feats is None or int(stage) not in LABEL_MAP:
            continue
        X.append(feats)
        y.append(LABEL_MAP[int(stage)])
    return np.asarray(X, dtype=np.float32), np.asarray(y, dtype=np.int64)
