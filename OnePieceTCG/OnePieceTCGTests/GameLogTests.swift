import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/gameLog.test.ts and android/.../domain/GameLogTest.kt.
final class GameLogTests: XCTestCase {
    private func game(_ id: String, date: String = "2026-12-01", leaderId: String = "OP01-001", deckId: String? = nil,
                      opponentId: String = "OP02-001", won: Bool = true, wentFirst: Bool = true, venue: String = "locals",
                      note: String? = nil, loggedAt: String = "2026-12-01T10:00:00.000Z") -> LoggedGame {
        LoggedGame(id: id, date: date, leaderId: leaderId, deckId: deckId, opponentId: opponentId, won: won,
                   wentFirst: wentFirst, venue: venue, note: note, loggedAt: loggedAt)
    }

    private func json(_ value: Any) throws -> Data { try JSONSerialization.data(withJSONObject: value) }

    private func dict(_ id: String) -> [String: Any] {
        ["id": id, "date": "2026-12-01", "leaderId": "OP01-001", "opponentId": "OP02-001", "won": true,
         "wentFirst": true, "venue": "locals", "loggedAt": "2026-12-01T10:00:00.000Z"]
    }

    private func patched(_ id: String, _ change: [String: Any]) -> [String: Any] {
        dict(id).merging(change) { _, new in new }
    }

    // MARK: parse

    func testParseKeepsValidGamesNewestFirst() throws {
        let games = GameLog.parse(try json([patched("a", ["date": "2026-11-01"]), patched("b", ["date": "2026-12-02"])]))
        XCTAssertEqual(games?.map(\.id), ["b", "a"])
    }

    func testParseRejectsTheWholeListWhenOneGameHasTheWrongShape() throws {
        XCTAssertNil(GameLog.parse(try json([dict("a"), patched("b", ["won": "yes"])])))
        XCTAssertNil(GameLog.parse(try json([patched("a", ["date": "1 Dec 2026"])])))
        XCTAssertNil(GameLog.parse(try json([patched("a", ["opponentId": ""])])))
        XCTAssertNil(GameLog.parse(try json([patched("a", ["note": 5])])))
        XCTAssertNil(GameLog.parse(try json(["a": dict("a")])))
        XCTAssertNil(GameLog.parse(Data("null".utf8)))
    }

    func testParseAcceptsNullForTheOptionalFields() throws {
        XCTAssertEqual(GameLog.parse(try json([patched("a", ["deckId": NSNull(), "note": NSNull(), "friendId": NSNull()])])), [game("a")])
    }

    func testParseKeepsTheFriendAGameWasAgainstAndRejectsOneOfTheWrongType() throws {
        XCTAssertEqual(GameLog.parse(try json([patched("a", ["friendId": "user-2"])]))?.first?.friendId, "user-2")
        XCTAssertEqual(GameLog.parse(try json([patched("a", ["friendId": ""])]))?.first, game("a"))
        XCTAssertNil(GameLog.parse(try json([patched("a", ["friendId": 7])])))
    }

    func testParseKeepsTheFirstOfTwoGamesWithTheSameID() throws {
        XCTAssertEqual(GameLog.parse(try json([patched("a", ["won": true]), patched("a", ["won": false])])), [game("a", won: true)])
    }

    func testParseReadsAnUnknownVenueAsOther() throws {
        XCTAssertEqual(GameLog.parse(try json([patched("a", ["venue": "worlds"])]))?.first?.venue, "other")
    }

    // MARK: normalize

    func testNormalizeDropsEmptyNotesAndDecksTrimsAndCutsLongNotes() {
        XCTAssertEqual(GameLog.normalize(game("a", deckId: "", note: "   ")), game("a"))
        XCTAssertEqual(GameLog.normalize(game("a", note: "  close one ")).note, "close one")
        XCTAssertEqual(GameLog.normalize(game("a", note: String(repeating: "x", count: 600))).note?.count, GameLog.maxNoteLength)
    }

    // MARK: sort

    func testSortOrdersByDateThenLoggedTimeThenID() {
        let sorted = GameLog.sorted([
            game("c", date: "2026-12-01", loggedAt: "2026-12-01T09:00:00.000Z"),
            game("b", date: "2026-12-01", loggedAt: "2026-12-01T11:00:00.000Z"),
            game("a", date: "2026-12-01", loggedAt: "2026-12-01T09:00:00.000Z"),
            game("d", date: "2026-12-03"),
        ])
        XCTAssertEqual(sorted.map(\.id), ["d", "b", "a", "c"])
    }

