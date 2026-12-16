package com.sonia.etftogo.update

import com.sonia.etftogo.account.CloudConfig
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.net.HttpTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

// 新版本提醒 (owner 2026-12-16; iPhone `AppVersionCheck`, written at the same time): not an over-the-air update. The server
// (Backend/supabase/20261216_etftogo_app_version.sql, `etftogo_app_version`) only says which version is the newest on
// Google Play and which is the oldest still allowed; the app sends the person to Google Play.
//   * running < `minimum` → 「請更新存股獸」 covers the app and cannot be closed;
//   * else running < `latest` and that version was not closed before → 「有新版本」, which 「稍後」 closes for that version.
// Anything unknown (no network, a timeout, an error status, a `null` answer, a version that is not dotted numbers) shows
// nothing and never stops the app, except a `minimum` already kept from an earlier answer: that still covers the app.

/** The server's answer for this platform: `{"latest":"2.0.1","minimum":"0","note":null}`. */
@Serializable
data class AppVersionAnswer(val latest: String, val minimum: String, val note: String? = null)

/** What to show. */
sealed interface UpdatePrompt {
    data object None : UpdatePrompt
    /** 「有新版本」: closable; [latest] is remembered when closed. */
    data class Optional(val latest: String, val note: String?) : UpdatePrompt
    /** 「請更新存股獸」: covers the app until it is updated. */
    data class Required(val note: String?) : UpdatePrompt
}

/** The pure rules (tested in `update/AppVersionRulesTest`). */
object AppVersionRules {
    /** A network check at most this often; a cached answer is used in between. */
    const val checkEveryMs: Long = 6 * 60 * 60 * 1000L

    /** The whole request may take this long (connect and read timeouts of the request). */
    const val timeoutMs: Int = 10_000

    const val requiredTitle = "請更新存股獸"
    const val requiredDefault = "這個版本已經停止支援，請到 Google Play 更新到最新版本，你的資料都會保留。"
    const val optionalTitle = "有新版本"
    const val update = "前往更新"
    const val later = "稍後"
    fun optionalDefault(latest: String) = "新版本 $latest 已經上架，更新後可以使用最新功能與修正。"

    /** "2.0.1" → [2, 0, 1]; null for anything that is not dotted ASCII numbers ("2.0-beta", "", "v2"), as the server's check allows. */
    fun parse(version: String): List<Int>? {
        val parts = version.trim().split('.')
        if (parts.any { part -> part.isEmpty() || part.length > 9 || part.any { it !in '0'..'9' } }) return null
        return parts.map { it.toInt() }
    }

    /** Negative, zero or positive as [a] is older than, the same as or newer than [b]; missing parts are 0; null when either is not a version. */
    fun compare(a: String, b: String): Int? {
        val x = parse(a) ?: return null
        val y = parse(b) ?: return null
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /**
     * The prompt for the running version [running] and the server's [answer]; [dismissed] is the `latest` closed with
     * 「稍後」 before. Any version that cannot be read makes the whole check unknown: nothing.
     */
    fun decide(running: String, answer: AppVersionAnswer?, dismissed: String?): UpdatePrompt {
        if (answer == null) return UpdatePrompt.None
        val belowMinimum = compare(running, answer.minimum) ?: return UpdatePrompt.None
        val belowLatest = compare(running, answer.latest) ?: return UpdatePrompt.None
        val note = answer.note?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            belowMinimum < 0 -> UpdatePrompt.Required(note)
            belowLatest < 0 && (dismissed == null || compare(dismissed, answer.latest) != 0) -> UpdatePrompt.Optional(answer.latest, note)
            else -> UpdatePrompt.None
        }
    }

    /**
     * Without a fresh answer (no network, or checked less than [checkEveryMs] ago) only a kept `minimum` counts: the
     * closable note is shown only right after the server answered, so it does not come back on every return.
     */
    fun fromCache(prompt: UpdatePrompt): UpdatePrompt = prompt as? UpdatePrompt.Required ?: UpdatePrompt.None

    /**
     * Whether to ask the server now: never asked, [checkEveryMs] passed, the clock went back, or the app is covered by
     * 「請更新」 (so a `minimum` lowered on the server frees the app at the next return).
     */
    fun shouldAsk(now: Long, lastAsked: Long?, covered: Boolean): Boolean =
        covered || lastAsked == null || now < lastAsked || now - lastAsked >= checkEveryMs

    /**
     * What the launch stage lets show: 「請更新」 once the opening has gone (the sign-in screen included), 「有新版本」 only
     * in the app itself (after the opening, the sign-in and the onboarding).
     */
    fun visible(prompt: UpdatePrompt, openingOver: Boolean, inApp: Boolean): UpdatePrompt = when (prompt) {
        is UpdatePrompt.Required -> if (openingOver) prompt else UpdatePrompt.None
        is UpdatePrompt.Optional -> if (inApp) prompt else UpdatePrompt.None
        UpdatePrompt.None -> prompt
    }

