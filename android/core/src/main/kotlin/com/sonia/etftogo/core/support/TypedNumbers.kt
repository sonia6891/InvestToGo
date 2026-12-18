package com.sonia.etftogo.core.support

import java.text.DecimalFormatSymbols
import java.util.Locale

// Numbers people type into the app's fields, and numbers the app writes into fields for them to edit; port of PocketCore
// Support/TypedNumbers.swift. Regions such as de-DE, fr-FR, vi-VN, id-ID and pt-BR write 150,5 for 150.5 and group
// thousands with '.' or a space, and the decimal keypad types their separator, so a field read with '.' alone took
// "150,5" for 1505 and "1.500" for 1.5.

/** The phone region's decimal separator, ',' in de-DE or fr-FR and '.' in zh-TW (iPhone `Locale.current.decimalSeparator`). */
fun regionDecimalSeparator(): Char = DecimalFormatSymbols.getInstance(Locale.getDefault()).decimalSeparator

/** A typed number taken apart: the sign, the digits before the decimal point, and those after it (null when none was typed). */
private class TypedParts(val negative: Boolean, val whole: String, val fraction: String?)

/**
 * Reads [text] the way the region writes numbers. Surrounding whitespace is ignored, and so are spaces, U+00A0, U+202F
 * and U+3000 anywhere (French groups with the first three). Where the decimal separator is ',' (de-DE, fr-FR, vi-VN …), ',' is the
 * decimal point and '.' groups thousands; elsewhere '.' is the decimal point and ',' groups. A lone separator that
 * cannot be grouping, because three digits (or, for ',' where '.' is the decimal point, four: 萬) do not follow it
 * ("150,5" in zh-TW, "150.5" in de-DE), is the decimal point,
 * so a number typed with the other separator is not read as a far larger one. Fullwidth digits, '，' and '．' (a Chinese
 * keyboard's) count as their ASCII forms. Null for anything that is not one plain number: empty, letters, exponents,
 * several decimal points, or grouping in the wrong places.
 */
private fun typedParts(text: String, decimalSeparator: Char): TypedParts? {
    val plain = StringBuilder()
    for (c in text.swiftTrimAll()) {
        when (c) {
            ' ', '\u00A0', '\u202F', '\u3000' -> {}
            '，' -> plain.append(',')
            '．' -> plain.append('.')
            in '０'..'９' -> plain.append('0' + (c - '０'))
            else -> plain.append(c)
        }
    }
    var body = plain.toString()
    val negative = body.startsWith("-")
    if (negative || body.startsWith("+")) body = body.drop(1)
    if (body.isEmpty() || body.any { it !in '0'..'9' && it != '.' && it != ',' }) return null
    val point = if (decimalSeparator == ',') ',' else '.'
    val group = if (point == ',') '.' else ','
    if (body.count { it == point } > 1) return null
    val fraction = if (point in body) body.substringAfter(point) else null
    if (fraction != null && group in fraction) return null
    val groups = body.substringBefore(point).split(group)
    // Grouped by thousands, or by 萬 (「1,0000」, 「12,3456」, as some write in Taiwan) where ',' is not the decimal point.
    val grouped = groups.size == 1 || (groups.first().isNotEmpty() &&
        (groups.drop(1).all { it.length == 3 } || (point == '.' && groups.drop(1).all { it.length == 4 })))
    val parts = when {
        grouped -> TypedParts(negative, groups.joinToString(""), fraction)
        groups.size == 2 && fraction == null -> TypedParts(negative, groups[0], groups[1])
        else -> return null
    }
    if (parts.whole.isEmpty() && parts.fraction.isNullOrEmpty()) return null
    return parts
}

/**
 * The number typed in [text], read with the region's decimal separator (see [typedParts]); null when it is empty, not
 * a number, or not finite. iPhone `typedNumber(_:decimalSeparator:)`.
 */
fun typedNumber(text: String, decimalSeparator: Char = regionDecimalSeparator()): Double? {
    val parts = typedParts(text, decimalSeparator) ?: return null
    val value = "${if (parts.negative) "-" else ""}${parts.whole.ifEmpty { "0" }}.${parts.fraction.orEmpty().ifEmpty { "0" }}".toDouble()
    return value.takeIf { it.isFinite() }
}

/**
 * The whole number typed in [text]: grouping is read as [typedNumber] reads it, and a decimal point makes it null
 * ("10.5", and "10." too, as Swift's `Int` refuses them), as does a number past [Long]. iPhone `typedWhole(_:decimalSeparator:)`.
 */
fun typedWhole(text: String, decimalSeparator: Char = regionDecimalSeparator()): Long? {
    val parts = typedParts(text, decimalSeparator) ?: return null
    if (parts.fraction != null || parts.whole.isEmpty()) return null
    return "${if (parts.negative) "-" else ""}${parts.whole}".toLongOrNull()
}

/** [typedWhole] when it fits an [Int], as `toIntOrNull` was. */
fun typedInt(text: String, decimalSeparator: Char = regionDecimalSeparator()): Int? =
    typedWhole(text, decimalSeparator)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()

/**
 * [value] as the app writes it into a field for the person to edit: no grouping, at most [maxFractionDigits] decimals
 * (rounded half to even, as Swift's `String(format:)`) and no trailing zeros, with the region's decimal mark: "1500",
 * "150.5" and "4.5" in zh-TW, "150,5" and "4,5" in de-DE. [typedNumber] reads it back as the same number in every
 * region; a '.' would not do in de-DE, where '.' groups thousands ("0.466" is 466 there). Empty for a value that is not
 * finite. Never display text such as [decimal], which groups thousands. iPhone `plainNumber(_:maxFractionDigits:decimalSeparator:)`.
 */
fun plainNumber(value: Double, maxFractionDigits: Int = 6, decimalSeparator: Char = regionDecimalSeparator()): String {
    if (!value.isFinite()) return ""
    var text = cFixed(value, maxOf(0, maxFractionDigits))
    if ('.' in text) text = text.trimEnd('0').trimEnd('.')
    if (text == "-0") text = "0"
    return if (decimalSeparator == ',') text.replace('.', ',') else text
}
