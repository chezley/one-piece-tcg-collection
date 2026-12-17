import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/spoilers.test.ts. (`spoilerAsCard` is web-only:
// the app shows a `SpoilerCard` directly.)
final class SpoilersTests: XCTestCase {
    private func card(_ id: String, name: String? = nil, category: String = "Character", colors: [String] = ["Red"],
                      traits: [String] = [], effect: String? = nil, source: String? = nil) -> SpoilerCard {
        SpoilerCard(id: id, name: name ?? id, rarity: "C", category: category, colors: colors,
                    cost: 1, power: 2000, counter: 1000, traits: traits, effect: effect, source: source)
    }

    private func set(_ code: String, _ releaseDate: String, kind: String = "Booster Pack", contents: String? = nil, url: String = "https://example.com",
                     revealURL: String? = nil, cardListURL: String? = nil, communityURL: String? = nil,
                     kaizokuURL: String? = nil, cards: [SpoilerCard] = [], reveals: [SpoilerReveal]? = nil) -> SpoilerSet {
        SpoilerSet(id: code.replacingOccurrences(of: "-", with: ""), code: code, name: code, kind: kind,
                   releaseDate: releaseDate, contents: contents, url: url, revealURL: revealURL,
                   cardListURL: cardListURL, communityURL: communityURL, kaizokuURL: kaizokuURL, cards: cards, reveals: reveals)
    }

    private func reveal(_ id: String, _ name: String, _ caption: String? = nil) -> SpoilerReveal {
        SpoilerReveal(id: id, name: name, caption: caption, image: SpoilerImage(id: "reveal-\(id)", url: "https://x/\(id).webp"))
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

    func testCardListMergesCardListCardsAndRevealsByNumberSorted() {
        let s = set("OP-19", "2027-03-05",
                    cards: [card("OP19-010", name: "Lilith"), card("OP19-002", name: "Vegapunk")],
                    reveals: [reveal("OP19-002", "Vegapunk", "New Leader!"), reveal("OP19-001", "Monkey.D.Luffy")])
        let list = Spoilers.cardList(s)
        XCTAssertEqual(list.map(\.id), ["OP19-001", "OP19-002", "OP19-010"])
        XCTAssertNil(list[0].card)
        XCTAssertEqual(list[0].reveal?.name, "Monkey.D.Luffy")
        XCTAssertEqual(list[1].card?.name, "Vegapunk")
        XCTAssertEqual(list[1].reveal?.caption, "New Leader!")
        XCTAssertNil(list[2].reveal)
    }

    func testCardListWorksWithoutReveals() {
        XCTAssertEqual(Spoilers.cardList(set("OP-19", "2027-03-05", cards: [card("OP19-001")])).map(\.id), ["OP19-001"])
        XCTAssertEqual(Spoilers.cardList(set("OP-19", "2027-03-05")), [])
    }

    func testRevealLabelCountsRevealSiteCardsOnceEach() {
        let s = set("OP-19", "2027-03-05", contents: "126+1 types in total",
                    cards: [card("OP19-002")], reveals: [reveal("OP19-002", "Vegapunk"), reveal("OP19-001", "Luffy")])
        XCTAssertEqual(Spoilers.revealLabel(s), "2 of 127 cards revealed")
    }

    func testSetLinksAddTheCommunitySpoilerPageLastWhenItsCardsAreUsed() {
        let s = set("ST-37", "2026-12-18", url: "https://p", communityURL: "https://www.optcg.gg/spoilers")
        XCTAssertEqual(Spoilers.setLinks(s), [
            SpoilerLink(label: "Official product page", url: "https://p"),
            SpoilerLink(label: "Spoilers on OPTCG.GG", url: "https://www.optcg.gg/spoilers"),
        ])
    }

    func testSetLinksListCardKaizokuBeforeOPTCGGGWhenBothAreUsed() {
        let s = set("EB-06", "2027-01-29", url: "https://p", communityURL: "https://www.optcg.gg/spoilers",
                    kaizokuURL: "https://www.cardkaizoku.com/spoilers/eb06")
        XCTAssertEqual(Spoilers.setLinks(s), [
            SpoilerLink(label: "Official product page", url: "https://p"),
            SpoilerLink(label: "Spoilers on Card Kaizoku", url: "https://www.cardkaizoku.com/spoilers/eb06"),
            SpoilerLink(label: "Spoilers on OPTCG.GG", url: "https://www.optcg.gg/spoilers"),
        ])
    }

    func testSetLinksListRevealSiteAndCardListThenProductPage() {
        let s = set("OP-19", "2027-03-05", url: "https://p", revealURL: "https://r", cardListURL: "https://c")
        XCTAssertEqual(Spoilers.setLinks(s), [
            SpoilerLink(label: "Bandai's reveal site", url: "https://r"),
            SpoilerLink(label: "Bandai's card list", url: "https://c"),
            SpoilerLink(label: "Official product page", url: "https://p"),
        ])
    }

    func testSetLinksAlwaysHaveTheProductPage() {
        XCTAssertEqual(Spoilers.setLinks(set("OP-19", "2027-03-05", url: "https://p")),
                       [SpoilerLink(label: "Official product page", url: "https://p")])
    }

    func testSourceNameNamesUnofficialSourcesAndIsNilForBandaiData() {
        XCTAssertEqual(Spoilers.sourceName(card("ST37-001", source: "optcg.gg")), "OPTCG.GG")
        XCTAssertEqual(Spoilers.sourceName(card("EB06-002", source: "cardkaizoku.com")), "Card Kaizoku")
        XCTAssertEqual(Spoilers.sourceName(card("ST37-001", source: "other.site")), "other.site")
        XCTAssertNil(Spoilers.sourceName(card("ST37-001")))
        XCTAssertNil(Spoilers.sourceName(nil))
    }

    private var entries: [SpoilerEntry] {
        Spoilers.cardList(set("OP-19", "2027-03-05", cards: [
            card("OP19-002", name: "Vegapunk", colors: ["Blue"], traits: ["Egghead", "Scientist"]),
            card("OP19-001", name: "Monkey.D.Luffy", category: "Leader", colors: ["Red", "Green"], effect: "Give up to 1 rested DON!! card."),
            card("OP19-010", name: "Lilith", colors: ["Red"], traits: ["Egghead"]),
        ], reveals: [reveal("OP19-020", "Sentomaru", "Super Alt-Art Card!")]))
    }

    func testFilterCardListKeepsTheListOrder() {
        XCTAssertEqual(Spoilers.filterCardList(entries, query: "").map(\.id), ["OP19-001", "OP19-002", "OP19-010", "OP19-020"])
    }

    func testFilterCardListMatchesEveryWord() {
        XCTAssertEqual(Spoilers.filterCardList(entries, query: "egghead").map(\.id), ["OP19-002", "OP19-010"])
        XCTAssertEqual(Spoilers.filterCardList(entries, query: "EGGHEAD lilith").map(\.id), ["OP19-010"])
        XCTAssertEqual(Spoilers.filterCardList(entries, query: "leader don!!").map(\.id), ["OP19-001"])
        XCTAssertEqual(Spoilers.filterCardList(entries, query: "op19-002").map(\.id), ["OP19-002"])
        XCTAssertEqual(Spoilers.filterCardList(entries, query: "alt-art").map(\.id), ["OP19-020"])
    }

    func testFilterCardListByColorLeavesOutRevealOnlyCards() {
        XCTAssertEqual(Spoilers.filterCardList(entries, query: "", color: "Red").map(\.id), ["OP19-001", "OP19-010"])
        XCTAssertEqual(Spoilers.filterCardList(entries, query: "egghead", color: "Red").map(\.id), ["OP19-010"])
    }

    private let allColors = ["Red", "Green", "Blue", "Purple", "Black", "Yellow"]

    func testFilterColorsOffersOnlyAStarterDecksLeaderColorsInTheUsualOrder() {
        let deck = set("ST-38", "2027-01-16", kind: "Starter Deck", cards: [
            card("ST38-002", colors: ["Blue"]), card("ST38-001", category: "Leader", colors: ["Black", "Blue"]),
        ])
        XCTAssertEqual(Spoilers.filterColors(deck), ["Blue", "Black"])
    }

    func testFilterColorsOffersEveryColorBeforeAStarterDecksLeaderIsRevealed() {
        XCTAssertEqual(Spoilers.filterColors(set("ST-38", "2027-01-16", kind: "Starter Deck", cards: [card("ST38-002")])), allColors)
    }

    func testFilterColorsOffersEveryColorForOtherSets() {
        XCTAssertEqual(Spoilers.filterColors(set("EB-06", "2027-02-20", kind: "Extra Booster",
                                                 cards: [card("EB06-001", category: "Leader", colors: ["Red", "Black"])])), allColors)
    }

    func testDecodesTheBundledFormat() throws {
        let json = """
        {"generatedAt":"2026-12-02T00:00:00Z","sets":[{"id":"OP19","code":"OP-19","name":"Come In, World","kind":"Booster Pack",
        "releaseDate":"2027-03-05","preReleaseDate":"2027-02-26","price":"USD $4.99 per pack","contents":"126+1 types in total",
        "description":"Egghead!","highlights":["New Leaders"],"images":[{"id":"spoiler-OP19-1","url":"https://x/1.webp"}],
        "url":"https://x","revealURL":"https://r","cardListURL":null,
        "reveals":[{"id":"OP19-002","name":"Lilith","caption":null,"image":{"id":"reveal-OP19-002","url":"https://x/2.webp"}}],
        "cards":[{"id":"OP19-001","name":"Vegapunk","rarity":"L","category":"Leader","colors":["Blue"],
        "cost":null,"life":5,"power":5000,"counter":null,"attribute":"Special","traits":["Egghead"],"effect":"Draw 1.",
        "trigger":null,"imageURL":"https://x/OP19-001.png"}]},
        {"id":"ST37","code":"ST-37","name":"Deck","kind":"Starter Deck","releaseDate":"2026-12-18","preReleaseDate":null,
         "price":null,"contents":null,"description":null,"highlights":[],"images":[],"url":"https://y",
         "communityURL":"https://www.optcg.gg/spoilers","kaizokuURL":"https://www.cardkaizoku.com/spoilers/st37",
         "cards":[{"id":"ST37-001","name":"Nami","rarity":"L","category":"Leader","colors":["Blue"],"cost":null,"life":4,
         "power":5000,"counter":null,"attribute":null,"traits":[],"effect":null,"trigger":null,"imageURL":null,
         "source":"optcg.gg","sourceURL":"https://www.optcg.gg/products/cards/ST37-001"}]}]}
        """
        let store = try SpoilerStore(data: Data(json.utf8))
        XCTAssertEqual(store.dataset.sets.count, 2)
        XCTAssertEqual(store.dataset.sets[0].cards.first?.life, 5)
        XCTAssertNil(store.dataset.sets[0].cards.first?.cost)
        XCTAssertEqual(store.dataset.sets[0].images.first?.id, "spoiler-OP19-1")
        XCTAssertNil(store.dataset.sets[1].preReleaseDate)
        XCTAssertEqual(store.dataset.sets[0].revealURL, "https://r")
        XCTAssertEqual(store.dataset.sets[0].reveals?.first?.image?.id, "reveal-OP19-002")
        // Data from before reveal sites were tracked has no revealURL / cardListURL / reveals.
        XCTAssertNil(store.dataset.sets[1].revealURL)
        XCTAssertNil(store.dataset.sets[1].reveals)
        // Unofficial spoilers carry their source; Bandai's cards and older data have none.
        XCTAssertNil(store.dataset.sets[0].communityURL)
        XCTAssertNil(store.dataset.sets[0].cards.first?.source)
        XCTAssertEqual(store.dataset.sets[1].communityURL, "https://www.optcg.gg/spoilers")
        XCTAssertNil(store.dataset.sets[0].kaizokuURL)
        XCTAssertEqual(store.dataset.sets[1].kaizokuURL, "https://www.cardkaizoku.com/spoilers/st37")
        XCTAssertEqual(store.dataset.sets[1].cards.first?.source, "optcg.gg")
        XCTAssertEqual(store.dataset.sets[1].cards.first?.sourceURL, "https://www.optcg.gg/products/cards/ST37-001")
    }

    func testBundledSpoilersLoad() {
        XCTAssertNotEqual(SpoilerStore.bundled(.main).dataset.generatedAt, "", "spoilers.json should be bundled with the app")
    }
}
