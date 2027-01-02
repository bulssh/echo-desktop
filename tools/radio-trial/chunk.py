"""One more piece of each recording: its sound in 16 kHz, and its words with their times.
python chunk.py <recordings> <output folder> <number>"""
import json, pathlib, subprocess, sys, traceback
import numpy as np
from faster_whisper import WhisperModel
src, out, n = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]), int(sys.argv[3])
out.mkdir(parents=True, exist_ok=True)
state = src / "state.json"; done = json.loads(state.read_text()) if state.exists() else {}
model = WhisperModel("small", device="cpu", compute_type="int8", cpu_threads=4)
for f in sorted(src.glob("*.audio")):
    at, end = done.get(f.name, 0), f.stat().st_size
    if end - at < 100_000: continue
    with open(f, "rb") as s: s.seek(at); data = s.read(end - at)
    name = f"{f.stem}_{n}"
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", "pipe:0", "-ac", "1", "-ar", "16000", "/tmp/a.wav"], input=data)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", "/tmp/a.wav", "-b:a", "40k", "-c:a", "libopus", str(out / (name + ".opus"))])
    sound = np.frombuffer(subprocess.run(["ffmpeg", "-loglevel", "error", "-i", "/tmp/a.wav", "-f", "f32le", "-"], capture_output=True).stdout, np.float32)
    try:
        words, _ = model.transcribe(sound, language=None, beam_size=1, condition_on_previous_text=False, vad_filter=True)
        with open(out / (name + ".jsonl"), "w") as o:
            o.write(json.dumps({"from": at, "to": end}) + "\n")
            for w in words: o.write(json.dumps([round(w.start, 1), round(w.end, 1), w.text.strip(), round(w.no_speech_prob, 2)], ensure_ascii=False) + "\n")
    except Exception: traceback.print_exc()
    done[f.name] = end; state.write_text(json.dumps(done))
    print(n, end - at, "bytes")
(out / f"said_{n}.jsonl").write_text((src / "said.jsonl").read_text())
