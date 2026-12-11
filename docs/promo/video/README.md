# 存股獸 行銷影片（HyperFrames）

兩個專案，都用 HyperFrames（HTML 動畫在本機輸出 MP4）：

| 資料夾 | 是什麼 | 尺寸 | 成品 |
|---|---|---|---|
| `social/` | 30 秒直式社群短片（IG Reels／TikTok／YouTube Shorts） | 1080×1920、30fps | 主資料夾 `marketing/video/存股獸-社群短片-30s.mp4` |
| `preview/` | App Store 商店預覽影片**草稿** | 886×1920、30fps、28 秒 | 主資料夾 `marketing/video/存股獸-商店預覽-草稿.mp4` |

MP4 不進 git（主資料夾的 `marketing/` 被 `.git/info/exclude` 排除）。

## 重新產生素材

素材從主資料夾的 App 美術產生（`design/` 的截圖和小獸動作格沒有進 git，所以要指向主資料夾）：

```
python docs/promo/video/prepare_assets.py D:/Projects/ETFToGo    # social/assets：卡圖、小獸、大廳截圖、圖示、字型
python docs/promo/video/make_audio.py                             # social/assets/audio/bed.wav：120 BPM 晶片配樂，30 秒
python docs/promo/video/prepare_preview.py D:/Projects/ETFToGo   # preview/assets：裁好的實機截圖、28 秒配樂、字型
```

音效（`social/assets/audio/sfx/*.mp3`）來自 media-use 內附的 Pixabay 音效（Pixabay 授權，可商用、不用標示）。

## 預覽、檢查、輸出

在各專案資料夾裡：

```
npx hyperframes preview --background   # 瀏覽器預覽（也可以用 HyperFrames 桌面 App 開來改）
npx hyperframes check --json
npx hyperframes snapshot --at 1,5,9
npx hyperframes render --quality delivery -o D:/Projects/ETFToGo/marketing/video/<檔名>.mp4
```

`social/SPEC.md` 是分鏡與規格，`social/REVIEW.md` 是審片紀錄（改之前先讀）。

## 商店預覽草稿要換的東西

Apple 規定商店預覽只能放 App 實際畫面。草稿裡：

- 大廳、圖鑑卡、外觀主題、找 ETF 用的是 2026-12-05／06 的實機截圖，畫面上還有「口袋」舊名，要換成新版實機錄影。
- 對戰回放、面對面對戰、配息月曆三段是「待換」字卡，等功能做完、錄到實機畫面再換。
- 換好後重跑 `check` 和 `render`。
