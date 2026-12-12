"""Map cached provider coordinates back to frozen labels without repeating uploads."""
import json
from pathlib import Path
from ocr_score import score

out = Path("dist/hybrid")
pages = json.loads(Path(".gradle/ocr-lab/labels.json").read_text(encoding="utf8"))
for engine in (2,3):
    frames, labels = {}, []
    for page in pages:
        source = out / f"ocr{engine}-{page['id']}.json"
        if not source.exists():
            continue
        labels.append(page)
        obj = json.loads(source.read_text(encoding="utf8"))
        result = obj["ParsedResults"][0]
        x,y,r,b = page["art"]
        lines = []
        for line in result["TextOverlay"]["Lines"]:
            words = line["Words"]
            box = [x+min(w["Left"] for w in words), y+min(w["Top"] for w in words),
                   x+max(w["Left"]+w["Width"] for w in words), y+max(w["Top"]+w["Height"] for w in words)]
            lines.append(dict(box=box,text=line["LineText"]))
        frames[page["file"]] = dict(file=page["file"],lines=lines,text=result["ParsedText"],ms=obj["elapsed_ms"])
    if frames:
        print(engine,score(str(engine),frames,labels)[0])
        (out/f"labels{engine}.json").write_text(json.dumps(labels))
        (out/f"run{engine}.jsonl").write_text("".join(json.dumps(f)+"\n" for f in frames.values()))
