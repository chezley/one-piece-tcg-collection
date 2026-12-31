import XCTest
@testable import OnePieceTCG

/// Mirrors `web/src/lib/shortcuts.test.ts` (filterShortcutGroups, nextItemIndex, adjacentCard) and
/// `android/app/src/test/java/com/chezley/onepiecetcg/domain/ShortcutsTest.kt`.
final class ShortcutsTests: XCTestCase {
    private let groups = [
        ShortcutGroup(id: "anywhere", title: "Anywhere", shortcuts: [
            Shortcut(label: "Show shortcuts", keys: ["?"]),
            Shortcut(label: "Search", keys: ["/"]),
        ]),
        ShortcutGroup(id: "binder", title: "Binder", shortcuts: [
            Shortcut(label: "Turn page", keys: ["←", "→"]),
            Shortcut(label: "First / last page", keys: ["Home", "End"]),
        ]),
    ]

    // MARK: Filter

    func testEmptyQueryReturnsEverything() {
        XCTAssertEqual(Shortcuts.filter(groups, query: "  "), groups)
    }

    func testKeepsMatchingShortcutsCaseInsensitivelyAndDropsEmptyGroups() {
        var expected = groups[0]
        expected.shortcuts = [Shortcut(label: "Search", keys: ["/"])]
        XCTAssertEqual(Shortcuts.filter(groups, query: "SEARCH"), [expected])
    }

    func testKeepsAWholeGroupWhenItsTitleMatches() {
        XCTAssertEqual(Shortcuts.filter(groups, query: "binder"), [groups[1]])
    }

    func testMatchesAcrossGroups() {
        XCTAssertEqual(Shortcuts.filter(groups, query: "page").map { $0.shortcuts.map(\.label) }, [["Turn page", "First / last page"]])
    }

    func testNothingMatches() {
        XCTAssertEqual(Shortcuts.filter(groups, query: "zzz"), [])
    }

    // MARK: Catalog

    func testTabsInTheSameOrderAsTheWebsite() {
        XCTAssertEqual(Shortcuts.tabs, ["Browse", "Decks", "Practice", "Tournaments", "Collection", "Stats", "Settings"])
    }

    func testCatalogListsCommandNumberForEveryTab() {
        let goTo = Shortcuts.groups().first { $0.id == "goto" }!
        XCTAssertEqual(goTo.shortcuts.map(\.label), Shortcuts.tabs)
        XCTAssertEqual(goTo.shortcuts.first?.keys, ["⌘", "1"])
        XCTAssertEqual(goTo.shortcuts.last?.keys, ["⌘", "7"])
    }

    func testCatalogOpensTheSheetWithCommandSlash() {
        let anywhere = Shortcuts.groups().first { $0.id == "anywhere" }!
        XCTAssertEqual(anywhere.shortcuts.first, Shortcut(label: "Show shortcuts", keys: ["⌘", "/"]))
        XCTAssertFalse(Shortcuts.groups().contains { $0.current })
    }

    func testCatalogListsUndoAndRedoInTheDeckBuilder() {
        let deck = Shortcuts.groups().first { $0.id == "deck" }!
        XCTAssertEqual(Array(deck.shortcuts.suffix(2)), [Shortcut(label: "Undo", keys: ["⌘", "Z"]), Shortcut(label: "Redo", keys: ["⌘", "⇧", "Z"])])
    }

    func testCatalogListsSearchAndTheKeysOfListsCardPageDeckBuilderAndBinder() {
        let groups = Shortcuts.groups()
        XCTAssertEqual(groups.map(\.id), ["anywhere", "goto", "lists", "card", "deck", "binder"])
        func keys(_ group: String, _ label: String) -> [String]? {
            groups.first { $0.id == group }?.shortcuts.first { $0.label == label }?.keys
        }
        XCTAssertEqual(keys("anywhere", "Search"), ["⌘", "F"])
        XCTAssertEqual(keys("lists", "Move around"), ["←", "↑", "→", "↓"])
        XCTAssertEqual(keys("lists", "Open card"), ["Return"])
        XCTAssertEqual(keys("lists", "Add / remove a copy"), ["+", "−"])
        XCTAssertEqual(keys("card", "Previous / next card"), ["←", "→"])
        XCTAssertEqual(keys("deck", "Test hand"), ["h"])
        XCTAssertEqual(keys("deck", "New hand (in Test hand)"), ["n"])
        XCTAssertEqual(keys("binder", "First / last page"), ["Home", "End"])
    }

    // MARK: Moving around a list or grid (3 columns: 0 1 2 / 3 4 5 / 6 7)

    private func next(_ current: Int?, _ direction: Shortcuts.PageKey, count: Int = 8, columns: Int = 3) -> Int? {
        Shortcuts.nextItemIndex(count: count, columns: columns, current: current, direction: direction)
    }

    func testStartsAtTheFirstItemWhenNothingIsMarked() {
        XCTAssertEqual(next(nil, .down), 0)
        XCTAssertEqual(next(nil, .left), 0)
        XCTAssertEqual(next(8, .down), 0)
        XCTAssertNil(next(nil, .down, count: 0))
    }

    func testMovesByOneItemLeftAndRight() {
        XCTAssertEqual(next(4, .right), 5)
        XCTAssertEqual(next(4, .left), 3)
        XCTAssertEqual(next(2, .right), 3)
        XCTAssertEqual(next(3, .left), 2)
    }

    func testMovesByARowUpAndDownKeepingTheColumn() {
        XCTAssertEqual(next(1, .down), 4)
        XCTAssertEqual(next(4, .down), 7)
        XCTAssertEqual(next(7, .up), 4)
    }

    func testGoesToTheNearestItemOfAShorterLastRow() {
        XCTAssertEqual(next(5, .down), 7)
    }

    func testStaysPutAtTheEdges() {
        XCTAssertEqual(next(0, .up), 0)
        XCTAssertEqual(next(0, .left), 0)
        XCTAssertEqual(next(7, .right), 7)
        XCTAssertEqual(next(6, .down), 6)
    }

    func testWorksAsAPlainList() {
        XCTAssertEqual(next(0, .down, count: 3, columns: 1), 1)
        XCTAssertEqual(next(2, .up, count: 3, columns: 1), 1)
        XCTAssertEqual(next(0, .down, count: 3, columns: 0), 1)
    }

    func testGridColumnsFitTheWidth() {
        // Browse: at least 104 wide, 12 apart.
        XCTAssertEqual(Shortcuts.gridColumns(width: 336, minimum: 104, spacing: 12), 3)
        XCTAssertEqual(Shortcuts.gridColumns(width: 335, minimum: 104, spacing: 12), 2)
        XCTAssertEqual(Shortcuts.gridColumns(width: 0, minimum: 104, spacing: 12), 1)
    }

    func testStepsThroughTheListACardWasOpenedFrom() {
        let list = ["OP01-001", "OP01-002", "OP01-003"]
        XCTAssertEqual(Shortcuts.adjacentCard(list, id: "OP01-002", delta: 1), "OP01-003")
        XCTAssertEqual(Shortcuts.adjacentCard(list, id: "OP01-002", delta: -1), "OP01-001")
        XCTAssertNil(Shortcuts.adjacentCard(list, id: "OP01-003", delta: 1))
        XCTAssertNil(Shortcuts.adjacentCard(list, id: "OP01-001", delta: -1))
        XCTAssertNil(Shortcuts.adjacentCard(list, id: "ST01-001", delta: 1))
    }

    func testKeyWordsAreTheSameAsTheWebsite() {
        XCTAssertEqual(Shortcuts.keyWords, ["then", "to", "or"])
    }
}
