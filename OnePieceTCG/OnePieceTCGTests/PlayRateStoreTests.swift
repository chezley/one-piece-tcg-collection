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

    func testDownloadsFromProductionWebsite() {
        // GitHub Pages is off; production is the Cloudflare Worker on logposedeck.com.
        XCTAssertEqual(PlayRateStore.remoteURL.absoluteString, "https://logposedeck.com/data/playrates.json")
    }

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

    func testLeaderOnlyAppearancesOrderLeadersButNotCardRates() throws {
        let json = """
        {"generatedAt":"","windowDays":90,"from":"","to":"","sources":{},
         "leaders":{
          "A":{"decks":2,"tournamentDecks":2,"simDecks":0,"entries":50,"tournamentEntries":2,"simEntries":48,
               "wins":30,"losses":10,"ties":0,"cards":{"X":{"rate":1.0,"avgCopies":4.0,"tournamentRate":1.0,"simRate":null}}},
          "B":{"decks":0,"tournamentDecks":0,"simDecks":0,"entries":20,"tournamentEntries":0,"simEntries":20,
               "wins":5,"losses":5,"ties":0,"cards":{}},
          "C":{"decks":10,"tournamentDecks":5,"simDecks":5,"cards":{}}}}
        """
        let store = try PlayRateStore(data: Data(json.utf8))
        // Most-played first, counting leader-only appearances; old data falls back to decks.
        XCTAssertEqual(store.sortedLeaders(["C", "B", "D", "A"]), ["A", "B", "C", "D"])
        XCTAssertEqual(store.appearances(for: "C"), 10)
        // Leader-only data never yields card play rates.
        XCTAssertNil(store.cardPlayRates(for: "B"))
        XCTAssertEqual(store.cardPlayRates(for: "A")?.decks, 2)
        XCTAssertEqual(store.leader("A")?.winRate, 0.75)
        XCTAssertNil(store.leader("C")?.winRate)
    }

    func testBundledPlayRatesLoad() {
        let store = PlayRateStore.bundled(.main)
        XCTAssertFalse(store.dataset.leaders.isEmpty, "playrates.json should be bundled with the app")
    }
}
