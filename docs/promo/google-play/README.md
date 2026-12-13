# Google Play 圖片（2026-12-11）

Android 版還沒做，先備好上架要的圖，文字在 `../store-listing.md` 的「二、Google Play」。

- `feature-graphic-1024x500.png`：主題圖片（Feature graphic，必填）。用 App Store 第 1 張截圖 `01-hero`（6.9 吋）裁切重組，沒有用付費生成。重做：`python3 -I make_feature_graphic.py <01-hero.png> feature-graphic-1024x500.png`
- `icon-512.png`：高解析度圖示 512×512（32 位元 PNG），由 App 圖示縮成。
- 手機截圖：和 App Store 同樣 10 張。Google 規定長邊不能超過短邊 2 倍，6.9 吋那組（1320×2868）要先左右補邊成 1434×2868：`python3 -I make_play_screens.py <6.9 資料夾> <輸出資料夾>`。
- `feature-graphic-early-1024x500.png`（2026-12-11 已上傳 Play）：同一張主題圖拿掉第三行「記帳、配息、圖鑑卡、對戰，都在這裡」。Play 上的 App 還是 11/22 早期版、沒有對戰，先用這張，完整版上架時再換回 `feature-graphic-1024x500.png`。
