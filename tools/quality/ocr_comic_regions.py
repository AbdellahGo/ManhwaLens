"""Probe Comic Translate's published INT8 text/bubble detector with Paddle recognition."""

import argparse
import json
import time
from pathlib import Path

import cv2
import numpy as np
from PIL import Image

from ocr_paddle import Paddle, input_tensor, session


def intersection(box, other):
    a, b, c, d = box
    x, y, r, s = other
    return max(0, min(c, r)-max(a, x)) * max(0, min(d, s)-max(b, y))


def area(box):
    return max(1, (box[2]-box[0]) * (box[3]-box[1]))


def overlap(box, other):
    common = intersection(box, other)
    return common / (area(box) + area(other) - common)


def load_detector(model):
    engine = session(model)

    def detect(image):
        h, w = image.shape[:2]
        rgb = cv2.cvtColor(image, cv2.COLOR_BGR2RGB)
        tensor = input_tensor(np.asarray(Image.fromarray(rgb).resize((640, 640)), dtype=np.float32) / 255)
        labels, boxes, scores = engine.run(None, {
            "images": tensor,
            "orig_target_sizes": np.array([[w, h]], dtype=np.int64),
        })[:3]
        output = []
        for label, box, score in zip(labels.reshape(-1), boxes.reshape(-1, 4), scores.reshape(-1)):
            if score < .3:
                continue
            x, y, r, b = [round(float(c)) for c in box]
            region = [max(0, x), max(0, y), min(w, r), min(h, b)]
            if region[2] <= region[0] or region[3] <= region[1]:
                continue
            output.append({"class": int(label), "box": region, "confidence": round(float(score), 3)})
        return output

    return detect


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("comic_model", type=Path)
    parser.add_argument("detector", type=Path)
    parser.add_argument("recognizer", type=Path)
    parser.add_argument("reading", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    detect = load_detector(args.comic_model)
    paddle = Paddle(args.detector, args.recognizer, side=960)
    with args.output.open("w", encoding="utf-8") as output:
        for path in sorted(args.reading.glob("*.png")):
            image = cv2.imread(str(path))
            start = time.perf_counter()
            detected = detect(image)
            boxes = [region for region in detected if region["class"] in {1, 2}]
            selected = []
            lines = []
            for region in sorted(boxes, key=lambda item: -item["confidence"]):
                box = region["box"]
                if any(overlap(box, previous) >= .5 for previous in selected):
                    continue
                selected.append(box)
                x, y, r, b = box
                x, y = max(x-10, 0), max(y-10, 0)
                found = paddle.read(image[y:b+10, x:r+10])
                for line in found:
                    lx, ly, lr, lb = line["box"]
                    line["box"] = [lx+x, ly+y, lr+x, lb+y]
                    if not any(overlap(line["box"], prior["box"]) >= .55 for prior in lines):
                        lines.append(line)
            ms = (time.perf_counter() - start) * 1000
            output.write(json.dumps({"file": "reading/" + path.name, "ms": round(ms, 1),
                                     "text": "\n".join(line["text"] for line in lines), "lines": lines,
                                     "regions": detected}, ensure_ascii=False) + "\n")


if __name__ == "__main__":
    main()
