import SwiftUI
import UniformTypeIdentifiers

/// Everything the lobby's bottom bar holds (使用者 2026-12-13, the nav redesign: a bar that scrolls left and right, with arrows at both ends).
/// The bar scrolls sideways four at a time; a long press lifts any of them up onto 「我的常用」 under the stage, so the
/// ones a person uses most wait right under the mascot and the rest stay in the bar. The tools come first and the game
/// after them (使用者: 「我們不是遊戲，只是看起來很像遊戲的存股」).
enum DockItem: String, CaseIterable, Hashable, Identifiable {
    case find, dividends, pocket, tools
    // AI 助手 is the fifth, so its edge shows on the bar's first page (owner, 2026-12-19: the AI tools were too hard to find).
    case ai, compare, reminders, goal
    case combo, divcal, calc, dex
    case achievements, battle, shop, member
    case skins, backup

    var id: String { rawValue }

    var title: String {
        switch self {
        case .find: return "找 ETF"
        case .dividends: return "配息"
        case .pocket: return "怪獸"
        case .tools: return "工具"
        case .compare: return "三檔比較"
        case .reminders: return "提醒中心"
        case .goal: return "領息目標"
        case .combo: return "組合試算"
        case .divcal: return "配息行事曆"
        case .calc: return "定期定額"
        case .dex: return "圖鑑"
        case .achievements: return "成就"
        case .battle: return "對戰"
        case .shop: return "金幣商店"
        case .ai: return "AI 助手"
        case .member: return "訂閱"
        case .skins: return "外觀主題"
        case .backup: return "備份"
        }
    }

    /// The black-gold skin's 3D object, standing on its own with no tile behind it (使用者 2026-12-13: every icon 3D; later the same day: take the frames off).
    var tile: String {
        switch self {
        case .reminders: return "Dock/tile_reminder"
        case .member: return "Dock/tile_crown"
        case .skins: return "Dock/tile_skin"
        default: return "Dock/tile_\(rawValue)"
        }
    }

    /// The other skins draw the nearest object of their own set.
    var art: SkinArtName {
        switch self {
        case .find: return .find
        case .dividends, .divcal, .shop: return .dividends
        case .pocket: return .pocketIcon
        case .tools: return .tools
        case .compare: return .fees
        case .reminders: return .reminder
        case .goal, .battle: return .goal
        case .combo, .calc: return .calc
        case .dex: return .badge
        case .achievements: return .achievements
        case .ai: return .heroDollar
        case .member, .skins: return .crown
        case .backup: return .importDoc
        }
    }

    /// Where a tap goes.
    enum Target: Equatable {
        /// A feature's first screen, zooming out of its object.
        case feature(Feature)
        /// A screen on its own with the lobby one step back (LOBBY-BAR-TITLE).
        case lobby(AppRoute)
        /// A screen inside a feature, the feature's first screen under it.
        case inside(Feature, AppRoute)
    }

    var target: Target {
        switch self {
        case .find: return .feature(.find)
        case .dividends: return .feature(.dividends)
        case .pocket: return .feature(.pocket)
        case .tools: return .feature(.tools)
        case .achievements: return .feature(.achievements)
        case .compare: return .inside(.tools, .comparison)
        case .reminders: return .lobby(.reminders)
        case .goal: return .inside(.tools, .goal)
        case .combo: return .inside(.tools, .combo)
        case .divcal: return .inside(.dividends, .dividendCalendar)
        case .calc: return .inside(.tools, .calculator)
        case .dex: return .lobby(.dexBook)
        case .battle: return .lobby(.battleHome)
        case .shop: return .inside(.tools, .coinShop)
        case .ai: return .inside(.tools, .askPocket)
        case .member: return .lobby(.member)
        case .skins: return .lobby(.skins)
        case .backup: return .inside(.tools, .backup)
        }
    }

    /// The feature a tap zooms into, for the zoom and the replay's coins.
    var feature: Feature? {
        if case .feature(let feature) = target { return feature }
        return nil
    }

    /// 「我的常用」 for someone who never changed it (使用者 2026-12-13, the approved mock).
    static let defaultFavorites: [DockItem] = [.dex, .compare, .divcal, .achievements]
    /// 「最多 8 個」: two rows of four.
    static let maxFavorites = 8
    /// The bar shows four at a time, with a sliver of the fifth so it reads as more to the right.
    static let perPage = 4