    // MARK: filter

    func testFilterByDeckAndDateRangeBothEndsIncluded() {
        let games = [game("a", date: "2026-11-30", deckId: "d1"), game("b", date: "2026-12-01", deckId: "d2"), game("c", date: "2026-12-05")]
        XCTAssertEqual(GameLog.filter(games, deckId: "d1").map(\.id), ["a"])
        XCTAssertEqual(GameLog.filter(games, from: "2026-12-01").map(\.id), ["b", "c"])
        XCTAssertEqual(GameLog.filter(games, to: "2026-12-01").map(\.id), ["a", "b"])
        XCTAssertEqual(GameLog.filter(games, from: "2026-12-01", to: "2026-12-01").map(\.id), ["b"])
        XCTAssertEqual(GameLog.filter(games).count, 3)
    }

    // MARK: date ranges

    func testAddsDaysAcrossMonthsAndYears() {
        XCTAssertEqual(GameLog.addDays("2026-12-14", -29), "2026-11-15")
        XCTAssertEqual(GameLog.addDays("2026-01-01", -1), "2025-12-31")
        XCTAssertEqual(GameLog.addDays("2024-02-28", 1), "2024-02-29")
    }

    func testStartsEachRangeOnTheRightDay() {
        XCTAssertNil(GameLog.rangeStart(.all, today: "2026-12-14"))
        XCTAssertEqual(GameLog.rangeStart(.last30, today: "2026-12-14"), "2026-11-15")
        XCTAssertEqual(GameLog.rangeStart(.last90, today: "2026-12-14"), "2026-09-16")
        XCTAssertEqual(GameLog.rangeStart(.thisSet, today: "2026-12-14", setStart: "2026-11-16"), "2026-11-16")
        XCTAssertNil(GameLog.rangeStart(.thisSet, today: "2026-12-14", setStart: ""))
        XCTAssertNil(GameLog.rangeStart(.thisSet, today: "2026-12-14", setStart: nil))
    }

    // MARK: record

    func testRecordCountsWinsOverallAndByTurnOrder() {
        let r = GameLog.record([game("a", won: true, wentFirst: true), game("b", won: false, wentFirst: true), game("c", won: true, wentFirst: false)])
        XCTAssertEqual(r.overall, MatchupSplit(games: 3, wins: 2))
        XCTAssertEqual(r.first, MatchupSplit(games: 2, wins: 1))
        XCTAssertEqual(r.second, MatchupSplit(games: 1, wins: 1))
        XCTAssertEqual(r.first.winRate, 0.5)
    }

    func testRecordHasNoWinRateWithoutGames() {
        XCTAssertNil(GameLog.record([]).overall.winRate)
    }

    // MARK: verdict

    private let meta = MatchupSplit(games: 100, wins: 50)

    func testVerdictComparesOnceBothSamplesAreBigEnough() {
        XCTAssertEqual(GameLog.verdict(mine: MatchupSplit(games: 10, wins: 6), meta: meta), .better) // +10 points exactly
        XCTAssertEqual(GameLog.verdict(mine: MatchupSplit(games: 10, wins: 4), meta: meta), .worse)
        XCTAssertEqual(GameLog.verdict(mine: MatchupSplit(games: 10, wins: 5), meta: meta), .even)
        XCTAssertEqual(GameLog.verdict(mine: MatchupSplit(games: 20, wins: 11), meta: meta), .even) // +5 points
    }

    func testVerdictSaysNothingAboutSmallSamplesOrMissingMetaData() {
        XCTAssertNil(GameLog.verdict(mine: MatchupSplit(games: 2, wins: 2), meta: meta))
        XCTAssertNil(GameLog.verdict(mine: MatchupSplit(games: 10, wins: 10), meta: MatchupSplit(games: 9, wins: 0)))
        XCTAssertNil(GameLog.verdict(mine: MatchupSplit(games: 10, wins: 10), meta: nil))
        XCTAssertNil(GameLog.verdict(mine: MatchupSplit(games: 0, wins: 0), meta: meta))
    }

