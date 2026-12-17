import Foundation

extension Calendar {
    /// The phone's time zone and week settings on the Gregorian calendar, for every year, month and day the app
    /// works out. `Calendar.current` follows the phone's calendar setting: on the Japanese calendar 2026 is Reiwa 8 and
    /// on the Buddhist one 2569, so a check such as `1990...year` stopped the app and reminders were set centuries
    /// out. Text the system formats for display (`Date.formatted`) still follows the person's setting.
    static var phone: Calendar {
        let current = Calendar.current
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = current.timeZone
        calendar.locale = current.locale
        calendar.firstWeekday = current.firstWeekday
        calendar.minimumDaysInFirstWeek = current.minimumDaysInFirstWeek
        return calendar
    }
}

extension DateComponents {
    /// These parts, read in `calendar`: a notification trigger reads parts that carry no calendar in the phone's own.
    func reading(in calendar: Calendar) -> DateComponents {
        var parts = self
        parts.calendar = calendar
        return parts
    }
}

// Number and date text shared by screens and the logic that builds labels.
func money(_ value: Double) -> String { value.formatted(.number.precision(.fractionLength(0))) }
func decimal(_ value: Double) -> String { value.formatted(.number.precision(.fractionLength(0...2))) }
func priceText(_ value: Double) -> String { value.formatted(.number.precision(.fractionLength(2))) }
func signed(_ value: Double, _ format: (Double) -> String = money) -> String { (value > 0 ? "+" : (value < 0 ? "-" : "")) + format(abs(value)) }
func percentText(_ value: Double) -> String { signed(value, decimal) + "%" }
func shown(_ text: String, hidden: Bool) -> String { hidden ? "＊＊＊＊" : text }
func weekdayText(_ date: Date, in calendar: Calendar = .phone) -> String { ["週日", "週一", "週二", "週三", "週四", "週五", "週六"][calendar.component(.weekday, from: date) - 1] }
func ymdText(_ date: Date) -> String { let c = Calendar.phone.dateComponents([.year, .month, .day], from: date); return String(format: "%04d/%02d/%02d", c.year ?? 0, c.month ?? 0, c.day ?? 0) }
/// Large totals in 萬 so they fit inside a donut.
func wanText(_ value: Double) -> String { abs(value) >= 1_000_000 ? "\(decimal((value / 1000).rounded() / 10))萬" : money(value) }
/// `in`: GameRules.taipei for a Taiwan market day (a 除息日 or 發放日), so it reads the same day in any time zone.
func monthDay(_ date: Date, in calendar: Calendar = .phone) -> String { "\(calendar.component(.month, from: date))/\(calendar.component(.day, from: date))" }
