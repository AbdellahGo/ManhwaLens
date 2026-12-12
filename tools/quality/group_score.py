"""One-to-one matching of visible cards against the frozen real page annotations."""
from collections import Counter
import json
from pathlib import Path
import statistics
import sys
from ocr_score import match, score


def evaluate(labels, run):
    frames = [json.loads(s) for s in run.read_text(encoding="utf-8-sig").splitlines()]
    data = {x["file"]: x for x in frames}
    stats = score(run.stem, data, labels)[0]["full"]
    counts = Counter()
    for page in labels:
        groups = data[page["file"]]["groups"]
        regions = page["boxes"]
        order = {r["id"]: r["order"] for r in regions if r["kind"] == "dialogue"}
        cards = [{match(line["box"], regions) for line in g["lines"]} & order.keys()
                 for g in groups if g["kind"] == "DIALOGUE"]
        seen = Counter(k for g in cards for k in g)
        ids = list(dict.fromkeys(k for g in cards for k in sorted(g, key=order.get)))
        counts["labels"] += len(order)
        counts["one_to_one"] += sum(len(g) == 1 and seen[next(iter(g))] == 1 for g in cards)
        counts["missed"] += len(order) - len(seen)
        counts["extra"] += cards.count(set())
        counts["inversions"] += sum(order[a] > order[b] for i, a in enumerate(ids) for b in ids[i+1:])
        counts["pairs"] += len(ids) * (len(ids) - 1) // 2
    timings = [x["ms"] for x in frames if x["file"].startswith("full/")]
    print(run.stem, stats["all"], stats["grouping"], dict(counts),
          "cold/warm median", timings[0], statistics.median(timings[1:]))


if __name__ == "__main__":
    pages = json.loads(Path(sys.argv[1]).read_text(encoding="utf8"))
    for path in sys.argv[2:]:
        evaluate(pages, Path(path))
