"""Sums up the samples of StartupSampler: time per 50 ms slice, thread and most telling frame."""
import collections, glob, sys
OURS = ("dev.echodesktop.", "androidx.compose.", "org.jetbrains.skiko", "org.jetbrains.skia", "org.sqlite", "ch.qos", "java.awt", "sun.awt", "coil3", "com.sun.jna", "okhttp3", "kotlinx.serialization")
files = sorted(glob.glob(sys.argv[1] + r"\profile*.txt"))
print("RESULT profiles", len(files))
for f in files[-2:]:
    rows = [l.rstrip("\n").split("|", 3) for l in open(f, encoding="utf-8", errors="replace")]
    rows = [r for r in rows if len(r) == 4]
    ticks = sorted({int(r[0]) for r in rows})
    gap = dict(zip(ticks, [b - a for a, b in zip(ticks, ticks[1:])] + [5]))
    print("RESULT ==", f, ticks[0], ticks[-1], "samples", len(ticks))
    edt = [r for r in rows if r[1].startswith("AWT-EventQueue")]
    # The interface thread in order: what it was doing in each slice of 40 ms.
    slices = collections.defaultdict(collections.Counter)
    for t, _, state, stack in edt:
        fr = stack.split(";")[:-1]
        top = fr[0]
        own = next((x for x in fr if x.startswith("dev.echodesktop.")), "-")
        mid = next((x for x in fr if x.startswith(OURS)), "-")
        slices[int(t) // 40 * 40][(state[:4], top[-60:], mid[-90:], own[-80:])] += gap[int(t)]
    for s in sorted(slices):
        for k, ms in slices[s].most_common(2):
            print("RESULT edt", s, ms, *k, sep=" | ")
    total = collections.Counter()
    for t, name, state, stack in rows:
        if state == "RUNNABLE":
            total[name] += gap[int(t)]
    for k, ms in total.most_common(14):
        print("RESULT thread", ms, k, sep=" | ")
    incl = collections.Counter()
    for t, name, state, stack in edt:
        for x in {y.rsplit(":", 1)[0] for y in stack.split(";")[:-1]}:
            incl[x] += gap[int(t)]
    for k, ms in incl.most_common(130):
        print("RESULT incl", ms, k, sep=" | ")
