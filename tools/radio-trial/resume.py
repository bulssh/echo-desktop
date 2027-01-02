"""Adverts announced, and moments without a song, station by station."""
import json, re, sys, collections
rows = collections.defaultdict(list); end = 0; errors = collections.Counter()
for line in open(sys.argv[1], encoding="utf-8"):
    r = json.loads(line); end = max(end, r["t"]); name = r.get("station")
    if not name: continue
    if "error" in r: errors[name] += 1
    if "icy" in r or "id3" in r or "tag" in r: rows[name].append(r)
clock = lambda t: __import__("time").strftime("%H:%M:%S", __import__("time").gmtime(t + 3600))
AD = re.compile(r"adw_ad='true'|insertionType|song_spot=\"T|CUE-OUT|SCTE|StreamTitle='(AD|Advert[^']*|[^']*start_ad_break|pub[^a-z'][^']*)';", re.I)
def text(r):
    if "icy" in r:
        m = re.search(r"StreamTitle='(.*?)';", r["icy"], re.S); return m.group(1).strip() if m else ""
    return None
print("@@ERRORS", dict(errors))
for name, all in rows.items():
    plain = re.sub(r"\W", "", name.split(" [")[0].lower())
    said = []
    for r in all:
        if "tag" in r:
            if AD.search(r["tag"]) or "DATERANGE" in r["tag"]: print("@@AD", clock(r["t"]), name, r["tag"][:200])
            continue
        if "id3" in r: print("@@ID3", clock(r["t"]), name, r["id3"][0][:120]); continue
        t = text(r)
        if AD.search(r["icy"]):
            ms = re.search(r"durationMilliseconds='(\d+)'", r["icy"]); kind = re.search(r"insertionType='(\w+)'", r["icy"])
            print("@@AD", clock(r["t"]), name, kind and kind.group(1), ms and ms.group(1), t[:80]); kind = "ad"
        elif " - " in t and not re.sub(r"\W", "", t.lower()).startswith(plain) and not re.fullmatch(r"[\w]*\d+ - [\w]*\d+", t): kind = "song"
        else: kind = "none"
        said.append((r["t"], kind, t))
    songs = sum(k == "song" for _, k, _ in said)
    gaps = []; i = 0
    while i < len(said):
        if said[i][1] == "song": i += 1; continue
        j = i
        while j < len(said) and said[j][1] != "song": j += 1
        stop = said[j][0] if j < len(said) else end
        if stop - said[i][0] > 25: gaps.append(f"{clock(said[i][0])} {round(stop - said[i][0])}s «{' | '.join(dict.fromkeys(x[2][:50] for x in said[i:j]))[:160]}»")
        i = j
    print("@@STATION", name, f"songs={songs} texts={len(said)}", gaps[:25])
