package com.sonia.etftogo.core.models

// What a fund is, read from its official type and its name (iPhone App/Theme.swift `extension Fund`): the facets 找 ETF
// filters by and ETF 詳情's 資訊 lists. Pure rules, added to core for the Android port of 找 ETF (2026-12-12).

private fun Fund.matches(pattern: String, text: String? = null): Boolean = Regex(pattern).containsMatchIn(text ?: name)

val Fund.isActive: Boolean get() = id.endsWith("A") || name.contains("主動") || (fundType ?: "").contains("主動")
val Fund.managementStyle: String get() = if (isActive) "主動式" else "被動式"
val Fund.marketName: String get() = when (market) { "TPEx" -> "上櫃"; "TWSE" -> "上市"; else -> "上市櫃" }

val Fund.assetClass: String get() {
    val type = fundType ?: ""
    return when {
        type.contains("債") || name.contains("債") -> "債券"
        type.contains("槓桿") || strategy == Strategy.RISK -> "槓桿／反向"
        type.contains("期貨") -> "期貨"
        type.contains("國外") -> "海外股票"
        type.contains("國內") -> "台股"
        else -> "其他"
    }
}

object FundFacets {
    val assetClasses = listOf("台股", "海外股票", "債券", "槓桿／反向", "期貨", "其他")
    private val houses = listOf(
        "華南永昌" to "華南永昌投信", "第一金" to "第一金投信", "大華銀" to "大華銀投信", "富蘭克林" to "富蘭克林華美投信",
        "FT" to "富蘭克林華美投信", "中國信託" to "中國信託投信", "中信" to "中國信託投信", "貝萊德" to "貝萊德投信", "聯博" to "聯博投信",
        "野村" to "野村投信", "摩根" to "摩根投信", "安聯" to "安聯投信", "匯豐" to "匯豐中華投信", "街口" to "街口投信", "元大" to "元大投信",
        "富邦" to "富邦投信", "國泰" to "國泰投信", "群益" to "群益投信", "復華" to "復華投信", "永豐" to "永豐投信", "凱基" to "凱基投信",
        "統一" to "統一投信", "兆豐" to "兆豐投信", "新光" to "新光投信", "台新" to "台新投信", "玉山" to "玉山投信", "中租" to "中租投信",
        "保德信" to "保德信投信", "瀚亞" to "瀚亞投信", "路博邁" to "路博邁投信",
    )

    internal fun issuer(fund: Fund): String? {
        for (text in listOf(fund.fullName ?: "", fund.name)) {
            var trimmed = text
            for (prefix in listOf("主動", "期")) if (trimmed.startsWith(prefix)) trimmed = trimmed.removePrefix(prefix)
            houses.firstOrNull { trimmed.startsWith(it.first) }?.let { return it.second }
        }
        return null
    }
}

/** The design's filter vocabulary: 債券, 商品 or 股票. */
val Fund.assetKind: String get() {
    val type = fundType ?: ""
    return when {
        type.contains("債") || name.contains("債") -> "債券"
        type.contains("期貨") || matches("黃金|原油|白銀|黃豆|小麥|商品|石油") -> "商品"
        else -> "股票"
    }
}

val Fund.structure: String get() = when {
    matches("正2|槓桿|2X") || id.endsWith("L") -> "槓桿型"
    matches("反1|反向|-1") || id.endsWith("R") -> "反向型"
    else -> "一般型"
}

/**
 * A bond ETF whose sale is free of the securities transaction tax ([com.sonia.etftogo.core.analytics.SellCosts]):
 * 證券交易稅條例 第2-1條 (law.moj.gov.tw pcode G0340078, read 2026-12-17) stops the tax only for bond 指數股票型基金
 * (index ETFs), leaving leveraged and inverse ones out (「槓桿型及反向型之債券指數股票型基金受益憑證，不適用之」): so
 * 00680L, 00681R and the actively managed bond ETFs (00980D–00987D) pay the 0.1% like other ETFs. A bill adding the
 * active ones from 2027 was in the Legislative Yuan in 2026-11; its passage was not confirmed when this was written.
 */
val Fund.taxExemptBond: Boolean get() = assetKind == "債券" && structure == "一般型" && !isActive

val Fund.industry: String? get() = when {
    assetKind != "股票" -> null
    matches("半導體|科技|電子|5G|AI|晶片|IC|通訊|網通|資安|雲端|電動車|機器人|元宇宙|智能|創新|未來|數位|網路") -> "科技"
    matches("金融|銀行|保險|證券") -> "金融"
    matches("航運|鋼鐵|塑化|水泥|營建|綠能|電池|原物料|能源|基建|公用|不動產|REIT|生技|醫療|消費|汽車|工業") -> "傳產"
    else -> "跨產業"
}

val Fund.region: String get() {
    val type = fundType ?: ""
    val text = name + " " + (fullName ?: "")
    return when {
        type.contains("國內") -> "台灣"
        matches("美國|美股|美債|標普|S&P|那斯達克|NASDAQ|道瓊|費城|美元|美", text) -> "美國"
        matches("日本|日經|東證", text) -> "日本"
        matches("中國|滬深|上證|A50|恒生|香港|中概|深證", text) -> "中國／香港"
        matches("印度", text) -> "印度"
        matches("歐洲|德國|歐盟|英國", text) -> "歐洲"
        matches("越南|東協|新興", text) -> "新興市場"
        matches("全球|世界|已開發", text) -> "全球"
        type.contains("國外") -> "其他海外"
        else -> "台灣"
    }
}

val Fund.theme: String get() = when {
    strategy == Strategy.INCOME || matches("高股息|高息|優息|股利") -> "高股息"
    strategy == Strategy.SAVING || matches("台灣50|台50|中型100|市值|MSCI台灣|摩台|富櫃50|臺灣50|台灣領袖") -> "市值型"
    matches("半導體|科技|電動車|5G|AI|晶片|IC|通訊|網通|資安|雲端|生技|醫療|金融|綠能|電池|元宇宙|機器人|航運|創新|智能|電子|未來|ESG|永續") -> "產業主題"
    else -> "其他"
}

val Fund.managementType: String get() = if (isActive) "主動型" else "被動型"

/** Fund house, read from the start of the fund's full name or name. */
val Fund.issuer: String? get() = FundFacets.issuer(this)

/** Rough risk label by asset type (equity 中高, leveraged/futures 高, bonds 中); the prospectus has the real level. */
val Fund.riskLevel: String get() = when (assetClass) {
    "槓桿／反向", "期貨" -> "高"
    "債券" -> "中"
    else -> "中高"
}

val Fund.riskSentence: String get() = when (riskLevel) {
    "高" -> "槓桿或期貨部位使波動放大，屬高風險。"
    "中" -> "以債券為主，價格仍受利率影響，屬中度風險。"
    else -> "股價波動直接反映在淨值，屬中高風險。"
}
