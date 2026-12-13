"""在本機合成存股獸短片的配樂：手遊風 8-bit，120 BPM，30 秒（15 小節，每小節 2 秒）。

用法：python docs/promo/video/make_audio.py <輸出.wav>
不用下載任何東西，也沒有授權問題。段落對齊影片分鏡（秒）：
  0–2   開場：鼓＋貝斯，直接進拍子（第 1 格就是勾子，不鋪陳）
  2–11  主旋律：收集、升級
  11–18 對戰：鼓加倍、旋律升高
  18–26 訓練、習慣：回到主旋律
  26–30 收尾：一個大和弦，最後 1.2 秒淡出
"""

import sys
import wave

import numpy as np

SR = 44100
BPM = 120
BEAT = 60 / BPM  # 0.5 秒
LENGTH = 30.0


def note(n: int) -> float:
    """MIDI 音高轉頻率。"""
    return 440.0 * 2 ** ((n - 69) / 12)


def square(freq: float, dur: float, duty: float = 0.5) -> np.ndarray:
    t = np.arange(int(SR * dur)) / SR
    return np.where((t * freq) % 1 < duty, 1.0, -1.0)


def triangle(freq: float, dur: float) -> np.ndarray:
    t = np.arange(int(SR * dur)) / SR
    return 2 * np.abs(2 * ((t * freq) % 1) - 1) - 1


def envelope(n: int, attack: float = 0.004, release: float = 0.06) -> np.ndarray:
    env = np.ones(n)
    a, r = int(SR * attack), int(SR * release)
    env[:a] = np.linspace(0, 1, a)
    if r < n:
        env[-r:] = np.linspace(1, 0, r)
    return env


rng = np.random.default_rng(7)  # 固定種子：每次輸出都一樣


def kick() -> np.ndarray:
    n = int(SR * 0.18)
    t = np.arange(n) / SR
    freq = 150 * np.exp(-t * 28) + 48
    return np.sin(2 * np.pi * np.cumsum(freq) / SR) * np.exp(-t * 16)


def snare() -> np.ndarray:
    n = int(SR * 0.16)
    t = np.arange(n) / SR
    return (rng.uniform(-1, 1, n) * 0.8 + np.sin(2 * np.pi * 190 * t) * 0.3) * np.exp(-t * 22)


def hat() -> np.ndarray:
    n = int(SR * 0.05)
    noise = rng.uniform(-1, 1, n)
    noise = noise - np.convolve(noise, np.ones(4) / 4, mode="same")  # 粗略高通，聲音比較亮
    return noise * np.exp(-np.arange(n) / SR * 70)


def place(track: np.ndarray, clip: np.ndarray, at: float, gain: float) -> None:
    i = int(at * SR)
    j = min(len(track), i + len(clip))
    if i < len(track):
        track[i:j] += clip[: j - i] * gain


# C 大調進行：C – G – Am – F，每個和弦一小節（2 秒）。
CHORDS = [(48, [60, 64, 67]), (43, [59, 62, 67]), (45, [57, 60, 64]), (41, [57, 60, 65])]
# 主旋律（每小節 8 個八分音符；None 是休止），兩小節一句。
MELODY_A = [72, None, 76, 79, 76, None, 74, 72, 71, None, 74, 79, 74, None, 72, 71]
MELODY_B = [69, None, 72, 76, 72, None, 74, 76, 77, None, 76, 74, 72, None, 74, 76]
MELODY_BATTLE = [79, 79, 84, 79, 76, 79, 83, 79, 81, 81, 84, 81, 77, 81, 84, 86]


def build() -> np.ndarray:
    out = np.zeros(int(SR * LENGTH))
    bars = int(LENGTH / (4 * BEAT))
    for bar in range(bars):
        start = bar * 4 * BEAT
        battle = 11 <= start < 18
        ending = start >= 26
        root, chord = CHORDS[bar % 4]

        if ending:
            # 收尾：C 大和弦長音＋一下大鼓
            for n in [48, 60, 64, 67, 72]:
                tone = square(note(n), 3.6, 0.25) * envelope(int(SR * 3.6), release=1.2) * 0.09
                place(out, tone, start, 1)
            place(out, kick(), start, 0.9)
            break

        # 貝斯：八分音符跳八度（三角波）
        for i in range(8):
            n = root if i % 2 == 0 else root + 12
            tone = triangle(note(n), BEAT / 2 * 0.9)
            place(out, tone * envelope(len(tone)), start + i * BEAT / 2, 0.32)

        # 和弦琶音：十六分音符，對戰段更快更亮
        arp_step = BEAT / 4
        for i in range(16):
            n = chord[i % 3] + (12 if battle else 0)
            tone = square(note(n), arp_step * 0.8, 0.125)
            place(out, tone * envelope(len(tone), release=0.02), start + i * arp_step, 0.045)

        # 主旋律：開場那一小節不放，讓鼓和貝斯先把拍子立起來
        if bar >= 1:
            phrase = MELODY_BATTLE if battle else (MELODY_A if (bar // 2) % 2 == 0 else MELODY_B)
            half = phrase[(bar % 2) * 8:(bar % 2) * 8 + 8]
            for i, n in enumerate(half):
                if n is None:
                    continue
                tone = square(note(n), BEAT / 2 * 0.85, 0.5)
                place(out, tone * envelope(len(tone), release=0.05), start + i * BEAT / 2, 0.085)

        # 鼓：大鼓在 1、3 拍，小鼓在 2、4 拍；對戰段大鼓每拍都打
        for beat in range(4):
            t = start + beat * BEAT
            if beat % 2 == 0 or battle:
                place(out, kick(), t, 0.75)
            if beat % 2 == 1:
                place(out, snare(), t, 0.32)
            for k in range(2 if not battle else 4):
                place(out, hat(), t + k * BEAT / (2 if not battle else 4), 0.12)

    # 最後 1.2 秒淡出
    fade = int(SR * 1.2)
    out[-fade:] *= np.linspace(1, 0, fade)
    # 峰值壓在 -1 dBFS 以下
    out *= 10 ** (-1.5 / 20) / max(1e-9, np.max(np.abs(out)))
    return out


def main(path: str) -> None:
    data = (build() * 32767).astype(np.int16)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(data.tobytes())
    print(f"寫好 {path}：{LENGTH} 秒，{BPM} BPM")


if __name__ == "__main__":
    main(sys.argv[1])
