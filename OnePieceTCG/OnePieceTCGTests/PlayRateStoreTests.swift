import XCTest
@testable import OnePieceTCG

final class PlayRateStoreTests: XCTestCase {
    private let json = """
    {"generatedAt":"2026-11-30T00:00:00Z","windowDays":90,"from":"2026-09-01","to":"2026-11-30",
     "sources":{"tournament":{"events":2,"decks":10},"optcgsim":{"events":3,"decks":30}},
     "leaders":{"OP01-001":{"decks":40,"tournamentDecks":10,"simDecks":30,"cards":{
        "OP01-016":{"rate":0.5,"avgCopies":2.0,"tournamentRate":0.4,"simRate":0.53},
        "OP01-004":{"rate":1.0,"avgCopies":4.0,"tournamentRate":1.0,"simRate":1.0},
        "OP01-006":{"rate":0.5,"avgCopies":3.5,"tournamentRate":null,"simRate":0.67}}}}}
    """

    func testDecodesGeneratedFormat() throws {
        let store = try PlayRateStore(data: Data(json.utf8))
        XCTAssertEqual(store.sampleSize(for: "OP01-001"), 40)
        XCTAssertEqual(store.playRate(of: "OP01-004", with: "OP01-001")?.rate, 1.0)
        XCTAssertNil(store.playRate(of: "OP01-006", with: "OP01-001")?.tournamentRate)
        XCTAssertNil(store.playRate(of: "OP01-004", with: "OP99-001"))
        XCTAssertEqual(store.sampleSize(for: "OP99-001"), 0)
    }

    func testSortsByPlayRateHighestFirstThenCopiesThenID() throws {
        let store = try PlayRateStore(data: Data(json.utf8))
        let sorted = store.sortedByPlayRate(["OP01-999", "OP01-016", "OP01-006", "OP01-004", "OP01-500"], leaderID: "OP01-001")
        // 100% first; the two 50% cards ordered by avg copies; unplayed cards last by ID.
        XCTAssertEqual(sorted, ["OP01-004", "OP01-006", "OP01-016", "OP01-500", "OP01-999"])
    }

    func testUnknownLeaderFallsBackToIDOrder() throws {
        let store = try PlayRateStore(data: Data(json.utf8))
        XCTAssertEqual(store.sortedByPlayRate(["B", "A", "C"], leaderID: "nope"), ["A", "B", "C"])
    }

    func testBundledPlayRatesLoad() {
        let store = PlayRateStore.bundled(.main)
        XCTAssertFalse(store.dataset.leaders.isEmpty, "playrates.json should be bundled with the app")
    }
}
