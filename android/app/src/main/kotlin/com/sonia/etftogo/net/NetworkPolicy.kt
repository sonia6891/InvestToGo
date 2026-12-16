package com.sonia.etftogo.net

import java.net.URI

/**
 * The only hosts the app talks to (spec 7.5), as the iPhone does. One table; `NetworkPolicyTest` checks it, and
 * [HttpClient] refuses anything else. Adding a host: add a row here with who it is and why, and the test's expectation.
 */
object NetworkPolicy {
    data class Host(val name: String, val who: String, val why: String)

    val allowedHosts: List<Host> = listOf(
        Host("www.twse.com.tw", "證交所", "ETF 名單、收盤價、官方配息"),
        Host("openapi.twse.com.tw", "證交所 OpenAPI", "每日行情"),
        Host("www.tpex.org.tw", "櫃買中心", "上櫃 ETF 名單與行情"),
        Host("info.tpex.org.tw", "櫃買中心", "上櫃 ETF 資訊"),
        Host("www.sitca.org.tw", "投信投顧公會", "年度費用率"),
        Host("etfapi.yuantaetfs.com", "元大投信", "成分股（PCF）"),
        Host("cwapi.cathaysite.com.tw", "國泰投信", "成分股"),
        Host("websys.fsit.com.tw", "富邦投信", "成分股"),
        Host("www.capitalfund.com.tw", "群益投信", "成分股"),
        Host("www.fhtrust.com.tw", "復華投信", "成分股"),
        Host("www.ctbcinvestments.com.tw", "中國信託投信", "成分股"),
        Host("api.fugle.tw", "富果", "即時報價，只在使用者填了自己的金鑰時"),
        // Added after spec 7.5 (iPhone 2026-12-04 account design, AI tools, usage stats): the app's own backend.
        Host("bpovoxjdqdwhhlfwgpep.supabase.co", "存股獸後台（Supabase）", "帳號、雲端備份、AI 工具、匿名使用統計、新版本提醒"),
    )

    private val names = allowedHosts.map { it.name }.toSet()

    /** True for an https URL on an allowed host, on the default port, without user info. */
    fun allows(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme == "https" && uri.host?.lowercase() in names && uri.port == -1 && uri.userInfo == null
    }
}
