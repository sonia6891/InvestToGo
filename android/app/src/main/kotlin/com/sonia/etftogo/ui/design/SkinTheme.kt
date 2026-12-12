package com.sonia.etftogo.ui.design

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sonia.etftogo.core.design.contrastRatio
import com.sonia.etftogo.core.support.TrendRole
import com.sonia.etftogo.generated.SharedFonts

/**
 * The current 外觀主題. Every screen reads it with `LocalSkin.current` (iPhone `@Environment(\.skin)`); the app root
 * provides it from the setting (`AppStore.skin`). Outside the app (previews, tests) it is black-gold.
 */
val LocalSkin = staticCompositionLocalOf { AppSkins.default }

/** A 0xRRGGBB skin colour as a Compose colour (iPhone `Color(rgb:)`). */
fun skinColor(rgb: UInt): Color = Color(0xFF000000.toInt() or rgb.toInt())

/**
 * The skin's named colours (iPhone `skin.color(\.accent)`): read them as `LocalSkin.current.palette.accent`. Screens never
 * write a colour code; they ask for a role.
 */
@Immutable
data class SkinPalette(
    val page: Color, val ink: Color, val sub: Color, val dim: Color, val card: Color, val line: Color, val accent: Color,
    /** Taiwan convention: gains red, losses green (TrendRole). */
    val up: Color, val down: Color,
    val extra: List<Color>,
) {
    /** A flat-shard / paper accent from `colors.extra`, or [fallback] when the skin has fewer (iPhone `skin.extra(_:or:)`). */
    fun extra(index: Int, fallback: Color): Color = extra.getOrNull(index) ?: fallback

    /** Gain, loss or flat (iPhone `Palette.trend`). */
    fun trend(value: Double): Color = when (TrendRole.of(value)) {
        TrendRole.UP -> up
        TrendRole.DOWN -> down
        TrendRole.FLAT -> sub
    }
}

val AppSkin.palette: SkinPalette
    get() = colors.let { c ->
        SkinPalette(skinColor(c.page), skinColor(c.ink), skinColor(c.sub), skinColor(c.dim), skinColor(c.card), skinColor(c.line),
            skinColor(c.accent), skinColor(c.up), skinColor(c.down), c.extra.map(::skinColor))
    }

/** Text that reads on a fill: the skin's page or ink colour, whichever contrasts more (iPhone `skin.onFill`). */
fun AppSkin.onFill(fill: UInt): Color = skinColor(if (contrastRatio(colors.page, fill) >= contrastRatio(colors.ink, fill)) colors.page else colors.ink)

/** The fixed colours of the iPhone `Palette` that do not follow the skin (status pills, allocation legends). */
object FixedColors {
    val teal = Color(0xFF12B3C4)
    val red = Color(0xFFE63845)
    val green = Color(0xFF0D9E6B)
    val orange = Color(0xFFFF941A)
    val pink = Color(0xFFED5485)
    val purple = Color(0xFF7D54F5)
    val blue = Color(0xFF1F6BFF)
    /** Chart series order (iPhone `Palette.series`). */
    val series = listOf(blue, pink, teal, orange, purple, green, Color(0xFF8AA1C4))
}

/**
 * The four type roles of a skin (spec 3.2, iPhone `SkinFont`): big numerals, titles, body text and figures. Sizes are the
 * iPhone design sizes in points, used as sp so they follow the system font size; big numerals stop growing at 1.3×.
 */
sealed class SkinFont(val size: Float) {
    class Big(size: Float) : SkinFont(size)
    class Title(size: Float) : SkinFont(size)
    class Body(size: Float) : SkinFont(size)
    class Mono(size: Float) : SkinFont(size)
}

private val families = HashMap<String, FontFamily>()

/** The bundled face for a PostScript name from skins.json; the system face if the build did not bundle it. */
private fun family(postScript: String, bold: Boolean): FontFamily = families.getOrPut("$postScript/$bold") {
    val id = SharedFonts.byPostScriptName[postScript] ?: return@getOrPut FontFamily.Default
    // A variable big face (sketch's Caveat) is drawn bold as on the canvas.
    if (bold) FontFamily(Font(id, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))))
    else FontFamily(Font(id))
}

/** The text style for a type role in this skin (iPhone `.skinFont(_:)`). Use it as `style = skin.text(SkinFont.Title(15f))`. */
fun AppSkin.text(role: SkinFont, color: Color = Color.Unspecified): TextStyle = when (role) {
    is SkinFont.Big -> TextStyle(fontFamily = family(fonts.big, fonts.bigBold), fontSize = role.size.sp, color = color,
        letterSpacing = fonts.bigOverhang.toFloat().em)
    is SkinFont.Title -> TextStyle(fontFamily = family(fonts.title, false), fontSize = role.size.sp, color = color)
    is SkinFont.Body -> TextStyle(fontFamily = family(fonts.body, false), fontSize = role.size.sp, color = color)
    is SkinFont.Mono -> TextStyle(fontFamily = family(fonts.mono, false), fontSize = role.size.sp, color = color)
}

/** [text] inside a composable: big numerals are capped at 1.3× the design size, however large the system font. */
@Composable @ReadOnlyComposable
fun skinText(role: SkinFont, color: Color = Color.Unspecified): TextStyle {
    val skin = LocalSkin.current
    val style = skin.text(role, color)
    if (role !is SkinFont.Big) return style
    val scale = LocalDensity.current.fontScale
    return if (scale <= 1.3f) style else style.copy(fontSize = (role.size * 1.3f / scale).sp)
}

/** Spacing and sizes the iPhone screens share (points there, dp here). */
object Spacing {
    /** Side margin of a page (iPhone `Page`). */
    val page: Dp = 16.dp
    /** Gap between cards on a page. */
    val gap: Dp = 14.dp
    /** Inside a card (iPhone `SkinCard`: 16 across, 12 down). */
    val cardH: Dp = 16.dp
    val cardV: Dp = 12.dp
    /** The smallest tap target (Apple's 44pt; Android asks 48dp, the larger wins on Android). */
    val touch: Dp = 48.dp
    /** Height of the game bar under feature screens (iPhone `GameBottomBar.height` + `fade`). */
    val gameBar: Dp = 76.dp
    val gameBarFade: Dp = 14.dp
}

/**
 * The app theme: provides [LocalSkin] and a Material colour scheme built from the skin, so the few Material components the
 * app keeps (text fields, sheets, dialogs) match. Screens draw with the skin components in this package, not Material's.
 */
@Composable
fun SkinTheme(skin: AppSkin, content: @Composable () -> Unit) {
    val p = skin.palette
    val scheme = if (skin.lightText) {
        darkColorScheme(primary = p.accent, onPrimary = skin.onFill(skin.colors.accent), background = p.page, onBackground = p.ink,
            surface = p.card, onSurface = p.ink, onSurfaceVariant = p.sub, outline = p.dim, surfaceContainer = p.card)
    } else {
        lightColorScheme(primary = p.accent, onPrimary = skin.onFill(skin.colors.accent), background = p.page, onBackground = p.ink,
            surface = p.card, onSurface = p.ink, onSurfaceVariant = p.sub, outline = p.dim, surfaceContainer = p.card)
    }
    CompositionLocalProvider(LocalSkin provides skin) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
