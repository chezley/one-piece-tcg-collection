import XCTest
import SwiftData
@testable import OnePieceTCG

/// Mirrors `web/src/lib/quickBuy.test.ts`: both platforms must build the same lists.
final class QuickBuyTests: XCTestCase {
    // SwiftData needs a container for the model types before `Card`s can be created.
    private var container: ModelContainer!

    override func setUp() {
        container = PersistenceController.makeContainer(inMemory: true)
    }

    override func tearDown() {
        container = nil
    }

    private func card(_ id: String, _ name: String, variants: [String] = []) -> Card {
        Card(id: id, name: name, setCode: "OP01", cardNumber: id, rarity: "C", type: "Character", variants: variants)
    }

    // MARK: Printings

    func testPrintingsListStandardThenParallelsThenReprints() {
        XCTAssertEqual(Printings.printings(id: "OP01-025", variants: ["OP01-025_r1", "OP01-025_p2", "OP01-025_p1"]),
                       ["OP01-025", "OP01-025_p1", "OP01-025_p2", "OP01-025_r1"])
        XCTAssertEqual(Printings.printings(id: "X-1", variants: ["X-1_p10", "X-1_p2"]), ["X-1", "X-1_p2", "X-1_p10"])
    }

    func testLabelsAndBaseIDs() {
        XCTAssertEqual(Printings.label("OP01-025"), "Standard")
        XCTAssertEqual(Printings.label("OP01-025_p2"), "Parallel 2")
        XCTAssertEqual(Printings.label("OP01-025_r1"), "Reprint 1")
        XCTAssertEqual(Printings.baseID(of: "OP01-025_p2"), "OP01-025")
        XCTAssertEqual(Printings.baseID(of: "OP01-025"), "OP01-025")
    }

    func testAltArtsAreNamedByRarityNumberingRepeatsInPrintingOrder() {
        let id = "OP01-120"
        let variants = ["OP01-120_p1", "OP01-120_p2", "OP01-120_p3", "OP01-120_p4", "OP01-120_p5", "OP01-120_p6", "OP01-120_p7",
                        "OP01-120_p8", "OP01-120_r1", "OP01-120_r2"]
        let rarities = [
            "OP01-120_p1": "SEC", "OP01-120_p2": "SP", "OP01-120_p3": "UP", "OP01-120_p4": "STP",
            "OP01-120_p5": "UP", "OP01-120_p6": "JDG", "OP01-120_p7": "TR", "OP01-120_p8": "MR", "OP01-120_r2": "MR",
        ]
        let shanks = Card(id: id, name: "Shanks", setCode: "OP01", cardNumber: id, rarity: "SEC",
                          type: "Character", variants: variants, variantRarities: rarities)
        XCTAssertEqual(shanks.variantRarities, rarities)
        XCTAssertEqual(shanks.printingLabel("OP01-120"), "Standard")
        XCTAssertEqual(shanks.printingLabel("OP01-120_p1"), "SEC Alt Art")
        XCTAssertEqual(shanks.printingLabel("OP01-120_p2"), "SP")
        XCTAssertEqual(shanks.printingLabel("OP01-120_p3"), "UP")
        XCTAssertEqual(shanks.printingLabel("OP01-120_p4"), "STP")
        XCTAssertEqual(shanks.printingLabel("OP01-120_p5"), "UP 2")
        XCTAssertEqual(shanks.printingLabel("OP01-120_p6"), "JDG")
        XCTAssertEqual(shanks.printingLabel("OP01-120_p7"), "TR")
        XCTAssertEqual(shanks.printingLabel("OP01-120_p8"), "Manga Rare")
        XCTAssertEqual(shanks.printingLabel("OP01-120_r1"), "Reprint 1")
        XCTAssertEqual(shanks.printingLabel("OP01-120_r2"), "Manga Rare 2")
        XCTAssertEqual(shanks.printingTitle("OP01-120_p8"), "Manga Rare")
        XCTAssertEqual(shanks.printingTitle("OP01-120_p2"), "Special Rare (SP)")
        XCTAssertEqual(shanks.printingTitle("OP01-120_p5"), "Unnumbered Promo (UP 2)")
        XCTAssertEqual(shanks.printingTitle("OP01-120_p1"), "SEC Alt Art")
        XCTAssertEqual(shanks.printingTitle("OP01-120"), "Standard")
        // Older catalogs without rarities fall back to Bandai's numbering.
        let zoro = card("OP01-025", "Roronoa Zoro", variants: ["OP01-025_p1", "OP01-025_p2"])
        XCTAssertEqual(zoro.printingLabel("OP01-025_p2"), "Parallel 2")
        XCTAssertEqual(zoro.printingTitle("OP01-025_p2"), "Parallel 2")
        let line = BuyLine(cardID: "OP01-025", name: "Roronoa Zoro", setCode: "OP01", printingID: "OP01-025_p2", quantity: 1,
                           variants: ["OP01-025_p1", "OP01-025_p2"], variantRarities: ["OP01-025_p2": "SP"])
        XCTAssertEqual(line.artNote, "SP")
    }

