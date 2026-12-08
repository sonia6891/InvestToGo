import XCTest
import SwiftUI
import UIKit
@testable import ETFToGo

/// Every skin must draw every kit component: a missing `switch` case, font or image shows up as a failed render.
@MainActor final class SkinKitTests: XCTestCase {
    private func render<V: View>(_ view: V, _ skin: Skin, width: CGFloat? = nil, height: CGFloat? = nil) -> UIImage? {
        let renderer = ImageRenderer(content: view.frame(width: width, height: height).environment(\.skin, skin))
        renderer.scale = 1
        return renderer.uiImage
    }

    private func assertDrawn<V: View>(_ name: String, _ view: V, _ skin: Skin, width: CGFloat? = nil, height: CGFloat? = nil,
                                      file: StaticString = #filePath, line: UInt = #line) {
        let image = render(view, skin, width: width, height: height)
        XCTAssertNotNil(image, "\(skin.id) \(name) did not render", file: file, line: line)
        if let image {
            XCTAssertGreaterThan(image.size.width, 0, "\(skin.id) \(name) has no width", file: file, line: line)
            XCTAssertGreaterThan(image.size.height, 0, "\(skin.id) \(name) has no height", file: file, line: line)
        }
    }

    func testEveryStyleKindHasARendering() {
        XCTAssertEqual(Skins.all.count, 5)
        for skin in Skins.all {
            // A missing font or image would still "render" (as a fallback), so check the resources themselves.
            for name in [skin.fonts.big, skin.fonts.title, skin.fonts.body, skin.fonts.mono] {
                XCTAssertNotNil(UIFont(name: name, size: 17), "\(skin.id) font \(name) is not registered")
            }
            for name in SkinArtName.allCases {
                XCTAssertNotNil(UIImage(named: skin.art.image(name)), "\(skin.id) has no \(name.rawValue) art")
            }
            assertDrawn("tag", SkinTag("連續定期定額"), skin)
            assertDrawn("primary button", SkinButton("加入怪獸") {}, skin)
            assertDrawn("secondary button", SkinButton("＋ 加一檔", primary: false) {}, skin)
            assertDrawn("chip on", SkinChip("全部", selected: true) {}, skin)
            assertDrawn("chip off", SkinChip("市值型", selected: false) {}, skin)
            assertDrawn("search field", SkinSearchField(text: .constant(""), prompt: "輸入代號或名稱"), skin, width: 340)
            assertDrawn("check done", SkinCheck(done: true), skin)
            assertDrawn("check undone", SkinCheck(done: false), skin)
            assertDrawn("stage", SkinStage(size: 220) { SkinImage(.find).frame(width: 150, height: 150) }, skin)
            for page in [DecorPage.lobby, .splash, .other] {
                assertDrawn("decor \(page)", SkinDecor(page: page), skin, width: 390, height: 844)
            }
            for name in SkinArtName.allCases {
                assertDrawn("image \(name.rawValue)", SkinImage(name), skin, width: 80, height: 80)
            }
            assertDrawn("card", SkinCard { Text("本月任務 2/3").skinFont(.mono(11)) }, skin, width: 340)
            for font in [SkinFont.big(42), .title(20), .body(15), .mono(11)] {
                assertDrawn("font \(font)", Text("12 個月").skinFont(font), skin)
            }
        }
    }

    func testButtonsMeetMinimumHitSize() {
        for skin in Skins.all {
            for primary in [true, false] {
                let height = render(SkinButton("收下", primary: primary) {}, skin)?.size.height ?? 0
                XCTAssertGreaterThanOrEqual(height, 44, "\(skin.id) \(primary ? "primary" : "secondary") button is \(height)pt tall")
            }
            for selected in [true, false] {
                let size = render(SkinChip("債券", selected: selected) {}, skin)?.size ?? .zero
                XCTAssertGreaterThanOrEqual(size.height, 44, "\(skin.id) chip is \(size.height)pt tall")
                XCTAssertGreaterThanOrEqual(size.width, 44, "\(skin.id) chip is \(size.width)pt wide")
            }
            let field = render(SkinSearchField(text: .constant(""), prompt: "搜尋"), skin, width: 300)?.size.height ?? 0
            XCTAssertGreaterThanOrEqual(field, 44, "\(skin.id) search field is \(field)pt tall")
        }
    }

