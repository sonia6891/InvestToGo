import SwiftUI

/// One mark on 配息行事曆: the viewer's own record on its payment day, or an announced ex-dividend or payment day of
/// a held or watched (自選) code.
struct DividendCalendarItem: Identifiable, Equatable {
    enum Kind: Equatable {
        /// The viewer's record, on its payment (or expected payment) day.
        case record(id: UUID, status: DividendStatus)
        /// An announced ex-dividend day.
        case exDay
        /// An announced payment day.
        case payDay
    }
    let kind: Kind
    let symbol: String
    /// "2026-11-18" (Taipei).
    let day: String
    /// A record's amount received or expected; an announcement's amount per unit, nil while not published.
    let amount: Double?
    /// An announcement's ex-date, which 記一筆 fills the form from; nil for records.
    let ex: String?
    /// Whether the code is in the pocket: only those can be logged, watched codes are shown for information.
    let held: Bool

    var id: String {
        switch kind {
        case .record(let id, _): return "record-\(id.uuidString)"
        case .exDay: return "ex-\(symbol)-\(ex ?? day)"
        case .payDay: return "pay-\(symbol)-\(ex ?? day)"
        }
    }
    var isRecord: Bool { if case .record = kind { return true } else { return false } }
}

/// 配息行事曆's arithmetic, kept apart from the view so it can be tested.
enum DividendCalendar {
    /// The marks of `month`, keyed by day ("2026-11-18"): the viewer's records on their payment day, and the official
    /// ex-dividend and payment days of `held` and `watched` codes. An announcement already logged (a record of the
    /// code with its ex-date, or paid on its payment day) leaves only the record, as on 即將除息. Within a day: records,
    /// then ex-dividend days, then payment days, each by code.
    static func items(in month: YearMonth, records: [Dividend], official: [String: [OfficialDistribution]],
                      held: Set<String>, watched: Set<String>) -> [String: [DividendCalendarItem]] {
        let prefix = month.key + "-"
        var result: [String: [DividendCalendarItem]] = [:]
        for record in records {
            let day = DataChecks.day(record.date)
            guard day.hasPrefix(prefix) else { continue }
            result[day, default: []].append(DividendCalendarItem(kind: .record(id: record.id, status: record.status), symbol: record.symbol,
                                                                 day: day, amount: record.amount, ex: nil, held: held.contains(record.symbol)))
        }
        for symbol in held.union(watched).sorted() {
            for event in official[symbol] ?? [] where !isLogged(event, symbol: symbol, in: records) {
                let isHeld = held.contains(symbol)
                if event.ex.hasPrefix(prefix) {
                    result[event.ex, default: []].append(DividendCalendarItem(kind: .exDay, symbol: symbol, day: event.ex,
                                                                              amount: event.amount, ex: event.ex, held: isHeld))
                }
                if !event.pay.isEmpty, event.pay.hasPrefix(prefix) {
                    result[event.pay, default: []].append(DividendCalendarItem(kind: .payDay, symbol: symbol, day: event.pay,
                                                                               amount: event.amount, ex: event.ex, held: isHeld))
                }
            }
        }
        return result.mapValues { (items: [DividendCalendarItem]) -> [DividendCalendarItem] in
            items.sorted { (a: DividendCalendarItem, b: DividendCalendarItem) -> Bool in
                let left: (Int, String) = (rank(a), a.symbol)
                let right: (Int, String) = (rank(b), b.symbol)
                return left < right
            }
        }
    }

    /// The month's cells, Sunday first: `leading` empty cells before day 1, then `days` days.
    static func grid(_ month: YearMonth, calendar: Calendar = GameRules.taipei) -> (leading: Int, days: Int) {
        guard let first = calendar.date(from: DateComponents(year: month.year, month: month.month, day: 1)) else { return (0, 30) }
        let weekday = calendar.component(.weekday, from: first)
        let days = calendar.range(of: .day, in: .month, for: first)?.count ?? 30
        return (max(0, weekday - 1), days)
    }

    /// "2026-11-08" for day 8 of November 2026.
    static func key(_ month: YearMonth, day: Int) -> String { String(format: "%04d-%02d-%02d", month.year, month.month, day) }

    private static func isLogged(_ event: OfficialDistribution, symbol: String, in records: [Dividend]) -> Bool {
        records.contains { (record: Dividend) -> Bool in
            guard record.symbol == symbol else { return false }
            let exDay: String? = record.exDate.map { (date: Date) -> String in DataChecks.day(date) }
            if exDay == event.ex { return true }
            return !event.pay.isEmpty && DataChecks.day(record.date) == event.pay
        }
    }
    private static func rank(_ item: DividendCalendarItem) -> Int {
        switch item.kind {
        case .record: return 0
        case .exDay: return 1
        case .payDay: return 2
        }
    }
}

