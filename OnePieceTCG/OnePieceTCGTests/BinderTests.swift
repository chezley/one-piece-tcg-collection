import XCTest
@testable import OnePieceTCG

/// Same cases as the website's `web/src/lib/binder.test.ts` and Android's `BinderTest.kt`.
final class BinderTests: XCTestCase {
    private func card(_ id: String, _ set: String, _ variants: [String] = []) -> Binder.CardRef {
        Binder.CardRef(id: id, setCode: set, variants: variants)
    }

    private lazy var a = card("OP01-001", "OP01", ["OP01-001_r1", "OP01-001_p1"])
    private lazy var b = card("OP01-002", "OP01")
    private lazy var c = card("OP01-003", "OP01", ["OP01-003_p1", "OP01-003_p2"])
    private lazy var x = card("OP02-001", "OP02")
    private lazy var cards = [c, x, a, b]

    func testLaysPagesOut3x3And4x3And4x4() {
        XCTAssertEqual(Binder.columns(.nine), 3)
        XCTAssertEqual(Binder.columns(.twelve), 4)
        XCTAssertEqual(Binder.columns(.sixteen), 4)
    }

    func testTakesASetsCardsInCardNumberOrder() {
        XCTAssertEqual(Binder.cards(cards, set: "OP01").map(\.id), ["OP01-001", "OP01-002", "OP01-003"])
        XCTAssertEqual(Binder.cards(cards, set: "OP02").map(\.id), ["OP02-001"])
        XCTAssertEqual(Binder.cards(cards, set: "EB01"), [])
    }

    func testListsOwnedPrintingsInPrintingOrder() {
        let owned = ["OP01-001_r1": 1, "OP01-001_p1": 2, "OP01-001": 0]
        XCTAssertEqual(Binder.ownedPrintings(id: a.id, variants: a.variants, owned: owned), ["OP01-001_p1", "OP01-001_r1"])
    }

    func testFillsAPocketWithThePickedArtElseTheFirstOwnedElseTheStandardArt() {
        let owned = ["OP01-003": 1, "OP01-003_p2": 1]
        func pocket(_ owned: [String: Int], _ art: [String: String]) -> String {
            Binder.pocketPrinting(id: c.id, variants: c.variants, owned: owned, art: art)
        }
        XCTAssertEqual(pocket(owned, [:]), "OP01-003")
        XCTAssertEqual(pocket(owned, ["OP01-003": "OP01-003_p2"]), "OP01-003_p2")
        // A picked art the user no longer owns falls back.
        XCTAssertEqual(pocket(owned, ["OP01-003": "OP01-003_p1"]), "OP01-003")
        XCTAssertEqual(pocket(["OP01-003_p2": 1], [:]), "OP01-003_p2")
        XCTAssertEqual(pocket([:], ["OP01-003": "OP01-003_p1"]), "OP01-003")
    }

    func testMakesOnePocketPerCardEmptyWhenMissing() {
        let owned = ["OP01-001_p1": 2, "OP01-001": 1, "OP01-003_p2": 1]
        let setCards = Binder.cards(cards, set: "OP01")
        XCTAssertEqual(Binder.pockets(setCards, owned: owned, art: ["OP01-001": "OP01-001_p1"], altArts: false, ownedOnly: false), [
            BinderPocket(cardID: "OP01-001", printing: "OP01-001_p1", owned: 3, choices: ["OP01-001", "OP01-001_p1"]),
            BinderPocket(cardID: "OP01-002", printing: "OP01-002", owned: 0, choices: []),
            BinderPocket(cardID: "OP01-003", printing: "OP01-003_p2", owned: 1, choices: ["OP01-003_p2"]),
        ])
        XCTAssertEqual(Binder.pockets(setCards, owned: owned, art: [:], altArts: false, ownedOnly: true).map(\.cardID),
                       ["OP01-001", "OP01-003"])
    }

