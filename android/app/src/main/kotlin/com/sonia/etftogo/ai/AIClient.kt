package com.sonia.etftogo.ai

import com.sonia.etftogo.account.AuthError
import com.sonia.etftogo.account.CloudConfig
import com.sonia.etftogo.billing.Entitlement
import com.sonia.etftogo.billing.MembershipProducts
import com.sonia.etftogo.core.importing.AIHoldingLots
import com.sonia.etftogo.net.HttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** iPhone `AIKind`: the server's kinds. */
enum class AIKind(val raw: String) {
    ASK("ask"), CHECKUP("checkup"), EXPLAIN_DIVIDEND("explain_dividend"), NARRATIVE("narrative"), PROSPECTUS("prospectus"),
    PDF_HOLDINGS("pdf_holdings"), VOICE_ENTRY("voice_entry"),
}

/** iPhone `AIError`, the same words. */
sealed class AIError(message: String) : Exception(message) {
    data object NotSignedIn : AIError("請先登入帳號，才能使用 AI 助手。")
    data object NotMember : AIError("這是會員＋AI 的功能，訂閱後就能使用。")
    data class LimitReached(val cap: Int?) : AIError(
        if (cap != null) "這個月的次數用完了（每月 $cap 次），下個月 1 號會重新計算。" else "這個月的次數用完了，下個月 1 號會重新計算。")
    data object Shared : AIError("這個訂閱這個月已在太多帳號使用，請用原本的帳號登入。")
    data object NotOpen : AIError("AI 服務還沒開放，請稍後再試。")
    data object Offline : AIError("需要網路才能使用 AI 助手，請連上網路後重試。")
    /**
     * The request went, then the connection timed out or broke: the server may have counted the use (iPhone
     * `interrupted`), so the words neither blame the network nor promise nothing was counted.
     */
    data object Interrupted : AIError("等候太久或連線中斷，沒有收到 AI 的回覆，這一次可能已經計入次數。請稍後再試。")
    data object Refused : AIError("這個問題 AI 不方便回答，換個問法試試。")
    data object TooLarge : AIError("內容太長了，請縮短一點再試。")
    data object BadRequest : AIError("資料格式不對，請更新 App 後再試。")
    data object Failed : AIError("AI 暫時沒有回應，請稍後再試。")

    /** The screen offers 「再試一次」 (iPhone `AIErrorCard`: notOpen, offline, failed). */
    val retries: Boolean get() = this == NotOpen || this == Offline || this == Interrupted || this == Failed

    companion object {
        /** The server's answer when it is not a 200: its `error` token first, else the HTTP status. */
        fun from(status: Int, body: ByteArray): AIError {
            val decoded = runCatching { Json.parseToJsonElement(body.decodeToString()).jsonObject }.getOrNull()
            val token = (decoded?.get("error") as? JsonPrimitive)?.contentOrNull ?: ""
            val cap = (decoded?.get("cap") as? JsonPrimitive)?.intOrNull
            when (token) {
                "not_signed_in" -> return NotSignedIn
                "member_required" -> return NotMember
                "limit" -> return LimitReached(cap)
                "shared" -> return Shared
                "refused" -> return Refused
                "too_large" -> return TooLarge
                "bad_request", "method" -> return BadRequest
                "ai_not_configured", "not_ready" -> return NotOpen
                "ai_failed" -> return Failed
            }
            return when (status) {
                401 -> NotSignedIn
                402 -> NotMember
                403 -> Shared
                404, 503 -> NotOpen
                413 -> TooLarge
                422 -> Refused
                429 -> LimitReached(null)
                400 -> BadRequest
                else -> Failed
            }
        }
    }
}

/** iPhone `AIUsageCount`: this month's count for one kind. */
data class AIUsageCount(val month: String, val used: Int, val cap: Int)

/** An answer and this month's count for its kind (null when the server did not send one). */
data class AIAnswer<T>(val output: T, val usage: AIUsageCount?)

