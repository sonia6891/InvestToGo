# 功能說明與行銷重做 執行計畫

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 寫好存股獸的功能說明文件、商店文案與截圖說明、新官網，做好 30 秒直式社群短片和商店預覽剪輯。

**Architecture:** 文字成品都是 Markdown／HTML，用一支 Python 檢查腳本守住字數上限、禁用詞和價格。影片用 HyperFrames（HTML 動畫）在本機輸出 MP4，音樂與音效用 Python 在本機合成。

**Tech Stack:** Markdown、HTML／CSS、Python 3（標準函式庫）、HyperFrames CLI、ffmpeg。

**Spec:** `docs/superpowers/specs/2026-12-08-feature-guide-and-marketing-design.md`

## Global Constraints

- 只有繁體中文（台灣用語）。
- 名稱：「存股獸」「怪獸會員」「會員＋AI」「外觀主題」；禁用「皮膚」「口袋會員」「ETF 袋著走」「投資袋著走」。
- 價格：怪獸會員 NT$150／月、NT$1,290／年；會員＋AI NT$390／月、NT$2,990／年。
- 前 3 天全開、不綁卡、不自動扣款；之後鎖住只剩方案頁。沒有商店的免費試用或優惠。
- 客服信箱 sonia6891@gmail.com。
- 不暗示報酬、不推薦標的；對戰數值是遊戲規則，不代表 ETF 好壞。
- Android 功能與 iPhone 相同（含會員＋AI），只用 Google 登入。
- 面對面對戰照已做好來寫。
- 不推送、不上傳、不上線。

## Review Focus

- 文案寫了 App 沒有的功能或錯的入口路徑：功能說明每一節都要對照程式寫入口；商店文案只寫功能說明裡有的東西。
- 字數超過商店上限（尤其關鍵字以 bytes 計）：檢查腳本量。
- 舊名字、錯價格混進官網的舊段落：檢查腳本也掃官網。
- 影片字幕在手機上太小或被 Reels 介面蓋住：字幕放在上下各留 250px 的安全區內，最小字級 56px。
- 商店預覽影片混進 App 以外的畫面：預覽版只用截圖，不放小獸動畫和裝飾。

---

### Task 1: 檢查腳本

**Files:**
- Create: `docs/promo/check_copy.py`

**Interfaces:**
- Produces: `python docs/promo/check_copy.py <檔案...>`，有問題時列出並以 1 結束。商店文案檔用 `<!-- field:名稱 max:數字 [bytes] -->` 開頭、`<!-- /field -->` 結尾標出每個欄位。

- [ ] 寫腳本：掃禁用詞（Global Constraints 的四個舊名，加上「保證獲利」「穩賺」「免費試用」）；出現「NT$」的地方只允許四個正確價格；依欄位標記檢查字數（bytes 用 UTF-8）。
- [ ] 用一個含「皮膚」和超長副標題的暫存檔跑一次，確認兩個問題都報出來。
- [ ] commit。

### Task 2: 功能說明文件

**Files:**
- Create: `docs/2026-12-08-feature-guide.md`

- [ ] 依設計 5.1 的 11 節結構，對照 `App/`、`PocketCore/`、對戰指南、各規格、面對面對戰設計（`claude/face-to-face-battle-design` 分支）、Android 設計寫完。每節寫：從哪裡進去、畫面上有什麼、能做什麼、限制。用畫面上的字。
- [ ] 跑 `python docs/promo/check_copy.py docs/2026-12-08-feature-guide.md`，通過。
- [ ] commit。

### Task 3: 商店文案與截圖說明

**Files:**
- Create: `docs/promo/store-listing.md`

- [ ] 寫 App Store（名稱 30、副標題 30、宣傳文字 170、描述 4000、關鍵字 100 bytes、新功能說明 4000）和 Google Play（名稱 30、簡短說明 80、完整說明 4000）各欄位，加欄位標記；寫 10 張截圖的畫面、示範狀態、大標、小字；寫送審備註的更新段落（面對面對戰、跟小存練習）。
- [ ] 跑檢查腳本，通過。
- [ ] commit。

### Task 4: 官網

**Files:**
- 在 `D:\Projects\investtogo-site` 用 `git worktree add` 開 `claude/relaunch`，放在 `D:\Projects\_wt\investtogo-relaunch`。
- Modify: `index.html`、`support/index.html`、`assets/style.css`（必要時）、`assets/` 新圖。

- [ ] 把主資料夾三個未 commit 檔案原樣複製進 worktree，commit 一筆「接上 12-04 的改名與隱私權改寫」。
- [ ] 依設計 5.3 改首頁與支援頁。
- [ ] 跑檢查腳本掃兩頁，通過；用內建瀏覽器開本機檔案，手機寬度與桌面寬度各截一張圖確認版面。
- [ ] commit（不推送）。

### Task 5: 社群短片與商店預覽

**Files:**
- Create: `docs/promo/video/`（HyperFrames 專案、`make_audio.py`、`README.md`）
- 成品：`D:\Projects\ETFToGo\marketing\video\cungushou-social-30s.mp4`、`cungushou-preview-draft.mp4`

- [ ] 讀 hyperframes 技能，建專案；整理素材（小獸渲染圖、圖鑑卡美術、主題圖、App 圖示、新版實機截圖）。
- [ ] `make_audio.py` 合成 30 秒、約 120 BPM 的配樂與翻卡、升級、對戰、收尾音效。
- [ ] 依設計 5.4 分鏡做社群短片（1080×1920、30fps）；擷取關鍵影格檢查字幕安全區與可讀性；輸出 MP4。
- [ ] 做商店預覽剪輯（886×1920，只用截圖）；輸出草稿 MP4。
- [ ] commit 原始檔（不 commit MP4）。

### Task 6: 交付

- [ ] 把功能說明、商店文案、官網截圖、兩支影片交給使用者看；依意見修改。
- [ ] 核准後把商店文案同步到主資料夾的 `marketing/listing/*.txt`。
- [ ] 在共享筆記資料夾留交接筆記。
