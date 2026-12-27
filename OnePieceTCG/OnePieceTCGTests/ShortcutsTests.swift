import XCTest
@testable import OnePieceTCG

/// Mirrors `web/src/lib/shortcuts.test.ts` (filterShortcutGroups) and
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
        XCTAssertEqual(deck.shortcuts, [Shortcut(label: "Undo", keys: ["⌘", "Z"]), Shortcut(label: "Redo", keys: ["⌘", "⇧", "Z"])])
    }

    func testKeyWordsAreTheSameAsTheWebsite() {
        XCTAssertEqual(Shortcuts.keyWords, ["then", "to", "or"])
    }
}
