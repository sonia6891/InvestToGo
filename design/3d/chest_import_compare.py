#!/usr/bin/env python3
"""Centre the chest / import renders in their squares and lay out design/3d/chest-import/compare.png.

Run after build_chest_import.py:  python -I design/3d/chest_import_compare.py
Each render's drawing is moved, whole and unscaled, so the box around it is in the middle of its canvas — the same
`centred` step Scripts/export_skin_art.py applies to the icon renders (commit 405338b). compare.png shows, per skin,
the app's current pocket and pocket_icon next to the new chest, chest_icon and import_doc on the app page colour
#111114, then the same five pictures at 60 px.
"""
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
OUT = HERE / "chest-import"
APP = ROOT / "App" / "Assets.xcassets" / "Skins"
PAGE = (0x11, 0x11, 0x14)
SKINS = ["blackgold", "voxel"]
NEW = ["chest", "chest_icon", "import_doc"]
CELL, SMALL, PAD, LABEL = 300, 60, 24, 22


def centred(image):
    image = image.convert("RGBA")
    box = image.getchannel("A").getbbox()
    if box is None:
        return image
    w, h = image.size
    dx = round(w / 2 - (box[0] + box[2]) / 2)
    dy = round(h / 2 - (box[1] + box[3]) / 2)
    if dx == 0 and dy == 0:
        return image
    moved = Image.new("RGBA", image.size, (0, 0, 0, 0))
    moved.paste(image.crop(box), (box[0] + dx, box[1] + dy))
    return moved


def main():
    for skin in SKINS:
        for name in NEW:
            path = OUT / skin / f"{name}.png"
            img = Image.open(path)
            img.load()
            centred(img).save(path, optimize=True)
            b = Image.open(path).getchannel("A").getbbox()
            w, h = img.size
            print(f"{skin}/{name}: {w}x{h} drawing {(b[2]-b[0])/w:.2f} x {(b[3]-b[1])/h:.2f} of the square")

    cols = [("app pocket", lambda s: APP / s / "pocket.imageset" / "pocket.png"),
            ("app pocket_icon", lambda s: APP / s / "pocket_icon.imageset" / "pocket_icon.png")]
    cols += [(n, (lambda n: lambda s: OUT / s / f"{n}.png")(n)) for n in NEW]
    row_big = LABEL + CELL + PAD
    row_small = LABEL + SMALL + PAD
    W = PAD + len(cols) * (CELL + PAD)
    H = PAD + len(SKINS) * (row_big + row_small)
    sheet = Image.new("RGB", (W, H), PAGE)
    draw = ImageDraw.Draw(sheet)
    y = PAD
    for skin in SKINS:
        for i, (label, src) in enumerate(cols):
            x = PAD + i * (CELL + PAD)
            draw.text((x, y), f"{skin} · {label}", fill=(150, 150, 160))
            img = Image.open(src(skin)).convert("RGBA").resize((CELL, CELL), Image.LANCZOS)
            sheet.paste(img, (x, y + LABEL), img)
        y += row_big
        for i, (label, src) in enumerate(cols):
            x = PAD + i * (CELL + PAD)
            draw.text((x, y), "60 px", fill=(110, 110, 120))
            img = Image.open(src(skin)).convert("RGBA").resize((SMALL, SMALL), Image.LANCZOS)
            sheet.paste(img, (x, y + LABEL), img)
        y += row_small
    sheet.save(OUT / "compare.png", optimize=True)
    print("wrote", OUT / "compare.png")


if __name__ == "__main__":
    main()
