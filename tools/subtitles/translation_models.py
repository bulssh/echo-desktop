"""Lists the translation models of Firefox that Echo can use, with their sums.

python translation_models.py > voice/src/main/resources/translation/models.tsv
"""
import concurrent.futures
import gzip
import hashlib
import json
import urllib.request

BASE = "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/"
SPOKEN = ("fr", "de", "es")
# The sizes for which translation_graph.py makes a graph, best first.
SIZES = (31248966, 16907062)


def get(path):
    return urllib.request.urlopen(BASE + path).read()


def choose(models):
    usable = [m for m in models if "vocab" in m["files"] and m["releaseStatus"] and "Release" in m["releaseStatus"] and m["modelStatistics"]["parameters"] in SIZES]
    return min(usable, key=lambda m: SIZES.index(m["modelStatistics"]["parameters"]), default=None)


def line(pair, model):
    weights, pieces = model["files"]["model"], model["files"]["vocab"]
    packed = get(pieces["path"])
    size = int(urllib.request.urlopen(urllib.request.Request(BASE + weights["path"], method="HEAD")).headers["Content-Length"]) + len(packed)
    return "\t".join((pair, str(size), weights["path"], weights["uncompressedHash"], pieces["path"], hashlib.sha256(gzip.decompress(packed)).hexdigest()))


if __name__ == "__main__":
    every = json.loads(get("db/models.json"))["models"]
    pairs = [f"{s}-en" for s in SPOKEN] + sorted(p for p in every if p.startswith("en-") and p != "en-no")  # the same as en-nb
    chosen = [(p, m) for p in pairs if (m := choose(every.get(p, [])))]
    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        print("\n".join(pool.map(lambda x: line(*x), chosen)))
