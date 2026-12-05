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


def transitions(ys: list[np.ndarray]) -> np.ndarray:
    counts = np.ones((4, 4))  # Laplace smoothing
    for y in ys:
        for a, b in zip(y[:-1], y[1:]):
            counts[a, b] += 1
    return counts / counts.sum(axis=1, keepdims=True)


def fit(Xs, ys):
    X, y = np.concatenate(Xs), np.concatenate(ys)
    scaler = StandardScaler().fit(X)
    clf = LogisticRegression(C=0.5, class_weight="balanced", max_iter=2000)
    clf.fit(scaler.transform(X), y)
    priors = np.bincount(y, minlength=4) / len(y)
    return scaler, clf, priors, transitions(ys)


def evaluate(nights, folds=5):
    groups = np.arange(len(nights))
    y_true, y_pred = [], []
    for tr, te in GroupKFold(folds).split(groups, groups=groups):
        train = [nights[i] for i in tr]
        Xs = [n[0] for n in train] + [n[2] for n in train]  # with and without HR
        ys = [n[1] for n in train] + [n[1] for n in train]
        scaler, clf, priors, T = fit(Xs, ys)
        for i in te:
            X, y, _ = nights[i]
            post = hmm_filter(clf.predict_proba(scaler.transform(X)), T, priors)
            y_true.append(y)
            y_pred.append(post.argmax(1))
    yt, yp = np.concatenate(y_true), np.concatenate(y_pred)
    cm = confusion_matrix(yt, yp, labels=range(4))
    print("\nSubject-wise CV (HMM-filtered)")
    print(f"  accuracy {np.mean(yt == yp):.3f}   Cohen's kappa {cohen_kappa_score(yt, yp):.3f}")
    print("  confusion (rows = truth):", CLASSES)
    for name, row in zip(CLASSES, cm):
        print(f"  {name:>5} {row}  recall {row[CLASSES.index(name)] / max(row.sum(), 1):.2f}")
    # The metric that matters for an alarm: when we say "safe to wake", how often is it actually deep sleep?
    safe = np.isin(yp, [0, 1])
    print(f"  deep-sleep rate among 'safe to wake' epochs: {np.mean(yt[safe] == 2):.3f}")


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
    args = ap.parse_args()

    dataset.download()
    nights = []
    for sid in dataset.subjects():
        X, y = dataset.subject_epochs(sid)
        Xn, _ = dataset.subject_epochs(sid, drop_hr=True)
        if len(y) > 100 and len(Xn) == len(X):
            nights.append((X, y, Xn))
    print(f"Loaded {len(nights)} nights, {sum(len(n[1]) for n in nights)} epochs")

    if not args.no_eval:
        evaluate(nights)
    scaler, clf, priors, T = fit([n[0] for n in nights] + [n[2] for n in nights], [n[1] for n in nights] * 2)
    out = ASSET if args.install else Path(__file__).parent / "out" / "sleep_model.json"
    export(scaler, clf, priors, T, out)


if __name__ == "__main__":
    main()