    /// The bar's items in order. AI 助手 only when the AI tools lead somewhere (`MembershipStore.showsAITools`).
    static func bar(showsAI: Bool) -> [DockItem] { allCases.filter { $0 != .ai || showsAI } }

    /// 「我的常用」 as stored: ids joined by commas. Unknown ids (an item renamed later) are dropped, repeats kept once,
    /// at most `maxFavorites`. Nothing stored yet reads as the defaults; an emptied list stays empty.
    static func favorites(_ stored: String?, showsAI: Bool) -> [DockItem] {
        // Never changed: the defaults, with AI 助手 first where its tools lead somewhere.
        guard let stored else { return showsAI ? [.ai] + defaultFavorites : defaultFavorites }
        var seen = Set<DockItem>()
        let list = stored.split(separator: ",").compactMap { DockItem(rawValue: String($0)) }.filter { seen.insert($0).inserted }
        return Array(list.filter { $0 != .ai || showsAI }.prefix(maxFavorites))
    }

    static func encode(_ list: [DockItem]) -> String { list.map(\.rawValue).joined(separator: ",") }

    /// `list` with `item` put before `before` (at the end when nil), moved if it was already there; unchanged when
    /// adding it would pass `maxFavorites`.
    static func inserting(_ item: DockItem, before: DockItem?, in list: [DockItem]) -> [DockItem] {
        var out = list.filter { $0 != item }
        guard out.count < maxFavorites else { return list }
        if let before, let i = out.firstIndex(of: before) { out.insert(item, at: i) } else { out.append(item) }
        return out
    }

    /// The red dots on the bar and on 「我的常用」. 成就: the achievements reached since the wall was last seen (E2).
    /// 對戰: the battles not looked at yet, plus one while today's check-in still waits (使用者 2026-12-13, the nav
    /// redesign: 每日簽到 and 每日一題 moved from the lobby's 每日 card to the top of 對戰's page, so its dot moved here
    /// with them). Opening the app is the check-in (contract §D.7), so that one only shows for a day that began while
    /// the app stayed open. While the records are not read (`recordsReady` false) the game reads as empty, so the
    /// check-in is not counted: never a dot for a check-in that may well be done.
    static func badges(achievements: Int, game: GameState, now: Date, recordsReady: Bool) -> [DockItem: Int] {
        let checkInWaiting = recordsReady && !game.checkedIn(on: GameState.day(now))
        return [.achievements: max(0, achievements), .battle: game.unseenBattles + (checkInWaiting ? 1 : 0)]
    }

    /// What VoiceOver hears: the name, and how many new things wait.
    static func spoken(_ item: DockItem, count: Int) -> String {
        guard count > 0 else { return item.title }
        switch item {
        case .achievements: return "\(item.title)，\(count) 個新成就"
        default: return "\(item.title)，\(count) 個新項目"
        }
    }
}

/// An item's picture: the black-gold skin's 3D object, or the worn skin's own object.
struct DockIcon: View {
    @Environment(\.skin) private var skin
    let item: DockItem

    /// The skins whose items are drawn with the 3D dock pictures.
    static func dockArt(_ skin: Skin) -> Bool { skin.id == "blackgold" }

    var body: some View {
        if Self.dockArt(skin) {
            Image(item.tile).resizable().interpolation(.high).scaledToFit()
        } else {
            SkinImage(item.art).padding(4)
        }
    }
}

/// The bottom bar: every item in a row that scrolls sideways and settles on whole items, with ‹ › over the edges while
/// there is more that way (a tap moves a page) and a dot per page under it. A long press lifts an item; dropped on
/// 「我的常用」 it is added there.
struct LobbyDockBar: View {
    let items: [DockItem]
    /// The red dot on an item, by item.
    let badges: [DockItem: Int]
    /// The lobby's opening has played: the first page pops in item by item.
    let opened: Bool
    /// The item the viewer just came back from, while it gives its one small bounce.
    let bouncing: Feature?
    let favorites: [DockItem]
    let open: (DockItem) -> Void
    let addFavorite: (DockItem) -> Void
    /// Marks a feature item's frame for the replay's coins and the zoom.
    let mark: (Feature, CGRect) -> Void
    @Environment(\.skin) private var skin
    @Environment(\.lobbyNamespace) private var namespace
    @State private var position = ScrollPosition(idType: DockItem.self)
    @State private var offset: CGFloat = 0
    @State private var contentWidth: CGFloat = 0
    @State private var viewWidth: CGFloat = 0
    @State private var taps: [DockItem: Int] = [:]

