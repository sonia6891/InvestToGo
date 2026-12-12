package com.sonia.etftogo.ui.design

import com.sonia.etftogo.core.design.Skin
import com.sonia.etftogo.core.design.SkinArt
import com.sonia.etftogo.core.design.SkinColors
import com.sonia.etftogo.core.design.SkinFeedback
import com.sonia.etftogo.core.design.SkinFonts
import com.sonia.etftogo.core.design.SkinStyle
import com.sonia.etftogo.core.design.SkinUnlock
import com.sonia.etftogo.core.design.contrastRatio
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.CoreResources
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * How a 外觀主題 opens (iPhone `SkinUnlock`): free, from a level, for members, or once an achievement is unlocked (收成
 * opens with 除息季). Core's [SkinUnlock] has no achievement case yet, so the app keeps its own.
 */
sealed interface ThemeUnlock {
    data object Free : ThemeUnlock
    data class Level(val level: Int) : ThemeUnlock
    data object Member : ThemeUnlock
    data class Achievement(val id: String) : ThemeUnlock
}

/**
 * One 外觀主題 as the screens use it: core's [Skin] (colours, fonts, style kinds, art, feedback) plus what core cannot hold
 * yet: the achievement unlock and the decor kind by name (收成's "stalks" is not in core's `DecorKind`).
 *
 * ADAPTER (android/core is being ported by other agents): core `Skins.all` throws on skins.json's fifth entry (收成), so
 * the app reads skins.json itself here, into core's types. Once core reads all five, [AppSkins.all] can map `Skins.all`.
 */
data class AppSkin(val skin: Skin, val unlock: ThemeUnlock, val decor: String) {
    val id: String get() = skin.id
    /** The name shown to people, e.g. 「黑金」. */
    val name: String get() = skin.name
    val code: String get() = skin.code
    val colors: SkinColors get() = skin.colors
    val fonts: SkinFonts get() = skin.fonts
    val style: SkinStyle get() = skin.style
    val art: SkinArt get() = skin.art
    val feedback: SkinFeedback get() = skin.feedback

    /** iPhone `Skin.lightText`: light text on a dark page (black-gold, pixel). */
    val lightText: Boolean get() = contrastRatio(colors.ink, 0x000000u) > contrastRatio(colors.ink, 0xFFFFFFu)
    /** The dark hero panel's body colours (iPhone `matte`, `matte2`). */
    val matte: UInt get() = if (lightText) colors.card else colors.ink
    val matte2: UInt get() = if (lightText) colors.line else colors.ink
}

/** The five 外觀主題 from PocketCore's skins.json (the iPhone's own file, bundled through :core's resources). */
object AppSkins {
    val all: List<AppSkin> by lazy { read(CoreResources.read("skins.json").decodeToString()) }

    /** The order of the 外觀主題 carousel (iPhone `Skins.carouselOrder`). */
    val carouselOrder: List<String> = listOf("voxel", "blackgold", "stitch", "sketch", "harvest")

    /** Unknown or retired ids fall back to black-gold. */
    fun named(id: String?): AppSkin = all.firstOrNull { it.id == id } ?: all.first { it.id == "blackgold" }

    val default: AppSkin get() = named("blackgold")

    /** iPhone `Skins.isUnlocked`: black-gold always, a level skin from its level, an achievement skin once earned, all for members. */
    fun isUnlocked(skin: AppSkin, level: Int, member: Boolean, achievements: Set<String>): Boolean = when (val u = skin.unlock) {
        ThemeUnlock.Free -> true
        is ThemeUnlock.Level -> member || level >= u.level
        ThemeUnlock.Member -> member
        is ThemeUnlock.Achievement -> member || u.id in achievements
    }

    internal fun read(text: String): List<AppSkin> =
        CoreJson.json.parseToJsonElement(text).jsonArray.map { readSkin(it.jsonObject) }

    private fun hex(text: String): UInt = text.removePrefix("#").also { require(it.length == 6) { "Not #RRGGBB: $text" } }.toUInt(16)
    private fun JsonObject.s(key: String): String = getValue(key).jsonPrimitive.content
    private fun JsonObject.c(key: String): UInt = hex(s(key))
    private fun <E> pick(values: List<E>, raw: String, name: (E) -> String, fallback: E? = null): E =
        values.firstOrNull { name(it) == raw } ?: fallback ?: error("Unknown skin value $raw")

    private fun readSkin(o: JsonObject): AppSkin {
        val colors = o.getValue("colors").jsonObject.let {
            SkinColors(it.c("page"), it.c("ink"), it.c("sub"), it.c("dim"), it.c("card"), it.c("line"), it.c("accent"), it.c("up"), it.c("down"),
                it.getValue("extra").jsonArray.map { e -> hex(e.jsonPrimitive.content) })
        }
        val fonts = o.getValue("fonts").jsonObject.let {
            SkinFonts(it.s("big"), it.s("title"), it.s("body"), it.s("mono"),
                (it["bigBold"] as? JsonPrimitive)?.booleanOrNull ?: false,
                (it["bigOverhang"] as? JsonPrimitive)?.double ?: 0.0)
        }
        val st = o.getValue("style").jsonObject
        val decorName = st.s("decor")
        val style = SkinStyle(
            pick(SkinStyle.TagKind.entries, st.s("tag"), { it.rawValue }),
            pick(SkinStyle.ButtonKind.entries, st.s("button"), { it.rawValue }),
            pick(SkinStyle.StageKind.entries, st.s("stage"), { it.rawValue }),
            pick(SkinStyle.CheckKind.entries, st.s("check"), { it.rawValue }),
            pick(SkinStyle.QuickKind.entries, st.s("quick"), { it.rawValue }),
            pick(SkinStyle.ChartKind.entries, st.s("chart"), { it.rawValue }),
            // 收成's "stalks" has no core kind yet: the paper skins' seams stand in; [AppSkin.decor] keeps the real name.
            pick(SkinStyle.DecorKind.entries, decorName, { it.rawValue }, SkinStyle.DecorKind.SEAMS),
        )
        val art = o.getValue("art").jsonObject.let { SkinArt(pick(SkinArt.ArtKind.entries, it.s("kind"), { k -> k.rawValue }), it.s("folder")) }
        val feedback = o.getValue("feedback").jsonObject.let {
            SkinFeedback(it.s("sound"), pick(SkinFeedback.HapticKind.entries, it.s("haptic"), { h -> h.rawValue }))
        }
        val u = o.getValue("unlock").jsonObject
        val unlock = when (val kind = u.s("kind")) {
            "free" -> ThemeUnlock.Free
            "level" -> ThemeUnlock.Level(u.getValue("level").jsonPrimitive.int)
            "member" -> ThemeUnlock.Member
            "achievement" -> ThemeUnlock.Achievement(u.s("id"))
            else -> error("Unknown unlock $kind")
        }
        val coreUnlock = when (unlock) {
            ThemeUnlock.Free -> SkinUnlock.Free
            is ThemeUnlock.Level -> SkinUnlock.Level(unlock.level)
            else -> SkinUnlock.Member
        }
        val metal = (o["metal"] as? JsonObject)?.takeIf { it != JsonNull }?.let {
            Skin.Metal(it.c("color"), it.getValue("metalness").jsonPrimitive.double, it.getValue("roughness").jsonPrimitive.double)
        }
        val skin = Skin(o.s("id"), o.s("name"), o.s("code"), colors, fonts, style, art, feedback, coreUnlock, metal,
            o.getValue("burst").jsonArray.map { hex(it.jsonPrimitive.content) })
        return AppSkin(skin, unlock, decorName)
    }
}