    func testGivesEveryArtItsOwnPocketWithAltArtsOn() {
        let owned = ["OP01-001_r1": 1, "OP01-003": 2]
        let setCards = Binder.cards(cards, set: "OP01")
        let pockets = Binder.pockets(setCards, owned: owned, art: ["OP01-003": "OP01-003_p1"], altArts: true, ownedOnly: false)
        XCTAssertEqual(pockets.map(\.printing), ["OP01-001", "OP01-001_p1", "OP01-001_r1", "OP01-002",
                                                 "OP01-003", "OP01-003_p1", "OP01-003_p2"])
        XCTAssertEqual(pockets.map(\.owned), [0, 0, 1, 0, 2, 0, 0])
        XCTAssertTrue(pockets.allSatisfy { $0.choices.isEmpty })
        XCTAssertEqual(Binder.pockets(setCards, owned: owned, art: [:], altArts: true, ownedOnly: true).map(\.printing),
                       ["OP01-001_r1", "OP01-003"])
        let progress = Binder.progress(pockets)
        XCTAssertEqual(progress.filled, 2)
        XCTAssertEqual(progress.total, 7)
    }

    func testSplitsPocketsIntoPagesAlwaysAtLeastOne() {
        let items = Array(0..<20)
        XCTAssertEqual(Binder.pages(items, perPage: 9).map(\.count), [9, 9, 2])
        XCTAssertEqual(Binder.pages(items, perPage: 12).map(\.count), [12, 8])
        XCTAssertEqual(Binder.pages(items, perPage: 16).map(\.count), [16, 4])
        XCTAssertEqual(Binder.pages(Array(items.prefix(9)), perPage: 9).map(\.count), [9])
        XCTAssertEqual(Binder.pages([Int](), perPage: 9), [[]])
    }

    func testKeepsThePageInRange() {
        XCTAssertEqual(Binder.clampPage(-1, pageCount: 3), 0)
        XCTAssertEqual(Binder.clampPage(1, pageCount: 3), 1)
        XCTAssertEqual(Binder.clampPage(5, pageCount: 3), 2)
        XCTAssertEqual(Binder.clampPage(2, pageCount: 0), 0)
    }

    func testStoresOnlyRealArtChoices() {
        var art = Binder.withArt([:], cardID: "OP01-001", printing: "OP01-001_p1")
        XCTAssertEqual(art, ["OP01-001": "OP01-001_p1"])
        art = Binder.withArt(art, cardID: "OP01-003", printing: "OP01-003_p2")
        art = Binder.withArt(art, cardID: "OP01-001", printing: "OP01-001")
        XCTAssertEqual(art, ["OP01-003": "OP01-003_p2"])
    }

    func testReadsSavedArtChoicesDroppingTheOnesThatAreNotAnAltArtOfTheirCard() {
        XCTAssertEqual(
            Binder.validArt(["OP01-001": "OP01-001_p1", "OP01-002": "OP01-002", "OP01-003": "OP01-004_p1", "OP01-005": "OP01-005_r2"]),
            ["OP01-001": "OP01-001_p1", "OP01-005": "OP01-005_r2"]
        )
        XCTAssertEqual(Binder.validArt([:]), [:])
    }

    func testOpensOnTheFirstSetWithAnOwnedCard() {
        let sets = ["EB01", "OP01", "OP02"]
        XCTAssertEqual(Binder.defaultSet(setCodes: sets, cards: cards, ownedTotals: ["OP02-001": 1]), "OP02")
        XCTAssertEqual(Binder.defaultSet(setCodes: sets, cards: cards, ownedTotals: ["OP02-001": 1, "OP01-002": 2]), "OP01")
        XCTAssertEqual(Binder.defaultSet(setCodes: sets, cards: cards, ownedTotals: [:]), "EB01")
        XCTAssertEqual(Binder.defaultSet(setCodes: [], cards: cards, ownedTotals: [:]), "")
    }

    func testArtStoreKeepsPicksInUserDefaults() throws {
        let suite = "BinderTests-\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        let saved = BinderArtStore.defaults
        BinderArtStore.defaults = defaults
        defer {
            BinderArtStore.defaults = saved
            defaults.removePersistentDomain(forName: suite)
        }
        XCTAssertEqual(BinderArtStore.art, [:])
        BinderArtStore.set("OP01-001_p1", for: "OP01-001")
        XCTAssertEqual(BinderArtStore.art, ["OP01-001": "OP01-001_p1"])
        BinderArtStore.set("OP01-001", for: "OP01-001")
        XCTAssertEqual(BinderArtStore.art, [:])
        XCTAssertNil(defaults.object(forKey: BinderArtStore.key))
    }
}
