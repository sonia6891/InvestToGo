package com.sonia.etftogo.core.models

/**
 * 用 AI 之前的同意 (使用者 2026-12-19; App Review Guideline 5.1.2(i): say which third-party AI gets the data and ask first).
 * Shown once, in the door of every 會員＋AI screen, before the tool itself; nothing is sent until 「我同意，開始用」. The same
 * words as the iPhone's `AIConsent` (App/AI/AIGate.swift), and the same facts as 隱私與安全's AI section.
 */
object AIConsent {
    /** Kept on this phone only. */
    const val KEY = "ai.consent"
    const val title = "用 AI 之前，先跟你說一聲"
    val lines = listOf(
        "你按送出的內容，會經過我們的伺服器，交給 Anthropic 的 Claude 來回答。",
        "送什麼出去，畫面上都會先寫給你看；語音記帳是說完就送出。",
        "不含你的帳號、電子郵件或姓名，不會被保存，也不會拿去訓練 AI。",
    )
    const val agree = "我同意，開始用"
    const val note = "不同意就不會送出任何東西。細節在設定 › 隱私與安全。"

    /**
     * Whether to ask now. UI tests open the AI screens straight away (`--ui-testing --demo-ai`), so they are not asked
     * unless they pass `--ai-consent`.
     */
    fun needed(agreed: Boolean, testing: Boolean, forced: Boolean): Boolean = !agreed && (!testing || forced)
}