    static let icon: CGFloat = 56
    static let arrow: CGFloat = 26

    /// The page the bar is on, from how far it has scrolled.
    static func page(offset: CGFloat, pageWidth: CGFloat, pages: Int) -> Int {
        guard pageWidth > 0, pages > 0 else { return 0 }
        return min(pages - 1, max(0, Int((offset / pageWidth).rounded())))
    }

    var body: some View {
        let pages = max(1, Int(ceil(Double(items.count) / Double(DockItem.perPage))))
        GeometryReader { geo in
            let itemWidth = (geo.size.width - 2 * Self.arrow) / (CGFloat(DockItem.perPage) + 0.35)
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 0) {
                    ForEach(Array(items.enumerated()), id: \.element) { index, item in
                        cell(item, index: index).frame(width: itemWidth).id(item)
                    }
                }
                .scrollTargetLayout()
                .padding(.horizontal, Self.arrow)
            }
            .scrollTargetBehavior(.viewAligned)
            .scrollPosition($position)
            .onScrollGeometryChange(for: [CGFloat].self, of: { [$0.contentOffset.x, $0.contentSize.width, $0.containerSize.width] }) { _, v in
                offset = v[0]; contentWidth = v[1]; viewWidth = v[2]
            }
            .overlay(alignment: .leading) { arrowButton(left: true, itemWidth: itemWidth).opacity(offset > 4 ? 1 : 0) }
            .overlay(alignment: .trailing) { arrowButton(left: false, itemWidth: itemWidth).opacity(offset < contentWidth - viewWidth - 4 ? 1 : 0) }
        }
        .frame(height: Self.icon + 26)
        .overlay(alignment: .bottom) {
            let current = Self.page(offset: offset, pageWidth: max(1, (viewWidth - 2 * Self.arrow) / (CGFloat(DockItem.perPage) + 0.35)) * CGFloat(DockItem.perPage), pages: pages)
            HStack(spacing: 5) {
                ForEach(0..<pages, id: \.self) { i in
                    Capsule().fill(skin.color(\.accent).opacity(i == current ? 1 : 0.3))
                        .frame(width: i == current ? 14 : 5, height: 5)
                }
            }
            .offset(y: 10)
            .accessibilityHidden(true)
        }
    }

    private func arrowButton(left: Bool, itemWidth: CGFloat) -> some View {
        Button {
            let step = DockItem.perPage
            // The first item now in view, a page on or back.
            let first = Int((offset / max(1, itemWidth)).rounded())
            let target = left ? max(0, first - step) : min(items.count - 1, first + step)
            withAnimation(SkinMotion.of(skin).spring) { position.scrollTo(id: items[target], anchor: .leading) }
        } label: {
            Image(systemName: left ? "chevron.left" : "chevron.right")
                .font(.system(size: 15, weight: .heavy))
                .foregroundStyle(skin.color(\.accent))
                .frame(width: Self.arrow, height: Self.icon + 20)
                .background(LinearGradient(colors: [skin.color(\.page), skin.color(\.page).opacity(0)],
                                           startPoint: left ? .leading : .trailing, endPoint: left ? .trailing : .leading))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(left ? "上一頁" : "下一頁")
        .accessibilityIdentifier(left ? "dock-prev" : "dock-next")
    }

    @ViewBuilder private func cell(_ item: DockItem, index: Int) -> some View {
        let badge = badges[item] ?? 0
        Button {
            taps[item, default: 0] += 1
            ConfirmFeedback.confirm(skin)
            open(item)
        } label: {
            VStack(spacing: 4) {
                DockIcon(item: item).frame(width: Self.icon, height: Self.icon)
                    .overlay(alignment: .topTrailing) {
                        if let text = LobbyShortcut.badgeText(badge) { LobbyBadge(text).offset(x: 2, y: -2) }
                    }
                    .overlay { RingBurst(trigger: taps[item] ?? 0, color: skin.color(\.accent)).frame(width: 110, height: 110) }
                Text(item.title).skinFont(.title(12)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.75)
            }
            .contentShape(Rectangle())
            // The opening: the first page pops in one after another.
            .scaleEffect(opened || index >= DockItem.perPage ? 1 : 0.4)
            .opacity(opened || index >= DockItem.perPage ? 1 : 0)
            .animation(LobbyOpening.animation(skin, delay: Double(index) * 0.06), value: opened)
        }
        .buttonStyle(PressableStyle())
        .scaleEffect(item.feature != nil && bouncing == item.feature ? 1.12 : 1)
        .animation(SkinMotion.of(skin).spring, value: bouncing)
        .modifier(DockZoomSource(feature: item.feature, namespace: namespace))
        .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .named(LobbyView.space)) }) { rect in
            if let feature = item.feature { mark(feature, rect) }
        }
        .draggable(item.rawValue) {
            DockIcon(item: item).frame(width: Self.icon, height: Self.icon)
        }
        .contextMenu {
            if favorites.contains(item) {
                Button {} label: { Label("已在我的常用", systemImage: "checkmark") }.disabled(true)
            } else if favorites.count < DockItem.maxFavorites {
                Button { addFavorite(item) } label: { Label("加到我的常用", systemImage: "plus") }
            }
        }
        .accessibilityLabel(DockItem.spoken(item, count: badge))
        .accessibilityAction(named: "加到我的常用") { addFavorite(item) }
        // 對戰 keeps the name the UI tests know it by (the 每日 card's old 對戰 button was lobby-battle).
        .accessibilityIdentifier(item == .battle ? "dock-battle" : "lobby-\(item.rawValue)")
    }
}