    func testReprintsAreNamedAfterTheProductTheyWereReprintedIn() {
        let id = "OP01-078"
        let variants = ["OP01-078_p1", "OP01-078_r1", "OP01-078_r2", "OP01-078_r3", "OP01-078_r4"]
        let reprintSets = ["OP01-078_r1": "ST-23", "OP01-078_r2": "PRB-01", "OP01-078_r3": "PRB-01", "OP01-078_r4": "PRB-02"]
        let hancock = Card(id: id, name: "Boa Hancock", setCode: "OP01", cardNumber: id, rarity: "SR", type: "Character",
                           variants: variants, variantRarities: ["OP01-078_p1": "SR", "OP01-078_r4": "MR"],
                           reprintSets: reprintSets)
        XCTAssertEqual(hancock.reprintSets, reprintSets)
        XCTAssertEqual(hancock.printingLabel("OP01-078_r1"), "ST-23 Reprint")
        XCTAssertEqual(hancock.printingLabel("OP01-078_r2"), "PRB-01 Reprint")
        XCTAssertEqual(hancock.printingLabel("OP01-078_r3"), "PRB-01 Reprint 2")
        // A rarity wins over the product: manga reprints stay "Manga Rare".
        XCTAssertEqual(hancock.printingLabel("OP01-078_r4"), "Manga Rare")
        XCTAssertEqual(hancock.printingTitle("OP01-078_r2"), "PRB-01 Reprint")
        // Only reprints are named after a product.
        XCTAssertEqual(Printings.label("OP01-078_p1", id: id, variants: variants, reprintSets: ["OP01-078_p1": "PRB-01"]),
                       "Parallel 1")
    }

    func testChosenArtOnlyWhenTheCardHasIt() {
        let variants = ["OP01-025_p1", "OP01-025_p2"]
        XCTAssertEqual(Printings.chosen(in: ["OP01-025": "OP01-025_p2"], id: "OP01-025", variants: variants), "OP01-025_p2")
        XCTAssertEqual(Printings.chosen(in: ["OP01-025": "OP01-025_p9"], id: "OP01-025", variants: variants), "OP01-025")
        XCTAssertEqual(Printings.chosen(in: [:], id: "OP01-025", variants: variants), "OP01-025")
    }

    func testPickingStandardArtDropsTheEntry() {
        XCTAssertEqual(Printings.setting([:], cardID: "OP01-025", to: "OP01-025_p1"), ["OP01-025": "OP01-025_p1"])
        XCTAssertEqual(Printings.setting(["OP01-025": "OP01-025_p1"], cardID: "OP01-025", to: "OP01-025"), [:])
    }