/// 配息行事曆: a month on one page. Each day carries small marks (the viewer's records, announced ex-dividend days,
/// announced payment days) for held and watched codes; tapping a day lists them below. A record opens 配息明細, an
/// announcement of a held code opens 記一筆配息 filled from it, a watched code's is there to read. Reached from 配息
/// (「全部」 under 即將除息, and 配息行事曆 in the list below the page).
struct DividendCalendarView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var month = YearMonth(Date())
    @State private var selected: String?
    @AppStorage("hideAmounts") private var hidden = false

    private static let weekdays = ["日", "一", "二", "三", "四", "五", "六"]

    var body: some View {
        let held = Set(store.data.holdings.map(\.symbol))
        let marks = DividendCalendar.items(in: month, records: store.data.dividends, official: store.official.events,
                                           held: held, watched: store.data.favorites.subtracting(held))
        let today = DataChecks.day()
        let day = selected ?? defaultDay(marks, today: today)
        Page {
            header
            SkinCard { grid(marks, selected: day, today: today) }
            legend
            if let day { dayList(day, items: marks[day] ?? []) }
            Text("除息與發放日來自交易所公告；發放日與金額以投信公告為準。自選的 ETF 只列出日期，記錄配息請先放進口袋。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
        .navigationTitle("配息行事曆").navigationBarTitleDisplayMode(.inline)
        .onChange(of: month) { _, _ in selected = nil }
    }

    // MARK: Month

    /// The day listed when none is picked: today in this month, else the month's first marked day.
    private func defaultDay(_ marks: [String: [DividendCalendarItem]], today: String) -> String? {
        if today.hasPrefix(month.key + "-") { return today }
        return marks.keys.sorted().first
    }

    private var header: some View {
        let current = YearMonth(Date())
        return VStack(spacing: 4) {
            HStack(spacing: 8) {
                Button { month = month.previous() } label: { arrow("‹") }
                    .buttonStyle(.plain).accessibilityLabel("上個月").accessibilityIdentifier("calendar-previous")
                Text("\(String(month.year)) 年 \(month.month) 月").skinFont(.title(17)).skinForeground(\.ink)
                    .frame(maxWidth: .infinity)
                    .accessibilityIdentifier("calendar-month")
                Button { month = month.next() } label: { arrow("›") }
                    .buttonStyle(.plain).accessibilityLabel("下個月").accessibilityIdentifier("calendar-next")
            }
            if month != current {
                SkinChip("回到本月", selected: false) { month = current }
            }
        }
    }

    private func arrow(_ glyph: String) -> some View {
        Text(glyph).skinFont(.title(22)).skinForeground(\.ink).frame(width: 44, height: 44).contentShape(Rectangle())
    }

    private func grid(_ marks: [String: [DividendCalendarItem]], selected: String?, today: String) -> some View {
        let shape = DividendCalendar.grid(month)
        let columns = Array(repeating: GridItem(.flexible(), spacing: 2), count: 7)
        return VStack(spacing: 6) {
            HStack(spacing: 2) {
                ForEach(Self.weekdays, id: \.self) { name in
                    Text(name).skinFont(.mono(11)).skinForeground(\.sub).frame(maxWidth: .infinity)
                }
            }
            .accessibilityHidden(true)
            LazyVGrid(columns: columns, spacing: 2) {
                ForEach(Array(0..<(shape.leading + shape.days)), id: \.self) { index in
                    if index < shape.leading {
                        Color.clear.frame(height: 44).accessibilityHidden(true)
                    } else {
                        let number = index - shape.leading + 1
                        let key = DividendCalendar.key(month, day: number)
                        cell(number, key: key, items: marks[key] ?? [], isSelected: key == selected, isToday: key == today)
                    }
                }
            }
        }
    }

    private func cell(_ number: Int, key: String, items: [DividendCalendarItem], isSelected: Bool, isToday: Bool) -> some View {
        Button { selected = key } label: {
            VStack(spacing: 3) {
                Text("\(number)").underline(isToday).skinFont(.mono(13)).skinForeground(items.isEmpty ? \SkinColors.sub : \SkinColors.ink)
                dots(items).frame(height: 6)
            }
            .frame(maxWidth: .infinity, minHeight: 44)
            .background {
                if isSelected {
                    RoundedRectangle(cornerRadius: 8).fill(skin.color(\.accent).opacity(0.18))
                        .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(skin.color(\.accent), lineWidth: 1.5))
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(spoken(number, items: items, isToday: isToday))
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityIdentifier("calendar-day-\(key)")
    }

    /// Up to one mark per kind: a filled accent dot for the viewer's records, a filled ink dot for ex-dividend days and
    /// an ink ring for payment days.
    private func dots(_ items: [DividendCalendarItem]) -> some View {
        let records = items.contains { $0.isRecord }
        let exDays = items.contains { $0.kind == .exDay }
        let payDays = items.contains { $0.kind == .payDay }
        return HStack(spacing: 3) {
            if records { Circle().fill(skin.color(\.accent)).frame(width: 6, height: 6) }
            if exDays { Circle().fill(skin.color(\.ink)).frame(width: 6, height: 6) }
            if payDays { Circle().strokeBorder(skin.color(\.ink), lineWidth: 1.5).frame(width: 6, height: 6) }
        }
        .accessibilityHidden(true)
    }

    private func spoken(_ number: Int, items: [DividendCalendarItem], isToday: Bool) -> String {
        var parts = ["\(month.month) 月 \(number) 日"]
        if isToday { parts.append("今天") }
        let records = items.filter(\.isRecord).count
        let exDays = items.filter { $0.kind == .exDay }.count
        let payDays = items.filter { $0.kind == .payDay }.count
        if records > 0 { parts.append("\(records) 筆紀錄") }
        if exDays > 0 { parts.append("\(exDays) 檔除息") }
        if payDays > 0 { parts.append("\(payDays) 檔發放") }
        return parts.joined(separator: "，")
    }

    private var legend: some View {
        HStack(spacing: 14) {
            legendItem(Circle().fill(skin.color(\.accent)), "我的紀錄")
            legendItem(Circle().fill(skin.color(\.ink)), "除息")
            legendItem(Circle().strokeBorder(skin.color(\.ink), lineWidth: 1.5), "發放")
            Spacer(minLength: 0)
        }
        .accessibilityElement(children: .combine)
    }

    private func legendItem<S: View>(_ mark: S, _ title: String) -> some View {
        HStack(spacing: 5) {
            mark.frame(width: 7, height: 7)
            Text(title).skinFont(.body(11)).skinForeground(\.sub)
        }
    }

    // MARK: Day

    private func dayList(_ day: String, items: [DividendCalendarItem]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeading(title: dayTitle(day))
            if items.isEmpty {
                PocketEmptyCard(title: "這天沒有配息事項", detail: "有標記的日子點一下，就會列出當天的除息、發放與你的紀錄。")
            } else {
                SkinCard {
                    VStack(spacing: 0) {
                        ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
                            if index > 0 { SkinDivider(seed: UInt64(30 + index)) }
                            row(item)
                        }
                    }
                }
            }
        }
    }

    /// "11 月 18 日 週三". The weekday is read in Taipei time, as the day key is, whatever the phone's time zone.
    private func dayTitle(_ day: String) -> String {
        guard let date = DataChecks.date(day) else { return day }
        let parts = day.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return day }
        let names = ["週日", "週一", "週二", "週三", "週四", "週五", "週六"]
        let weekday = GameRules.taipei.component(.weekday, from: date)
        return "\(parts[1]) 月 \(parts[2]) 日 \(names[max(0, min(6, weekday - 1))])"
    }

    @ViewBuilder private func row(_ item: DividendCalendarItem) -> some View {
        switch item.kind {
        case .record(let id, let status):
            NavigationLink(value: AppRoute.dividendDetail(id)) {
                line(item, tag: status.rawValue, tone: dividendStatusTone(status),
                     detail: "\(verb(status)) \(shown(money(item.amount ?? 0), hidden: hidden)) 元", action: "›")
            }
            .buttonStyle(.plain)
        case .exDay, .payDay:
            if item.held, let ex = item.ex {
                NavigationLink(value: AppRoute.dividendForm(id: nil, symbol: item.symbol, officialEx: ex, holding: onlyHolding(item.symbol))) {
                    line(item, tag: item.kind == .exDay ? "除息" : "發放", tone: \SkinColors.ink, detail: announcement(item), action: "記一筆 ›")
                }
                .buttonStyle(.plain)
                .accessibilityHint("記下這筆配息")
            } else {
                line(item, tag: item.kind == .exDay ? "除息" : "發放", tone: \SkinColors.sub, detail: announcement(item) + " · 自選", action: nil)
            }
        }
    }

    private func line(_ item: DividendCalendarItem, tag: String, tone: KeyPath<SkinColors, UInt32>, detail: String, action: String?) -> some View {
        HStack(spacing: 10) {
            SkinTag(tag, tint: skin.color(tone))
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(item.symbol).skinFont(.title(14))
                    Text(store.name(for: item.symbol)).skinFont(.body(12)).lineLimit(1)
                }
                .skinForeground(\.ink)
                Text(detail).skinFont(.body(11)).skinForeground(\.sub).lineLimit(2)
            }
            Spacer(minLength: 6)
            if let action { Text(action).skinFont(.title(12)).skinForeground(\.ink) }
        }
        .padding(.vertical, 8)
        .frame(minHeight: 44)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }

    private func verb(_ status: DividendStatus) -> String {
        switch status {
        case .paid: return "已入帳"
        case .announced: return "預計發放"
        case .estimated: return "預估"
        }
    }

    /// 「每單位 1.35 元」, with the ex-date on a payment day.
    private func announcement(_ item: DividendCalendarItem) -> String {
        let amount = item.amount.map { "每單位 \(decimal($0)) 元" } ?? "金額待公布"
        guard item.kind == .payDay, let ex = item.ex else { return amount }
        return "\(ex.suffix(5).replacingOccurrences(of: "-", with: "/")) 除息 · \(amount)"
    }

    /// The holding to record against when only one holds the code.
    private func onlyHolding(_ symbol: String) -> UUID? {
        let holdings = store.data.holdings.filter { $0.symbol == symbol }
        return holdings.count == 1 ? holdings.first?.id : nil
    }
}
