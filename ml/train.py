"""Train the Dawnlight sleep-stage model and export assets/sleep_model.json.

    python -m venv .venv && .venv/Scripts/activate      (Windows)  |  source .venv/bin/activate
    pip install -r requirements.txt
    python train.py --install

Pipeline (identical to the app): causal features -> multinomial logistic regression ->
hybrid-HMM forward filter. Evaluated with subject-wise cross-validation so reported numbers
reflect unseen people, not unseen epochs of the same person.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import cohen_kappa_score, confusion_matrix
from sklearn.model_selection import GroupKFold
from sklearn.preprocessing import StandardScaler

import dataset
from features import CLASSES, FEATURE_NAMES

ASSET = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "assets" / "sleep_model.json"


def hmm_filter(probs: np.ndarray, T: np.ndarray, priors: np.ndarray) -> np.ndarray:
    """Mirror of HmmFilter.kt."""
    post = np.array([0.7, 0.3, 0.0, 0.0])
    out = np.zeros_like(probs)
    for i, p in enumerate(probs):
        pred = post @ T
        pred = pred * (p / np.maximum(priors, 1e-3))
        pred = np.maximum(pred, 1e-4)
        post = pred / pred.sum()
        out[i] = post
    return out


class WakeEngine:
    """Mirror of SmartWakeEngine.kt (Balanced sensitivity)."""

    def __init__(self, start=0.80, end=0.55):
        self.start, self.end = start, end
        self.qualifying = self.awake_run = self.observed = 0
        self.recent = []

    def step(self, post, act, hr_trend, progress, deep_signature=False):
        was_still = len(self.recent) >= 4 and all(a < 12.0 for a in self.recent[-4:])
        self.recent = (self.recent + [act])[-12:]
        self.observed += 1
        p_wake, p_light, p_deep, p_rem = post
        self.awake_run = self.awake_run + 1 if p_wake >= 0.7 else 0
        score = p_wake + p_light + 0.6 * p_rem
        thr = self.start + (self.end - self.start) * min(max(progress, 0), 1)
        self.qualifying = self.qualifying + 1 if score >= thr and p_deep < 0.2 and not deep_signature else 0
        if progress < 0 or progress > 1 or self.observed < 6:
            return False
        if self.awake_run >= 2:
            return True
        if act >= 40 and was_still and p_deep < 0.2 and not deep_signature and (hr_trend is None or hr_trend > 0.5):
            return True
        return self.qualifying >= 2


def simulate_alarm(X, post, y, window_epochs=60):
    """Replay the night with a 30-min window ending at the end of the recording.
    Returns (stage woken in, minutes before deadline); deadline = last epoch if nothing fired."""
    n = len(y)
    start = n - window_epochs
    eng = WakeEngine()
    since_sig = 10**6
    for i in range(n):
        act = float(np.expm1(X[i, 0]))
        trend = float(X[i, 5]) if X[i, 6] > 0.5 else None
        progress = (i - start) / window_epochs if i >= start else -1.0
        since_sig = 0 if (X[i, 6] > 0.5 and X[i, 4] < 0.3 and X[i, 2] >= 0.5) else since_sig + 1
        deep_sig = since_sig < 4
        if eng.step(post[i], act, trend, progress, deep_sig):
            return int(y[i]), (n - 1 - i) / 2.0, True, int(y[-1])
    return int(y[-1]), 0.0, False, int(y[-1])


def transitions(ys: list[np.ndarray]) -> np.ndarray:
    counts = np.ones((4, 4))  # Laplace smoothing
    for y in ys:
        for a, b in zip(y[:-1], y[1:]):
            counts[a, b] += 1
    return counts / counts.sum(axis=1, keepdims=True)


BALANCED = False


def fit(Xs, ys):
    """Hybrid-HMM calibration: the classifier must output posteriors under the *true* class priors,
    which the HMM then divides out. With class balancing the classifier already ignores priors, so
    the exported priors become uniform (dividing by them is then a no-op)."""
    X, y = np.concatenate(Xs), np.concatenate(ys)
    scaler = StandardScaler().fit(X)
    clf = LogisticRegression(C=0.5, class_weight="balanced" if BALANCED else None, max_iter=2000)
    clf.fit(scaler.transform(X), y)
    priors = np.full(4, 0.25) if BALANCED else np.bincount(y, minlength=4) / len(y)
    return scaler, clf, priors, transitions(ys)


def evaluate(nights, folds=5):
    groups = np.arange(len(nights))
    report = {}
    for variant, col in (("heart rate + motion", 0), ("motion only", 2)):
        y_true, y_pred, alarms = [], [], []
        for tr, te in GroupKFold(folds).split(groups, groups=groups):
            train = [nights[i] for i in tr]
            Xs = [n[0] for n in train] + [n[2] for n in train]  # with and without HR
            ys = [n[1] for n in train] + [n[1] for n in train]
            scaler, clf, priors, T = fit(Xs, ys)
            for i in te:
                X, y = nights[i][col], nights[i][1]
                post = hmm_filter(clf.predict_proba(scaler.transform(X)), T, priors)
                y_true.append(y)
                y_pred.append(post.argmax(1))
                alarms.append(simulate_alarm(X, post, y))
        report[variant] = _print_metrics(variant, np.concatenate(y_true), np.concatenate(y_pred), alarms)
    return report


def _print_metrics(variant, yt, yp, alarms):
    cm = confusion_matrix(yt, yp, labels=range(4))
    print(f"\nSubject-wise CV, HMM-filtered — {variant}")
    print(f"  accuracy {np.mean(yt == yp):.3f}   Cohen's kappa {cohen_kappa_score(yt, yp):.3f}")
    print("  confusion (rows = truth):", CLASSES)
    for name, row in zip(CLASSES, cm):
        print(f"  {name:>5} {row}  recall {row[CLASSES.index(name)] / max(row.sum(), 1):.2f}")
    # The metric that matters for an alarm: when we say "safe to wake", how often is it actually deep sleep?
    safe = np.isin(yp, [0, 1])
    deep_safe = float(np.mean(yt[safe] == 2))
    print(f"  deep-sleep rate among 'safe to wake' epochs: {deep_safe:.3f}")
    # Decision-level replay: 30-min window at the end of each held-out night.
    stages = np.array([a[0] for a in alarms]); early = np.array([a[1] for a in alarms]); fired = np.array([a[2] for a in alarms])
    print(f"  smart alarm replay on {len(alarms)} unseen nights (30-min window):")
    print(f"    fired early: {fired.mean():.0%}   mean minutes early: {early[fired].mean() if fired.any() else 0:.1f}")
    print("    stage at wake: " + ", ".join(f"{c} {np.mean(stages == k):.0%}" for k, c in enumerate(CLASSES)))
    plain = np.array([a[3] for a in alarms])
    print("    plain alarm at deadline would wake in: " + ", ".join(f"{c} {np.mean(plain == k):.0%}" for k, c in enumerate(CLASSES)))
    return {
        "accuracy": float(np.mean(yt == yp)), "kappa": float(cohen_kappa_score(yt, yp)),
        "deep_rate_when_safe": deep_safe, "wake_in_deep": float(np.mean(stages == 2)),
        "fired_early": float(fired.mean()),
    }


def evaluate_spec(nights, spec_path: Path):
    """Same replay with an existing model file (e.g. the shipped hand-set prior), for comparison."""
    spec = json.loads(spec_path.read_text())
    W, b = np.array(spec["weights"]), np.array(spec["bias"])
    mu, sd = np.array(spec["mean"]), np.array(spec["scale"])
    T, priors = np.array(spec["transitions"]), np.array(spec["priors"])
    y_true, y_pred, alarms = [], [], []
    for X, y, _ in nights:
        z = ((X - mu) / sd) @ W.T + b
        p = np.exp(z - z.max(1, keepdims=True)); p /= p.sum(1, keepdims=True)
        post = hmm_filter(p, T, priors)
        y_true.append(y); y_pred.append(post.argmax(1)); alarms.append(simulate_alarm(X, post, y))
    return _print_metrics(f"model file {spec['version']}", np.concatenate(y_true), np.concatenate(y_pred), alarms)


def export(scaler, clf, priors, T, path: Path):
    spec = {
        "version": "1.0.0-walch2019",
        "source": "Multinomial logistic regression trained on Walch et al. 2019 (PhysioNet sleep-accel) via ml/train.py",
        "features": FEATURE_NAMES,
        "classes": CLASSES,
        "mean": [round(float(v), 6) for v in scaler.mean_],
        "scale": [round(float(v), 6) for v in scaler.scale_],
        "weights": [[round(float(v), 6) for v in row] for row in clf.coef_],
        "bias": [round(float(v), 6) for v in clf.intercept_],
        "priors": [round(float(v), 6) for v in priors],
        "transitions": [[round(float(v), 6) for v in row] for row in T],
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(spec, indent=2))
    print(f"\nWrote {path}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--install", action="store_true", help="copy the model into the app's assets")
    ap.add_argument("--no-eval", action="store_true")
    ap.add_argument("--balanced", action="store_true", help="class-balanced classifier (uniform HMM priors)")
    args = ap.parse_args()
    global BALANCED
    BALANCED = args.balanced

    dataset.download()
    nights = []
    for sid in dataset.subjects():
        X, Xn, y = dataset.subject_epochs(sid)
        if len(y) > 100:
            nights.append((X, y, Xn))
    print(f"Loaded {len(nights)} nights, {sum(len(n[1]) for n in nights)} epochs")

    if not args.no_eval:
        if ASSET.exists() and not args.install:
            evaluate_spec(nights, ASSET)
        evaluate(nights)
    scaler, clf, priors, T = fit([n[0] for n in nights] + [n[2] for n in nights], [n[1] for n in nights] * 2)
    out = ASSET if args.install else Path(__file__).parent / "out" / "sleep_model.json"
    export(scaler, clf, priors, T, out)


if __name__ == "__main__":
    main()
