import Foundation

/// Deck builder undo / redo: a history of what each change actually did to the
/// deck (its cards and arts before and after), not of what was asked for. An
/// add can be refused or capped by the deck rules (4 copies, 50 cards, bans,
/// rotation), so undo restores the snapshot from before the change instead of
/// replaying the inverse of the request.
///
/// Mirrors `web/src/lib/deckUndo.ts` and
/// `android/app/src/main/java/com/chezley/onepiecetcg/domain/DeckUndo.kt`, with
/// the same tests (`DeckUndoTests`).
enum DeckUndo {
    /// What undo restores: the deck's main-deck cards and its art choices.
    struct Snapshot: Equatable {
        /// Card ID -> copies (no zero counts).
        let cards: [String: Int]
        /// Card ID -> main printing (`Deck.art`).
        let art: [String: String]
        /// Printing ID -> copies in a mixed art (`Deck.artCopies`).
        let artCopies: [String: Int]

        /// Zero counts are left out.
        init(cards: [String: Int], art: [String: String] = [:], artCopies: [String: Int] = [:]) {
            self.cards = cards.filter { $0.value > 0 }
            self.art = art
            self.artCopies = artCopies.filter { $0.value > 0 }
        }
    }

    /// Undo and redo stacks, oldest first: the last entry is the next one to restore.
    struct History: Equatable {
        var undo: [Snapshot] = []
        var redo: [Snapshot] = []

        var canUndo: Bool { !undo.isEmpty }
        var canRedo: Bool { !redo.isEmpty }
    }

    /// Steps kept; the oldest is dropped past this.
    static let limit = 100

    static func snapshot(of deck: Deck) -> Snapshot {
        Snapshot(cards: deck.counts, art: deck.art, artCopies: deck.artCopies)
    }

    /// The history after a change took the deck from `before` to `after`:
    /// `before` goes on the undo stack and the redo stack is cleared. A change
    /// that changed nothing (a refused add) leaves the history as it is.
    static func record(_ history: History, before: Snapshot, after: Snapshot) -> History {
        guard before != after else { return history }
        return History(undo: Array((history.undo + [before]).suffix(limit)), redo: [])
    }

    struct Step: Equatable {
        let history: History
        /// The snapshot to put the deck back to.
        let restore: Snapshot
    }

    /// Undo the last change from `current`, or nil with nothing to undo. `current` goes on the redo stack.
    static func undo(_ history: History, current: Snapshot) -> Step? {
        guard let restore = history.undo.last else { return nil }
        return Step(history: History(undo: Array(history.undo.dropLast()), redo: history.redo + [current]), restore: restore)
    }

    /// Redo the last undone change from `current`, or nil with nothing to redo. `current` goes back on the undo stack.
    static func redo(_ history: History, current: Snapshot) -> Step? {
        guard let restore = history.redo.last else { return nil }
        return Step(history: History(undo: Array((history.undo + [current]).suffix(limit)), redo: Array(history.redo.dropLast())),
                    restore: restore)
    }

    enum KeyAction: Equatable { case undo, redo }

    /// The undo key a key press is: ⌘Z undoes; ⌘⇧Z and ⌘Y redo. `command` is
    /// the platform's command key; Option (Alt) makes it no shortcut.
    static func keyAction(_ key: String, command: Bool, shift: Bool, alt: Bool) -> KeyAction? {
        guard command, !alt else { return nil }
        switch key.lowercased() {
        case "z": return shift ? .redo : .undo
        case "y": return shift ? nil : .redo
        default: return nil
        }
    }
}
