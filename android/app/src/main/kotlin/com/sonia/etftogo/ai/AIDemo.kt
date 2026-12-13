package com.sonia.etftogo.ai

import com.sonia.etftogo.net.HttpAnswer
import com.sonia.etftogo.net.HttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * `--ui-testing --demo-ai` (iPhone `AIClient.demo` and `AIClient.docs`): no network, no account, no purchase. Every answer
 * is a fixed sample that says it is one (「（示意回覆）」), so a screenshot can never pass for advice, and nothing reaches the
 * paid service.
 */
object AIDemoTransport : HttpTransport {
    const val MARK = "（示意回覆）"

    /** The service's monthly caps (`etftogo.ai_cap`), so the demo's counts look like the real ones. */
    val caps: Map<AIKind, Int> = mapOf(AIKind.ASK to 200, AIKind.CHECKUP to 20, AIKind.EXPLAIN_DIVIDEND to 60, AIKind.NARRATIVE to 20,
        AIKind.PROSPECTUS to 30, AIKind.PDF_HOLDINGS to 20, AIKind.VOICE_ENTRY to 150)

    override suspend fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpAnswer {
        val kind = runCatching {
            (Json.parseToJsonElement(body!!.decodeToString()).jsonObject["kind"] as? JsonPrimitive)?.contentOrNull
        }.getOrNull() ?: ""
        val json = json(kind) ?: return HttpAnswer(400, """{"error":"bad_request"}""".toByteArray())
        return HttpAnswer(200, json.toByteArray())
    }

    fun json(kind: String): String? {
        val m = MARK
        val cap = AIKind.entries.firstOrNull { it.raw == kind }?.let { caps[it] } ?: 20
        // The document kinds (iPhone `AIDocsDemo`) count against a cap of 20, as on iPhone.
        val docCap = 20
        val usage = """"usage":{"month":"2026-12","used":1,"cap":$cap}"""
        val docUsage = """"usage":{"month":"2026-12","used":1,"cap":$docCap}"""
        return when (kind) {
            "ask" -> """{"kind":"ask","output":{"reply":"${m}你的怪獸裡市值型占比最高。市值型 ETF 追蹤大型公司組成的指數，成分分散在很多家公司。"},$usage}"""
            "checkup" -> """{"kind":"checkup","output":{"summary":"${m}你的組合以市值型為主。","observations":[{"topic":"concentration","title":"集中度","body":"單一類型占一半以上時，這一類的漲跌會主導整個怪獸。"},{"topic":"dividendTiming","title":"配息時間","body":"配息集中在幾個月，其他月份就比較少現金流入。"}]},$usage}"""
            "explain_dividend" -> """{"kind":"explain_dividend","output":{"headline":"${m}這次每股配 1 元","points":["除息日前一天還持有，才領得到這次配息。","發放日會直接匯進你的交割帳戶。"],"terms":[{"term":"除息日","meaning":"這天起買進的股票就領不到這次的配息。"}]},$usage}"""
            "narrative" -> """{"kind":"narrative","output":{"title":"${m}穩穩前進的一個月","story":"這個月你按時定期定額，也記下了配息，存股獸都幫你記下來了！"},$usage}"""
            "prospectus" -> """{"kind":"prospectus","output":{"summary":"${m}這是示意用的整理，不是你選的檔案的內容。","sections":[{"title":"投資目標","body":"以追蹤指數的表現為目標。"},{"title":"追蹤指數","body":"示意用的指數。"},{"title":"配息政策","body":"文件寫明的配息頻率與評價方式。"}],"fees":[{"item":"經理費","value":"示意"}],"risks":["成分集中在某些產業時，漲跌會比較大。"]},$docUsage}"""
            "pdf_holdings" -> """{"kind":"pdf_holdings","output":{"lots":[{"code":"0050","name":"元大台灣50","shares":1000,"unitCost":0,"date":""}],"notes":["${m}集保對帳單沒有成本，請自己填入。"]},$docUsage}"""
            "voice_entry" -> """{"kind":"voice_entry","output":{"action":"buy","code":"0050","name":"元大台灣50","shares":100,"price":0,"amount":15000,"date":"","note":"${m}請確認股數與金額。"},$docUsage}"""
            "usage" -> {
                // Nothing asked yet this month: each screen opens at 0 and its answer makes it 1.
                val kinds = AIKind.entries.joinToString(",") { """"${it.raw}":{"used":0,"cap":${caps[it] ?: 20}}""" }
                """{"kind":"usage","usage":{"month":"2026-12","kinds":{$kinds}}}"""
            }
            else -> null
        }
    }
}