    func testPrintingImageURL() {
        let standard = "https://en.onepiece-cardgame.com/images/cardlist/card/OP01-001.png"
        XCTAssertEqual(Printings.imageURL(standard: standard, cardID: "OP01-001", printingID: "OP01-001"), standard)
        XCTAssertEqual(Printings.imageURL(standard: standard, cardID: "OP01-001", printingID: "OP01-001_p1"),
                       "https://en.onepiece-cardgame.com/images/cardlist/card/OP01-001_p1.png")
        XCTAssertNil(Printings.imageURL(standard: nil, cardID: "OP01-001", printingID: "OP01-001_p1"))
    }

    // MARK: Cardmarket

    func testCardmarketVersions() {
        XCTAssertEqual(QuickBuy.cardmarketVersion("OP01-025"), 1)
        XCTAssertEqual(QuickBuy.cardmarketVersion("OP01-025_p1"), 2)
        XCTAssertEqual(QuickBuy.cardmarketVersion("OP01-025_p3"), 4)
        XCTAssertNil(QuickBuy.cardmarketVersion("OP01-025_r1"))
    }

    func testCardmarketLines() {
        func line(_ printing: String, _ quantity: Int) -> BuyLine {
            BuyLine(cardID: "OP01-025", name: "Roronoa Zoro", setCode: "OP01", printingID: printing, quantity: quantity)
        }
        XCTAssertEqual(QuickBuy.cardmarketLine(line("OP01-025_p1", 4)), "4x Roronoa Zoro OP01-025 (V.2)")
        XCTAssertEqual(QuickBuy.cardmarketLine(line("OP01-025", 2)), "2x Roronoa Zoro OP01-025 (V.1)")
        XCTAssertEqual(QuickBuy.cardmarketLine(line("OP01-025_r1", 1)), "1x Roronoa Zoro OP01-025")
    }

    func testCardmarketProductFromLink() {
        let sanji = QuickBuy.cardmarketProduct(PrintingLinks(cardmarket: "Legacy-of-the-Master/Sanji-OP12-070-V2"))
        XCTAssertEqual(sanji?.expansion, "Legacy of the Master")
        XCTAssertEqual(sanji?.version, 2)
        let best = QuickBuy.cardmarketProduct(PrintingLinks(cardmarket: "The-Best/Roronoa-Zoro-OP01-025-V3"))
        XCTAssertEqual(best?.expansion, "The Best")
        XCTAssertEqual(best?.version, 3)
        let plain = QuickBuy.cardmarketProduct(PrintingLinks(cardmarket: "Romance-Dawn/Roronoa-Zoro-OP01-025"))
        XCTAssertEqual(plain?.expansion, "Romance Dawn")
        XCTAssertEqual(plain?.version, 1)
        let enel = QuickBuy.cardmarketProduct(PrintingLinks(cardmarket: "Adventure-on-Kamis-Island/Enel-OP15-118-V3"))
        XCTAssertEqual(enel?.expansion, "Adventure on Kami's Island")
        XCTAssertEqual(enel?.version, 3)
        let shanks = QuickBuy.cardmarketProduct(PrintingLinks(cardmarket: "The-Azure-Seas-Seven/Shanks-OP14-001-V2"))
        XCTAssertEqual(shanks?.expansion, "The Azure Sea's Seven")
        XCTAssertEqual(shanks?.version, 2)
        XCTAssertNil(QuickBuy.cardmarketProduct(PrintingLinks(tcgplayer: 1)))
        XCTAssertNil(QuickBuy.cardmarketProduct(nil))
    }