    /// The form controls and the older screens' pieces (now drawn through the kit) render in every skin.
    func testControlsDrawInEverySkin() {
        for skin in Skins.all {
            assertDrawn("legacy card", Card { Text("試算結果"); Text("Card 現在穿皮膚") }, skin, width: 340)
            assertDrawn("legacy card padded", Card(padding: 12) { Text("試算結果") }, skin, width: 340)
            assertDrawn("primary label", PrimaryButtonLabel(title: "開始試算", icon: "function"), skin, width: 340)
            assertDrawn("primary label default icon", PrimaryButtonLabel(title: "記錄這檔配息"), skin, width: 340)
            assertDrawn("section heading", SectionHeading(title: "持股組成", subtitle: "依你的配息紀錄"), skin, width: 340)
            for (pill, filled) in [(true, true), (true, false), (false, false)] {
                assertDrawn("segment bar \(pill) \(filled)",
                            SegmentBar(items: ["全部 (3)", "已入帳 (2)", "預估 (1)"], selection: .constant(1), pill: pill, filled: filled),
                            skin, width: 340)
            }
            assertDrawn("segment bar icons", SegmentBar(items: ["買進", "賣出"], selection: .constant(0), pill: true, icons: ["plus", "minus"]), skin, width: 340)
            for look in [SkinSegmentedLook.filled, .plain, .tabs] {
                assertDrawn("segmented \(look)", SkinSegmented(["買進", "賣出"], selection: .constant(0), look: look), skin, width: 340)
            }
            assertDrawn("segmented raw values", SkinSegmented([ChartRange.week, .month, .year], selection: .constant(ChartRange.month)), skin, width: 340)
            assertDrawn("segmented titled", SkinSegmented(["a", "b"], selection: .constant("b"), title: { (value: String) -> String in value == "a" ? "甲" : "乙" }), skin, width: 340)
            assertDrawn("field", SkinField("金額", text: .constant("3000"), unit: "元", keyboard: .numberPad), skin, width: 340)
            assertDrawn("empty field", SkinField("輸入代號", text: .constant("")), skin, width: 340)
            for on in [true, false] {
                assertDrawn("toggle \(on)", Toggle("音效", isOn: .constant(on)).toggleStyle(.skin), skin, width: 340)
                assertDrawn("switch \(on)", Toggle("音效", isOn: .constant(on)).toggleStyle(SkinToggleStyle(showsLabel: false)), skin)
            }
            for value in [0, 0.04, 0.5, 0.97, 1] {
                assertDrawn("bar \(value)", SkinBar(value: value), skin, width: 300)
            }
            assertDrawn("thin tinted bar", SkinBar(value: 0.6, tint: skin.color(\.sub), height: 6, label: "體力"), skin, width: 300)
            assertDrawn("section", SkinSection("提醒", subtitle: "每月", footer: "數字鍵盤上方有「完成」。") {
                SkinFormRow("每月投入", subtitle: "定期定額") { Text("3,000 元") }
                SkinDivider()
                SkinDateRow("交易日期", selection: .constant(Date(timeIntervalSince1970: 1_780_000_000)), latest: Date())
                SkinDivider(seed: 2)
                SkinDateRow("提醒時間", selection: .constant(Date()), time: true)
            }, skin, width: 360)
            assertDrawn("heading mark", SkinHeadingMark(), skin)
            for name in ["div-coins", "misc-bulb", "cat-risk"] {
                assertDrawn("artwork \(name)", Artwork(name: name, size: 40), skin)
            }
        }
    }

    func testControlsMeetMinimumHitSize() {
        for skin in Skins.all {
            for look in [SkinSegmentedLook.filled, .plain, .tabs] {
                let height = render(SkinSegmented(["買進", "賣出"], selection: .constant(0), look: look), skin, width: 300)?.size.height ?? 0
                XCTAssertGreaterThanOrEqual(height, 44, "\(skin.id) \(look) segments are \(height)pt tall")
            }
            let field = render(SkinField("金額", text: .constant(""), unit: "元"), skin, width: 300)?.size.height ?? 0
            XCTAssertGreaterThanOrEqual(field, 44, "\(skin.id) field is \(field)pt tall")
            let toggle = render(Toggle("音效", isOn: .constant(true)).toggleStyle(.skin), skin, width: 300)?.size.height ?? 0
            XCTAssertGreaterThanOrEqual(toggle, 44, "\(skin.id) switch row is \(toggle)pt tall")
            let row = render(SkinFormRow("交易日期") { Text("2026/12/06") }, skin, width: 300)?.size.height ?? 0
            XCTAssertGreaterThanOrEqual(row, 44, "\(skin.id) form row is \(row)pt tall")
            let button = render(PrimaryButtonLabel(title: "開始試算"), skin, width: 300)?.size.height ?? 0
            XCTAssertGreaterThanOrEqual(button, 44, "\(skin.id) primary label is \(button)pt tall")
        }
    }

