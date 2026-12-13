package com.sonia.etftogo.core.game

/**
 * 一支 ETF 的持股摘要：怪獸成長模型的唯一輸入。App 層負責從持股與配息紀錄彙總，核心層不碰資料來源（企劃 1：怪獸與真實
 * 持股連動）。髒資料（負數、NaN、無限大）一律當 0：成長階段寧可保守，也不要因為一筆壞資料跳級。
 */
class MonsterHoldingSummary(shares: Double = 0.0, marketValue: Double = 0.0, totalDividendsReceived: Double = 0.0) {
    /** 持有股數（同一代號多筆持股合計，含零股）。 */
    val shares: Double = clean(shares)
    /** 目前市值（台幣）。沒有報價時 App 層以成本代替，所以這裡只要求是個非負的有限數。 */
    val marketValue: Double = clean(marketValue)
    /** 歷來實際入帳的配息合計（台幣）：只算已入帳，預估與已公告未入帳的不算養分。 */
    val totalDividendsReceived: Double = clean(totalDividendsReceived)

    override fun equals(other: Any?): Boolean = other is MonsterHoldingSummary && shares == other.shares &&
        marketValue == other.marketValue && totalDividendsReceived == other.totalDividendsReceived
    override fun hashCode(): Int = listOf(shares, marketValue, totalDividendsReceived).hashCode()
    override fun toString(): String = "MonsterHoldingSummary(shares=$shares, marketValue=$marketValue, totalDividendsReceived=$totalDividendsReceived)"

    private companion object {
        fun clean(value: Double): Double = if (value.isFinite() && value > 0) value else 0.0
    }
}

/**
 * 怪獸的成長階段，只由「你真的存了多少」決定：股數、市值與累積領息都是使用者自己累積出來的，不是運氣。rawValue 即階段序，
 * UI 以它決定體型大小與光環強度。
 */
enum class MonsterStage(val rawValue: Int, val label: String) {
    UNHELD(0, "未持有"),
    SEEDLING(1, "幼苗"),
    GROWING(2, "成長"),
    MATURE(3, "成熟"),
    ULTIMATE(4, "完全體");

    /** 下一階段；完全體沒有下一階。 */
    val next: MonsterStage? get() = entries.firstOrNull { it.rawValue == rawValue + 1 }
}

object MonsterGrowth {
    // 門檻：每個門檻都用「或」連接兩條路：市值路線獎勵投入的金額，領息路線獎勵時間與耐心。股數路線只出現在幼苗→成長。
    /** 成長：持有滿一張（1,000 股）。 */
    const val growingShares = 1_000.0
    /** 成長：市值 5 萬。 */
    const val growingValue = 50_000.0
    /** 成熟：市值 20 萬。 */
    const val matureValue = 200_000.0
    /** 成熟：累積領息 1 萬。 */
    const val matureDividends = 10_000.0
    /** 完全體：市值 50 萬。 */
    const val ultimateValue = 500_000.0
    /** 完全體：累積領息 3 萬。 */
    const val ultimateDividends = 30_000.0

    /** 往下一階段的進度：目前階段、下一階段、完成比例（0…1，以最接近達標的那條路計），以及每條路各還差多少。 */
    data class Progress(
        val stage: MonsterStage,
        /** null 表示已是完全體。 */
        val next: MonsterStage?,
        /** 往下一階段的完成比例；完全體為 1。 */
        val fraction: Double,
        /** 市值路線還差的金額；該階段沒有市值路線、或已達標時為 0。 */
        val valueShortfall: Double,
        /** 股數路線還差的股數；只有未持有→幼苗與幼苗→成長有股數路線，其餘為 0。 */
        val sharesShortfall: Double,
        /** 領息路線還差的金額；成長以前的階段沒有領息路線，為 0。 */
        val dividendsShortfall: Double,
    )

    /**
     * 這支怪獸現在的階段。前提是真的持有（shares > 0）：賣光了就回到未持有；只要還持有，哪怕只剩零股，領息照常計入，所以
     * 沒有報價（市值 0）時，光靠領息也能升到成熟、完全體。
     */
    fun stage(summary: MonsterHoldingSummary): MonsterStage {
        if (summary.shares <= 0) return MonsterStage.UNHELD
        if (summary.marketValue >= ultimateValue || summary.totalDividendsReceived >= ultimateDividends) return MonsterStage.ULTIMATE
        if (summary.marketValue >= matureValue || summary.totalDividendsReceived >= matureDividends) return MonsterStage.MATURE
        if (summary.shares >= growingShares || summary.marketValue >= growingValue) return MonsterStage.GROWING
        return MonsterStage.SEEDLING
    }

    fun progress(summary: MonsterHoldingSummary): Progress {
        val stage = stage(summary)
        val next = stage.next ?: return Progress(stage, null, 1.0, 0.0, 0.0, 0.0)
        return when (next) {
            // 未持有→幼苗沒有中間進度：買進第一股就喚醒，sharesShortfall 的 1 代表「第一股」。
            MonsterStage.SEEDLING -> Progress(stage, next, 0.0, 0.0, 1.0, 0.0)
            MonsterStage.GROWING -> Progress(stage, next,
                minOf(1.0, maxOf(summary.shares / growingShares, summary.marketValue / growingValue)),
                maxOf(0.0, growingValue - summary.marketValue),
                maxOf(0.0, growingShares - summary.shares),
                0.0)
            MonsterStage.MATURE -> Progress(stage, next,
                minOf(1.0, maxOf(summary.marketValue / matureValue, summary.totalDividendsReceived / matureDividends)),
                maxOf(0.0, matureValue - summary.marketValue),
                0.0,
                maxOf(0.0, matureDividends - summary.totalDividendsReceived))
            MonsterStage.ULTIMATE -> Progress(stage, next,
                minOf(1.0, maxOf(summary.marketValue / ultimateValue, summary.totalDividendsReceived / ultimateDividends)),
                maxOf(0.0, ultimateValue - summary.marketValue),
                0.0,
                maxOf(0.0, ultimateDividends - summary.totalDividendsReceived))
            // next 只會是目前階段的下一階，unheld 沒有前一階，不可能成為 next。
            MonsterStage.UNHELD -> Progress(stage, next, 0.0, 0.0, 0.0, 0.0)
        }
    }
}
