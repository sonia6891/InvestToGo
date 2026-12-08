"""把 App 的現有美術整理成影片素材（縮到影片用得到的大小，不放大）。

用法（在 repo 根目錄）：python docs/promo/video/prepare_assets.py <主資料夾>
<主資料夾> 是 D:/Projects/ETFToGo，`design/` 底下的渲染圖和實機截圖只在那裡（沒進 git）。
輸出到 docs/promo/video/social/assets/ 和 docs/promo/video/preview/assets/。
"""

import json
import shutil
import sys
from pathlib import Path

from PIL import Image

REPO = Path(__file__).resolve().parents[3]
MAIN = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("D:/Projects/ETFToGo")
OUT = Path(__file__).resolve().parent / "social" / "assets"

# 影片裡出現的圖鑑卡（代號）。角色名與名稱從 App 的資料讀，不手打。
CARDS = ["0050", "0056", "00878", "006208", "00919"]


def save(im: Image.Image, path: Path, width: int, quality: int = 82) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    if im.width > width:  # 只縮小，絕不放大
        im = im.resize((width, round(im.height * width / im.width)), Image.LANCZOS)
    im.save(path, quality=quality, method=4)


def main() -> None:
    res = REPO / "PocketCore/Sources/PocketCore/Resources"
    chars = json.loads((res / "dex-characters.json").read_text(encoding="utf-8"))
    funds = {f["id"]: f for f in json.loads((res / "catalog.json").read_text(encoding="utf-8"))["funds"]}

    fonts = OUT / "fonts"
    fonts.mkdir(parents=True, exist_ok=True)
    for name in ["NotoSansTC-Bold.ttf", "Anton-Regular.ttf"]:
        shutil.copy(REPO / "App/Resources/Fonts" / name, fonts / name)

    # 圖鑑卡角色
    meta = {}
    for code in CARDS:
        im = Image.open(REPO / f"App/Assets.xcassets/Characters/{code}.imageset/{code}.jpg").convert("RGB")
        save(im, OUT / "cards" / f"{code}.webp", 520)
        meta[code] = {"character": chars[code], "name": funds[code]["name"]}
    (OUT / "cards" / "cards.json").write_text(json.dumps(meta, ensure_ascii=False, indent=1), encoding="utf-8")

    # 小獸：拿卡的定裝圖、App 裡 3D 模型的跳躍與揮手動作（每格都留）
    save(Image.open(REPO / "App/Assets.xcassets/Mascot.imageset/Mascot.png").convert("RGBA"), OUT / "mascot" / "hold.webp", 760)
    for clip in ["hop", "wave"]:
        frames = sorted((MAIN / f"design/mascot/v2/blender/out-app/frames/{clip}").glob("f_*.png"))
        for i, f in enumerate(frames):
            if (OUT / "mascot" / clip / f"{i:03d}.webp").exists():
                continue  # 已經轉過的格不重做
            save(Image.open(f).convert("RGBA"), OUT / "mascot" / clip / f"{i:03d}.webp", 720, 80)
        print(clip, len(frames), "格")

    # 實機畫面：黑金大廳
    lobby = Image.open(MAIN / "design/lobby/real-lobby-blackgold-v3.png").convert("RGB")
    save(lobby, OUT / "screens" / "lobby.webp", 1206, 88)

    # App 圖示
    save(Image.open(REPO / "App/Assets.xcassets/AppIcon.appiconset/AppIcon.png").convert("RGB"), OUT / "icon.webp", 360, 90)


if __name__ == "__main__":
    main()
