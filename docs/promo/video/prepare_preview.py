"""商店預覽草稿的素材：從 design/lobby 的實機截圖裁出單一畫面，並把配樂剪成 28 秒、尾端淡出。

用法：python docs/promo/video/prepare_preview.py D:/Projects/ETFToGo
這些截圖是 2026-12-05／06 的版本（還有「口袋」舊名），只是暫代；功能做完要換成實機錄影。
"""
import shutil
import sys
import wave
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
OUT = HERE / "preview" / "assets"

# 五格並排圖的每一格（原圖座標）。
FIVE = [(12, 12, 512, 1110), (525, 12, 1025, 1110), (1038, 12, 1538, 1110), (1551, 12, 2051, 1110), (2064, 12, 2564, 1110)]
FOUR = [(12, 12, 516, 1110), (529, 12, 1033, 1110), (1046, 12, 1550, 1110), (1563, 12, 2067, 1110)]


def save(img: Image.Image, name: str, height: int = 1560) -> None:
    w = round(img.width * height / img.height)
    img.convert("RGB").resize((w, height), Image.LANCZOS).save(OUT / name, "WEBP", quality=88, method=4)


def main(root: str) -> None:
    lobby = Path(root) / "design" / "lobby"
    (OUT / "screens").mkdir(parents=True, exist_ok=True)
    (OUT / "audio").mkdir(parents=True, exist_ok=True)
    (OUT / "fonts").mkdir(parents=True, exist_ok=True)
    shutil.copy(Path(root) / "App" / "Resources" / "Fonts" / "NotoSansTC-Bold.ttf", OUT / "fonts")
    save(Image.open(lobby / "real-lobby-blackgold-v3.png"), "screens/lobby.webp")
    skins = Image.open(lobby / "real-lobby-five-skins-v5.png")
    for i, box in enumerate(FIVE):
        save(skins.crop(box), f"screens/theme-{i + 1}.webp")
    save(Image.open(lobby / "dex-new-page-five.png").crop(FIVE[0]), "screens/dex.webp")
    other = Image.open(lobby / "real-other-screens-v3.png")
    save(other.crop(FOUR[0]), "screens/find.webp")

    # 配樂：社群短片的 bed.wav 剪成 28 秒，最後 1.5 秒淡出。
    src = HERE / "social" / "assets" / "audio" / "bed.wav"
    with wave.open(str(src)) as w:
        params = w.getparams()
        data = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).reshape(-1, params.nchannels)
    n = 28 * params.framerate
    out = data[:n].astype(np.float32)
    fade = int(1.5 * params.framerate)
    out[-fade:] *= np.linspace(1, 0, fade)[:, None]
    with wave.open(str(OUT / "audio" / "bed28.wav"), "wb") as w:
        w.setparams(params)
        w.writeframes(out.astype(np.int16).tobytes())
    print("ok", sorted(p.name for p in (OUT / "screens").iterdir()))


if __name__ == "__main__":
    main(sys.argv[1])