    func testCardmarketLinesWithLinks() {
        let links = [
            "OP01-025_p1": PrintingLinks(cardmarket: "The-Best/Roronoa-Zoro-OP01-025-V3"),
            "OP01-016": PrintingLinks(cardmarket: "Romance-Dawn/Nami-OP01-016-V1"),
        ]
        let zoro = { (p: String, q: Int) in BuyLine(cardID: "OP01-025", name: "Roronoa Zoro", setCode: "OP01", printingID: p, quantity: q) }
        let nami = BuyLine(cardID: "OP01-016", name: "Nami", setCode: "OP01", printingID: "OP01-016", quantity: 2)
        XCTAssertEqual(QuickBuy.cardmarketLine(zoro("OP01-025_p1", 4), links: links), "4x Roronoa Zoro OP01-025 (V.3) (The Best)")
        XCTAssertEqual(QuickBuy.cardmarketLine(nami, links: links), "2x Nami OP01-016 (V.1) (Romance Dawn)")
        XCTAssertEqual(QuickBuy.cardmarketLine(zoro("OP01-025_p2", 1), links: links), "1x Roronoa Zoro OP01-025 (V.3)")
        XCTAssertEqual(QuickBuy.wantsListText(.cardmarket, [nami], links: links), "2x Nami OP01-016 (V.1) (Romance Dawn)")
    }

    // MARK: TCGplayer

    func testTCGplayerLines() {
        XCTAssertEqual(QuickBuy.tcgplayerLine(BuyLine(cardID: "OP01-025", name: "Roronoa Zoro", setCode: "OP01", printingID: "OP01-025_p2", quantity: 4)),
                       "4 Roronoa Zoro (Parallel) [OP01]")
        XCTAssertEqual(QuickBuy.tcgplayerLine(BuyLine(cardID: "OP01-016", name: "Nami", setCode: "OP01", printingID: "OP01-016", quantity: 2)),
                       "2 Nami [OP01]")
    }

