"""Run with 2 or 3, run CloudReplayTest, then run with same number and 'score'."""
from PIL import Image
import json, sys
from pathlib import Path
from group_score import evaluate
out = Path("dist/hybrid")
engine = sys.argv[1]
frames = [json.loads(row) for row in (out/f"run{engine}.jsonl").read_text().splitlines()]
pages = {Path(f["file"]).stem:f for f in frames}
if len(sys.argv)==2:
    with (out/"geometry.tsv").open("w",encoding="utf8") as file:
        for page, frame in pages.items():
            size = Image.open(f".gradle/ocr-lab/input/full/{page}.png").size
            for line in frame["lines"]:
                print(page,*line["box"]," ".join(line["text"].split()),*size,sep="\t",file=file)
else:
    for frame in frames:
        frame["groups"]=[]
    for row in (out/"members.tsv").read_text().splitlines():
        page,kind,ids = row.split("\t")
        frame=pages[page]
        frame["groups"].append(dict(kind=kind,lines=[frame["lines"][int(i)] for i in ids.split(",")]))
    run=out/f"cards{engine}.jsonl"
    run.write_text("".join(json.dumps(f)+"\n" for f in frames))
    evaluate(json.loads((out/f"labels{engine}.json").read_text()),run)
