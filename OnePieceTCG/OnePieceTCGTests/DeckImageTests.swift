import XCTest
@testable import OnePieceTCG

/// Mirrors `web/src/lib/deckImage.test.ts` and Android's `DeckImageTest.kt`:
/// every platform must lay the picture out the same way.
final class DeckImageTests: XCTestCase {
    private typealias Rect = DeckImage.Rect

    private func line(_ id: String, _ category: String, _ cost: Int?, _ count: Int, variants: [String] = []) -> DeckImage.Line {
        DeckImage.Line(id: id, category: category, cost: cost, variants: variants, count: count)
    }

    // MARK: Tiles

    func testSortsByCategoryCostNumberWithOneTilePerArt() {
        let lines = [
            line("OP01-026", "Event", 2, 2),
            line("OP01-025", "Character", 3, 4, variants: ["OP01-025_r1", "OP01-025_p2", "OP01-025_p1"]),
            line("OP02-001", "Character", nil, 1),
            line("OP01-016", "Character", 1, 4),
            line("OP01-030", "Stage", 1, 1),
            line("OP01-013", "Character", 1, 2),
            line("OP01-099", "Character", 1, 0),
        ]
        XCTAssertEqual(DeckImage.tiles(art: ["OP01-025": "OP01-025_p1"], artCopies: ["OP01-025": 1], lines: lines), [
            DeckImage.Tile(cardID: "OP01-013", printing: "OP01-013", copies: 2),
            DeckImage.Tile(cardID: "OP01-016", printing: "OP01-016", copies: 4),
            DeckImage.Tile(cardID: "OP01-025", printing: "OP01-025", copies: 1),
            DeckImage.Tile(cardID: "OP01-025", printing: "OP01-025_p1", copies: 3),
            DeckImage.Tile(cardID: "OP02-001", printing: "OP02-001", copies: 1),
            DeckImage.Tile(cardID: "OP01-026", printing: "OP01-026", copies: 2),
            DeckImage.Tile(cardID: "OP01-030", printing: "OP01-030", copies: 1),
        ])
    }

    func testUsesStandardArtWhenNoArtPicked() {
        XCTAssertEqual(DeckImage.tiles(art: [:], artCopies: [:], lines: [line("OP01-025", "Character", 3, 4, variants: ["OP01-025_p1"])]),
                       [DeckImage.Tile(cardID: "OP01-025", printing: "OP01-025", copies: 4)])
    }

    func testEmptyDeckHasNoTiles() {
        XCTAssertEqual(DeckImage.tiles(art: [:], artCopies: [:], lines: []), [])
    }

    func testGridViewOrderIsOneEntryPerCardKeepingTheCounts() {
        let lines = [
            line("OP01-026", "Event", 2, 2),
            line("OP01-025", "Character", 3, 4, variants: ["OP01-025_r1", "OP01-025_p2", "OP01-025_p1"]),
            line("OP02-001", "Character", nil, 1),
            line("OP01-016", "Character", 1, 4),
            line("OP01-030", "Stage", 1, 1),
            line("OP01-013", "Character", 1, 2),
            line("OP01-099", "Character", 1, 0),
        ]
        let order = DeckImage.gridOrder(lines)
        XCTAssertEqual(order.map(\.id), ["OP01-013", "OP01-016", "OP01-025", "OP02-001", "OP01-026", "OP01-030"])
        XCTAssertEqual(order.map(\.count), [2, 4, 4, 1, 2, 1])
    }

    // MARK: Grid maths

    func testCardsAreFiveWideBySevenTall() {
        XCTAssertEqual(DeckImage.cardHeight(160), 224)
        XCTAssertEqual(DeckImage.cardHeight(229), 320)
        XCTAssertEqual(DeckImage.cardWidth(696), 497)
        XCTAssertEqual(DeckImage.cardWidth(640), 457)
    }

    private func fit(_ count: Int, _ w: Int, _ h: Int, _ max: Int) -> [Int] {
        let f = DeckImage.fitGrid(count: count, width: w, height: h, maxWidth: max)
        return [f.columns, f.rows, f.tileWidth]
    }

    func testPicksTheGridWithTheLargestTiles() {
        XCTAssertEqual(fit(15, 991, 696, 240), [5, 3, 160])
        XCTAssertEqual(fit(4, 1000, 1000, 1000), [2, 2, 352])
        XCTAssertEqual(fit(1, 984, 988, 300), [1, 1, 300])
    }

    func testPrefersMoreColumnsOnATieSoRowsFillFirst() {
        XCTAssertEqual(fit(3, 1000, 1000, 100), [3, 1, 100])
    }

    func testNoGridWithoutTiles() {
        XCTAssertEqual(fit(0, 1000, 1000, 100), [0, 0, 0])
    }

    // MARK: Frame

    func testLandscapeLayout() {
        let f = DeckImage.frame(.landscape, tileCount: 15)
        XCTAssertEqual([f.width, f.height], [1600, 900])
        XCTAssertEqual(f.leader, Rect(x: 40, y: 40, w: 497, h: 696))
        XCTAssertEqual(f.leaderRadius, 24)
        XCTAssertEqual(f.tiles.count, 15)
        XCTAssertEqual(f.tiles[0].rect, Rect(x: 569, y: 40, w: 160, h: 224))
        XCTAssertEqual(f.tiles[0].badge, DeckImage.Badge(cx: 695, cy: 230, r: 26, fontSize: 23))
        XCTAssertEqual(f.tiles[14].rect, Rect(x: 1257, y: 512, w: 160, h: 224))
        XCTAssertEqual(f.tileRadius, 8)
        XCTAssertEqual(f.footer, Rect(x: 40, y: 760, w: 1520, h: 100))
        XCTAssertEqual(f.stripe, Rect(x: 40, y: 745, w: 1520, h: 6))
        XCTAssertEqual(f.title, DeckImage.TextSpot(x: 40, baseline: 802, fontSize: 40, maxWidth: 1520))
        XCTAssertEqual(f.subtitle, DeckImage.TextSpot(x: 40, baseline: 844, fontSize: 24, maxWidth: 744))
        XCTAssertEqual(f.credit, DeckImage.TextSpot(x: 1560, baseline: 844, fontSize: 24, maxWidth: 744, alignRight: true))
    }

