"""Benchmark official Paddle ONNX weights on local screen and crop PNGs."""

import argparse
import json
import math
import time
from pathlib import Path

import cv2
import numpy as np
import onnxruntime as ort
import pyclipper
import yaml


def session(path):
    settings = ort.SessionOptions()
    settings.intra_op_num_threads = 4
    settings.inter_op_num_threads = 1
    settings.log_severity_level = 3
    return ort.InferenceSession(str(path), settings, providers=["CPUExecutionProvider"])


def model(path):
    config = yaml.safe_load((path / "inference.yml").read_text(encoding="utf-8"))
    return session(path / "inference.onnx"), config["PostProcess"]


def input_tensor(image):
    return image.transpose(2, 0, 1)[None].astype(np.float32)


def order_quad(points):
    x_sorted = sorted(np.asarray(points), key=lambda point: point[0])
    left = sorted(x_sorted[:2], key=lambda point: point[1])
    right = sorted(x_sorted[2:], key=lambda point: point[1])
    return np.float32((left[0], right[0], right[1], left[1]))


def bounds(quad):
    return [int(quad[:, 0].min()), int(quad[:, 1].min()),
            int(quad[:, 0].max()), int(quad[:, 1].max())]


def rotate_crop(image, quad):
    width = max(1, round(max(np.linalg.norm(quad[0] - quad[1]), np.linalg.norm(quad[3] - quad[2]))))
    height = max(1, round(max(np.linalg.norm(quad[0] - quad[3]), np.linalg.norm(quad[1] - quad[2]))))
    target = np.float32(((0, 0), (width, 0), (width, height), (0, height)))
    transform = cv2.getPerspectiveTransform(quad, target)
    crop = cv2.warpPerspective(image, transform, (width, height), flags=cv2.INTER_CUBIC,
                               borderMode=cv2.BORDER_REPLICATE)
    return np.rot90(crop) if height >= width * 1.5 else crop


class Paddle:
    def __init__(self, detector, recognizer, side):
        self.det, self.det_config = model(detector)
        self.rec, config = model(recognizer)
        self.chars = [""] + config["character_dict"]
        classes = self.rec.get_outputs()[0].shape[-1]
        if len(self.chars) + 1 == classes:
            self.chars.append(" ")
        if len(self.chars) != classes:
            raise ValueError(f"Dictionary has {len(self.chars)} classes, model has {classes}")
        self.side = side

    def detect(self, image):
        h, w = image.shape[:2]
        scale = min(1, self.side / max(h, w))
        rh, rw = (max(32, round(n * scale / 32) * 32) for n in (h, w))
        resized = cv2.resize(image, (rw, rh)).astype(np.float32) / 255
        normalized = (resized - np.array([0.485, 0.456, 0.406])) / np.array([0.229, 0.224, 0.225])
        probability = self.det.run(None, {self.det.get_inputs()[0].name: input_tensor(normalized)})[0][0, 0]
        config = self.det_config
        binary = (probability > config["thresh"]).astype(np.uint8)
        contours, _ = cv2.findContours(binary, cv2.RETR_LIST, cv2.CHAIN_APPROX_SIMPLE)
        quads = []
        for contour in contours[:config["max_candidates"]]:
            rect = cv2.minAreaRect(contour)
            if min(rect[1]) < 3:
                continue
            quad = order_quad(cv2.boxPoints(rect))
            x0, y0, x1, y1 = bounds(quad)
            x0, y0 = max(x0, 0), max(y0, 0)
            x1, y1 = min(x1 + 1, rw), min(y1 + 1, rh)
            if x1 <= x0 or y1 <= y0:
                continue
            mask = np.zeros((y1 - y0, x1 - x0), np.uint8)
            cv2.fillPoly(mask, [(quad - [x0, y0]).astype(np.int32)], 1)
            if cv2.mean(probability[y0:y1, x0:x1], mask)[0] < config["box_thresh"]:
                continue
            distance = cv2.contourArea(quad) * config["unclip_ratio"] / cv2.arcLength(quad, True)
            clip = pyclipper.PyclipperOffset()
            clip.AddPath(quad.astype(int).tolist(), pyclipper.JT_ROUND, pyclipper.ET_CLOSEDPOLYGON)
            expanded = clip.Execute(distance)
            if len(expanded) != 1:
                continue
            rect = cv2.minAreaRect(np.asarray(expanded[0], dtype=np.float32))
            if min(rect[1]) < 5:
                continue
            points = order_quad(cv2.boxPoints(rect)) * np.float32([w / rw, h / rh])
            quads.append(np.clip(points, [0, 0], [w - 1, h - 1]).astype(np.float32))
        return quads

    def read_line(self, image):
        h, w = image.shape[:2]
        scaled_width = min(960, math.ceil(w * 48 / h))
        resized = cv2.resize(image, (scaled_width, 48)).astype(np.float32) / 127.5 - 1
        padded = np.zeros((48, max(320, scaled_width), 3), np.float32)
        padded[:, :scaled_width] = resized
        prediction = self.rec.run(None, {self.rec.get_inputs()[0].name: input_tensor(padded)})[0][0]
        indices = prediction.argmax(axis=1)
        distinct = np.r_[True, indices[1:] != indices[:-1]] & (indices != 0)
        return "".join(self.chars[index] for index in indices[distinct])

    def read(self, image):
        lines = []
        for quad in self.detect(image):
            text = self.read_line(rotate_crop(image, quad))
            if text.strip():
                lines.append({"text": text, "box": bounds(quad)})
        return sorted(lines, key=lambda line: (line["box"][1], line["box"][0]))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("detector", type=Path)
    parser.add_argument("recognizer", type=Path)
    parser.add_argument("inputs", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--side", type=int, default=960)
    args = parser.parse_args()
    engine = Paddle(args.detector, args.recognizer, args.side)
    with args.output.open("w", encoding="utf-8") as output:
        for path in sorted(args.inputs.rglob("*.png")):
            image = cv2.imread(str(path))
            if image is None:
                raise ValueError(f"Unable to decode {path}")
            start = time.perf_counter()
            lines = engine.read(image)
            ms = (time.perf_counter() - start) * 1000
            result = {"file": path.relative_to(args.inputs).as_posix(), "ms": round(ms, 1),
                      "text": "\n".join(line["text"] for line in lines), "lines": lines}
            output.write(json.dumps(result, ensure_ascii=False) + "\n")
            output.flush()


if __name__ == "__main__":
    main()
