import SwiftUI

/// 反查股票 in 找 ETF (口袋會員): 「這檔股票被哪些 ETF 持有」, by turning inside out the holdings saved on this phone
/// (`StockLookup`). It can only see the ETFs whose holdings were downloaded here, so it says how many those are and
/// offers to fetch the held and watched ones that are missing.
struct StockLookupContent: View {
    var body: some View {
        MemberLock(.reverseLookup) {
            StockLookupSearch()
        } preview: {
            StockLookupPreview()
        }
    }
}

/// What a non-member sees under the lock: a fixed sample, not anyone's holdings.
private struct StockLookupPreview: View {
    var body: some View {
        SkinSection("2330 台積電", subtitle: "示意") {
            SkinFormRow("0050", subtitle: "資料日 2026-12-01") { Text("58.2%").skinFont(.title(16)).skinForeground(\.ink) }
            SkinDivider(seed: 1)
            SkinFormRow("006208", subtitle: "資料日 2026-12-01") { Text("58.0%").skinFont(.title(16)).skinForeground(\.ink) }
        }
    }
}

private struct StockLookupSearch: View {
    @EnvironmentObject var store: PortfolioStore
    @State private var query = ""
    @State private var busy = false
    @State private var failures: [String: String] = [:]
    @FocusState private var focused: Bool

    /// Held and watched ETFs with no holdings saved that can be fetched: the six fund companies the app reads, or
    /// any company with a 富果 key. Bond ETFs have no stock holdings.
    private var fetchable: [String] {
        let keySaved = OfficialHistoryClient.shared.usesFugle
        let codes = Set(store.data.holdings.map(\.symbol)).union(store.data.favorites)
        return codes.sorted().filter { (code: String) -> Bool in
            guard store.data.components?[code] == nil, store.isETF(code), !store.isBondFund(code) else { return false }
            return keySaved || IssuerDirectory.issuer(forFundName: store.name(for: code)) != nil
        }
    }

    var body: some View {
        let components = store.data.components ?? [:]
        let matches = StockLookup.search(query, in: components)
        VStack(alignment: .leading, spacing: 14) {
            SkinSearchField(text: $query, prompt: "股票代號或名稱，例如 2330", focus: $focused, identifier: "stock-search")
                .onSubmit { focused = false }
            coverage(components.count)
            if !query.trimmingCharacters(in: .whitespaces).isEmpty {
                if matches.isEmpty {
                    Text("手機上的成分股裡沒有「\(query)」。只查得到已取得成分股的 ETF。")
                        .skinFont(.body(13)).skinForeground(\.sub).frame(maxWidth: .infinity).padding(.vertical, 16)
                } else {
                    ForEach(matches) { match in StockMatchCard(match: match) }
                }
            }
        }
    }

    private func coverage(_ count: Int) -> some View {
        let missing = fetchable
        return VStack(alignment: .leading, spacing: 8) {
            Text(count == 0 ? "手機上還沒有任何 ETF 的成分股。" : "以手機上 \(count) 檔 ETF 的成分股反查：你持有、自選或打開過「持股」的 ETF。")
                .skinFont(.body(12)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            if !missing.isEmpty {
                Button(busy ? "取得中…" : "取得持有與自選的 \(missing.count) 檔 ETF 成分股") { Task { await fetch(missing) } }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("反查取得成分股"), stretch: true))
                    .disabled(busy)
            }
            ForEach(failures.keys.sorted(), id: \.self) { code in
                Text("\(code)：\(failures[code] ?? "")").skinFont(.body(11)).foregroundStyle(Palette.red)
            }
        }
    }

    private func fetch(_ codes: [String]) async {
        busy = true
        defer { busy = false }
        for code in codes {
            if Task.isCancelled { return }
            do {
                try await store.refreshComponents(code)
                failures[code] = nil
            } catch {
                if error is CancellationError { return }
                failures[code] = error.localizedDescription
            }
        }
    }
}

/// One stock and the ETFs holding it, heaviest first; each row opens the ETF.
private struct StockMatchCard: View {
    @EnvironmentObject var store: PortfolioStore
    let match: StockMatch
    var body: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text(match.symbol).skinFont(.big(22)).skinForeground(\.ink)
                    Text(match.name).skinFont(.title(15)).skinForeground(\.ink).lineLimit(1)
                    Spacer(minLength: 4)
                    Text("\(match.holders.count) 檔 ETF").skinFont(.mono(11)).skinForeground(\.sub)
                }
                .padding(.bottom, 6)
                ForEach(match.holders) { holder in
                    SkinDivider(seed: SkinSeed.of(holder.fund))
                    NavigationLink(value: store.dexFund(holder.fund)) { row(holder) }.buttonStyle(.plain)
                }
            }
        }
    }

    private func row(_ holder: StockHolder) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(holder.fund).skinFont(.title(15)).skinForeground(\.ink)
                Text("\(store.name(for: holder.fund))・資料日 \(holder.date)").skinFont(.body(11)).skinForeground(\.sub).lineLimit(1)
            }
            Spacer(minLength: 8)
            Text("\(decimal(holder.weight))%").skinFont(.mono(14)).skinForeground(\.ink)
        }
        .frame(minHeight: 44)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}
