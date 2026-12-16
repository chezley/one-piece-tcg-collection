import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/friends.test.ts and android/.../domain/FriendsTest.kt.
final class FriendsTests: XCTestCase {
    private func mine(_ id: String, date: String = "2026-12-01", leaderId: String = "OP01-001", opponentId: String = "OP02-001",
                      friendId: String? = "friend", won: Bool = true, wentFirst: Bool = true,
                      loggedAt: String = "2026-12-01T10:00:00.000Z") -> LoggedGame {
        LoggedGame(id: id, date: date, leaderId: leaderId, opponentId: opponentId, friendId: friendId, won: won,
                   wentFirst: wentFirst, venue: "locals", loggedAt: loggedAt)
    }

    /// The friend's log of the same game as mine(): their Leader OP02-001, they lost, went second.
    private func theirs(_ id: String, date: String = "2026-12-01", leaderId: String = "OP02-001", opponentId: String = "OP01-001",
                        won: Bool = false, wentFirst: Bool = false, loggedAt: String = "2026-12-01T10:05:00.000Z") -> FriendGame {
        FriendGame(id: id, date: date, leaderId: leaderId, opponentId: opponentId, won: won, wentFirst: wentFirst, loggedAt: loggedAt)
    }

    // MARK: friend codes

    func testMatchesTheServer() {
        // web/worker/friends.ts: CODE_ALPHABET, CODE_LENGTH and MAX_NAME_LENGTH (friends.test.ts checks the web side).
        XCTAssertEqual(Friends.codeAlphabet, "ABCDEFGHJKMNPQRSTUVWXYZ23456789")
        XCTAssertEqual(Friends.codeLength, 8)
        XCTAssertEqual(Friends.maxFriendName, 30)
    }

    func testReadsACodeTypedInAnyCaseWithSpacesOrADash() {
        XCTAssertEqual(Friends.parseCode("K7QM2XPA"), "K7QM2XPA")
        XCTAssertEqual(Friends.parseCode(" k7qm-2xpa "), "K7QM2XPA")
        XCTAssertEqual(Friends.parseCode("k7qm 2xpa"), "K7QM2XPA")
    }

    func testReadsTheCodeInAnInviteLink() {
        XCTAssertEqual(Friends.parseCode("https://logposedeck.com/#/games?friend=K7QM2XPA"), "K7QM2XPA")
        XCTAssertEqual(Friends.parseCode("https://logposedeck.com/friend/K7QM2XPA"), "K7QM2XPA")
        XCTAssertEqual(Friends.parseCode("https://optcg-develop.chezley-1997.workers.dev/friend/k7qm-2xpa/"), "K7QM2XPA")
        XCTAssertEqual(Friends.parseCode(Friends.inviteLink("K7QM2XPA")), "K7QM2XPA")
    }

    func testRejectsWrongLengthsAndLookAlikeCharacters() {
        XCTAssertNil(Friends.parseCode("K7QM2XP"))
        XCTAssertNil(Friends.parseCode("K7QM2XPAB"))
        XCTAssertNil(Friends.parseCode("K7QM2XP0"))
        XCTAssertNil(Friends.parseCode("K7QM2XPI"))
        XCTAssertNil(Friends.parseCode(""))
        XCTAssertNil(Friends.parseCode("https://logposedeck.com/#/games"))
        XCTAssertNil(Friends.parseCode("https://logposedeck.com/scan"))
        XCTAssertNil(Friends.parseCode("https://logposedeck.com/friend/"))
        XCTAssertNil(Friends.parseCode("https://example.com/K7QM2XPA"))
    }

    func testFormatsACodeInTwoHalves() {
        XCTAssertEqual(Friends.formatCode("K7QM2XPA"), "K7QM-2XPA")
        XCTAssertEqual(Friends.formatCode("ABC"), "ABC")
    }

    func testMakesInviteLinksToMyGames() {
        XCTAssertEqual(Friends.inviteLink("K7QM2XPA"), "https://logposedeck.com/friend/K7QM2XPA")
        XCTAssertEqual(Friends.inviteLink("K7QM2XPA", origin: "https://example.dev"), "https://example.dev/friend/K7QM2XPA")
    }

    // MARK: names and errors

    func testNamesAFriendWithoutAName() {
        XCTAssertEqual(Friends.name(Friend(id: "a", name: "Nami", since: "")), "Nami")
        XCTAssertEqual(Friends.name(Friend(id: "a", name: "  ", since: "")), "Unnamed friend")
        XCTAssertEqual(Friends.name(Friend(id: "a", name: nil, since: "")), "Unnamed friend")
        XCTAssertEqual(Friends.name(nil as Friend?), "Unnamed friend")
    }

    func testExplainsErrorCodes() {
        XCTAssertEqual(Friends.errorMessage("self"), "That’s your own friend code.")
        XCTAssertEqual(Friends.errorMessage("not_a_friend_code"), "That QR code isn’t a friend code. Scan the code in your friend’s Add friend screen.")
        XCTAssertEqual(Friends.errorMessage("whatever"), "That didn’t work. Please try again.")
    }

