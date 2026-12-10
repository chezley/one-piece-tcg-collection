import XCTest
@testable import OnePieceTCG

/// Mirrors `web/src/lib/prices.test.ts`: both platforms must show the same prices.
final class PricesTests: XCTestCase {
    private let dataset = PriceDataset(
        source: "TCGplayer", currency: "USD", updated: "2026-12-01", windowDays: 7,
        prices: [
            "EB01-006": PrintingPrice(low: 13.25),
            "EB01-006_p1": PrintingPrice(low: 28),
            "EB01-006_p2": PrintingPrice(low: 1720.48),
            "EB01-006_p3": PrintingPrice(),
        ],
        cardmarket: PriceList(source: "Cardmarket", currency: "EUR", prices: [
            "EB01-006": PrintingPrice(price: 10.82),
            "OP01-001": PrintingPrice(price: 2),
            "EB01-006_p2": PrintingPrice(low: 1499),
        ])
    )

    func testFormatsAmountsWithTwoDecimalsAndThousandsSeparators() {
        XCTAssertEqual(Prices.format(13.25, currency: "USD"), "$13.25")
        XCTAssertEqual(Prices.format(0.1, currency: "USD"), "$0.10")
        XCTAssertEqual(Prices.format(1234567.891, currency: "USD"), "$1,234,567.89")
        XCTAssertEqual(Prices.format(5, currency: "EUR"), "€5.00")
        XCTAssertEqual(Prices.format(5, currency: "CHF"), "5.00 CHF")
    }

    func testLooksPricesUpPerPrinting() {
        XCTAssertEqual(Prices.price(dataset.tcgplayer, "EB01-006"), PrintingPrice(low: 13.25))
        XCTAssertNil(Prices.price(dataset.tcgplayer, "EB01-006_p3"))
        XCTAssertNil(Prices.price(dataset.tcgplayer, "EB01-006_r1"))
        XCTAssertEqual(Prices.price(dataset.cardmarket, "EB01-006"), PrintingPrice(price: 10.82))
        XCTAssertNil(Prices.price(nil, "EB01-006"))
    }

    func testListsOnlyTheTCGplayerLowestPrice() {
        XCTAssertEqual(Prices.lines(dataset, "EB01-006"), ["Low $13.25"])
        XCTAssertEqual(Prices.lines(dataset, "EB01-006", market: .tcgplayer), ["Low $13.25"])
        XCTAssertEqual(Prices.lines(dataset, "EB01-006_p1"), ["Low $28.00"])
        XCTAssertEqual(Prices.lines(dataset, "EB01-006_p2"), ["Low $1,720.48"])
        XCTAssertEqual(Prices.lines(dataset, "EB01-006_r1"), [])
    }

    func testShowsCardmarketPricesWhenCardmarketIsPickedElseLabelledTCGplayerOnes() {
        XCTAssertEqual(Prices.lines(dataset, "EB01-006", market: .cardmarket), ["Price €10.82"])
        XCTAssertEqual(Prices.lines(dataset, "OP01-001", market: .cardmarket), ["Price €2.00"])
        XCTAssertEqual(Prices.lines(dataset, "EB01-006_p2", market: .cardmarket), ["Low €1,499.00"])
        XCTAssertEqual(Prices.lines(dataset, "EB01-006_p1", market: .cardmarket), ["Low $28.00", "TCGplayer"])
        XCTAssertEqual(Prices.lines(dataset, "EB01-006_r1", market: .cardmarket), [])
        var noCardmarket = dataset
        noCardmarket.cardmarket = nil
        XCTAssertEqual(Prices.lines(noCardmarket, "EB01-006", market: .cardmarket), ["Low $13.25", "TCGplayer"])
    }

    func testDecodesThePriceFileAndPrefersTheNewerCopy() throws {
        let json = #"{"source":"TCGplayer","currency":"USD","updated":"2026-12-01","windowDays":7,"prices":{"OP01-120":{"low":1.5,"avg7":2}}}"#
        let store = try PriceStore(data: Data(json.utf8))
        XCTAssertEqual(store.lines("OP01-120"), ["Low $1.50"])
        XCTAssertNil(store.dataset.cardmarket)
        let withCardmarket = #"{"source":"TCGplayer","currency":"USD","updated":"2026-12-01","windowDays":7,"prices":{},"cardmarket":{"source":"Cardmarket","currency":"EUR","prices":{"OP01-120":{"price":4.86,"avg7":4.9}}}}"#
        let cm = try PriceStore(data: Data(withCardmarket.utf8))
        XCTAssertEqual(cm.lines("OP01-120", market: .cardmarket), ["Price €4.86"])
        var older = store.dataset
        older.updated = "2026-11-30"
        XCTAssertEqual(PriceStore.preferred(cached: older, bundled: store.dataset), store.dataset)
        XCTAssertEqual(PriceStore.preferred(cached: store.dataset, bundled: older), store.dataset)
        XCTAssertEqual(PriceStore.preferred(cached: nil, bundled: older), older)
    }

    func testAddsTheBuyLinksFileToThePrices() throws {
        let json = #"{"updated":"2026-12-02","links":{"OP15-118_p2":{"cardmarket":"Adventure-on-Kamis-Island/Enel-OP15-118-V3","tcgplayer":685479}}}"#
        let file = try XCTUnwrap(PriceStore.decodeLinks(Data(json.utf8)))
        let withFile = Prices.withLinks(dataset, file)
        XCTAssertEqual(withFile.links?["OP15-118_p2"], PrintingLinks(cardmarket: "Adventure-on-Kamis-Island/Enel-OP15-118-V3", tcgplayer: 685479))
        XCTAssertEqual(QuickBuy.productURL(.tcgplayer, "OP15-118_p2", links: withFile.links)?.absoluteString, "https://www.tcgplayer.com/product/685479")
        XCTAssertEqual(withFile.prices, dataset.prices)
        XCTAssertEqual(Prices.withLinks(dataset, nil), dataset)
        XCTAssertNil(PriceStore.decodeLinks(Data(#"{"updated":"2026-12-02"}"#.utf8)))
        XCTAssertNil(dataset.links)
        let older = LinksFile(updated: "2026-12-01", links: [:])
        XCTAssertEqual(PriceStore.preferredLinks(cached: older, bundled: file), file)
        XCTAssertEqual(PriceStore.preferredLinks(cached: file, bundled: older), file)
        XCTAssertEqual(PriceStore.preferredLinks(cached: nil, bundled: older), older)
    }

    func testDownloadsFromProductionWebsite() {
        // GitHub Pages is off; production is the Cloudflare Worker on logposedeck.com.
        XCTAssertEqual(PriceStore.remoteURL.absoluteString, "https://logposedeck.com/data/prices.json")
        XCTAssertEqual(PriceStore.linksRemoteURL.absoluteString, "https://logposedeck.com/data/links.json")
    }

    func testBundledPricesLoad() {
        XCTAssertFalse(PriceStore.bundled(.main).dataset.prices.isEmpty, "prices.json should be bundled with the app")
    }
}
