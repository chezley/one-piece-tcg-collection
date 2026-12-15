import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/deckNames.test.ts and android/.../domain/DeckNamesTest.kt.
final class DeckNamesTests: XCTestCase {
    private let decks = [
        DeckNames.Named(id: "1", name: "Red Zoro"),
        DeckNames.Named(id: "2", name: "Red Zoro (2)"),
        DeckNames.Named(id: "3", name: "Blue  Doffy "),
    ]

    func testCleansSpaces() {
        XCTAssertEqual(DeckNames.clean("  Red   Zoro "), "Red Zoro")
    }

    func testComparesWithoutCaseAndExtraSpaces() {
        XCTAssertTrue(DeckNames.isTaken(decks, "red zoro"))
        XCTAssertTrue(DeckNames.isTaken(decks, "Blue Doffy"))
        XCTAssertFalse(DeckNames.isTaken(decks, "Green Uta"))
    }

    func testIgnoresTheDeckBeingRenamed() {
        XCTAssertFalse(DeckNames.isTaken(decks, "Red Zoro", exceptId: "1"))
        XCTAssertTrue(DeckNames.isTaken(decks, "Red Zoro", exceptId: "3"))
    }

    func testNumbersATakenName() {
        XCTAssertEqual(DeckNames.unique(decks, "Red Zoro"), "Red Zoro (3)")
        XCTAssertEqual(DeckNames.unique(decks, "Blue Doffy"), "Blue Doffy (2)")
        XCTAssertEqual(DeckNames.unique(decks, " Green  Uta "), "Green Uta")
        XCTAssertEqual(DeckNames.unique([], "   "), "Deck")
    }

    func testExplainsWhyANameIsRefused() {
        XCTAssertEqual(DeckNames.error(decks, "  "), "Give the deck a name.")
        XCTAssertEqual(DeckNames.error(decks, "RED ZORO"), "You already have a deck called “RED ZORO”. Pick another name.")
        XCTAssertNil(DeckNames.error(decks, "Red Zoro", exceptId: "1"))
        XCTAssertNil(DeckNames.error(decks, "Green Uta"))
    }
}