/** iPhone `AIHoldingsTextInput.Source`. */
enum class AIHoldingsSource(val raw: String) { PDF("pdf"), SCREENSHOT("screenshot") }

/**
 * What proves a 會員＋AI subscription to `etftogo-ai` from Android (Backend/supabase/functions/etftogo-ai/google_play.ts):
 * the current 會員＋AI purchase's token and product id, which the server checks with Google itself; for a 開發者帳號
 * without one, nothing (the server checks its developer list, as iPhone's empty `entitlement`); otherwise null.
 */
sealed interface AIProof {
    data class GooglePlay(val purchaseToken: String, val productId: String) : AIProof
    data object Developer : AIProof

    companion object {
        fun of(entitlement: Entitlement, developer: Boolean): AIProof? {
            val held = MembershipProducts.ai.firstNotNullOfOrNull { id -> entitlement.tokens[id]?.let { GooglePlay(it, id) } }
            return held ?: if (developer) Developer else null
        }
    }
}

/**
 * Talks to the Edge Function `etftogo-ai` (iPhone `AIClient`) with the account's own access token, the same base URL and
 * `apikey` as cloud sync ([CloudConfig]), and [AIProof]. Nothing is cached or kept. The parts are swappable for tests
 * (`AIClientTest` uses a fake [HttpTransport]; nothing reaches the real service there).
 */
