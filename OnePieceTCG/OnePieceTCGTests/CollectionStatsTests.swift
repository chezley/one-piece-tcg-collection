import XCTest
import SwiftData
@testable import OnePieceTCG

/// Mirrors `web/src/lib/stats.test.ts`.
final class CollectionStatsTests: XCTestCase {
    private var container: ModelContainer!

    override func setUp() {
        // SwiftData needs a container for the model types before `Card`s can be created.
        container = PersistenceController.makeContainer(inMemory: true)
    }

    override func tearDown() {
        container = nil
    }

    private func card(_ id: String, _ set: String, _ rarity: String, _ type: String, _ colors: [String]) -> Card {
        Card(id: id, name: id, setCode: set, cardNumber: id, rarity: rarity, type: type, colors: colors)
    }

    func testCountsCollectedCardsPerGroup() {
        let cards = [
            card("OP01-001", "OP01", "L", "Leader", ["Red", "Green"]),
            card("OP01-016", "OP01", "R", "Character", ["Red"]),
            card("OP01-120", "OP01", "SEC", "Character", ["Red"]),
            card("ST03-001", "ST03", "L", "Leader", ["Blue"]),
        ]
        let s = CollectionStats(cards: cards, owned: ["OP01-001": 2, "OP01-120": 1, "ST03-001": 0])
        XCTAssertEqual(s.bySet["OP01"], .init(total: 3, collected: 2))
        XCTAssertEqual(s.bySet["ST03"], .init(total: 1, collected: 0))
        XCTAssertEqual(s.byColor["Red"], .init(total: 3, collected: 2))
        XCTAssertEqual(s.byColor["Green"], .init(total: 1, collected: 1))
        XCTAssertEqual(s.byCategory["Leader"], .init(total: 2, collected: 1))
        XCTAssertEqual(s.byRarity["SEC"], .init(total: 1, collected: 1))
        XCTAssertEqual(s.unique, 2)
        XCTAssertEqual(s.copies, 3)
        XCTAssertEqual(s.completion, 50)
    }

    func testEmptyCatalog() {
        XCTAssertEqual(CollectionStats(cards: [], owned: [:]).completion, 0)
    }
}
