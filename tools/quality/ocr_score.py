"""Score OCR against local, externally verified text and region labels."""

import argparse
import csv
import json
import re
import statistics
import unicodedata
from pathlib import Path


def canonical(text):
    text = unicodedata.normalize("NFC", text)
    text = text.translate(str.maketrans({"’": "'", "…": "...", "‑": "-", "‐": "-"}))
    return re.sub(r" +([!?:;.,])", r"\1", " ".join(text.split()))


def words(text):
    return re.findall(r"[^\W_]+(?:['-][^\W_]+)*", text, flags=re.UNICODE)


def edits(expected, actual):
    """Return one minimal edit alignment, excluding equal elements."""
    costs = [list(range(len(actual) + 1))]
    for i, original in enumerate(expected, 1):
        row = [i]
        for j, recognized in enumerate(actual, 1):
            row.append(min(row[-1] + 1, costs[-1][j] + 1,
                           costs[-1][j - 1] + (original != recognized)))
        costs.append(row)
    i, j = len(expected), len(actual)
    operations = []
    while i or j:
        if i and j and costs[i][j] == costs[i-1][j-1] + (expected[i-1] != actual[j-1]):
            i, j = i-1, j-1
            if expected[i] != actual[j]:
                operations.append((expected[i], actual[j]))
        elif i and costs[i][j] == costs[i-1][j] + 1:
            i -= 1
            operations.append((expected[i], ""))
        else:
            j -= 1
            operations.append(("", actual[j]))
    return operations


def overlap_fraction(box, region):
    x, y, right, bottom = box
    width = max(0, min(right, region[2]) - max(x, region[0]))
    height = max(0, min(bottom, region[3]) - max(y, region[1]))
    return (width * height) / max(1, (right - x) * (bottom - y))


def match(box, regions):
    if not box:
        return None
    def intersection(region):
        x, y, r, b = region["box"]
        return overlap_fraction(box, (x-7, y-6, r+7, b+6))
    region = max(regions, key=intersection, default=None)
    return region["id"] if region and intersection(region) >= .5 else None


def ordered(lines):
    return " ".join(line["text"] for line in sorted(lines, key=lambda line: (line["box"][1], line["box"][0])))


def is_acc(a, b):
    def base(char):
        return "".join(c for c in unicodedata.normalize("NFD", char) if not unicodedata.combining(c))
    return (a != base(a) or b != base(b)) and (not a or not b or base(a).casefold() == base(b).casefold())


def punctuation(a, b):
    return any(char and unicodedata.category(char).startswith("P") for char in (a, b))


def measure(rows):
    nchar = sum(len(row["expected"]) for row in rows)
    nword = sum(len(words(row["expected"])) for row in rows)
    return {
        "n": len(rows),
        "chars": nchar,
        "words": nword,
        "char_edits": sum(row["char_edits"] for row in rows),
        "word_edits": sum(row["word_edits"] for row in rows),
        "exact": sum(row["expected"] == row["actual"] for row in rows),
        "missed": sum(not row["actual"] for row in rows),
        "accent_edits": sum(row["accent_edits"] for row in rows),
        "punct_edits": sum(row["punct_edits"] for row in rows),
    }


def make_row(engine, mode, page, region, text):
    expected, actual = canonical(region["text"]), canonical(text)
    char_edits = edits(expected, actual)
    return {
        "engine": engine, "mode": mode, "page": page, "id": region["id"], "font_px": region["font_px"],
        "ground_truth": region["text"], "recognized": text, "expected": expected, "actual": actual,
        "char_edits": len(char_edits), "word_edits": len(edits(words(expected), words(actual))),
        "accent_edits": sum(is_acc(a, b) for a, b in char_edits),
        "punct_edits": sum(punctuation(a, b) for a, b in char_edits),
    }