    // MARK: myMatchups

    private let dataset = PlayRateDataset(
        generatedAt: "", windowDays: 0, from: "", to: "", sources: [:], leaders: [:],
        matchups: ["OP01-001": ["OP02-001": MatchupRecord(games: 40, wins: 20), "OP03-001": MatchupRecord(games: 5, wins: 1)]]
    )

    func testMyMatchupsGroupsByOwnAndOpposingLeaderMostGamesFirstWithTheMeta() {
        let rows = GameLog.myMatchups([
            game("a", opponentId: "OP02-001", won: true),
            game("b", opponentId: "OP02-001", won: true),
            game("c", opponentId: "OP02-001", won: true, wentFirst: false),
            game("d", opponentId: "OP03-001", won: false),
            game("e", leaderId: "OP05-001", opponentId: "OP02-001", won: false),
        ], dataset: dataset)
        XCTAssertEqual(rows.map { "\($0.leaderId)>\($0.opponentId)" }, ["OP01-001>OP02-001", "OP01-001>OP03-001", "OP05-001>OP02-001"])
        XCTAssertEqual(rows[0].record.overall, MatchupSplit(games: 3, wins: 3))
        XCTAssertEqual(rows[0].record.second, MatchupSplit(games: 1, wins: 1))
        XCTAssertEqual(rows[0].meta, MatchupSplit(games: 40, wins: 20))
        XCTAssertEqual(rows[0].verdict, .better)
        XCTAssertEqual(rows[1].meta, MatchupSplit(games: 5, wins: 1))
        XCTAssertNil(rows[1].verdict) // one game, and only 5 meta games
        XCTAssertNil(rows[2].meta)
        XCTAssertNil(rows[2].verdict)
    }

    func testMyMatchupsIsEmptyWithoutGames() {
        XCTAssertEqual(GameLog.myMatchups([], dataset: dataset), [])
    }

    // MARK: lastLogged

    func testLastLoggedFindsTheGameLoggedLastWhateverItsDate() {
        let games = [game("a", date: "2026-12-05", loggedAt: "2026-12-05T10:00:00.000Z"),
                     game("b", date: "2026-11-01", loggedAt: "2026-12-06T10:00:00.000Z")]
        XCTAssertEqual(GameLog.lastLogged(games)?.id, "b")
        XCTAssertNil(GameLog.lastLogged([]))
    }

    // MARK: GameLogStore (iOS only: how the games are saved)

    func testStoreSavesLogsAndKeepsUnreadableTextAside() throws {
        let suite = "GameLogTests-store"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }

        let store = GameLogStore(defaults: defaults)
        store.log(date: "2026-12-01", leaderId: "OP01-001", deckId: nil, opponentId: "OP02-001", won: true, wentFirst: false,
                  venue: .optcgsim, note: " gg ")
        XCTAssertEqual(GameLogStore(defaults: defaults).games.map(\.note), ["gg"])
        store.delete(id: store.games[0].id)
        XCTAssertEqual(GameLogStore(defaults: defaults).games, [])

        defaults.set(Data("not json".utf8), forKey: GameLogStore.key)
        XCTAssertEqual(GameLogStore(defaults: defaults).games, [])
        XCTAssertEqual(defaults.data(forKey: GameLogStore.unreadableKey), Data("not json".utf8))
    }

    // MARK: decks in Log a game

    func testOffersOnlyCompleteDecksALeaderAnd50Cards() {
        XCTAssertTrue(GameLog.isLoggable(leaderID: "OP01-001", mainDeckCount: 50))
        XCTAssertFalse(GameLog.isLoggable(leaderID: "OP01-001", mainDeckCount: 49))
        XCTAssertFalse(GameLog.isLoggable(leaderID: "OP01-001", mainDeckCount: 51))
        XCTAssertFalse(GameLog.isLoggable(leaderID: nil, mainDeckCount: 50))
    }

    func testSaysWhetherADeckIsCompetitiveOrCasual() {
        XCTAssertEqual(GameLog.deckChoiceLabel(name: "Red Zoro", format: .tournament), "Red Zoro (Competitive)")
        XCTAssertEqual(GameLog.deckChoiceLabel(name: "Fun Uta", format: .casual), "Fun Uta (Casual)")
    }
}
