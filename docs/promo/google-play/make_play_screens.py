"""Google Play phone screenshots: the long side may be at most twice the short side, so the 6.9-inch App Store
screenshots (1320x2868, 2.17:1) get side margins in their own edge colour to exactly 2:1 (1434x2868).
Usage: python3 -I make_play_screens.py <folder with 01-hero.png ...> <out folder>"""
import sys
from pathlib import Path
from PIL import Image

src, out = Path(sys.argv[1]), Path(sys.argv[2])
out.mkdir(parents=True, exist_ok=True)
for path in sorted(src.glob("*.png")):
    im = Image.open(path).convert("RGB")
    w, h = im.size
    need = -(-h // 2)  # width so that h / w <= 2
    if w >= need:
        im.save(out / path.name)
        continue
    pad = need - w
    left = im.crop((0, 0, 1, h)).resize((pad // 2, h))
    right = im.crop((w - 1, 0, w, h)).resize((pad - pad // 2, h))
    canvas = Image.new("RGB", (need, h))
    canvas.paste(left, (0, 0)); canvas.paste(im, (pad // 2, 0)); canvas.paste(right, (pad // 2 + w, 0))
    canvas.save(out / path.name)
    print(path.name, canvas.size)