class AIClient(
    /** The account's access token; throws [AuthError] without one. */
    private val token: suspend () -> String,
    private val proof: () -> AIProof?,
    private val http: HttpTransport,
) {
    private val url = "${CloudConfig.base}/$PATH"

    /** 集保 PDF 匯入's AI reading. */
    suspend fun pdfHoldings(text: String, source: AIHoldingsSource): AIAnswer<AIHoldingLots> {
        val input = buildJsonObject { put("text", text); put("source", source.raw) }
        return run(AIKind.PDF_HOLDINGS, input, ::holdingLots)
    }

    /** 問怪獸: the conversation (its last turn the person's) and the pocket the screen listed. */
    suspend fun ask(messages: List<AIChatMessage>, pocket: AIPocketContext): AIAnswer<AIAskReply> {
        val input = buildJsonObject {
            put("messages", JsonArray(messages.map { it.json() }))
            put("pocket", pocket.json())
        }
        return run(AIKind.ASK, input, AIAskReply::from)
    }

    /** 組合體檢. */
    suspend fun checkup(facts: AICheckupFacts): AIAnswer<AICheckupResult> =
        run(AIKind.CHECKUP, buildJsonObject { put("facts", facts.json()) }, AICheckupResult::from)

    /** 配息公告白話解讀. */
    suspend fun explainDividend(input: AIDividendInput): AIAnswer<AIDividendExplanation> =
        run(AIKind.EXPLAIN_DIVIDEND, input.json(), AIDividendExplanation::from)

    /** 怪獸戰報. */
    suspend fun narrative(input: AINarrativeInput): AIAnswer<AINarrative> = run(AIKind.NARRATIVE, input.json(), AINarrative::from)

    /** 說明書重點. */
    suspend fun prospectus(input: AIProspectusInput): AIAnswer<AIProspectusSummary> =
        run(AIKind.PROSPECTUS, input.json(), AIProspectusSummary::from)

    /** 語音記帳. */
    suspend fun voiceEntry(input: AIVoiceInput): AIAnswer<AIVoiceEntry> = run(AIKind.VOICE_ENTRY, input.json(), AIVoiceEntry::from)

    /** This month's count of [kind]. Needs a signed-in account, not a subscription. */
    suspend fun usage(kind: AIKind): AIUsageCount? {
        val token = signedInToken()
        val body = buildJsonObject { put("kind", "usage") }
        val (status, data) = exchange(body, token)
        if (status != 200) throw AIError.from(status, data)
        val usage = runCatching { parse(data)["usage"]!!.jsonObject }.getOrElse { throw AIError.Failed }
        val month = (usage["month"] as? JsonPrimitive)?.contentOrNull ?: ""
        val count = (usage["kinds"] as? JsonObject)?.get(kind.raw) as? JsonObject ?: return null
        val used = (count["used"] as? JsonPrimitive)?.intOrNull ?: return null
        val cap = (count["cap"] as? JsonPrimitive)?.intOrNull ?: return null
        return AIUsageCount(month, used, cap)
    }

    /** Any kind: token, subscription, request, answer. Errors are always [AIError]. */
    private suspend fun <T> run(kind: AIKind, input: JsonObject, decode: (JsonObject) -> T): AIAnswer<T> {
        val token = signedInToken()
        val proof = proof() ?: throw AIError.NotMember
        val body = buildJsonObject {
            put("kind", kind.raw)
            when (proof) {
                is AIProof.GooglePlay -> putJsonObject("googlePlay") { put("purchaseToken", proof.purchaseToken); put("productId", proof.productId) }
                AIProof.Developer -> put("entitlement", "")
            }
            put("input", input)
        }
        val (status, data) = exchange(body, token)
        if (status != 200) throw AIError.from(status, data)
        return runCatching {
            val reply = parse(data)
            AIAnswer(decode(reply["output"]!!.jsonObject), usageCount(reply["usage"]))
        }.getOrElse { throw AIError.Failed }
    }

    private suspend fun signedInToken(): String = try { token() } catch (_: AuthError.Offline) { throw AIError.Offline } catch (_: Exception) { throw AIError.NotSignedIn }

    private suspend fun exchange(body: JsonObject, token: String): Pair<Int, ByteArray> {
        val headers = mapOf("Content-Type" to "application/json", "apikey" to CloudConfig.anonKey, "Authorization" to "Bearer $token")
        val answer = try { http.send("POST", url, headers, body.toString().toByteArray()) } catch (e: Exception) {
            // Sent, then no answer in time: not 「需要網路」. A connection that never opened still is.
            throw if (e is com.sonia.etftogo.net.AnswerTimeout) AIError.Interrupted else AIError.Offline
        }
        return answer.status to answer.body
    }

    companion object {
        const val PATH = "functions/v1/etftogo-ai"

        private fun parse(data: ByteArray): JsonObject = Json.parseToJsonElement(data.decodeToString()).jsonObject

        private fun usageCount(element: JsonElement?): AIUsageCount? {
            val o = element as? JsonObject ?: return null
            val used = (o["used"] as? JsonPrimitive)?.intOrNull ?: return null
            val cap = (o["cap"] as? JsonPrimitive)?.intOrNull ?: return null
            return AIUsageCount((o["month"] as? JsonPrimitive)?.contentOrNull ?: "", used, cap)
        }

        private fun text(o: JsonObject, key: String): String = ((o[key] as? JsonPrimitive)?.takeIf { it.isString })?.content ?: ""
        private fun number(o: JsonObject, key: String): Double = ((o[key] as? JsonPrimitive)?.takeIf { !it.isString })?.doubleOrNull ?: 0.0

        /** iPhone `AIHoldingLots(from:)`: lenient, a missing field is "" or 0, an unreadable list is empty. */
        fun holdingLots(o: JsonObject): AIHoldingLots {
            val lots = (o["lots"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.map {
                AIHoldingLots.Lot(text(it, "code"), text(it, "name"), number(it, "shares"), number(it, "unitCost"), text(it, "date"))
            } ?: emptyList()
            val notes = (o["notes"] as? JsonArray)?.takeIf { a -> a.all { it is JsonPrimitive && it.isString } }
                ?.map { (it as JsonPrimitive).content } ?: emptyList()
            return AIHoldingLots(lots, notes)
        }
    }
}
