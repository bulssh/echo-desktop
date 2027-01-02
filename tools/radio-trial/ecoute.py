"""Writes down what radio stations say of themselves (ICY titles, HLS tags, ID3), and keeps the sound of a few.
python ecoute.py <output folder> <minutes>"""
import json, re, sys, threading, time, urllib.parse, urllib.request, pathlib
OUT = pathlib.Path(sys.argv[1]); END = time.time() + 60 * float(sys.argv[2]); OUT.mkdir(parents=True, exist_ok=True)
NAMES = """NRJ|Nostalgie|Chérie FM|Rire et Chansons|RTL|RTL2|Fun Radio|RMC|Europe 1|Europe 2|RFM|Skyrock|Radio Classique|Radio Nova|M Radio|OUI FM|Alouette|Jazz Radio|BFM Business|Voltage|TSF Jazz|France Info|FIP|France Inter|Chante France|Latina|Radio Scoop|Radio FG|ICI Paris|Sud Radio|Contact FM|Hit West|Tendance Ouest|Radio SCOOP|Mouv""".split("|")
SOUND = set()
lock = threading.Lock(); log = open(OUT / "said.jsonl", "a", encoding="utf-8")
def say(**k):
    k["t"] = round(time.time(), 1)
    with lock: log.write(json.dumps(k, ensure_ascii=False) + "\n"); log.flush()
def get(url, headers={}, timeout=15):
    return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "EchoDesktop", **headers}), timeout=timeout)
def dec(b):
    try: return b.decode("utf-8")
    except UnicodeDecodeError: return b.decode("cp1252", "replace")
def find():
    base = "https://de1.api.radio-browser.info/json/stations/search?order=clickcount&reverse=true&hidebroken=true"
    found = {}
    def norm(s): return re.sub(r"[^a-z0-9]", "", s.lower().replace("é", "e").replace("ü", "u"))
    for n in NAMES:
        try: got = json.load(get(base + "&countrycode=FR&limit=40&name=" + urllib.parse.quote(n)))
        except Exception as e: say(station=n, error="search " + repr(e)); continue
        exact = [s for s in got if norm(s["name"]) in (norm(n), norm(n) + "france", norm(n) + "paris")] or got[:1]
        seen = set()
        for hls in (0, 1):
            for s in exact:
                if s["hls"] == hls and s["url_resolved"] not in seen:
                    seen.add(s["url_resolved"]); found[f"{n} [{'hls' if hls else 'icy'}]"] = s; break
    try:
        for s in json.load(get(base + "&limit=25")):
            if s["url_resolved"] not in {x["url_resolved"] for x in found.values()}: found[s["name"].strip()[:40]] = s
    except Exception as e: say(station="top", error=repr(e))
    return found
def icy(name, url, keep):
    r = get(url, {"Icy-MetaData": "1"})
    step = int(r.headers.get("icy-metaint") or 0)
    say(station=name, url=r.geturl(), headers={k: v for k, v in r.headers.items() if k.lower().startswith(("icy", "content-type", "x-", "server"))})
    f = open(OUT / (re.sub(r"\W+", "_", name) + ".audio"), "ab") if keep else None
    n = 0; last = None
    if f: say(station=name, sound_at=f.tell())
    while time.time() < END:
        b = r.read(step or 8192)
        if not b: raise EOFError("closed")
        n += len(b)
        if f: f.write(b); f.flush()
        if step:
            size = r.read(1)
            if not size: raise EOFError("closed")
            if size[0]:
                raw = dec(r.read(size[0] * 16).rstrip(b"\0"))
                if raw != last: last = raw; say(station=name, icy=raw, bytes=n)
def hls(name, url, keep):
    text = dec(get(url).read())
    if "#EXT-X-STREAM-INF" in text:
        lines = [l for l in text.splitlines() if l and not l.startswith("#")]; url = urllib.parse.urljoin(url, lines[0])
    say(station=name, url=url, hls=True)
    tags, parts, first = set(), set(), True
    while time.time() < END:
        r = get(url); url = r.geturl(); text = dec(r.read())
        for l in text.splitlines():
            if l.startswith("#") and l not in tags and not l.startswith(("#EXTM3U", "#EXT-X-VERSION", "#EXT-X-MEDIA-SEQUENCE", "#EXT-X-TARGETDURATION", "#EXT-X-PROGRAM-DATE-TIME")):
                tags.add(l)
                if not re.fullmatch(r"#EXTINF:[\d.]+,\s*", l): say(station=name, tag=l[:2000])
            elif l and not l.startswith("#") and l not in parts:
                parts.add(l)
                if first: continue
                b = get(urllib.parse.urljoin(url, l)).read()
                if False:
                    with open(OUT / "RMC_hls.audio", "ab") as f: say(station=name, sound_at=f.tell()); f.write(b)
                said = [dec(x)[:400] for x in re.findall(rb"(?:TXXX|TIT2|TPE1|PRIV|COMM|WXXX)[\x00-\x7f]{6}.{0,380}", b, re.S)]
                said = [re.sub(r"[^\x20-\u024f]+", "¤", s) for s in said]
                key = ("id3", tuple(said))
                if said and key not in tags: tags.add(key); say(station=name, id3=said, part=l[-80:])
        first = False; time.sleep(4)
def run(name, s):
    fails = 0; keep = name.split(" [")[0] in SOUND and "[icy]" in name
    while time.time() < END and fails < 200:
        try: (hls if s["hls"] or ".m3u8" in s["url_resolved"] else icy)(name, s["url_resolved"], keep)
        except Exception as e: fails += 1; say(station=name, error=repr(e)[:300]); time.sleep(5)
stations = find(); say(stations={k: v["url_resolved"] for k, v in stations.items()})
ts = [threading.Thread(target=run, args=x, daemon=True) for x in stations.items()]
for t in ts: t.start()
while time.time() < END + 20 and any(t.is_alive() for t in ts): time.sleep(2)
say(done=True); print("done", len(stations))
