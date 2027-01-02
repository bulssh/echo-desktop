"""Teaches Echo to tell the adverts of a station from the rest by their sound (see docs/RADIO.md).

  pip install numpy onnx onnxruntime scikit-learn          (and ffmpeg)
  python tools/advert_model.py cut model.int8.onnx app/resources/common/voice/listen.int8.onnx
  python tools/advert_model.py measure recordings
  python tools/advert_model.py export recordings voice/src/main/resources/dev/echodesktop/voice/adverts.bin

model.int8.onnx comes from sherpa-onnx-ced-tiny-audio-tagging-2024-04-19, published by https://github.com/k2-fsa/sherpa-onnx
(CED, Apache 2.0 licence, https://github.com/RicherMans/CED). recordings holds <station>__<number>.opus, pieces that
follow one another, and labels.txt: one line "station number start end kind" for each stretch, in seconds, where kind
is a for adverts and p for what counts neither way, such as the promotion of the station. The recordings are not
published: they belong to the stations. StationEar.kt does the same computations.
"""
import glob
import os
import re
import subprocess
import sys
import warnings

import numpy as np

warnings.filterwarnings("ignore")
RATE, WINDOW = 16000, 5
MEMORIES = (3, 8, 20)
BEHIND, SMOOTH, ON, OFF = 3, 3, 0.95, 0.5
STRENGTH = 0.0005


