import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/tournaments.test.ts.
final class TournamentsTests: XCTestCase {
    private let catalog: [String: DeckCard] = [
        "L": DeckCard(id: "L", category: .leader, colors: ["Red"]),
        "A": DeckCard(id: "A", category: .character, colors: ["Red"]),
        "B": DeckCard(id: "B", category: .event, colors: ["Red", "Green"]),
        "BLUE": DeckCard(id: "BLUE", category: .character, colors: ["Blue"]),
        "NOTLEADER": DeckCard(id: "NOTLEADER", category: .character, colors: ["Red"]),
        "ANY": DeckCard(id: "ANY", category: .character, colors: ["Red"],
                        effect: "You may have any number of this card in your deck."),
    ]
    private let names = ["L": "Monkey.D.Luffy"]

    private lazy var sofia = TournamentEvent(
        id: "lo-447", name: "Treasure Cup Sofia", date: "2026-07-26", kind: "treasure",
        country: "BG", format: "OP16", players: 253, url: "https://example.com/447",
        standings: [
            TournamentStanding(place: 2, player: "Klimczur", leader: "L"),
            TournamentStanding(place: 1, player: "Gabi313", leader: "L", cards: ["A": 4, "B": 2]),
        ]
    )
    private lazy var chinoize = TournamentEvent(
        id: "lp-1", name: "ChinoizeCup #142 MONDAY", date: "2026-07-26", kind: "chinoize",
        country: nil, format: "OP18", players: 253, url: "https://example.com/447",
        standings: [TournamentStanding(place: 1, player: "mirkosp95", leader: "OTHER",
                                       record: TournamentRecord(wins: 7, losses: 0, ties: 0))]
    )
    private lazy var online = TournamentEvent(
        id: "lp-2", name: "Big Online Open", date: "2026-07-26", kind: "online",
        country: nil, format: "OP18", players: 253, url: "https://example.com/447", standings: []
    )
    private var events: [TournamentEvent] { [sofia, chinoize, online] }

    private func lookup(_ id: String) -> DeckCard? { catalog[id] }