    /** The Play Store listing: the Play app first, then the web page. A debug build (`.debug`) points at the store app's listing. */
    fun storeLinks(applicationId: String): List<String> {
        val id = applicationId.removeSuffix(".debug")
        return listOf("market://details?id=$id", "https://play.google.com/store/apps/details?id=$id")
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** PostgREST's body: the object, or `null` when the server has no row for the platform. Throws on anything else. */
    fun answer(body: ByteArray): AppVersionAnswer? {
        val element = try {
            json.parseToJsonElement(String(body))
        } catch (error: SerializationException) {
            throw IOException("unreadable", error)
        }
        return when (element) {
            JsonNull -> null
            is JsonObject -> try {
                json.decodeFromJsonElement(AppVersionAnswer.serializer(), element)
            } catch (error: SerializationException) {
                throw IOException("unreadable", error)
            } catch (error: IllegalArgumentException) {
                throw IOException("unreadable", error)
            }
            else -> throw IOException("unreadable")
        }
    }

    fun encode(answer: AppVersionAnswer): String = json.encodeToString(AppVersionAnswer.serializer(), answer)
    fun decode(text: String?): AppVersionAnswer? = text?.let { runCatching { json.decodeFromString(AppVersionAnswer.serializer(), it) }.getOrNull() }
}

/** `etftogo_app_version(p_platform)`: the answer, or null for no row. Throws [IOException] when there is no usable answer. */
fun interface AppVersionApi {
    suspend fun fetch(platform: String): AppVersionAnswer?
}

/** The anon key only: the check runs before the sign-in screen and needs no account. */
class SupabaseAppVersionApi(private val http: HttpTransport) : AppVersionApi {
    override suspend fun fetch(platform: String): AppVersionAnswer? {
        val answer = http.send("POST", "${CloudConfig.base}/rest/v1/rpc/etftogo_app_version", mapOf(
            "Content-Type" to "application/json",
            "apikey" to CloudConfig.anonKey,
            "Authorization" to "Bearer ${CloudConfig.anonKey}",
        ), """{"p_platform":"$platform"}""".toByteArray())
        if (!answer.ok) throw ServerRefused(answer.status)
        return AppVersionRules.answer(answer.body)
    }
}

/** The server answered with an error status (the function not there yet: 404). The check stays unknown. */
class ServerRefused(val status: Int) : IOException("HTTP $status")

/**
 * The check's state for the shell: [prompt] is what [AppUpdateOverlay][com.sonia.etftogo.ui.update.AppUpdateOverlay]
 * shows. Kept in [settings] (this phone only, not synced): the last answer, when the server last answered, and the
 * `latest` closed with 「稍後」. [enabled] is false under `--ui-testing`: then nothing is asked or shown.
 */
class AppVersionCheck(
    private val settings: KeyValueStore,
    private val api: AppVersionApi,
    private val running: String,
    private val enabled: Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _prompt = MutableStateFlow<UpdatePrompt>(UpdatePrompt.None)
    val prompt: StateFlow<UpdatePrompt> = _prompt.asStateFlow()

    private val checking = AtomicBoolean(false)

    /** At launch, before any network: a kept `minimum` above this version covers the app at once (offline too). */
    fun load() {
        if (!enabled) return
        _prompt.value = AppVersionRules.fromCache(decideKept())
    }

    /**
     * On a cold start and every return to the front: asks the server when [AppVersionRules.shouldAsk] says so (one at
     * a time), keeps the answer and shows what it says. Never throws.
     */
    suspend fun check() {
        if (!enabled) return
        val covered = _prompt.value is UpdatePrompt.Required
        if (!AppVersionRules.shouldAsk(now(), settings.getString(askedKey)?.toLongOrNull(), covered)) {
            _prompt.value = AppVersionRules.fromCache(decideKept()).keepingOptional()
            return
        }
        if (!checking.compareAndSet(false, true)) return
        try {
            val answer = try {
                api.fetch(platform)
            } catch (_: ServerRefused) {
                // The server is there but has no answer (e.g. the function is not applied yet): wait the 6 hours.
                settings.putString(askedKey, now().toString())
                _prompt.value = AppVersionRules.fromCache(decideKept()).keepingOptional()
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // No network or a timeout: unknown, and asked again at the next return.
                _prompt.value = AppVersionRules.fromCache(decideKept()).keepingOptional()
                return
            }
            settings.putString(askedKey, now().toString())
            if (answer == null) settings.remove(answerKey) else settings.putString(answerKey, AppVersionRules.encode(answer))
            _prompt.value = AppVersionRules.decide(running, answer, settings.getString(dismissedKey))
        } finally {
            checking.set(false)
        }
    }

    /** 「稍後」 (or closing the note any other way): not asked again for this `latest`. */
    fun later() {
        val shown = _prompt.value as? UpdatePrompt.Optional ?: return
        settings.putString(dismissedKey, shown.latest)
        _prompt.value = UpdatePrompt.None
    }

    /** 「前往更新」 on the closable note: it closes (and comes back after the next answer if the app was not updated). */
    fun wentToStore() {
        if (_prompt.value is UpdatePrompt.Optional) _prompt.value = UpdatePrompt.None
    }

    private fun decideKept(): UpdatePrompt =
        AppVersionRules.decide(running, AppVersionRules.decode(settings.getString(answerKey)), settings.getString(dismissedKey))

    /** A note on screen stays there until the person closes it; the cache never takes it away. */
    private fun UpdatePrompt.keepingOptional(): UpdatePrompt =
        if (this == UpdatePrompt.None && _prompt.value is UpdatePrompt.Optional) _prompt.value else this

    companion object {
        const val platform = "android"
        const val answerKey = "appVersion.answer"
        const val askedKey = "appVersion.askedAt"
        const val dismissedKey = "appVersion.dismissed"
    }
}
