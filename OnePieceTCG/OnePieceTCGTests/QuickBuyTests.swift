import XCTest
import SwiftData
@testable import OnePieceTCG

/// Mirrors `web/src/lib/quickBuy.test.ts`: both platforms must build the same lists.
final class QuickBuyTests: XCTestCase {
    // SwiftData needs a container for the model types before `Card`s can be created.
    private var container: ModelContainer!

    override func setUp() {
        container = PersistenceController.makeContainer(inMemory: true)
    }

    override func tearDown() {
        container = nil
    }

    private func card(_ id: String, _ name: String, variants: [String] = []) -> Card {
        Card(id: id, name: name, setCode: "OP01", cardNumber: id, rarity: "C", type: "Character", variants: variants)
    }

    // MARK: Printings

    func testPrintingsListStandardThenParallelsThenReprints() {
        XCTAssertEqual(Printings.printings(id: "OP01-025", variants: ["OP01-025_r1", "OP01-025_p2", "OP01-025_p1"]),
                       ["OP01-025", "OP01-025_p1", "OP01-025_p2", "OP01-025_r1"])
        XCTAssertEqual(Printings.printings(id: "X-1", variants: ["X-1_p10", "X-1_p2"]), ["X-1", "X-1_p2", "X-1_p10"])
    }

    func testLabelsAndBaseIDs() {
        XCTAssertEqual(Printings.label("OP01-025"), "Standard")
        XCTAssertEqual(Printings.label("OP01-025_p2"), "Parallel 2")
        XCTAssertEqual(Printings.label("OP01-025_r1"), "Reprint 1")
        XCTAssertEqual(Printings.baseID(of: "OP01-025_p2"), "OP01-025")
        XCTAssertEqual(Printings.baseID(of: "OP01-025"), "OP01-025")
    }

    func testChosenArtOnlyWhenTheCardHasIt() {
        let variants = ["OP01-025_p1", "OP01-025_p2"]
        XCTAssertEqual(Printings.chosen(in: ["OP01-025": "OP01-025_p2"], id: "OP01-025", variants: variants), "OP01-025_p2")
        XCTAssertEqual(Printings.chosen(in: ["OP01-025": "OP01-025_p9"], id: "OP01-025", variants: variants), "OP01-025")
        XCTAssertEqual(Printings.chosen(in: [:], id: "OP01-025", variants: variants), "OP01-025")
    }

    func testPickingStandardArtDropsTheEntry() {
        XCTAssertEqual(Printings.setting([:], cardID: "OP01-025", to: "OP01-025_p1"), ["OP01-025": "OP01-025_p1"])
        XCTAssertEqual(Printings.setting(["OP01-025": "OP01-025_p1"], cardID: "OP01-025", to: "OP01-025"), [:])
    }

    func testPrintingImageURL() {
        let standard = "https://en.onepiece-cardgame.com/images/cardlist/card/OP01-001.png"
        XCTAssertEqual(Printings.imageURL(standard: standard, cardID: "OP01-001", printingID: "OP01-001"), standard)
        XCTAssertEqual(Printings.imageURL(standard: standard, cardID: "OP01-001", printingID: "OP01-001_p1"),
                       "https://en.onepiece-cardgame.com/images/cardlist/card/OP01-001_p1.png")
        XCTAssertNil(Printings.imageURL(standard: nil, cardID: "OP01-001", printingID: "OP01-001_p1"))
    }

    // MARK: Cardmarket

    func testCardmarketVersions() {
        XCTAssertEqual(QuickBuy.cardmarketVersion("OP01-025"), 1)
        XCTAssertEqual(QuickBuy.cardmarketVersion("OP01-025_p1"), 2)
        XCTAssertEqual(QuickBuy.cardmarketVersion("OP01-025_p3"), 4)
        XCTAssertNil(QuickBuy.cardmarketVersion("OP01-025_r1"))
    }

