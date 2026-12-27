import XCTest
@testable import OnePieceTCG

/// Mirrors `web/src/lib/deckUndo.test.ts` and
/// `android/app/src/test/java/com/chezley/onepiecetcg/domain/DeckUndoTest.kt`.
final class DeckUndoTests: XCTestCase {
    private typealias Snap = DeckUndo.Snapshot
    private let empty = Snap(cards: [:])
    private let one = Snap(cards: ["OP01-016": 1])
    private let four = Snap(cards: ["OP01-016": 4])

    func testSnapshotLeavesOutZeroCounts() {
        XCTAssertEqual(Snap(cards: ["OP01-016": 2, "OP01-017": 0]), Snap(cards: ["OP01-016": 2]))
        XCTAssertEqual(Snap(cards: [:], art: ["OP01-016": "OP01-016_p1"], artCopies: ["OP01-016_p2": 1, "OP01-016": 0]),
                       Snap(cards: [:], art: ["OP01-016": "OP01-016_p1"], artCopies: ["OP01-016_p2": 1]))
    }

    func testSameSnapshotComparesCardsArtAndMixedArts() {
        XCTAssertEqual(Snap(cards: ["a": 1, "b": 2]), Snap(cards: ["b": 2, "a": 1]))
        XCTAssertNotEqual(one, four)
        XCTAssertNotEqual(one, Snap(cards: ["OP01-017": 1]))
        XCTAssertNotEqual(one, Snap(cards: ["OP01-016": 1], art: ["OP01-016": "OP01-016_p1"]))
        XCTAssertNotEqual(one, Snap(cards: ["OP01-016": 1], artCopies: ["OP01-016_p1": 1]))
    }

    func testStartsWithNothingToUndoOrRedo() {
        let h = DeckUndo.History()
        XCTAssertFalse(h.canUndo)
        XCTAssertFalse(h.canRedo)
        XCTAssertNil(DeckUndo.undo(h, current: empty))
        XCTAssertNil(DeckUndo.redo(h, current: empty))
    }

    func testRecordsWhatChangedAndIgnoresANoOpChange() {
        let h = DeckUndo.record(DeckUndo.History(), before: empty, after: one)
        XCTAssertEqual(h.undo, [empty])
        XCTAssertEqual(DeckUndo.record(h, before: one, after: Snap(cards: ["OP01-016": 1])), h)
    }

    func testUndoesToTheSnapshotBeforeACappedAdd() {
        // "+4" with 3 copies in the deck only adds 1: undo goes back to 3, not to −1.
        let three = Snap(cards: ["OP01-016": 3])
        let h = DeckUndo.record(DeckUndo.History(), before: three, after: four)
        let step = DeckUndo.undo(h, current: four)!
        XCTAssertEqual(step.restore, three)
        XCTAssertFalse(step.history.canUndo)
        XCTAssertTrue(step.history.canRedo)
    }

    func testUndoAndRedoWalkBackAndForth() {
        var h = DeckUndo.record(DeckUndo.History(), before: empty, after: one)
        h = DeckUndo.record(h, before: one, after: four)
        let u1 = DeckUndo.undo(h, current: four)!
        XCTAssertEqual(u1.restore, one)
        let u2 = DeckUndo.undo(u1.history, current: one)!
        XCTAssertEqual(u2.restore, empty)
        XCTAssertNil(DeckUndo.undo(u2.history, current: empty))
        let r1 = DeckUndo.redo(u2.history, current: empty)!
        XCTAssertEqual(r1.restore, one)
        let r2 = DeckUndo.redo(r1.history, current: one)!
        XCTAssertEqual(r2.restore, four)
        XCTAssertNil(DeckUndo.redo(r2.history, current: four))
        XCTAssertEqual(r2.history, DeckUndo.History(undo: [empty, one], redo: []))
    }

    func testANewChangeAfterUndoClearsRedo() {
        let h = DeckUndo.record(DeckUndo.History(), before: empty, after: one)
        let u = DeckUndo.undo(h, current: one)!
        XCTAssertEqual(DeckUndo.record(u.history, before: empty, after: four), DeckUndo.History(undo: [empty], redo: []))
    }

    func testRecordsArtChanges() {
        let art = Snap(cards: ["OP01-016": 1], art: ["OP01-016": "OP01-016_p1"])
        let u = DeckUndo.undo(DeckUndo.record(DeckUndo.History(), before: one, after: art), current: art)!
        XCTAssertEqual(u.restore, one)
    }

    func testKeepsTheLastStepsUpToTheLimit() {
        var h = DeckUndo.History()
        for i in 0..<(DeckUndo.limit + 5) {
            h = DeckUndo.record(h, before: Snap(cards: ["a": i + 1000]), after: Snap(cards: ["a": i + 1001]))
        }
        XCTAssertEqual(h.undo.count, DeckUndo.limit)
        XCTAssertEqual(h.undo.first, Snap(cards: ["a": 1005]))
    }

    func testZUndoesShiftZAndYRedo() {
        XCTAssertEqual(DeckUndo.keyAction("z", command: true, shift: false, alt: false), .undo)
        XCTAssertEqual(DeckUndo.keyAction("Z", command: true, shift: true, alt: false), .redo)
        XCTAssertEqual(DeckUndo.keyAction("y", command: true, shift: false, alt: false), .redo)
    }

    func testNeedsTheCommandKeyWithoutAlt() {
        XCTAssertNil(DeckUndo.keyAction("z", command: false, shift: false, alt: false))
        XCTAssertNil(DeckUndo.keyAction("z", command: true, shift: false, alt: true))
        XCTAssertNil(DeckUndo.keyAction("y", command: true, shift: true, alt: false))
        XCTAssertNil(DeckUndo.keyAction("x", command: true, shift: false, alt: false))
    }
}
