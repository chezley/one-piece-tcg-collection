import XCTest
@testable import OnePieceTCG

/// Mirrors `web/src/lib/prices.test.ts`: both platforms must show the same prices.
final class PricesTests: XCTestCase {
    private let dataset = PriceDataset(
        source: "TCGplayer", currency: "USD", updated: "2026-12-01", windowDays: 7,
        prices: [
            "EB01-006": PrintingPrice(low: 13.25, avg7: 22.1),
            "EB01-006_p1": PrintingPrice(low: 28),
            "EB01-006_p2": PrintingPrice(avg7: 1720.48),
            "EB01-006_p3": PrintingPrice(),
        ]
    )

    func testFormatsAmountsWithTwoDecimalsAndThousandsSeparators() {
        XCTAssertEqual(Prices.format(13.25, currency: "USD"), "$13.25")
        XCTAssertEqual(Prices.format(0.1, currency: "USD"), "$0.10")
        XCTAssertEqual(Prices.format(1234567.891, currency: "USD"), "$1,234,567.89")
        XCTAssertEqual(Prices.format(5, currency: "EUR"), "€5.00")
        XCTAssertEqual(Prices.format(5, currency: "CHF"), "5.00 CHF")
    }

    func testLooksPricesUpPerPrinting() {
        XCTAssertEqual(Prices.price(dataset, "EB01-006"), PrintingPrice(low: 13.25, avg7: 22.1))
        XCTAssertNil(Prices.price(dataset, "EB01-006_p3"))
        XCTAssertNil(Prices.price(dataset, "EB01-006_r1"))
    }

    func testListsTheLowestPriceAndThe7DayAverage() {
        XCTAssertEqual(Prices.lines(dataset, "EB01-006"), ["Low $13.25", "7d avg $22.10"])
        XCTAssertEqual(Prices.lines(dataset, "EB01-006_p1"), ["Low $28.00"])
        XCTAssertEqual(Prices.lines(dataset, "EB01-006_p2"), ["7d avg $1,720.48"])
        XCTAssertEqual(Prices.lines(dataset, "EB01-006_r1"), [])
    }

    func testDecodesThePriceFileAndPrefersTheNewerCopy() throws {
        let json = #"{"source":"TCGplayer","currency":"USD","updated":"2026-12-01","windowDays":7,"prices":{"OP01-120":{"low":1.5,"avg7":2}}}"#
        let store = try PriceStore(data: Data(json.utf8))
        XCTAssertEqual(store.lines("OP01-120"), ["Low $1.50", "7d avg $2.00"])
        var older = store.dataset
        older.updated = "2026-11-30"
        XCTAssertEqual(PriceStore.preferred(cached: older, bundled: store.dataset), store.dataset)
        XCTAssertEqual(PriceStore.preferred(cached: store.dataset, bundled: older), store.dataset)
        XCTAssertEqual(PriceStore.preferred(cached: nil, bundled: older), older)
    }

    func testBundledPricesLoad() {
        XCTAssertFalse(PriceStore.bundled(.main).dataset.prices.isEmpty, "prices.json should be bundled with the app")
    }
}