def bands(count=64, frame=512):
    mel, hz = lambda h: 2595 * np.log10(1 + h / 700), lambda m: 700 * (10 ** (m / 2595) - 1)
    e, k = hz(np.linspace(0, mel(RATE / 2), count + 2)), np.linspace(0, RATE / 2, frame // 2 + 1)
    return np.maximum(0, np.minimum((k[:, None] - e[:-2]) / (e[1:-1] - e[:-2]), (e[2:] - k[:, None]) / (e[2:] - e[1:-1]))).astype(np.float32)


BANDS, HANN = bands(), np.hanning(513)[:-1].astype(np.float32)


def picture(sound):
    """What the model wants: 64 bands, 100 times a second, in decibels."""
    frames = np.lib.stride_tricks.sliding_window_view(np.pad(sound, 256, mode="reflect"), 512)[::160]
    power = np.abs(np.fft.rfft(frames * HANN, axis=1)) ** 2 @ BANDS
    level = 10 * np.log10(np.maximum(power, 1e-10))
    return np.maximum(level, level.max() - 120).T.astype(np.float32)


def session(model):
    import onnxruntime
    options = onnxruntime.SessionOptions()
    options.intra_op_num_threads = 1
    return onnxruntime.InferenceSession(model, options)


def describe(model, sound):
    """One line of 192 numbers each second, for the five seconds that start there."""
    n = WINDOW * RATE
    return np.concatenate([model.run(None, {"feats": picture(sound[i:i + n])[None]})[0] for i in range(0, len(sound) - n + 1, RATE)])


def described(path):
    kept = path[:-5] + ".npy"
    if not os.path.exists(kept):
        raw = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", path, "-ac", "1", "-ar", str(RATE), "-f", "f32le", "-"], capture_output=True, check=True).stdout
        here = os.path.dirname(os.path.abspath(__file__))
        np.save(kept, describe(session(os.path.join(here, "../app/resources/common/voice/listen.int8.onnx")), np.frombuffer(raw, np.float32)))
    return np.load(kept).astype(np.float32)


def stations(folder):
    """Name, descriptions and truth (1 advert, 0 other, -1 neither) of each station, by seconds."""
    labels, pieces = {}, {}
    for line in open(os.path.join(folder, "labels.txt")):
        if line.strip() and line[0] != "#":
            name, number, start, end, kind = line.split()
            labels.setdefault((name, int(number)), []).append((float(start), float(end), kind))
    for path in glob.glob(os.path.join(folder, "*__*.opus")):
        name, number = re.match(r"(.*)__(\d+)\.opus", os.path.basename(path)).groups()
        pieces.setdefault(name, {})[int(number)] = path
    for name, files in sorted(pieces.items()):
        lines, truth = [], []
        for number in sorted(files):
            e = described(files[number])
            y = np.zeros(len(e) + WINDOW - 1, int)
            for start, end, kind in labels.get((name, number), []):
                y[round(start):round(min(end, len(y)))] = 1 if kind == "a" else -1
            lines += [e, np.repeat(e[-1:], WINDOW - 1, 0)]
            truth.append(y)
        yield name, np.concatenate(lines), np.concatenate(truth)


def known(e):
    """For each second, its description and the means of the last ones."""
    total, n, out = np.cumsum(np.vstack([np.zeros((1, e.shape[1])), e]), 0), len(e), [e]
    for seconds in MEMORIES:
        first = np.maximum(0, np.arange(n) + 1 - seconds)
        out.append((total[1:] - total[first]) / (np.arange(n) + 1 - first)[:, None])
    return np.concatenate(out, 1).astype(np.float32)


def wanted(y):
    return y[np.clip(np.arange(len(y)) + WINDOW - BEHIND, 0, len(y) - 1)]


def learn(all_stations):
    from sklearn.linear_model import LogisticRegression
    from sklearn.pipeline import make_pipeline
    from sklearn.preprocessing import StandardScaler
    x, y = np.concatenate([known(e) for _, e, _ in all_stations]), np.concatenate([wanted(y) for _, _, y in all_stations])
    return make_pipeline(StandardScaler(), LogisticRegression(C=STRENGTH, class_weight="balanced", max_iter=300)).fit(x[y >= 0], y[y >= 0])


def lowered(chance):
    """Whether Echo lowers the sound, for each second that is heard."""
    smooth, state, out = np.convolve(chance, np.ones(SMOOTH) / SMOOTH)[:len(chance)], False, np.zeros(len(chance) + WINDOW, bool)
    for i, value in enumerate(smooth):
        state = value > OFF if state else value > ON
        out[i + WINDOW - BEHIND] = state
    return out[:len(chance)]


def runs(mask):
    d = np.diff(np.r_[0, mask.astype(int), 0])
    return list(zip(np.where(d == 1)[0], np.where(d == -1)[0]))


def measure(all_stations):
    """Each station judged by a model that never heard it."""
    found = adverts = wrong = clean = times = 0
    for name, e, y in all_stations:
        low = lowered(learn([s for s in all_stations if s[0] != name]).predict_proba(known(e))[:, 1])
        bad = [b - a for a, b in runs(low) if not (y[a:b] == 1).any() and (y[a:b] == 0).sum() > 2]
        line = (low & (y == 1)).sum(), (y == 1).sum(), (low & (y == 0)).sum(), len(bad)
        print(f"{name:20s} adverts lowered {line[0]}/{line[1]} s, lowered wrongly {line[2]} s, {line[3]} times, in {(y == 0).sum() / 60:.0f} min")
        found, adverts, wrong, times, clean = found + line[0], adverts + line[1], wrong + line[2], times + line[3], clean + (y == 0).sum()
    print(f"All: {found}/{adverts} s of adverts, wrongly {wrong} s and {times} times in {clean / 3600:.1f} h")


def export(all_stations, target):
    """One number, then those for each description: 32-bit floats."""
    scale, model = (step for _, step in learn(all_stations).steps)
    weights = model.coef_[0] / scale.scale_
    np.concatenate([[model.intercept_[0] - (weights * scale.mean_).sum()], weights]).astype("<f4").tofile(target)


if __name__ == "__main__":
    command, source = sys.argv[1:3]
    if command == "cut":
        import onnx
        onnx.save(onnx.utils.Extractor(onnx.load(source)).extract_model(["feats"], ["/ReduceMean_output_0"]), sys.argv[3])
    elif command == "measure":
        measure(list(stations(source)))
    else:
        export(list(stations(source)), sys.argv[3])