    // MARK: gamesAgainst

    func testKeepsOnlyGamesAgainstThatFriend() {
        let games = [mine("a"), mine("b", friendId: "other"), mine("c", friendId: nil)]
        XCTAssertEqual(Friends.gamesAgainst(games, friendId: "friend").map(\.id), ["a"])
    }

    // MARK: matchGames

    func testCountsAGameBothPlayersLoggedOnceFromMySide() {
        XCTAssertEqual(Friends.matchGames(mine: [mine("a")], theirs: [theirs("x")]), [
            H2HGame(date: "2026-12-01", leaderId: "OP01-001", opponentId: "OP02-001", won: true, wentFirst: true,
                    loggedAt: "2026-12-01T10:00:00.000Z", source: .both, disputed: false),
        ])
    }

    func testTurnsAGameOnlyTheFriendLoggedRoundToMySide() {
        XCTAssertEqual(Friends.matchGames(mine: [], theirs: [theirs("x", won: true, wentFirst: true)]), [
            H2HGame(date: "2026-12-01", leaderId: "OP01-001", opponentId: "OP02-001", won: false, wentFirst: false,
                    loggedAt: "2026-12-01T10:05:00.000Z", source: .theirs, disputed: false),
        ])
    }

    func testKeepsGamesOnlyILogged() {
        XCTAssertEqual(Friends.matchGames(mine: [mine("a")], theirs: []).map(\.source), [.mine])
    }

    func testDoesNotMatchGamesOnOtherDaysOrWithOtherLeaders() {
        let out = Friends.matchGames(mine: [mine("a")], theirs: [theirs("x", date: "2026-12-02"), theirs("y", leaderId: "OP03-001")])
        XCTAssertEqual(out.map(\.source.rawValue).sorted(), ["mine", "theirs", "theirs"])
    }

    func testPairsSeveralGamesOfOneDayInTheOrderTheyWereLogged() {
        let out = Friends.matchGames(
            mine: [mine("a", won: true, loggedAt: "2026-12-01T10:00:00.000Z"), mine("b", won: false, loggedAt: "2026-12-01T11:00:00.000Z")],
            theirs: [theirs("x", won: false, loggedAt: "2026-12-01T10:30:00.000Z"), theirs("y", won: true, loggedAt: "2026-12-01T11:30:00.000Z")])
        XCTAssertEqual(out.map(\.won), [false, true])
        XCTAssertEqual(out.map(\.source), [.both, .both])
        XCTAssertEqual(out.map(\.disputed), [false, false])
    }

    func testMarksAGameDisputedWhenBothLoggedTheSameResult() {
        XCTAssertTrue(Friends.matchGames(mine: [mine("a", won: true)], theirs: [theirs("x", won: true)])[0].disputed)
        XCTAssertTrue(Friends.matchGames(mine: [mine("a", won: false)], theirs: [theirs("x", won: false)])[0].disputed)
    }

    func testListsNewestFirst() {
        let out = Friends.matchGames(mine: [mine("a", date: "2026-11-01"), mine("b", date: "2026-12-03")], theirs: [theirs("x", date: "2026-11-15")])
        XCTAssertEqual(out.map(\.date), ["2026-12-03", "2026-11-15", "2026-11-01"])
    }

    // MARK: headToHead

    func testScoresOverallAndPerLeaderMatchupMostGamesFirstLeavingOutDisputedGames() {
        let games = Friends.matchGames(
            mine: [
                mine("a", won: true),
                mine("b", won: false, loggedAt: "2026-12-01T12:00:00.000Z"),
                mine("c", date: "2026-12-02", leaderId: "OP05-001", won: true),
                mine("d", date: "2026-12-03", won: true),
            ],
            theirs: [theirs("x", date: "2026-12-03", won: true)])
        let h = Friends.headToHead(games)
        XCTAssertEqual(h.overall, MatchupSplit(games: 3, wins: 2))
        XCTAssertEqual(h.disputed, 1)
        XCTAssertEqual(h.matchups, [
            H2HMatchup(leaderId: "OP01-001", opponentId: "OP02-001", record: MatchupSplit(games: 2, wins: 1)),
            H2HMatchup(leaderId: "OP05-001", opponentId: "OP02-001", record: MatchupSplit(games: 1, wins: 1)),
        ])
    }

    func testIsEmptyWithoutGames() {
        XCTAssertEqual(Friends.headToHead([]), HeadToHead(overall: MatchupSplit(games: 0, wins: 0), disputed: 0, matchups: []))
    }

    func testWritesTheScoreAsMyWinsThenTheirs() {
        XCTAssertEqual(Friends.scoreLine(MatchupSplit(games: 4, wins: 3)), "3–1")
    }
}