    func testCardmarketLines() {
        func line(_ printing: String, _ quantity: Int) -> BuyLine {
            BuyLine(cardID: "OP01-025", name: "Roronoa Zoro", setCode: "OP01", printingID: printing, quantity: quantity)
        }
        XCTAssertEqual(QuickBuy.cardmarketLine(line("OP01-025_p1", 4)), "4x Roronoa Zoro OP01-025 (V.2)")
        XCTAssertEqual(QuickBuy.cardmarketLine(line("OP01-025", 2)), "2x Roronoa Zoro OP01-025 (V.1)")
        XCTAssertEqual(QuickBuy.cardmarketLine(line("OP01-025_r1", 1)), "1x Roronoa Zoro OP01-025")
    }

    // MARK: TCGplayer

    func testTCGplayerLines() {
        XCTAssertEqual(QuickBuy.tcgplayerLine(BuyLine(cardID: "OP01-025", name: "Roronoa Zoro", setCode: "OP01", printingID: "OP01-025_p2", quantity: 4)),
                       "4 Roronoa Zoro (Parallel) [OP01]")
        XCTAssertEqual(QuickBuy.tcgplayerLine(BuyLine(cardID: "OP01-016", name: "Nami", setCode: "OP01", printingID: "OP01-016", quantity: 2)),
                       "2 Nami [OP01]")
    }

    func testTCGplayerMassEntryURL() throws {
        let lines = [
            BuyLine(cardID: "OP01-001", name: "Roronoa Zoro", setCode: "OP01", printingID: "OP01-001_p1", quantity: 1),
            BuyLine(cardID: "EB01-003", name: "Kid & Killer", setCode: "EB01", printingID: "EB01-003", quantity: 4),
        ]
        let url = try XCTUnwrap(QuickBuy.tcgplayerMassEntryURL(lines))
        let components = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false))
        XCTAssertEqual(components.host, "www.tcgplayer.com")
        XCTAssertEqual(components.path, "/massentry")
        let items = Dictionary(uniqueKeysWithValues: (components.queryItems ?? []).map { ($0.name, $0.value ?? "") })
        XCTAssertEqual(items["productline"], "One Piece Card Game")
        XCTAssertEqual(items["c"], "1 Roronoa Zoro (Parallel) [OP01]||4 Kid & Killer [EB01]")
        XCTAssertFalse(url.absoluteString.contains("+"))
    }

    // MARK: Lines

    func testLinesIncludeLeaderAndChosenArt() {
        let leader = card("OP01-001", "Roronoa Zoro", variants: ["OP01-001_p1"])
        let zoro = card("OP01-025", "Roronoa Zoro", variants: ["OP01-025_p1"])
        let nami = card("OP01-016", "Nami")
        let lines = QuickBuy.lines(
            leader: (card: leader, printingID: "OP01-001"),
            cards: [(card: zoro, count: 4, printingID: "OP01-025_p1"), (card: nami, count: 2, printingID: "OP01-016")]
        )
        XCTAssertEqual(QuickBuy.wantsListText(.cardmarket, lines),
                       "1x Roronoa Zoro OP01-001 (V.1)\n4x Roronoa Zoro OP01-025 (V.2)\n2x Nami OP01-016 (V.1)")
    }

    func testLinesSubtractOwnedCopies() {
        let leader = card("OP01-001", "Roronoa Zoro")
        let zoro = card("OP01-025", "Roronoa Zoro")
        let nami = card("OP01-016", "Nami")
        let lines = QuickBuy.lines(
            leader: (card: leader, printingID: "OP01-001"),
            cards: [(card: zoro, count: 4, printingID: "OP01-025"), (card: nami, count: 2, printingID: "OP01-016")],
            owned: ["OP01-001": 1, "OP01-025": 1, "OP01-016": 5]
        )
        XCTAssertEqual(lines.map(\.cardID), ["OP01-025"])
        XCTAssertEqual(lines.map(\.quantity), [3])
    }
}
