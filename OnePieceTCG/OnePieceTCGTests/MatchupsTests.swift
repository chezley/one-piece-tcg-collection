import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/matchups.test.ts.
final class MatchupsTests: XCTestCase {
    private func leader(_ entries: Int, _ wins: Int, _ losses: Int, _ ties: Int = 0) -> LeaderPlayRates {
        LeaderPlayRates(decks: 0, tournamentDecks: 0, simDecks: 0, entries: entries,
                        wins: wins, losses: losses, ties: ties, cards: [:])
    }

    private lazy var dataset = PlayRateDataset(
        generatedAt: "", windowDays: 0, from: "", to: "", sources: [:],
        leaders: [
            "BIG": leader(500, 520, 480), // popular, 52%
            "HOT": leader(60, 70, 30), // 70% over 100 games
            "LUCKY": leader(3, 9, 0), // undefeated, but played 3 times: under 1% play share
            "FEW": leader(30, 10, 0), // enough share, but only 10 games
            "MID": leader(200, 200, 200), // 50%
            "MID2": leader(100, 50, 50), // 50%, less played than MID
        ],
        matchups: [
            "HOT": [
                "BIG": MatchupRecord(games: 10, wins: 7),
                "MID": MatchupRecord(games: 4, wins: 1, firstGames: 2, firstWins: 1, secondGames: 2, secondWins: 0),
            ],
        ]
    )

    func testAdjustedWinRatePullsSmallSamplesTowardsHalf() {
        XCTAssertEqual(Matchups.adjustedWinRate(wins: 3, games: 3), 0.5145631, accuracy: 1e-6)
        XCTAssertEqual(Matchups.adjustedWinRate(wins: 300, games: 500), 0.5833333, accuracy: 1e-6)
        XCTAssertEqual(Matchups.adjustedWinRate(wins: 0, games: 0), 0.5)
    }

    func testMetaLeadersRankByAdjustedWinRateAndDropRarelyPlayed() {
        XCTAssertEqual(Matchups.metaLeaders(dataset).map(\.id), ["HOT", "BIG", "MID", "MID2"])
    }

    func testMetaLeadersLimitToCount() {
        XCTAssertEqual(Matchups.metaLeaders(dataset, count: 2).map(\.id), ["HOT", "BIG"])
    }

    func testMetaLeadersReportPlayShareAndRawWinRate() throws {
        let big = try XCTUnwrap(Matchups.metaLeaders(dataset).first { $0.id == "BIG" })
        XCTAssertEqual(big.entries, 500)
        XCTAssertEqual(big.games, 1000)
        XCTAssertEqual(big.playShare, 500.0 / 893.0, accuracy: 1e-6)
        XCTAssertEqual(big.winRate, 0.52, accuracy: 1e-6)
        XCTAssertEqual(big.score, 570.0 / 1100.0, accuracy: 1e-6)
    }

    func testMetaLeadersEmptyWithoutData() {
        XCTAssertEqual(Matchups.metaLeaders(.empty), [])
    }

    func testRowsSkipTheLeaderItselfAndKeepOrder() {
        let rows = Matchups.rows(dataset, leaderID: "HOT", opponents: ["HOT", "BIG", "MID", "MID2"])
        XCTAssertEqual(rows.map(\.opponent), ["BIG", "MID", "MID2"])
    }

    func testRowsGiveOverallAndTurnOrderRecords() {
        let rows = Matchups.rows(dataset, leaderID: "HOT", opponents: ["HOT", "BIG", "MID", "MID2"])
        XCTAssertEqual(rows[0], MatchupRow(opponent: "BIG", overall: MatchupSplit(games: 10, wins: 7), first: nil, second: nil))
        XCTAssertEqual(rows[0].overall.winRate, 0.7)
        XCTAssertEqual(rows[1].first, MatchupSplit(games: 2, wins: 1))
        XCTAssertEqual(rows[1].first?.winRate, 0.5)
        XCTAssertEqual(rows[1].second, MatchupSplit(games: 2, wins: 0))
        XCTAssertEqual(rows[1].second?.winRate, 0)
    }

    func testUnplayedMatchupHasNoWinRate() {
        let rows = Matchups.rows(dataset, leaderID: "HOT", opponents: ["HOT", "BIG", "MID", "MID2"])
        XCTAssertEqual(rows[2].overall, MatchupSplit(games: 0, wins: 0))
        XCTAssertNil(rows[2].overall.winRate)
    }

    func testHasTurnOrderDataOnlyWhenSomeMatchupRecordsWhoWentFirst() {
        XCTAssertTrue(Matchups.hasTurnOrderData(dataset))
        var noOrder = dataset
        noOrder.matchups = ["HOT": ["BIG": MatchupRecord(games: 1, wins: 1)]]
        XCTAssertFalse(Matchups.hasTurnOrderData(noOrder))
        XCTAssertFalse(Matchups.hasTurnOrderData(.empty))
    }

    func testDecodesMatchupsAndSetFromGeneratedFormat() throws {
        let json = """
        {"generatedAt":"2026-11-30T00:00:00Z","set":"OP18","windowDays":15,"from":"2026-11-16","to":"2026-11-30",
         "sources":{},"leaders":{},"matchups":{"A":{"B":{"games":3,"wins":2}}}}
        """
        let store = try PlayRateStore(data: Data(json.utf8))
        XCTAssertEqual(store.dataset.set, "OP18")
        XCTAssertEqual(store.dataset.matchups?["A"]?["B"], MatchupRecord(games: 3, wins: 2))
    }

    func testDownloadedDataIsUsedOnlyWhenNewerThanBundled() {
        let bundled = PlayRateDataset(generatedAt: "2026-11-30T05:00:00Z", windowDays: 0, from: "", to: "", sources: [:], leaders: [:])
        let newer = PlayRateDataset(generatedAt: "2026-12-01T05:00:00Z", windowDays: 0, from: "", to: "", sources: [:], leaders: [:])
        let older = PlayRateDataset(generatedAt: "2026-11-29T05:00:00Z", windowDays: 0, from: "", to: "", sources: [:], leaders: [:])
        XCTAssertEqual(PlayRateStore.preferred(cached: newer, bundled: bundled), newer)
        XCTAssertEqual(PlayRateStore.preferred(cached: older, bundled: bundled), bundled)
        XCTAssertEqual(PlayRateStore.preferred(cached: nil, bundled: bundled), bundled)
    }
}
