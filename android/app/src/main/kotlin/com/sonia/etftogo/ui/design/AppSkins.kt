package com.sonia.etftogo.ui.design

import com.sonia.etftogo.core.design.Skin
import com.sonia.etftogo.core.design.SkinArt
import com.sonia.etftogo.core.design.SkinColors
import com.sonia.etftogo.core.design.SkinFeedback
import com.sonia.etftogo.core.design.SkinFonts
import com.sonia.etftogo.core.design.SkinStyle
import com.sonia.etftogo.core.design.SkinUnlock
import com.sonia.etftogo.core.design.Skins
import com.sonia.etftogo.core.design.contrastRatio


/**
 * How a 外觀主題 opens (iPhone `SkinUnlock`): free, from a level, for members, or once an achievement is unlocked (收成
 * opens with 除息季). Core's [SkinUnlock] has every case now; this name stays for the screens that already use it.
 */
typealias ThemeUnlock = SkinUnlock

/**
 * One 外觀主題 as the screens use it: core's [Skin] (colours, fonts, style kinds, art, feedback, unlock) plus the
 * derived colours the screens share. A thin wrapper over core `Skins.all`, which reads all five skins (收成 included).
 */
data class AppSkin(val skin: Skin) {
    val unlock: SkinUnlock get() = skin.unlock
    /** The decor kind's skins.json name, e.g. "stalks" for 收成. */
    val decor: String get() = skin.style.decor.rawValue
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

/** The five 外觀主題 from PocketCore's skins.json, as core [Skins] reads them. */
object AppSkins {
    val all: List<AppSkin> by lazy { Skins.all.map(::AppSkin) }

    /** The order of the 外觀主題 carousel (iPhone `Skins.carouselOrder`). */
    val carouselOrder: List<String> = Skins.carouselOrder

    /** Unknown or retired ids fall back to black-gold. */
    fun named(id: String?): AppSkin = all.firstOrNull { it.id == id } ?: all.first { it.id == "blackgold" }

    val default: AppSkin get() = named("blackgold")

    /** iPhone `Skins.isUnlocked`: black-gold always, a level skin from its level, an achievement skin once earned, all for members. */
    fun isUnlocked(skin: AppSkin, level: Int, member: Boolean, achievements: Set<String>): Boolean =
        Skins.isUnlocked(skin.skin, level, member, achievements)
}