    func testPlaceLabelUsesEnglishOrdinals() {
        XCTAssertEqual([1, 2, 3, 4, 11, 12, 13, 21, 22, 23, 101, 111].map(Tournaments.placeLabel),
                       ["1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "23rd", "101st", "111th"])
    }

    func testFlagEmoji() {
        XCTAssertEqual(Tournaments.flagEmoji("BG"), "🇧🇬")
        XCTAssertEqual(Tournaments.flagEmoji("us"), "🇺🇸")
        XCTAssertEqual(Tournaments.flagEmoji(nil), "")
        XCTAssertEqual(Tournaments.flagEmoji("EUR"), "")
    }

    func testRecordLabelShowsTiesOnlyWhenThereAreSome() {
        XCTAssertEqual(Tournaments.recordLabel(TournamentRecord(wins: 5, losses: 1, ties: 0)), "5-1")
        XCTAssertEqual(Tournaments.recordLabel(TournamentRecord(wins: 4, losses: 2, ties: 1)), "4-2-1")
    }

    func testGroupOf() {
        XCTAssertEqual(["worlds", "championship", "regional", "treasure"].map(Tournaments.group(of:)),
                       [.official, .official, .official, .official])
        XCTAssertEqual(Tournaments.group(of: "qualifier"), .chinoize)
        XCTAssertEqual(Tournaments.group(of: "chinoize"), .chinoize)
        XCTAssertEqual(Tournaments.group(of: "online"), .online)
        XCTAssertEqual(Tournaments.group(of: "community"), .online)
    }

    func testSourceName() {
        XCTAssertEqual(Tournaments.sourceName("https://onepiece.limitlesstcg.com/tournaments/447"), "Limitless TCG")
        XCTAssertEqual(Tournaments.sourceName("https://play.limitlesstcg.com/tournament/abc/standings"), "Limitless TCG")
        XCTAssertEqual(Tournaments.sourceName("https://www.optcg.gg/deck-lists/tournaments/X3%20Invitational"), "OPTCG.GG")
        XCTAssertEqual(Tournaments.sourceName("https://d.bandai-tcg-plus.com/opja/tournament/single/01M8"), "Bandai TCG+")
        XCTAssertEqual(Tournaments.sourceName("https://www.example.com/results"), "example.com")
        XCTAssertEqual(Tournaments.sourceName("not a url"), "")
    }

    func testWinnerAndListCount() {
        XCTAssertEqual(Tournaments.winner(of: sofia)?.player, "Gabi313")
        XCTAssertNil(Tournaments.winner(of: online))
        XCTAssertEqual(Tournaments.listCount(sofia), 1)
        XCTAssertEqual(Tournaments.listCount(chinoize), 0)
    }

    func testFilterByGroup() {
        XCTAssertEqual(Tournaments.filter(events, group: .all, query: "").map(\.id), ["lo-447", "lp-1", "lp-2"])
        XCTAssertEqual(Tournaments.filter(events, group: .official, query: "").map(\.id), ["lo-447"])
        XCTAssertEqual(Tournaments.filter(events, group: .chinoize, query: "").map(\.id), ["lp-1"])
        XCTAssertEqual(Tournaments.filter(events, group: .online, query: "").map(\.id), ["lp-2"])
    }

    func testFilterMatchesEveryWord() {
        let name: (String) -> String? = { [names] in names[$0] }
        XCTAssertEqual(Tournaments.filter(events, group: .all, query: "sofia", leaderName: name).map(\.id), ["lo-447"])
        XCTAssertEqual(Tournaments.filter(events, group: .all, query: "BG", leaderName: name).map(\.id), ["lo-447"])
        XCTAssertEqual(Tournaments.filter(events, group: .all, query: "op18", leaderName: name).map(\.id), ["lp-1", "lp-2"])
        XCTAssertEqual(Tournaments.filter(events, group: .all, query: "MIRKO", leaderName: name).map(\.id), ["lp-1"])
        XCTAssertEqual(Tournaments.filter(events, group: .all, query: "luffy treasure", leaderName: name).map(\.id), ["lo-447"])
        XCTAssertEqual(Tournaments.filter(events, group: .all, query: "luffy chinoize", leaderName: name), [])
    }

    private func ev(_ id: String, _ format: String?) -> TournamentEvent {
        TournamentEvent(id: id, name: "Treasure Cup Sofia", date: "2026-07-26", kind: "treasure",
                        country: "BG", format: format, players: 253, url: "https://example.com/447", standings: [])
    }

    func testCurrentFormatPicksTheNewestOPSet() {
        XCTAssertEqual(Tournaments.currentFormat(events), "OP18")
        XCTAssertEqual(Tournaments.currentFormat([ev("a", "OP17"), ev("b", "op17.5"), ev("c", nil), ev("d", "EB99")]), "OP17.5")
        XCTAssertEqual(Tournaments.currentFormat([ev("a", "OP9"), ev("b", "OP10")]), "OP10")
        XCTAssertNil(Tournaments.currentFormat([ev("a", nil)]))
        XCTAssertNil(Tournaments.currentFormat([]))
    }

    func testEventsInFormatKeepsOnlyThatFormat() {
        XCTAssertEqual(Tournaments.events(events, inFormat: "OP18").map(\.id), ["lp-1", "lp-2"])
        XCTAssertEqual(Tournaments.events([ev("a", "op18"), ev("b", nil)], inFormat: "OP18").map(\.id), ["a"])
        XCTAssertEqual(Tournaments.events(events, inFormat: nil).map(\.id), ["lo-447", "lp-1", "lp-2"])
    }

    func testImportCopiesALegalList() {
        XCTAssertEqual(Tournaments.deckImport(sofia.standings[1], lookup: lookup),
                       DeckImport(leaderID: "L", cards: ["A": 4, "B": 2], skipped: [:]))
    }

    func testImportNeedsAListAndAKnownLeader() {
        XCTAssertNil(Tournaments.deckImport(sofia.standings[0], lookup: lookup))
        XCTAssertNil(Tournaments.deckImport(TournamentStanding(place: 1, player: "x", leader: "MISSING", cards: ["A": 1]), lookup: lookup))
        XCTAssertNil(Tournaments.deckImport(TournamentStanding(place: 1, player: "x", leader: "NOTLEADER", cards: ["A": 1]), lookup: lookup))
    }

    func testImportSkipsUnknownOffColorAndExtraCopies() {
        let result = Tournaments.deckImport(
            TournamentStanding(place: 1, player: "x", leader: "L", cards: ["A": 6, "BLUE": 2, "GONE": 3, "L": 1]),
            lookup: lookup
        )
        XCTAssertEqual(result, DeckImport(leaderID: "L", cards: ["A": 4], skipped: ["A": 2, "BLUE": 2, "GONE": 3, "L": 1]))
    }

    func testImportKeepsMoreThanFourCopiesOfAnyNumberCards() {
        XCTAssertEqual(Tournaments.deckImport(TournamentStanding(place: 1, player: "x", leader: "L", cards: ["ANY": 9, "A": 4]), lookup: lookup),
                       DeckImport(leaderID: "L", cards: ["A": 4, "ANY": 9], skipped: [:]))
    }

    func testImportStopsAtFiftyCards() {
        var many: [String: DeckCard] = ["L": catalog["L"]!]
        var cards: [String: Int] = [:]
        for i in 0..<14 {
            let id = String(format: "C%02d", i)
            many[id] = DeckCard(id: id, category: .character, colors: ["Red"])
            cards[id] = 4 // 56 copies
        }
        let result = Tournaments.deckImport(TournamentStanding(place: 1, player: "x", leader: "L", cards: cards), lookup: { many[$0] })
        XCTAssertEqual(result.map { DeckRules.totalCards($0.cards) }, 50)
        XCTAssertEqual(result?.cards["C12"], 2)
        XCTAssertEqual(result?.skipped, ["C12": 2, "C13": 4])
    }

    func testImportedDeckName() {
        XCTAssertEqual(Tournaments.importedDeckName(event: sofia, standing: sofia.standings[1], leaderName: "Monkey.D.Luffy"),
                       "Monkey.D.Luffy · 1st Treasure Cup Sofia")
    }

    func testDecodesTheBundledFormat() throws {
        let json = """
        {"generatedAt":"2026-12-01T00:00:00Z","events":[{"id":"lo-1","name":"Regional X","date":"2026-07-25","kind":"regional",
        "country":"US","format":"OP16","players":512,"url":"https://x",
        "standings":[{"place":1,"player":"P","leader":"OP16-022","cards":{"OP16-034":4}},
                     {"place":2,"player":"Q","leader":"OP09-042","record":{"wins":7,"losses":0,"ties":0}}]},
        {"id":"lp-2","name":"ChinoizeCup","date":"2026-11-30","kind":"chinoize","country":null,"format":null,"players":null,
         "url":"https://y","standings":[]}]}
        """
        let store = try TournamentStore(data: Data(json.utf8))
        XCTAssertEqual(store.dataset.events.count, 2)
        XCTAssertEqual(store.dataset.events[0].standings[0].cards, ["OP16-034": 4])
        XCTAssertEqual(store.dataset.events[0].standings[1].record, TournamentRecord(wins: 7, losses: 0, ties: 0))
        XCTAssertNil(store.dataset.events[1].country)
    }

    func testBundledResultsLoad() {
        XCTAssertFalse(TournamentStore.bundled(.main).dataset.events.isEmpty, "tournaments.json should be bundled with the app")
    }
}
