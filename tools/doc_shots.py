#!/usr/bin/env python3
"""Copy the screenshots taken with -PdocShots=<spec> into the docs.

For every shot in the spec that has "output" (a repository path such as docs/images/x.png), reads
run/screenshots/<name>.png (or --shots DIR), crops it to "crop": [x, y, width, height] if given, scales it to
"width" if given, and writes it in the output's format (.png, or .jpg at quality 90).
Usage: python3 tools/doc_shots.py docs/shots/control-computer.json [--shots run/screenshots]
"""
import argparse, json, pathlib, sys
from PIL import Image

parser = argparse.ArgumentParser()
parser.add_argument("spec")
parser.add_argument("--shots", default="run/screenshots")
args = parser.parse_args()
spec = json.loads(pathlib.Path(args.spec).read_text(encoding="utf-8"))
missing = 0
for shot in spec["shots"]:
    if "output" not in shot:
        continue
    source = pathlib.Path(args.shots) / (shot["name"] + ".png")
    if not source.exists():
        print("missing", source)
        missing += 1
        continue
    image = Image.open(source).convert("RGB")
    if "crop" in shot:
        x, y, w, h = shot["crop"]
        image = image.crop((x, y, x + w, y + h))
    if "width" in shot and image.width != shot["width"]:
        image = image.resize((shot["width"], round(image.height * shot["width"] / image.width)), Image.LANCZOS)
    out = pathlib.Path(shot["output"])
    out.parent.mkdir(parents=True, exist_ok=True)
    if out.suffix.lower() in (".jpg", ".jpeg"):
        image.save(out, quality=90)
    else:
        image.save(out, optimize=True)
    print("wrote", out, image.size)
sys.exit(1 if missing else 0)