    func testPortraitLayout() {
        let f = DeckImage.frame(.portrait, tileCount: 12)
        XCTAssertEqual([f.width, f.height], [1080, 1920])
        XCTAssertEqual(f.leader, Rect(x: 311, y: 48, w: 457, h: 640))
        XCTAssertEqual(f.tiles[0].rect, Rect(x: 48, y: 720, w: 229, h: 320))
        XCTAssertEqual(f.tiles[0].badge, DeckImage.Badge(cx: 227, cy: 990, r: 38, fontSize: 34))
        XCTAssertEqual(f.tiles[11].rect, Rect(x: 771, y: 1384, w: 229, h: 320))
        XCTAssertEqual(f.tileRadius, 11)
        XCTAssertEqual(f.footer, Rect(x: 48, y: 1732, w: 984, h: 140))
        XCTAssertEqual(f.title, DeckImage.TextSpot(x: 48, baseline: 1784, fontSize: 52, maxWidth: 984))
        XCTAssertEqual(f.subtitle, DeckImage.TextSpot(x: 48, baseline: 1826, fontSize: 30, maxWidth: 984))
        XCTAssertEqual(f.credit, DeckImage.TextSpot(x: 48, baseline: 1864, fontSize: 26, maxWidth: 984))
    }

    func testKeepsAFewCardsSmallerThanTheLeader() {
        XCTAssertEqual(DeckImage.frame(.portrait, tileCount: 1).tiles[0].rect, Rect(x: 48, y: 720, w: 300, h: 420))
        XCTAssertEqual(DeckImage.frame(.landscape, tileCount: 1).tiles[0].rect.w, 240)
    }

    func testPutsAFewCardsSideBySideFromTheTopLeft() {
        let f = DeckImage.frame(.landscape, tileCount: 2)
        XCTAssertEqual(f.tiles.map(\.rect), [Rect(x: 569, y: 40, w: 240, h: 336), Rect(x: 821, y: 40, w: 240, h: 336)])
    }

    func testFitsAFullDeckOfSingles() {
        let f = DeckImage.frame(.landscape, tileCount: 50)
        XCTAssertEqual(f.tiles[0].rect, Rect(x: 569, y: 40, w: 88, h: 123))
        XCTAssertEqual(f.tiles[0].badge, DeckImage.Badge(cx: 639, cy: 145, r: 14, fontSize: 12))
        XCTAssertEqual(f.tiles[49].rect, Rect(x: 1469, y: 580, w: 88, h: 123))
    }

    func testEmptyDeckHasNoTilesInTheFrame() {
        XCTAssertTrue(DeckImage.frame(.landscape, tileCount: 0).tiles.isEmpty)
    }

    // MARK: Stripe

    func testStripeSplitsEvenlyWithTheRemainderLast() {
        XCTAssertEqual(DeckImage.stripeSegments(Rect(x: 40, y: 745, w: 1520, h: 6), count: 3), [
            Rect(x: 40, y: 745, w: 506, h: 6),
            Rect(x: 546, y: 745, w: 506, h: 6),
            Rect(x: 1052, y: 745, w: 508, h: 6),
        ])
        XCTAssertEqual(DeckImage.stripeSegments(Rect(x: 0, y: 0, w: 10, h: 2), count: 1), [Rect(x: 0, y: 0, w: 10, h: 2)])
        XCTAssertEqual(DeckImage.stripeSegments(Rect(x: 0, y: 0, w: 10, h: 2), count: 0), [])
    }

    // MARK: Text

    func testBadge() {
        XCTAssertEqual(DeckImage.badgeText(4), "×4")
    }

    func testFooter() {
        let full = DeckImage.caption(deckName: " Red Zoro ", leaderName: "Roronoa Zoro", leaderColors: ["Red"], mainDeckCount: 50)
        XCTAssertEqual(full.title, "Red Zoro")
        XCTAssertEqual(full.subtitle, "Red · Roronoa Zoro · 50 cards")
        XCTAssertEqual(full.credit, "Made with LogPoseDeck · optcg.chezley-1997.workers.dev")
        XCTAssertEqual(DeckImage.caption(deckName: "", leaderName: "Uta", leaderColors: ["Red", "Purple"], mainDeckCount: 32).subtitle,
                       "Red/Purple · Uta · 32/50 cards")
        let none = DeckImage.caption(deckName: "", leaderName: nil, leaderColors: [], mainDeckCount: 0)
        XCTAssertEqual(none.title, "Untitled deck")
        XCTAssertEqual(none.subtitle, "No Leader · 0/50 cards")
    }

    func testFileName() {
        XCTAssertEqual(DeckImage.fileName(deckName: "Red Zoro", layout: .landscape), "red-zoro-landscape.png")
        XCTAssertEqual(DeckImage.fileName(deckName: "  Él Niño!! (v2) ", layout: .portrait), "el-nino-v2-portrait.png")
        XCTAssertEqual(DeckImage.fileName(deckName: "!!!", layout: .landscape), "deck-landscape.png")
        XCTAssertEqual(DeckImage.fileName(deckName: String(repeating: "a", count: 59) + " bcd", layout: .portrait),
                       String(repeating: "a", count: 59) + "-portrait.png")
    }
}
