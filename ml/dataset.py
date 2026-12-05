"""Loader for the Walch et al. (2019) PhysioNet dataset
"Motion and heart rate from a wrist-worn wearable and labeled sleep from polysomnography" (v1.0.0).
https://physionet.org/content/sleep-accel/1.0.0/

Expected layout under ml/data/sleep-accel/:
    motion/<id>_acceleration.txt   "t x y z"   (seconds from PSG start, g units)
    heart_rate/<id>_heartrate.txt  "t,bpm"
    labels/<id>_labeled_sleep.txt  "t stage"   (-1 unscored, 0 wake, 1-4 NREM, 5 REM)
"""
from __future__ import annotations

import urllib.request
from pathlib import Path

import numpy as np

from features import EPOCH_SECONDS, FeatureExtractor, activity_mg

DATA_DIR = Path(__file__).parent / "data" / "sleep-accel"

# PSG label -> app class index (WAKE, LIGHT, DEEP, REM)
LABEL_MAP = {0: 0, 1: 1, 2: 1, 3: 2, 4: 2, 5: 3}


S3 = "https://physionet-open.s3.amazonaws.com"
S3_PREFIX = "sleep-accel/1.0.0"


def download():
    """Fetch labels, heart rate and motion for all 31 nights from PhysioNet's AWS Open Data mirror
    (parallel, much faster than the single PhysioNet zip; ~2.2 GB of text)."""
    if (DATA_DIR / "labels").exists() and len(list((DATA_DIR / "motion").glob("*.txt"))) >= 31:
        return
    import re
    from concurrent.futures import ThreadPoolExecutor

    listing = urllib.request.urlopen(f"{S3}/?list-type=2&prefix={S3_PREFIX}/labels/").read().decode()
    ids = sorted(re.findall(r"labels/(\d+)_labeled_sleep\.txt", listing))
    files = [f"{d}/{i}_{suffix}" for i in ids for d, suffix in
             (("labels", "labeled_sleep.txt"), ("heart_rate", "heartrate.txt"), ("motion", "acceleration.txt"))]
    print(f"Downloading {len(files)} files for {len(ids)} nights from {S3}/{S3_PREFIX} …")

    def fetch(rel):
        dest = DATA_DIR / rel
        if dest.exists() and dest.stat().st_size > 0:
            return
        dest.parent.mkdir(parents=True, exist_ok=True)
        tmp = dest.with_suffix(".part")
        urllib.request.urlretrieve(f"{S3}/{S3_PREFIX}/{rel}", tmp)
        tmp.replace(dest)

    with ThreadPoolExecutor(12) as pool:
        list(pool.map(fetch, files))


def subjects() -> list[str]:
    return sorted(p.name.split("_")[0] for p in (DATA_DIR / "labels").glob("*_labeled_sleep.txt"))


def _load(path: Path, cols: int) -> np.ndarray:
    """Fast whitespace/comma text loader (np.loadtxt is slow on the multi-million-row motion files)."""
    raw = np.array(path.read_text().replace(",", " ").split(), dtype=np.float64)
    arr = raw[: raw.size // cols * cols].reshape(-1, cols)
    return arr[np.argsort(arr[:, 0], kind="stable")]


def subject_epochs(sid: str):
    """Returns (X, X_no_hr, y) for one night: causal features per labeled epoch, with and without heart rate."""
    labels = _load(DATA_DIR / "labels" / f"{sid}_labeled_sleep.txt", 2)
    accel = _load(DATA_DIR / "motion" / f"{sid}_acceleration.txt", 4)
    hr = _load(DATA_DIR / "heart_rate" / f"{sid}_heartrate.txt", 2)

    mag = np.sqrt((accel[:, 1:4] ** 2).sum(axis=1))
    at = accel[:, 0]
    ht, hv = hr[:, 0], hr[:, 1]
    end = labels[:, 0].max() + EPOCH_SECONDS

    fx, fx_no_hr = FeatureExtractor(), FeatureExtractor()
    X, Xn, y = [], [], []
    for t, stage in labels:
        lo, hi = t, t + EPOCH_SECONDS
        i0, i1 = np.searchsorted(at, [lo, hi])
        act = activity_mg(mag[i0:i1])
        h0, h1 = np.searchsorted(ht, [lo, hi])
        bpm = None if h1 <= h0 else float(hv[h0:h1].mean())
        hours = (end - hi) / 3600.0
        feats = fx.next(act, bpm, hours)
        feats_n = fx_no_hr.next(act, None, hours)
        if feats is None or int(stage) not in LABEL_MAP:
            continue
        X.append(feats)
        Xn.append(feats_n)
        y.append(LABEL_MAP[int(stage)])
    return (np.asarray(X, dtype=np.float32), np.asarray(Xn, dtype=np.float32), np.asarray(y, dtype=np.int64))
