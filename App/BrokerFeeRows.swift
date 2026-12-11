import SwiftUI

/// 券商 with its selling fee: picking or typing a broker brings in its fee (the viewer's own rate for it, else its
/// common online rate, else the list price), shown right below and editable there. The form keeps the rate with
/// `SellCosts.remember` when it saves, so 市值 uses it from then on. Rows of the skin's form (`SkinFormRow`,
/// `SkinField`), so the number pads get the skin's 「完成」 bar.
struct BrokerFeeRows: View {
    @EnvironmentObject var store: PortfolioStore
    @Binding var broker: String
    @Binding var rate: FeeRate
    var placeholder = "例如 元大證券"
    var identifier = ""
    /// 券商持有資料's import form, where the broker is what the import is filed under: titled 券商, not 選填.
    var inForm = false
    /// What is typed in the two fee fields; `rate` follows it once it reads as a number.
    @State private var discountText = ""
    @State private var minimumText = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            SkinFormRow(inForm ? "券商" : "券商（選填）") {
                HStack(spacing: 4) {
                    SkinField(placeholder, text: $broker, identifier: identifier.isEmpty ? nil : identifier)
                    menu
                }
            }
            if hasBroker {
                SkinDivider(seed: 41)
                SkinFormRow("賣出手續費折扣") {
                    SkinField("10", text: $discountText, unit: "折", keyboard: .decimalPad, identifier: "\(base)-fee-discount")
                }
                SkinFormRow("最低手續費") {
                    SkinField("20", text: $minimumText, unit: "元", keyboard: .decimalPad, identifier: "\(base)-fee-minimum")
                }
                Text(SellCosts.rateNote(for: broker)).skinFont(.body(10)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.bottom, 6)
            }
        }
        .onAppear { rate = SellCosts.rate(for: broker); syncTexts() }
        // Typing on (國泰證 → 國泰證券) or fixing a typo keeps what the viewer typed in the fee; a different broker's rate replaces it.
        .onChange(of: broker) { old, value in if SellCosts.rate(for: old) != SellCosts.rate(for: value) { rate = SellCosts.rate(for: value) } }
        .onChange(of: rate) { _, _ in syncTexts() }
        .onChange(of: discountText) { _, value in if let number = Self.number(value), number != rate.discount { rate.discount = number } }
        .onChange(of: minimumText) { _, value in if let number = Self.number(value), number != rate.minimum { rate.minimum = number } }
    }
    private var hasBroker: Bool { !SellCosts.brokerKey(broker).isEmpty }
    private var base: String { identifier.isEmpty ? "broker" : identifier }
    /// The viewer's brokers first, then the ones with a common rate, then the others.
    private var menu: some View {
        let own = Set(store.data.holdings.map { SellCosts.brokerKey($0.broker) }).filter { !$0.isEmpty }.sorted()
        var seen = Set<String>(), choices: [String] = []
        for name in own + SellCosts.presets.map(\.name) + SellCosts.otherBrokers where seen.insert(name).inserted { choices.append(name) }
        return Menu {
            ForEach(choices, id: \.self) { name in Button(name) { broker = name } }
        } label: {
            Text("▾").skinFont(.title(15)).skinForeground(\.ink)
                .frame(width: 36, height: 44).contentShape(Rectangle())
        }
        .accessibilityLabel("選擇券商")
    }
    /// The fields show the rate unless what is typed already reads as it ("2." while typing 2.8 stays as typed).
    private func syncTexts() {
        if Self.number(discountText) != rate.discount { discountText = Self.plain(rate.discount) }
        if Self.number(minimumText) != rate.minimum { minimumText = Self.plain(rate.minimum) }
    }
    static func number(_ text: String) -> Double? {
        guard let value = Double(text.replacingOccurrences(of: ",", with: "").trimmingCharacters(in: .whitespaces)), value.isFinite else { return nil }
        return value
    }
    /// 10 → "10", 2.8 → "2.8": no grouping, no trailing zeros.
    static func plain(_ value: Double) -> String {
        let whole: Bool = value == value.rounded() && abs(value) < 1e12
        return whole ? String(Int(value)) : String(value)
    }
}