def score(engine, detections, labels):
    rows = []
    modes = sorted({file.split("/")[0] for file in detections})
    stats = {}
    targets = {region["id"] for page in labels for region in page["boxes"] if region.get("target")}
    for mode in modes:
        seen_files = []
        unmatched = dict(lines=0, within_art=0)
        grouping = dict(merges=0, splits=0)
        grouped = False
        region_detection = dict(proposals=0, covered=0, labels=0, shared=0)
        current = []
        for page in labels:
            regions = page["boxes"]
            if mode.startswith("crop"):
                for region in regions:
                    if not region.get("target"):
                        continue
                    file = f"{mode}/{region['id']}.png"
                    entry = detections.get(file)
                    if entry is not None:
                        seen_files.append(entry)
                        current.append(make_row(engine, mode, page["id"], region, entry["text"]))
                continue
            file = f"{mode}/{page['id']}.png"
            entry = detections.get(file)
            if entry is None:
                continue
            seen_files.append(entry)
            if mode == "reading":
                x, y = page["art"][:2]
                for line in entry["lines"]:
                    if line["box"]:
                        l, t, r, b = line["box"]
                        line["box"] = [l+x, t+y, r+x, b+y]
            located = {}
            for line in entry["lines"]:
                member = match(line["box"], regions)
                if member:
                    located.setdefault(member, []).append(line)
                elif line["box"]:
                    unmatched["lines"] += 1
                    unmatched["within_art"] += overlap_fraction(line["box"], page["art"]) >= .5
            for region in regions:
                if region["kind"] == "dialogue":
                    current.append(make_row(engine, mode, page["id"], region, ordered(located.get(region["id"], []))))
            if mode == "full" and "groups" in entry:
                grouped = True
                memberships = {}
                dialogue_ids = {b["id"] for b in regions if b["kind"] == "dialogue"}
                for group in entry["groups"]:
                    if group["kind"] != "DIALOGUE":
                        continue
                    ids = {match(line["box"], regions) for line in group["lines"]} & dialogue_ids
                    grouping["merges"] += len(ids) > 1
                    for member in ids:
                        memberships[member] = memberships.get(member, 0) + 1
                grouping["splits"] += sum(value > 1 for value in memberships.values())
            if mode == "reading" and "regions" in entry:
                x, y = page["art"][:2]
                text_proposals = [p for p in entry["regions"] if p["class"] in {1, 2}]
                dialogue = [r for r in regions if r["kind"] == "dialogue"]
                covered = set()
                for proposal in text_proposals:
                    l, t, r, b = proposal["box"]
                    box = (l+x, t+y, r+x, b+y)
                    matches = [region["id"] for region in dialogue if overlap_fraction(region["box"], box) >= .6]
                    covered.update(matches)
                    region_detection["shared"] += len(matches) > 1
                region_detection["proposals"] += len(text_proposals)
                region_detection["covered"] += len(covered)
                region_detection["labels"] += len(dialogue)
        if not current:
            continue
        small = [row for row in current if row["font_px"] <= 19]
        timings = [entry["ms"] for entry in seen_files if not entry.get("error")]
        stats[mode] = {"all": measure(current), "small": measure(small),
                       "handwritten": measure([r for r in current if r["page"].startswith("g1")]),
                       "targets": measure([r for r in current if r["id"] in targets]),
                       "cases": len(seen_files), "rejected": len(seen_files) - len(timings),
                       "median_ms": round(statistics.median(timings), 1) if timings else None}
        if not mode.startswith("crop"):
            stats[mode]["unmatched"] = unmatched
        if grouped:
            stats[mode]["grouping"] = grouping
        if region_detection["labels"]:
            stats[mode]["region_detection"] = region_detection
        rows.extend(current)
    return stats, rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("labels", type=Path)
    parser.add_argument("destination", type=Path)
    parser.add_argument("runs", type=Path, nargs="+")
    args = parser.parse_args()
    labels = json.loads(args.labels.read_text(encoding="utf-8"))
    args.destination.mkdir(parents=True, exist_ok=True)
    stats, rows = {}, []
    for run in args.runs:
        entries = [json.loads(line) for line in run.read_text(encoding="utf-8-sig").splitlines()]
        results, details = score(run.stem, {entry["file"]: entry for entry in entries}, labels)
        stats[run.stem] = results
        rows.extend(details)
    (args.destination / "metrics.json").write_text(json.dumps(stats, indent=2), encoding="utf-8")
    with (args.destination / "ground-truth-and-ocr.csv").open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=rows[0].keys())
        writer.writeheader()
        writer.writerows(rows)


if __name__ == "__main__":
    main()
