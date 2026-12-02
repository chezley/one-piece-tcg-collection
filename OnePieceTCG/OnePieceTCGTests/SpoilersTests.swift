import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/spoilers.test.ts. (`spoilerAsCard` is web-only:
// the app shows a `SpoilerCard` directly.)
final class SpoilersTests: XCTestCase {
    private func card(_ id: String, name: String? = nil, category: String = "Character", colors: [String] = ["Red"],
                      traits: [String] = [], effect: String? = nil) -> SpoilerCard {
        SpoilerCard(id: id, name: name ?? id, rarity: "C", category: category, colors: colors,
                    cost: 1, power: 2000, counter: 1000, traits: traits, effect: effect)
    }

    private func set(_ code: String, _ releaseDate: String, contents: String? = nil, cards: [SpoilerCard] = []) -> SpoilerSet {
        SpoilerSet(id: code.replacingOccurrences(of: "-", with: ""), code: code, name: code, kind: "Booster Pack",
                   releaseDate: releaseDate, contents: contents, url: "https://example.com", cards: cards)
    }

    func testDaysUntilCountsCalendarDays() {
        XCTAssertEqual(Spoilers.daysUntil("2026-12-18", today: "2026-12-02"), 16)
        XCTAssertEqual(Spoilers.daysUntil("2027-03-05", today: "2026-12-02"), 93)
        XCTAssertEqual(Spoilers.daysUntil("2026-12-01", today: "2026-12-02"), -1)
    }

    func testDaysUntilCrossesMonthAndYearEnds() {
        XCTAssertEqual(Spoilers.daysUntil("2027-01-01", today: "2026-12-31"), 1)
        XCTAssertEqual(Spoilers.daysUntil("2028-03-01", today: "2028-02-28"), 2) // leap year
    }

    func testCountdownLabel() {
        XCTAssertEqual(Spoilers.countdownLabel("2026-12-02", today: "2026-12-02"), "Out today")
        XCTAssertEqual(Spoilers.countdownLabel("2026-12-03", today: "2026-12-02"), "Tomorrow")
        XCTAssertEqual(Spoilers.countdownLabel("2026-12-18", today: "2026-12-02"), "In 16 days")
        XCTAssertEqual(Spoilers.countdownLabel("2026-12-01", today: "2026-12-02"), "Out now")
    }

    func testTodayISOFormatsTheLocalDate() {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Europe/Amsterdam")!
        let date = calendar.date(from: DateComponents(year: 2026, month: 1, day: 5, hour: 23, minute: 30))!
        XCTAssertEqual(Spoilers.todayISO(date, calendar: calendar), "2026-01-05")
    }

    func testUpcomingSetsDropsReleasedAndSortsSoonestFirstThenByCode() {
        let sets = [set("OP-19", "2027-03-05"), set("ST-38", "2026-12-18"), set("OP-18", "2026-11-20"), set("ST-37", "2026-12-18")]
        XCTAssertEqual(Spoilers.upcomingSets(sets, today: "2026-12-02").map(\.code), ["ST-37", "ST-38", "OP-19"])
    }

    func testUpcomingSetsKeepsASetOnItsReleaseDay() {
        XCTAssertEqual(Spoilers.upcomingSets([set("ST-37", "2026-12-18")], today: "2026-12-18").count, 1)
        XCTAssertEqual(Spoilers.upcomingSets([set("ST-37", "2026-12-18")], today: "2026-12-19").count, 0)
    }

    func testTotalTypesAddsUpTheCardTypes() {
        XCTAssertEqual(Spoilers.totalTypes("126+1 types in total"), 127)
        XCTAssertEqual(Spoilers.totalTypes("16-Cards Booster Pack 88+30 types in total"), 118)
        XCTAssertEqual(Spoilers.totalTypes("67 types in total"), 67)
    }

    func testTotalTypesIsNilWhenNotStated() {
        XCTAssertNil(Spoilers.totalTypes("Constructed Deck x 1 (51 cards), DON!! Cards x 10"))
        XCTAssertNil(Spoilers.totalTypes(nil))
    }

    func testRevealLabel() {
        XCTAssertEqual(Spoilers.revealLabel(set("OP-19", "2027-03-05", contents: "126+1 types in total")), "No cards revealed yet")
        XCTAssertEqual(Spoilers.revealLabel(set("OP-19", "2027-03-05", contents: "126+1 types in total",
                                                cards: [card("OP19-001"), card("OP19-002")])), "2 of 127 cards revealed")
        XCTAssertEqual(Spoilers.revealLabel(set("ST-37", "2026-12-18", cards: [card("ST37-001")])), "1 card revealed")
    }

    private var cards: [SpoilerCard] {
        [
            card("OP19-002", name: "Vegapunk", colors: ["Blue"], traits: ["Egghead", "Scientist"]),
            card("OP19-001", name: "Monkey.D.Luffy", category: "Leader", colors: ["Red", "Green"], effect: "Give up to 1 rested DON!! card."),
            card("OP19-010", name: "Lilith", colors: ["Red"], traits: ["Egghead"]),
        ]
    }

    func testFilterCardsSortsByCardID() {
        XCTAssertEqual(Spoilers.filterCards(cards, query: "").map(\.id), ["OP19-001", "OP19-002", "OP19-010"])
    }

    func testFilterCardsMatchesEveryWord() {
        XCTAssertEqual(Spoilers.filterCards(cards, query: "egghead").map(\.id), ["OP19-002", "OP19-010"])
        XCTAssertEqual(Spoilers.filterCards(cards, query: "EGGHEAD lilith").map(\.id), ["OP19-010"])
        XCTAssertEqual(Spoilers.filterCards(cards, query: "leader don!!").map(\.id), ["OP19-001"])
        XCTAssertEqual(Spoilers.filterCards(cards, query: "op19-002").map(\.id), ["OP19-002"])
    }

    func testFilterCardsByColor() {
        XCTAssertEqual(Spoilers.filterCards(cards, query: "", color: "Red").map(\.id), ["OP19-001", "OP19-010"])
        XCTAssertEqual(Spoilers.filterCards(cards, query: "egghead", color: "Red").map(\.id), ["OP19-010"])
    }

    func testDecodesTheBundledFormat() throws {
        let json = """
        {"generatedAt":"2026-12-02T00:00:00Z","sets":[{"id":"OP19","code":"OP-19","name":"Come In, World","kind":"Booster Pack",
        "releaseDate":"2027-03-05","preReleaseDate":"2027-02-26","price":"USD $4.99 per pack","contents":"126+1 types in total",
        "description":"Egghead!","highlights":["New Leaders"],"images":[{"id":"spoiler-OP19-1","url":"https://x/1.webp"}],
        "url":"https://x","cards":[{"id":"OP19-001","name":"Vegapunk","rarity":"L","category":"Leader","colors":["Blue"],
        "cost":null,"life":5,"power":5000,"counter":null,"attribute":"Special","traits":["Egghead"],"effect":"Draw 1.",
        "trigger":null,"imageURL":"https://x/OP19-001.png"}]},
        {"id":"ST37","code":"ST-37","name":"Deck","kind":"Starter Deck","releaseDate":"2026-12-18","preReleaseDate":null,
         "price":null,"contents":null,"description":null,"highlights":[],"images":[],"url":"https://y","cards":[]}]}
        """
        let store = try SpoilerStore(data: Data(json.utf8))
        XCTAssertEqual(store.dataset.sets.count, 2)
        XCTAssertEqual(store.dataset.sets[0].cards.first?.life, 5)
        XCTAssertNil(store.dataset.sets[0].cards.first?.cost)
        XCTAssertEqual(store.dataset.sets[0].images.first?.id, "spoiler-OP19-1")
        XCTAssertNil(store.dataset.sets[1].preReleaseDate)
    }

    func testBundledSpoilersLoad() {
        XCTAssertNotEqual(SpoilerStore.bundled(.main).dataset.generatedAt, "", "spoilers.json should be bundled with the app")
    }
}