    /// Segments share the row equally whatever their labels, so each label sits in the middle of its segment
    /// (使用者 2026-12-07: 圖鑑's long 「為什麼長這樣」 hugged the left of its pill).
    func testSegmentsShareTheRowEqually() {
        let column = SegmentLayout.columnWidth(300, count: 3, spacing: 4)
        XCTAssertEqual(column, 292.0 / 3, accuracy: 0.0001)
        let centers = (0..<3).map { SegmentLayout.columnCenter($0, column: column, spacing: 4) }
        XCTAssertEqual(centers[0], column / 2, accuracy: 0.0001)
        XCTAssertEqual(centers[1], 150, accuracy: 0.0001, "The middle segment is centred on the row")
        XCTAssertEqual(centers[0] + centers[2], 300, accuracy: 0.0001, "The outer segments mirror each other")
        XCTAssertEqual(centers[2] + column / 2, 300, accuracy: 0.0001, "The last segment ends at the row's edge")
        XCTAssertEqual(SegmentLayout.columnWidth(340, count: 2, spacing: 0), 170)
        XCTAssertEqual(SegmentLayout.columnWidth(300, count: 0, spacing: 4), 0)
        XCTAssertEqual(SegmentLayout.columnWidth(4, count: 3, spacing: 4), 0, "Never a negative width")
        // One shrinking line up to the largest standard size; wrapped lines, not a cut-off label, past it.
        XCTAssertEqual(SegmentLayout.lines(.large), 1)
        XCTAssertEqual(SegmentLayout.lines(.xxxLarge), 1)
        XCTAssertEqual(SegmentLayout.lines(.accessibility1), 3)
        XCTAssertEqual(SegmentLayout.lines(.accessibility5), 3)
    }

    /// At the accessibility sizes a label shrinks before it wraps: it stays on one line whenever its shrunk width fits.
    /// The case from review: at accessibility1 the title font is about 20.2pt and a black-gold tab on a 288pt page
    /// leaves about 78.7pt, so 「對戰數值」 (4 em, about 80.6pt) stays one shrunk line instead of 「對戰數」／「值」, while
    /// 「為什麼長這樣」 (6 em, about 121pt) is too wide even shrunk and wraps.
    func testSegmentLabelsShrinkBeforeTheyWrap() {
        let room: CGFloat = 78.7
        XCTAssertLessThanOrEqual(SegmentLayout.shrunkWidth(4 * 20.15), room, "對戰數值 stays on one line")
        XCTAssertGreaterThan(SegmentLayout.shrunkWidth(6 * 20.15), room, "為什麼長這樣 wraps")
        // A little more than the smallest scale, so a label that only just fits shrunk wraps instead of being cut.
        XCTAssertGreaterThan(SegmentLayout.shrunkWidth(100), 100 * SegmentLayout.minimumScale)
        XCTAssertLessThan(SegmentLayout.shrunkWidth(100), 100)
        XCTAssertEqual(SegmentLayout.shrunkWidth(0), 0)
    }

    /// A long label at the largest text size wraps inside its segment: every look still draws and stays tappable.
    func testSegmentsDrawAtTheLargestTextSize() {
        for skin in Skins.all {
            for look in [SkinSegmentedLook.filled, .plain, .tabs] {
                for size in [DynamicTypeSize.large, .accessibility5] {
                    let view = SkinSegmented(["為什麼長這樣", "特技", "對戰數值"], selection: .constant(0), look: look)
                        .environment(\.dynamicTypeSize, size)
                    let height = render(view, skin, width: 320)?.size.height ?? 0
                    XCTAssertGreaterThanOrEqual(height, 44, "\(skin.id) \(look) at \(size) is \(height)pt tall")
                }
            }
        }
    }