/// Marks a feature item as the source the feature's screen zooms out of (none for the others).
private struct DockZoomSource: ViewModifier {
    let feature: Feature?
    let namespace: Namespace.ID?
    @ViewBuilder func body(content: Content) -> some View {
        if let feature, let namespace { content.matchedTransitionSource(id: feature, in: namespace) } else { content }
    }
}

/// 「我的常用」 under the stage (使用者 2026-12-13): the items a person dragged up from the bar, floating gently over a soft
/// shadow (使用者: icons pulled up to 常用 should look as if they hover). 「編輯」 makes them wiggle with a − to take one off, and
/// any of them can be dragged to a new place; an item dropped from the bar lands where it is let go.
struct FavoritesCard: View {
    let items: [DockItem]
    let badges: [DockItem: Int]
    /// The icons float while the lobby is idle and in front.
    let floating: Bool
    let open: (DockItem) -> Void
    let update: ([DockItem]) -> Void
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @State private var editing = false
    @State private var targeted = false

    static let icon: CGFloat = 54
    private let columns = Array(repeating: GridItem(.flexible(), spacing: 4), count: 4)

    var body: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .firstTextBaseline) {
                    Text("我的常用").skinFont(.title(14)).skinForeground(\.ink)
                    Spacer(minLength: 8)
                    Button(editing ? "完成" : "編輯") { withAnimation(SkinMotion.of(skin).spring) { editing.toggle() } }
                        .skinFont(.title(12))
                        .foregroundStyle(skin.color(\.accent))
                        .frame(minHeight: 32)
                        .accessibilityIdentifier("favorites-edit")
                }
                if items.isEmpty && !editing {
                    Text("長按底部的圖示，拉到這裡").skinFont(.body(12)).skinForeground(\.sub)
                        .frame(maxWidth: .infinity, minHeight: Self.icon + 24)
                } else {
                    LazyVGrid(columns: columns, spacing: 12) {
                        ForEach(Array(items.enumerated()), id: \.element) { index, item in slot(item, index: index) }
                        if editing && items.count < DockItem.maxFavorites { emptySlot }
                    }
                }
                if editing {
                    Text("長按底部的圖示拉上來，最多 \(DockItem.maxFavorites) 個").skinFont(.body(11)).skinForeground(\.sub)
                }
            }
        }
        .overlay {
            RoundedRectangle(cornerRadius: 22).strokeBorder(skin.color(\.accent), style: StrokeStyle(lineWidth: 2, dash: [6, 4]))
                .opacity(targeted ? 1 : 0)
                .allowsHitTesting(false)
        }
        .dropDestination(for: String.self) { ids, _ in
            drop(ids, before: nil)
        } isTargeted: { targeted = $0 }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("lobby-favorites")
    }

    private func drop(_ ids: [String], before: DockItem?) -> Bool {
        guard let item = ids.first.flatMap(DockItem.init(rawValue:)) else { return false }
        let next = DockItem.inserting(item, before: before, in: items)
        guard next != items else { return false }
        ConfirmFeedback.confirm(skin)
        withAnimation(SkinMotion.of(skin).spring) { update(next) }
        return true
    }

    @ViewBuilder private func slot(_ item: DockItem, index: Int) -> some View {
        let badge = badges[item] ?? 0
        Button {
            if !editing { ConfirmFeedback.confirm(skin); open(item) }
        } label: {
            VStack(spacing: 4) {
                FloatingIcon(floating: floating && !editing && !reduceMotion, phase: Double(index) * 0.37) {
                    DockIcon(item: item).frame(width: Self.icon, height: Self.icon)
                }
                .overlay(alignment: .topTrailing) {
                    if !editing, let text = LobbyShortcut.badgeText(badge) { LobbyBadge(text).offset(x: 2, y: -2) }
                }
                Text(item.title).skinFont(.title(12)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.75)
            }
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
            .modifier(Wiggle(on: editing && !reduceMotion, seed: index))
        }
        .buttonStyle(PressableStyle())
        .overlay(alignment: .topLeading) {
            if editing {
                Button {
                    withAnimation(SkinMotion.of(skin).spring) { update(items.filter { $0 != item }) }
                } label: {
                    Image(systemName: "minus").font(.system(size: 11, weight: .heavy))
                        .foregroundStyle(skin.color(\.page))
                        .frame(width: 22, height: 22)
                        .background(Circle().fill(skin.color(\.sub)))
                        .frame(width: 36, height: 36)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .offset(x: -6, y: -10)
                .accessibilityLabel("從我的常用拿掉\(item.title)")
                .accessibilityIdentifier("favorite-remove-\(item.rawValue)")
            }
        }
        .draggable(item.rawValue) { DockIcon(item: item).frame(width: Self.icon, height: Self.icon) }
        .dropDestination(for: String.self) { ids, _ in drop(ids, before: item) }
        .contextMenu {
            Button(role: .destructive) { update(items.filter { $0 != item }) } label: { Label("從我的常用拿掉", systemImage: "minus.circle") }
        }
        .accessibilityLabel(DockItem.spoken(item, count: badge))
        .accessibilityAction(named: "從我的常用拿掉") { update(items.filter { $0 != item }) }
        .accessibilityIdentifier("favorite-\(item.rawValue)")
    }

    private var emptySlot: some View {
        VStack(spacing: 4) {
            RoundedRectangle(cornerRadius: 14)
                .strokeBorder(skin.color(\.sub).opacity(0.6), style: StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
                .frame(width: Self.icon, height: Self.icon)
                .overlay(Image(systemName: "plus").font(.system(size: 18, weight: .semibold)).foregroundStyle(skin.color(\.sub)))
            Text("放這裡").skinFont(.body(11)).skinForeground(\.sub)
        }
        .frame(maxWidth: .infinity)
        .accessibilityHidden(true)
    }
}

/// An icon hovering over a soft shadow: it rises and sinks a few points on a slow beat, and its shadow on the card
/// shrinks and fades as it rises. Still (resting a little above its shadow) when `floating` is off.
struct FloatingIcon<Content: View>: View {
    let floating: Bool
    /// Offsets the beat, so neighbours do not move together.
    let phase: Double
    @ViewBuilder let content: Content
    @Environment(\.skin) private var skin

    /// How far it rises above its rest, and one rise-and-sink, in seconds.
    static var lift: CGFloat { 4 }
    static var period: Double { 2.6 }

    /// How high it is at `time`: 0 at rest, 1 at the top.
    static func rise(_ time: Double, phase: Double) -> Double {
        (1 - cos(2 * .pi * (time / period + phase))) / 2
    }

    var body: some View {
        let motion = SkinMotion.of(skin)
        TimelineView(.animation(minimumInterval: motion.frameInterval, paused: !floating)) { timeline in
            let up = floating ? Self.rise(motion.clock(timeline.date.timeIntervalSinceReferenceDate), phase: phase) : 0.3
            VStack(spacing: 0) {
                content
                    .shadow(color: .black.opacity(0.35), radius: 4, y: 3)
                    .offset(y: -3 - Self.lift * up)
                Ellipse().fill(Color.black.opacity(0.4 - 0.18 * up))
                    .frame(width: 34 * (1 - 0.22 * up), height: 6)
                    .blur(radius: 2.5)
                    .offset(y: 1)
            }
        }
    }
}

/// The edit wiggle: a small quick turn back and forth, each icon on its own beat.
private struct Wiggle: ViewModifier {
    let on: Bool
    let seed: Int
    func body(content: Content) -> some View {
        TimelineView(.animation(paused: !on)) { timeline in
            let t = timeline.date.timeIntervalSinceReferenceDate
            content.rotationEffect(.degrees(on ? 2.2 * sin(2 * .pi * (t * 3.2 + Double(seed) * 0.29)) : 0))
        }
    }
}
