"""Run version-pinned public models on synthetic fixtures without network inference."""

import argparse
import csv
import json
import time
import wave
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
SPEECH_IDS = {
    "solid", "solid_upper", "stronger", "arrived", "men_here", "abandon",
    "what", "impossible", "underestimate", "numbers", "acro",
}


def load_corpus():
    path = ROOT / "app/src/androidTest/assets/m21-corpus.tsv"
    with path.open(encoding="utf-8", newline="") as stream:
        return list(csv.reader(stream, delimiter="\t"))


def translate(engine, model_path, destination, corpus):
    import torch
    from transformers import AutoModelForSeq2SeqLM, AutoTokenizer, MarianTokenizer

    torch.set_num_threads(4)
    options = {}
    if engine == "nllb":
        tokenizer = AutoTokenizer.from_pretrained(model_path, src_lang="fra_Latn", local_files_only=True)
        options["forced_bos_token_id"] = tokenizer.convert_tokens_to_ids("arb_Arab")
    else:
        tokenizer = MarianTokenizer.from_pretrained(model_path, local_files_only=True)
    model = AutoModelForSeq2SeqLM.from_pretrained(model_path, local_files_only=True).eval()
    outputs = {}
    with torch.inference_mode():
        for key, text, _ in corpus:
            start = time.perf_counter()
            tokens = tokenizer(text, return_tensors="pt")
            translated = model.generate(**tokens, num_beams=4, max_new_tokens=96, **options)
            outputs[key] = {
                "text": tokenizer.decode(translated[0], skip_special_tokens=True),
                "ms": round((time.perf_counter() - start) * 1000),
            }
    (destination / f"{engine}.json").write_text(json.dumps(outputs, ensure_ascii=False, indent=2), encoding="utf-8")


def synthesize(model_path, destination, corpus):
    from piper_tts import PiperVoice, SynthesisConfig

    voice = PiperVoice.load(model_path)
    for key, text, _ in corpus:
        if key in SPEECH_IDS:
            with wave.open(str(destination / f"piper_siwis_{key}.wav"), "wb") as stream:
                voice.synthesize_wav(text, stream, syn_config=SynthesisConfig(length_scale=1 / 0.85))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("engine", choices=["opus", "nllb", "piper"])
    parser.add_argument("model", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    args.destination.mkdir(parents=True, exist_ok=True)
    if args.engine == "piper":
        synthesize(args.model, args.destination, load_corpus())
    else:
        translate(args.engine, args.model, args.destination, load_corpus())


if __name__ == "__main__":
    main()
