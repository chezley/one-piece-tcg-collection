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
/// tab order) and `android/app/src/main/java/com/chezley/onepiecetcg/domain/Shortcuts.kt`,
/// with the same tests (`ShortcutsTests`). Each platform lists its own key
/// combos: here ⌘1–⌘7 switch tabs and ⌘/ opens the sheet (they also show in
/// the list iPadOS shows while ⌘ is held). The website also has `g` sequences
/// and keys for card lists, which have no iOS equivalent.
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
                Shortcut(label: "Close shortcuts", keys: ["Esc"]),
            ]),
            ShortcutGroup(id: "goto", title: "Go to", shortcuts: tabs.enumerated().map { index, tab in
                Shortcut(label: tab, keys: ["⌘", "\(index + 1)"])
            }),
            ShortcutGroup(id: "deck", title: "Deck builder", shortcuts: [
                Shortcut(label: "Undo", keys: ["⌘", "Z"]),
                Shortcut(label: "Redo", keys: ["⌘", "⇧", "Z"]),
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
}