    /// The bar draws the value it is given, clamped; pixel blocks never show empty for a sliver or full for almost full.
    func testBarFractionAndBlocks() {
        XCTAssertEqual(SkinBar.fraction(0.4), 0.4)
        XCTAssertEqual(SkinBar.fraction(-2), 0)
        XCTAssertEqual(SkinBar.fraction(7), 1)
        XCTAssertEqual(SkinBar.fraction(.nan), 0)
        XCTAssertEqual(SkinBar.fraction(.infinity), 0)
        XCTAssertEqual(SkinBar.blocks(0, of: 10), 0)
        XCTAssertEqual(SkinBar.blocks(0.01, of: 10), 1, "a sliver still lights one block")
        XCTAssertEqual(SkinBar.blocks(0.5, of: 10), 5)
        XCTAssertEqual(SkinBar.blocks(0.97, of: 10), 9, "almost full is never drawn full")
        XCTAssertEqual(SkinBar.blocks(1, of: 10), 10)
        XCTAssertEqual(SkinBar.blocks(.nan, of: 10), 0)
        XCTAssertEqual(SkinBar.blocks(0.5, of: 0), 0)
    }

    /// The date chip reads the date as the picker does, in the given time zone.
    func testDateRowText() {
        let taipei = TimeZone(identifier: "Asia/Taipei")!
        // 2026-12-06 01:30 in Taipei is still 12-05 in UTC.
        let date = Date(timeIntervalSince1970: 1_796_491_800)
        XCTAssertEqual(SkinDateRow.text(date, time: false, timeZone: taipei), "2026/12/06")
        XCTAssertEqual(SkinDateRow.text(date, time: true, timeZone: taipei), "01:30")
        XCTAssertEqual(SkinDateRow.text(date, time: false, timeZone: TimeZone(identifier: "UTC")!), "2026/12/05")
    }

    /// Every pre-skin picture name (the removed Art set) is drawn as a skin picture; other names keep their own image.
    func testLegacyArtworkMapsToSkinRoles() {
        let legacy = ["cat-income", "cat-risk", "cat-saving", "div-calendar", "div-coins", "div-confirm", "div-paid", "div-pending",
                      "misc-bulb", "tool-alerts", "tool-backup", "tool-broker", "tool-compare", "tool-compound", "tool-dca",
                      "tool-exposure", "tool-goal"]
        for name in legacy {
            XCTAssertNotNil(Artwork.skinRole(name), "\(name) has no skin role")
        }
        XCTAssertNil(Artwork.skinRole("Mascot"))
        XCTAssertNil(Artwork.skinRole(""))
        // Nothing reads as "better": no strategy picture becomes the crown.
        for name in ["cat-income", "cat-risk", "cat-saving"] {
            XCTAssertNotEqual(Artwork.skinRole(name), .crown)
        }
        // The lobby's row keeps five different pictures: 徽章, 鈴鐺, the bulb, the calendar, 皇冠.
        let lobby: [SkinArtName?] = [.badge, .reminder, Artwork.skinRole("misc-bulb"), Artwork.skinRole("div-calendar"), .crown]
        XCTAssertEqual(Set(lobby.compactMap { $0 }).count, 5)
    }

    /// The hand-drawn outlines use a fixed seed: the same component looks the same on every draw.
    func testSketchOutlinesAreStable() {
        let rect = CGRect(x: 0, y: 0, width: 160, height: 48)
        XCTAssertEqual(SketchBoxShape(seed: 3).path(in: rect).description, SketchBoxShape(seed: 3).path(in: rect).description)
        XCTAssertNotEqual(SketchBoxShape(seed: 3).path(in: rect).description, SketchBoxShape(seed: 4).path(in: rect).description)
        XCTAssertEqual(SketchCircleShape(seed: 9).path(in: rect).description, SketchCircleShape(seed: 9).path(in: rect).description)
        XCTAssertEqual(SketchLineShape(seed: 9).path(in: rect).description, SketchLineShape(seed: 9).path(in: rect).description)
        XCTAssertNotEqual(SketchLineShape(seed: 9).path(in: rect).description, SketchLineShape(seed: 10).path(in: rect).description)
        XCTAssertEqual(SkinSeed.of("加入怪獸"), SkinSeed.of("加入怪獸"))
    }

    func testHexagonCutIsAFractionOfTheHeight() {
        let path = HexagonShape().path(in: CGRect(x: 0, y: 0, width: 200, height: 50))
        // The top edge starts 0.28 × height in from the left.
        XCTAssertTrue(path.contains(CGPoint(x: 15, y: 2)))
        XCTAssertFalse(path.contains(CGPoint(x: 12, y: 2)))
        XCTAssertTrue(path.contains(CGPoint(x: 1, y: 25)))
    }
}
