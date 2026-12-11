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
Frames: PocketCore/Sources/PocketCore/Resources/dex-character-frames.json, {code: {"box": [left, top, right, bottom],
        "bg": [top colour, bottom colour]}}, measured on the shipped JPEGs. The box is where the character (and what it
        holds) stands in the 1024 px square; the colours are the backdrop at the square's left and right edges, near
        its top and its foot. Cards place each character by its box (CharacterFraming), so every one shows whole and at
        one size, and paint the colours where a wide window is wider than the square (使用者 2026-12-07: heads and feet
        were cut off and the sizes were all over the place).
Stories: PocketCore/Sources/PocketCore/Resources/dex-character-stories.json, {code: {"why": …, "traits": [3 tags]}},
        shown under each dex card (使用者 2026-12-07: why the character looks the way it does, from its fund's facts);
        written by hand from the fund data and checked, so --check only verifies every character has one.
Run from anywhere: python Scripts/export_characters.py
    --check   verify the shipped catalogue only (names match images, frames and stories, budgets hold); needs no originals, for CI
    --frames  measure the shipped JPEGs again and rewrite the frames only; needs numpy, no originals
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
FRAMES = ROOT / "PocketCore" / "Sources" / "PocketCore" / "Resources" / "dex-character-frames.json"
STORIES = ROOT / "PocketCore" / "Sources" / "PocketCore" / "Resources" / "dex-character-stories.json"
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


def measure(path):
    """The box around the character in the square at `path`, and the backdrop's colour at the top and at the foot.

    The backdrop is read row by row from 40 px strips at the left and right edges (it darkens and warms towards the
    floor); a pixel more than 60 (summed over R, G, B, after a 2 px blur) away from its row's backdrop is the
    character; a row or a column belongs to the box when more than 2% of it is.
    """
    import numpy as np
    from PIL import ImageFilter

    with Image.open(path) as image:
        rgb = image.convert("RGB")
    pixels = np.asarray(rgb.filter(ImageFilter.GaussianBlur(2))).astype(int)
    strips = np.concatenate([pixels[:, :40], pixels[:, -40:]], axis=1)
    backdrop = np.median(strips, axis=1)
    character = np.abs(pixels - backdrop[:, None, :]).sum(axis=2) > 60
    rows = np.where(character.mean(axis=1) > 0.02)[0]
    cols = np.where(character.mean(axis=0) > 0.02)[0]
    if len(rows) == 0 or len(cols) == 0:
        raise ValueError(f"{path.name}: no character found")
    raw = np.asarray(rgb).astype(int)
    edges = np.concatenate([raw[:, :24], raw[:, -24:]], axis=1)

    def colour(top, bottom):
        r, g, b = (int(round(v)) for v in np.median(edges[top:bottom].reshape(-1, 3), axis=0))
        return f"{r:02X}{g:02X}{b:02X}"

    side = pixels.shape[0]
    return {"box": [int(cols[0]), int(rows[0]), int(cols[-1]) + 1, int(rows[-1]) + 1],
            "bg": [colour(0, side // 8), colour(side - side // 8, side)]}


def write_frames():
    shipped = {p.stem: p for p in OUT.glob("*.imageset/*.jpg")}
    frames = {code: measure(shipped[code]) for code in sorted(shipped)}
    lines = [f'  "{code}": {json.dumps(frame, separators=(",", ":"))}' for code, frame in frames.items()]
    FRAMES.write_text("{\n" + ",\n".join(lines) + "\n}\n", encoding="utf-8")
    print(f"frames for {len(frames)} characters -> {FRAMES.relative_to(ROOT)}")


def check():
    names = json.loads(NAMES.read_text(encoding="utf-8"))
    shipped = {p.stem: p for p in OUT.glob("*.imageset/*.jpg")}
    problems = [f"no image for {code}" for code in sorted(set(names) - set(shipped))]
    problems += [f"no name for {code}" for code in sorted(set(shipped) - set(names))]
    frames = json.loads(FRAMES.read_text(encoding="utf-8")) if FRAMES.exists() else {}
    problems += [f"no frame for {code} (run --frames)" for code in sorted(set(names) - set(frames))]
    problems += [f"frame for {code}, which has no name" for code in sorted(set(frames) - set(names))]
    stories = json.loads(STORIES.read_text(encoding="utf-8")) if STORIES.exists() else {}
    problems += [f"no story for {code}" for code in sorted(set(names) - set(stories))]
    problems += [f"story for {code}, which has no name" for code in sorted(set(stories) - set(names))]
    problems += [f"story for {code} needs a why and 3 traits" for code, story in sorted(stories.items())
                 if not story.get("why") or len(story.get("traits", [])) != 3]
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
    if "--frames" in sys.argv[1:]:
        write_frames()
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
    write_frames()
    return 1 if over or total > TOTAL_LIMIT else 0


if __name__ == "__main__":
    sys.exit(main())
