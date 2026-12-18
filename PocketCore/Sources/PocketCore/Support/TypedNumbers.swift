import Foundation

// Numbers people type into the app's fields, and numbers the app writes into fields for them to edit. Regions such as
// de-DE, fr-FR, vi-VN, id-ID and pt-BR write 150,5 for 150.5 and group thousands with '.' or a space, and the decimal
// keypad types their separator, so a field read with `Double(text)` refused "150,5" (or took it for 1505 once commas
// were stripped) and took "1.500" for 1.5. Android: core/support/TypedNumbers.kt.

/// A typed number taken apart: the sign, the digits before the decimal point, and those after it (nil when none was typed).
private struct TypedParts {
    var negative: Bool
    var whole: String
    var fraction: String?
}

/// Reads `text` the way the region writes numbers. Surrounding whitespace is ignored, and so are spaces, U+00A0, U+202F
/// and U+3000 anywhere (French groups with the first three). Where the decimal separator is "," (de-DE, fr-FR, vi-VN …),
/// "," is the decimal point and "." groups thousands; elsewhere "." is the decimal point and "," groups. A lone separator
/// that cannot be grouping, because three digits do not follow it ("150,5" in zh-TW, "150.5" in de-DE), is the decimal
/// point, so a number typed with the other separator is not read as a far larger one. Fullwidth digits, "，" and "．" (a
/// Chinese keyboard's) count as their ASCII forms. Nil for anything that is not one plain number: empty, letters,
/// exponents, several decimal points, or grouping in the wrong places.
private func typedParts(_ text: String, decimalSeparator: String?) -> TypedParts? {
    var plain = String.UnicodeScalarView()
    for scalar in text.trimmingCharacters(in: .whitespacesAndNewlines).unicodeScalars {
        switch scalar.value {
        case 0x20, 0xA0, 0x202F, 0x3000: continue
        case 0xFF0C: plain.append(",")
        case 0xFF0E: plain.append(".")
        case 0xFF10...0xFF19: plain.append(Unicode.Scalar(scalar.value - 0xFF10 + 0x30)!)
        default: plain.append(scalar)
        }
    }
    var body = String(plain)
    let negative = body.hasPrefix("-")
    if negative || body.hasPrefix("+") { body.removeFirst() }
    guard !body.isEmpty, body.unicodeScalars.allSatisfy({ (0x30...0x39).contains($0.value) || $0 == "." || $0 == "," }) else { return nil }
    let point: Character = decimalSeparator == "," ? "," : "."
    let group: Character = point == "," ? "." : ","
    guard body.filter({ $0 == point }).count <= 1 else { return nil }
    let pieces = body.split(separator: point, maxSplits: 1, omittingEmptySubsequences: false)
    let fraction: String? = pieces.count == 2 ? String(pieces[1]) : nil
    if let fraction, fraction.contains(group) { return nil }
    let groups = pieces[0].split(separator: group, omittingEmptySubsequences: false).map(String.init)
    // Grouped by thousands, or by 萬 (「1,0000」, 「12,3456」, as some write in Taiwan) where "," is not the decimal point.
    let grouped = groups.count == 1 || (!groups[0].isEmpty &&
        (groups.dropFirst().allSatisfy { $0.count == 3 } || (point == "." && groups.dropFirst().allSatisfy { $0.count == 4 })))
    let parts: TypedParts
    if grouped {
        parts = TypedParts(negative: negative, whole: groups.joined(), fraction: fraction)
    } else if groups.count == 2, fraction == nil {
        parts = TypedParts(negative: negative, whole: groups[0], fraction: groups[1])
    } else {
        return nil
    }
    if parts.whole.isEmpty && (parts.fraction ?? "").isEmpty { return nil }
    return parts
}

/// The number typed in `text`, read with the region's decimal separator (see `typedParts`); nil when it is empty, not
/// a number, or not finite. Fields pass nothing and get the phone's region. Android `typedNumber`.
func typedNumber(_ text: String, decimalSeparator: String? = Locale.current.decimalSeparator) -> Double? {
    guard let parts = typedParts(text, decimalSeparator: decimalSeparator) else { return nil }
    let whole = parts.whole.isEmpty ? "0" : parts.whole
    let fraction = parts.fraction.flatMap { $0.isEmpty ? nil : $0 } ?? "0"
    guard let value = Double((parts.negative ? "-" : "") + whole + "." + fraction), value.isFinite else { return nil }
    return value
}

/// The whole number typed in `text`: grouping is read as `typedNumber` reads it, and a decimal point makes it nil
/// ("10.5", and "10." too, as `Int(text)` refused them), as does a number past `Int`. Android `typedWhole`.
func typedWhole(_ text: String, decimalSeparator: String? = Locale.current.decimalSeparator) -> Int? {
    guard let parts = typedParts(text, decimalSeparator: decimalSeparator), parts.fraction == nil, !parts.whole.isEmpty else { return nil }
    return Int((parts.negative ? "-" : "") + parts.whole)
}

/// `value` as the app writes it into a field for the person to edit: no grouping, at most `maxFractionDigits` decimals
/// (rounded half to even, as `String(format:)` rounds) and no trailing zeros, with the region's decimal mark: "1500",
/// "150.5" and "4.5" in zh-TW, "150,5" and "4,5" in de-DE. `typedNumber` reads it back as the same number in every
/// region; a "." would not do in de-DE, where "." groups thousands ("0.466" is 466 there). Empty for a value that is not
/// finite. Never display text such as `decimal(_:)`, which groups thousands in the region's way ("1.500" is 1.5 in
/// zh-TW). Android `plainNumber`.
func plainNumber(_ value: Double, maxFractionDigits: Int = 6, decimalSeparator: String? = Locale.current.decimalSeparator) -> String {
    guard value.isFinite else { return "" }
    var text = String(format: "%.\(max(0, maxFractionDigits))f", value)
    if text.contains(".") {
        while text.hasSuffix("0") { text.removeLast() }
        if text.hasSuffix(".") { text.removeLast() }
    }
    if text == "-0" { text = "0" }
    return decimalSeparator == "," ? text.replacingOccurrences(of: ".", with: ",") : text
}
