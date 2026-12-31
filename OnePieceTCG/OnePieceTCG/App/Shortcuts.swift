import Foundation

/// A keyboard shortcut as the cheat sheet lists it.
struct Shortcut: Equatable, Hashable {
    let label: String
    /// Key caps, in order. Joining words ("then", "to", "or") are shown as text, not as keys.
    let keys: [String]
}

/// A group of shortcuts in the cheat sheet.
struct ShortcutGroup: Equatable, Identifiable {
    let id: String
    let title: String
    /// The group of the screen you're on: listed first and highlighted.
    var current = false
    var shortcuts: [Shortcut]
}

/// Keyboard shortcuts with a hardware keyboard (iPad, or iPhone with a keyboard):
/// the cheat sheet's catalog and filter.
///
/// Mirrors `web/src/lib/shortcuts.ts` (`filterShortcutGroups`, `KEY_WORDS`, the
/// tab order, `nextItemIndex`, `adjacentCard`) and `android/app/src/main/java/com/chezley/onepiecetcg/domain/Shortcuts.kt`,
/// with the same tests (`ShortcutsTests`). Each platform lists its own key
/// combos: here ⌘1–⌘7 switch tabs, ⌘F searches and ⌘/ opens the sheet (they
/// also show in the list iPadOS shows while ⌘ is held). The website's `g`
/// sequences and j / k have no iOS equivalent.
enum Shortcuts {
    /// Settings → Keyboard → Keyboard shortcuts (on by default).
    static let enabledKey = "shortcuts.enabled"

    /// Words between keys ("g then b", "1 to 7"): shown as text, not key caps.
    static let keyWords: Set<String> = ["then", "to", "or"]

    /// The tabs in order (`RootTabView.Tab`), the same as the website and Android.
    static let tabs = ["Browse", "Decks", "Practice", "Tournaments", "Collection", "Stats", "Settings"]

    /// Every group of the cheat sheet.
    static func groups() -> [ShortcutGroup] {
        [
            ShortcutGroup(id: "anywhere", title: "Anywhere", shortcuts: [
                Shortcut(label: "Show shortcuts", keys: ["⌘", "/"]),
                Shortcut(label: "Search", keys: ["⌘", "F"]),
                Shortcut(label: "Close shortcuts", keys: ["Esc"]),
            ]),
            ShortcutGroup(id: "goto", title: "Go to", shortcuts: tabs.enumerated().map { index, tab in
                Shortcut(label: tab, keys: ["⌘", "\(index + 1)"])
            }),
            ShortcutGroup(id: "lists", title: "Card lists", shortcuts: [
                Shortcut(label: "Move around", keys: ["←", "↑", "→", "↓"]),
                Shortcut(label: "Open card", keys: ["Return"]),
                Shortcut(label: "Add / remove a copy", keys: ["+", "−"]),
            ]),
            ShortcutGroup(id: "card", title: "Card details", shortcuts: [
                Shortcut(label: "Previous / next card", keys: ["←", "→"]),
                Shortcut(label: "Add / remove a copy", keys: ["+", "−"]),
            ]),
            ShortcutGroup(id: "deck", title: "Deck builder", shortcuts: [
                Shortcut(label: "Move around", keys: ["←", "↑", "→", "↓"]),
                Shortcut(label: "Add / remove a copy", keys: ["+", "−"]),
                Shortcut(label: "Test hand", keys: ["h"]),
                Shortcut(label: "New hand (in Test hand)", keys: ["n"]),
                Shortcut(label: "Undo", keys: ["⌘", "Z"]),
                Shortcut(label: "Redo", keys: ["⌘", "⇧", "Z"]),
            ]),
            ShortcutGroup(id: "binder", title: "Binder", shortcuts: [
                Shortcut(label: "Turn page", keys: ["←", "→"]),
                Shortcut(label: "First / last page", keys: ["Home", "End"]),
            ]),
        ]
    }

    /// The groups with only the shortcuts whose label (or group title) contains the query; empty groups left out.
    static func filter(_ groups: [ShortcutGroup], query: String) -> [ShortcutGroup] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else { return groups }
        return groups.compactMap { group in
            if group.title.lowercased().contains(q) { return group }
            var kept = group
            kept.shortcuts = group.shortcuts.filter { $0.label.lowercased().contains(q) }
            return kept.shortcuts.isEmpty ? nil : kept
        }
    }

    // MARK: Keys of the screen you're on (no modifiers, never while typing)

    /// A key the visible screen may use: card lists, the card page, the deck
    /// builder, Test hand and the binder (`View.pageKeys`).
    enum PageKey: String, CaseIterable {
        case up, down, left, right, open, add, remove, home, end, testHand, newHand

        /// The keys of a card list or grid (`nextItemIndex`).
        static let list: [PageKey] = [.up, .down, .left, .right, .open, .add, .remove]

        var title: String {
            switch self {
            case .up: "Up"
            case .down: "Down"
            case .left: "Previous"
            case .right: "Next"
            case .open: "Open card"
            case .add: "Add a copy"
            case .remove: "Remove a copy"
            case .home: "First page"
            case .end: "Last page"
            case .testHand: "Test hand"
            case .newHand: "New hand"
            }
        }
    }

    /// The item to mark next in a list (`columns` 1) or grid of `count` items.
    /// With nothing marked (`current` nil) every direction starts at the first
    /// item. Up and down keep the column (or take the last item of a shorter
    /// last row); left and right move one item in order. Returns `current` at
    /// the edges and for keys that aren't a direction; nil for an empty list.
    static func nextItemIndex(count: Int, columns: Int, current: Int?, direction: PageKey) -> Int? {
        guard count > 0 else { return nil }
        guard let current, (0..<count).contains(current) else { return 0 }
        let perRow = max(1, columns)
        switch direction {
        case .right: return min(current + 1, count - 1)
        case .left: return max(current - 1, 0)
        case .up: return current >= perRow ? current - perRow : current
        case .down: return current / perRow < (count - 1) / perRow ? min(current + perRow, count - 1) : current
        default: return current
        }
    }

    /// The card before (-1) / after (1) `id` in `list`, or nil at either end or when `id` isn't in it.
    static func adjacentCard(_ list: [String], id: String, delta: Int) -> String? {
        guard let index = list.firstIndex(of: id), list.indices.contains(index + delta) else { return nil }
        return list[index + delta]
    }

    /// How many columns an adaptive grid of this width has (`GridItem(.adaptive(minimum:), spacing:)`).
    static func gridColumns(width: Double, minimum: Double, spacing: Double) -> Int {
        max(1, Int((width + spacing) / (minimum + spacing)))
    }
}