    func testTCGplayerMassEntryURL() throws {
        let lines = [
            BuyLine(cardID: "OP01-001", name: "Roronoa Zoro", setCode: "OP01", printingID: "OP01-001_p1", quantity: 1),
            BuyLine(cardID: "EB01-003", name: "Kid & Killer", setCode: "EB01", printingID: "EB01-003", quantity: 4),
        ]
        let url = try XCTUnwrap(QuickBuy.tcgplayerMassEntryURL(lines))
        let components = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false))
        XCTAssertEqual(components.host, "www.tcgplayer.com")
        XCTAssertEqual(components.path, "/massentry")
        let items = Dictionary(uniqueKeysWithValues: (components.queryItems ?? []).map { ($0.name, $0.value ?? "") })
        XCTAssertEqual(items["productline"], "One Piece Card Game")
        XCTAssertEqual(items["c"], "1 Roronoa Zoro (Parallel) [OP01]||4 Kid & Killer [EB01]")
        XCTAssertFalse(url.absoluteString.contains("+"))
    }

    // MARK: Quick buy

    func testQuickBuyOpensTheMarketplaceChosenInSettings() throws {
        let lines = [BuyLine(cardID: "OP01-016", name: "Nami", setCode: "OP01", printingID: "OP01-016", quantity: 4)]
        XCTAssertEqual(QuickBuy.url(.cardmarket, lines), QuickBuy.cardmarketWantsURL)
        XCTAssertEqual(QuickBuy.url(.tcgplayer, lines), QuickBuy.tcgplayerMassEntryURL(lines))
        XCTAssertEqual(Marketplace.default, .cardmarket)
    }

    // MARK: Product links

    private let enelLinks: [String: PrintingLinks] = [
        "OP15-118_p2": PrintingLinks(cardmarket: "Adventure-on-Kamis-Island/Enel-OP15-118-V3", tcgplayer: 685479),
        "OP15-118": PrintingLinks(cardmarket: "Adventure-on-Kamis-Island/Enel-OP15-118-V1"),
    ]

    func testProductURLOpensTheArtsOwnProductPageWhenThePriceDataLinksIt() {
        XCTAssertEqual(QuickBuy.productURL(.cardmarket, "OP15-118_p2", links: enelLinks)?.absoluteString,
                       "https://www.cardmarket.com/en/OnePiece/Products/Singles/Adventure-on-Kamis-Island/Enel-OP15-118-V3")
        XCTAssertEqual(QuickBuy.productURL(.tcgplayer, "OP15-118_p2", links: enelLinks)?.absoluteString,
                       "https://www.tcgplayer.com/product/685479")
    }

    func testProductURLSearchesForTheCardNumberOtherwise() {
        XCTAssertEqual(QuickBuy.productURL(.tcgplayer, "OP15-118", links: enelLinks)?.absoluteString,
                       "https://www.tcgplayer.com/search/one-piece-card-game/product?productLineName=one-piece-card-game&q=OP15-118")
        XCTAssertEqual(QuickBuy.productURL(.cardmarket, "OP15-118_p1", links: enelLinks)?.absoluteString,
                       "https://www.cardmarket.com/en/OnePiece/Products/Search?searchString=OP15-118")
        XCTAssertEqual(QuickBuy.productURL(.cardmarket, "OP01-025_r1")?.absoluteString,
                       "https://www.cardmarket.com/en/OnePiece/Products/Search?searchString=OP01-025")
    }

    // MARK: Lines

    func testLinesIncludeLeaderAndChosenArt() {
        let leader = card("OP01-001", "Roronoa Zoro", variants: ["OP01-001_p1"])
        let zoro = card("OP01-025", "Roronoa Zoro", variants: ["OP01-025_p1"])
        let nami = card("OP01-016", "Nami")
        let art = ["OP01-025": "OP01-025_p1"]
        func split(_ c: Card, _ n: Int) -> [ArtCopies] {
            Printings.split(art: art, artCopies: [:], id: c.id, variants: c.variants, count: n)
        }
        let lines = QuickBuy.lines(
            leader: (card: leader, split: split(leader, 1)),
            cards: [(card: zoro, split: split(zoro, 4)), (card: nami, split: split(nami, 2))]
        )
        XCTAssertEqual(QuickBuy.wantsListText(.cardmarket, lines),
                       "1x Roronoa Zoro OP01-001 (V.1)\n4x Roronoa Zoro OP01-025 (V.2)\n2x Nami OP01-016 (V.1)")
    }

    func testLinesSubtractOwnedCopies() {
        let leader = card("OP01-001", "Roronoa Zoro")
        let zoro = card("OP01-025", "Roronoa Zoro", variants: ["OP01-025_p1"])
        let nami = card("OP01-016", "Nami")
        let art = ["OP01-025": "OP01-025_p1"]
        func split(_ c: Card, _ n: Int) -> [ArtCopies] {
            Printings.split(art: art, artCopies: [:], id: c.id, variants: c.variants, count: n)
        }
        let lines = QuickBuy.lines(
            leader: (card: leader, split: split(leader, 1)),
            cards: [(card: zoro, split: split(zoro, 4)), (card: nami, split: split(nami, 2))],
            owned: ["OP01-001": 1, "OP01-025": 1, "OP01-016": 5]
        )
        XCTAssertEqual(lines.map(\.cardID), ["OP01-025"])
        XCTAssertEqual(lines.map(\.quantity), [3])
    }

    func testLinesBuyEachArtOfACardMixingArts() {
        let zoro = card("OP01-025", "Roronoa Zoro", variants: ["OP01-025_r1", "OP01-025_p2", "OP01-025_p1"])
        let split = Printings.split(art: [:], artCopies: ["OP01-025_p1": 1, "OP01-025_r1": 1], id: zoro.id,
                                    variants: zoro.variants, count: 4)
        let lines = QuickBuy.lines(leader: nil, cards: [(card: zoro, split: split)])
        XCTAssertEqual(QuickBuy.wantsListText(.cardmarket, lines),
                       "2x Roronoa Zoro OP01-025 (V.1)\n1x Roronoa Zoro OP01-025 (V.2)\n1x Roronoa Zoro OP01-025")
        XCTAssertEqual(Set(lines.map(\.id)).count, 3)
    }

    func testLinesCountOwnedCopiesOfTheSameArtFirstThenAnyOtherArt() {
        let zoro = card("OP01-025", "Roronoa Zoro", variants: ["OP01-025_r1", "OP01-025_p2", "OP01-025_p1"])
        let split = Printings.split(art: [:], artCopies: ["OP01-025_p1": 1, "OP01-025_p2": 1], id: zoro.id,
                                    variants: zoro.variants, count: 4)
        func need(_ owned: [String: Int]) -> [String] {
            QuickBuy.lines(leader: nil, cards: [(card: zoro, split: split)], owned: owned).map { "\($0.printingID)=\($0.quantity)" }
        }
        // Owning the alt art: only the standard copies are left to buy.
        XCTAssertEqual(need(["OP01-025_p1": 1]), ["OP01-025=2", "OP01-025_p2=1"])
        // Owning 3 standard copies: 2 are played, the 3rd covers the first other art.
        XCTAssertEqual(need(["OP01-025": 3]), ["OP01-025_p2=1"])
        // An art the deck doesn't play still counts, from the first line on.
        XCTAssertEqual(need(["OP01-025_r1": 1]), ["OP01-025=1", "OP01-025_p1=1", "OP01-025_p2=1"])
        XCTAssertEqual(need(["OP01-025_r1": 9]), [])
        // Another card's copies don't count.
        XCTAssertEqual(need(["OP01-016": 4]), ["OP01-025=2", "OP01-025_p1=1", "OP01-025_p2=1"])
    }

    // MARK: Mixing arts (same cases as web/src/lib/quickBuy.test.ts)

    // 4x Edward Newgate: 2x Standard, 1x TR, 1x SP.
    private let newgateID = "OP17-040"
    private let newgateVariants = ["OP17-040_p1", "OP17-040_p2", "OP17-040_p3"]
    private let mixed = ["OP17-040_p2": 1, "OP17-040_p3": 1]

    private func newgateSplit(art: [String: String] = [:], _ artCopies: [String: Int], _ count: Int) -> [ArtCopies] {
        Printings.split(art: art, artCopies: artCopies, id: newgateID, variants: newgateVariants, count: count)
    }

    private func newgate() -> Card {
        Card(id: newgateID, name: "Edward.Newgate", setCode: "OP17", cardNumber: newgateID, rarity: "SR", type: "Character",
             variants: newgateVariants, variantRarities: ["OP17-040_p1": "SR", "OP17-040_p2": "SP", "OP17-040_p3": "TR"])
    }

    func testSplitsCopiesAcrossArtsTheMainArtTakingTheRest() {
        XCTAssertEqual(newgateSplit([:], 4), [ArtCopies(printing: "OP17-040", copies: 4)])
        XCTAssertEqual(newgateSplit(art: ["OP17-040": "OP17-040_p2"], [:], 4), [ArtCopies(printing: "OP17-040_p2", copies: 4)])
        XCTAssertEqual(newgateSplit(mixed, 4), [
            ArtCopies(printing: "OP17-040", copies: 2),
            ArtCopies(printing: "OP17-040_p2", copies: 1),
            ArtCopies(printing: "OP17-040_p3", copies: 1),
        ])
        // The main art can be an alt art, and the standard art one of the others.
        XCTAssertEqual(newgateSplit(art: ["OP17-040": "OP17-040_p3"], ["OP17-040": 1], 4), [
            ArtCopies(printing: "OP17-040", copies: 1),
            ArtCopies(printing: "OP17-040_p3", copies: 3),
        ])
        XCTAssertEqual(newgateSplit(mixed, 0), [])
    }

    func testRemovedCopiesComeFromTheMainArtFirstThenTheLastArts() {
        XCTAssertEqual(newgateSplit(mixed, 2), [
            ArtCopies(printing: "OP17-040_p2", copies: 1),
            ArtCopies(printing: "OP17-040_p3", copies: 1),
        ])
        XCTAssertEqual(newgateSplit(mixed, 1), [ArtCopies(printing: "OP17-040_p2", copies: 1)])
    }

    func testSplitIgnoresArtsTheCardDoesNotHaveAndTheMainArtListedAsAnother() {
        XCTAssertEqual(newgateSplit(["OP17-040_p9": 2, "OP17-040": 3, "OP01-001_p1": 1], 4),
                       [ArtCopies(printing: "OP17-040", copies: 4)])
    }

    func testStepsCopiesBetweenTheMainArtAndAnotherArt() {
        let card = newgate()
        func step(_ copies: [String: Int], _ printing: String, _ delta: Int, count: Int = 4) -> [String: Int] {
            Printings.stepped(art: [:], artCopies: copies, id: newgateID, variants: newgateVariants, count: count,
                              printing: printing, delta: delta)
        }
        var copies: [String: Int] = [:]
        copies = step(copies, "OP17-040_p3", 1)
        copies = step(copies, "OP17-040_p2", 1)
        XCTAssertEqual(copies, mixed)
        XCTAssertEqual(Printings.summary(newgateSplit(copies, 4), id: newgateID, label: card.printingLabel),
                       "2× Standard · 1× SP · 1× TR")
        // Back to the main art: the entry goes away.
        XCTAssertEqual(step(copies, "OP17-040_p2", -1), ["OP17-040_p3": 1])
    }

    func testStepsOnlyWhileThereAreCopiesToMove() {
        func can(_ copies: [String: Int], _ printing: String, _ delta: Int) -> Bool {
            Printings.canStep(art: [:], artCopies: copies, id: newgateID, variants: newgateVariants, count: 4,
                              printing: printing, delta: delta)
        }
        let full = ["OP17-040_p2": 4]
        XCTAssertFalse(can(full, "OP17-040_p3", 1))
        XCTAssertEqual(Printings.stepped(art: [:], artCopies: full, id: newgateID, variants: newgateVariants, count: 4,
                                         printing: "OP17-040_p3", delta: 1), full)
        XCTAssertTrue(can(full, "OP17-040_p2", -1))
        XCTAssertFalse(can(full, "OP17-040_p3", -1))
        // The main art has no stepper of its own.
        XCTAssertFalse(can([:], "OP17-040", 1))
        XCTAssertFalse(can([:], "OP17-040_p9", 1))
    }

    func testSteppingRewritesCopiesDroppedByRemovingCards() {
        // 2 copies left: the deck plays 2 SP and no TR. Stepping SP down frees a
        // copy for the main art; the TR copies cut earlier don't come back.
        XCTAssertEqual(Printings.stepped(art: [:], artCopies: ["OP17-040_p2": 2, "OP17-040_p3": 2], id: newgateID,
                                         variants: newgateVariants, count: 2, printing: "OP17-040_p2", delta: -1),
                       ["OP17-040_p2": 1])
    }

    func testRemovingCopiesClearsOneCardOnly() {
        XCTAssertEqual(Printings.removingCopies(["OP17-040_p2": 1, "OP17-040": 1, "OP01-025_p1": 2], cardID: "OP17-040"),
                       ["OP01-025_p1": 2])
        XCTAssertEqual(Printings.removingCopies([:], cardID: "OP17-040"), [:])
    }

    func testSummaryForTheArtButton() {
        let card = newgate()
        XCTAssertNil(Printings.summary(newgateSplit([:], 4), id: newgateID, label: card.printingLabel))
        XCTAssertEqual(Printings.summary(newgateSplit(art: ["OP17-040": "OP17-040_p3"], [:], 4), id: newgateID,
                                         label: card.printingLabel), "TR")
        XCTAssertNil(Printings.summary([], id: newgateID, label: card.printingLabel))
    }
}
