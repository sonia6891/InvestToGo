#!/usr/bin/env python3
"""Write each ETF's game character into App/Assets.xcassets/Characters/<code>.imageset/<code>.jpg.

Screens ask for one by code: Image("Characters/<code>"), e.g. "Characters/0050".

Source: design/characters/originals/<code>.png, the 1024 px renders (kept out of git: about 430 MB).
Names:  PocketCore/Sources/PocketCore/Resources/dex-characters.json, {code: 角色名}; every name needs an image and
        every image a name.

The renders are opaque on the black-gold page colour, so they ship as JPEG at their full 1024 px: the card's picture
window fills its width and is drawn about 1,100 px wide at @3x (512 px looked blurry there, 使用者 2026-12-06), at the
highest quality from QUALITIES that fits BUDGET_BYTES.
The run fails when one image is still over budget or the total is over TOTAL_LIMIT.
Run from anywhere: python Scripts/export_characters.py
    --check   verify the shipped catalogue only (names match images, budgets hold); needs no originals, for CI
"""
import json
import os
import shutil
import stat
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "design" / "characters" / "originals"
NAMES = ROOT / "PocketCore" / "Sources" / "PocketCore" / "Resources" / "dex-characters.json"
OUT = ROOT / "App" / "Assets.xcassets" / "Characters"
INFO = {"author": "xcode", "version": 1}

SIZE = 1024
QUALITIES = [82, 78, 74, 70]
BUDGET_BYTES = 130_000
TOTAL_LIMIT = 32_000_000


def _clear_readonly(func, path, _exc):
    """Windows keeps a read-only flag on some folders git checked out; clear it and retry the removal."""
    os.chmod(path, stat.S_IWRITE)
    func(path)


def write_jpeg(src, dst):
    """Write `src` to `dst` at SIZE px; return (bytes, quality used)."""
    with Image.open(src) as image:
        small = image.convert("RGB").resize((SIZE, SIZE), Image.LANCZOS)
    for quality in QUALITIES:
        small.save(dst, "JPEG", quality=quality, optimize=True, progressive=True)
        if dst.stat().st_size <= BUDGET_BYTES:
            break
    return dst.stat().st_size, quality


def check():
    names = json.loads(NAMES.read_text(encoding="utf-8"))
    shipped = {p.stem: p for p in OUT.glob("*.imageset/*.jpg")}
    problems = [f"no image for {code}" for code in sorted(set(names) - set(shipped))]
    problems += [f"no name for {code}" for code in sorted(set(shipped) - set(names))]
    problems += [f"{code} {p.stat().st_size:,} bytes > {BUDGET_BYTES:,}" for code, p in sorted(shipped.items())
                 if p.stat().st_size > BUDGET_BYTES]
    total = sum(p.stat().st_size for p in shipped.values())
    if total > TOTAL_LIMIT:
        problems.append(f"total {total:,} bytes > {TOTAL_LIMIT:,}")
    for line in problems:
        print("FAIL", line)
    if not problems:
        print(f"ok   {len(shipped)} characters, {total:,} bytes <= {TOTAL_LIMIT:,}")
    return 1 if problems else 0


def main():
    if "--check" in sys.argv[1:]:
        return check()
    names = json.loads(NAMES.read_text(encoding="utf-8"))
    sources = {p.stem: p for p in SRC.glob("*.png")}
    problems = [f"no image for {code}" for code in sorted(set(names) - set(sources))]
    problems += [f"no name for {code}" for code in sorted(set(sources) - set(names))]
    if problems:
        print("\n".join(problems))
        return 1
    if OUT.exists():
        shutil.rmtree(OUT, onerror=_clear_readonly)
    OUT.mkdir(parents=True)
    (OUT / "Contents.json").write_text(json.dumps({"info": INFO, "properties": {"provides-namespace": True}}, indent=2) + "\n")
    total, over = 0, []
    for code in sorted(names):
        folder = OUT / f"{code}.imageset"
        folder.mkdir()
        size, quality = write_jpeg(sources[code], folder / f"{code}.jpg")
        contents = {"images": [{"filename": f"{code}.jpg", "idiom": "universal"}], "info": INFO}
        (folder / "Contents.json").write_text(json.dumps(contents, indent=2) + "\n")
        total += size
        if size > BUDGET_BYTES:
            over.append(f"{code} {size:,} bytes at quality {quality}")
    print(f"{len(names)} characters, JPEG total {total:,} bytes (limit {TOTAL_LIMIT:,}), budget {BUDGET_BYTES:,} each")
    for line in over:
        print("FAIL over budget:", line)
    if total > TOTAL_LIMIT:
        print("FAIL total over limit")
    return 1 if over or total > TOTAL_LIMIT else 0


if __name__ == "__main__":
    sys.exit(main())
