import XCTest
@testable import OnePieceTCG

/// Mirrors `web/src/lib/priceHistory.test.ts`: both platforms must chart the same values.
/// Day 0 is 2026-11-30, the last day 2026-12-09 (day 9).
final class PriceHistoryTests: XCTestCase {
    private let file = PriceHistoryFile(
        updated: "2026-12-09",
        start: "2026-11-30",
        tcgplayer: MarketHistory(currency: "USD", prices: [
            "A": [0, 1000, 3, 1200, 8, 1500],
            "B": [0, 200, 5, 100],
            "C": [2, 50, 6, 0],
            "D": [0, 300],
        ]),
        cardmarket: MarketHistory(currency: "EUR", prices: [
            "A": [1, 900, 9, 800],
        ])
    )

    func testConvertsDatesToDayNumbersAndBack() {
        XCTAssertEqual(PriceHistory.dayNumber("1970-01-01"), 0)
        XCTAssertEqual(PriceHistory.dayNumber("2026-11-30"), 20787)
        XCTAssertEqual(PriceHistory.dayNumber("2024-03-01") - PriceHistory.dayNumber("2024-02-28"), 2)
        XCTAssertEqual(PriceHistory.isoDate(20787), "2026-11-30")
        XCTAssertEqual(PriceHistory.isoDate(PriceHistory.dayNumber("2027-01-01") - 1), "2026-12-31")
        XCTAssertEqual(PriceHistory.isoDate(PriceHistory.dayNumber("2000-02-29")), "2000-02-29")
    }

    func testReadsThePriceOnADay() {
        let a = file.tcgplayer!.prices["A"]
        XCTAssertEqual(PriceHistory.centsOnDay(a, 0), 1000)
        XCTAssertEqual(PriceHistory.centsOnDay(a, 2), 1000)
        XCTAssertEqual(PriceHistory.centsOnDay(a, 3), 1200)
        XCTAssertEqual(PriceHistory.centsOnDay(a, 9), 1500)
        let c = file.tcgplayer!.prices["C"]
        XCTAssertNil(PriceHistory.centsOnDay(c, 1))
        XCTAssertEqual(PriceHistory.centsOnDay(c, 2), 50)
        XCTAssertNil(PriceHistory.centsOnDay(c, 6))
        XCTAssertNil(PriceHistory.centsOnDay(nil, 3))
    }

    func testChartsOnePrintingOverARange() throws {
        let h = try XCTUnwrap(PriceHistory.printingHistory(file, "A", market: .tcgplayer, days: 7))
        XCTAssertEqual(h.currency, "USD")
        XCTAssertEqual(h.market, .tcgplayer)
        XCTAssertEqual(h.points.map(\.date), [
            "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06", "2026-12-07", "2026-12-08", "2026-12-09",
        ])
        XCTAssertEqual(h.points.map(\.value), [12, 12, 12, 12, 12, 15, 15])
        XCTAssertEqual(PriceHistory.printingHistory(file, "A", market: .tcgplayer, days: 365)?.points.count, 10)
        XCTAssertEqual(PriceHistory.printingHistory(file, "C", market: .tcgplayer, days: 365)?.points.map(\.value),
                       [nil, nil, 0.5, 0.5, 0.5, 0.5, nil, nil, nil, nil])
        XCTAssertNil(PriceHistory.printingHistory(file, "C", market: .tcgplayer, days: 3))
        XCTAssertNil(PriceHistory.printingHistory(file, "Z", market: .tcgplayer, days: 30))
    }

    func testUsesCardmarketFromItsOwnFirstDayFallingBackToTCGplayer() throws {
        let cm = try XCTUnwrap(PriceHistory.printingHistory(file, "A", market: .cardmarket, days: 365))
        XCTAssertEqual(cm.currency, "EUR")
        XCTAssertEqual(cm.market, .cardmarket)
        XCTAssertEqual(cm.points.first, PricePoint(date: "2026-12-01", value: 9))
        XCTAssertEqual(cm.points.last, PricePoint(date: "2026-12-09", value: 8))
        let fallback = try XCTUnwrap(PriceHistory.printingHistory(file, "B", market: .cardmarket, days: 7))
        XCTAssertEqual(fallback.market, .tcgplayer)
        XCTAssertEqual(fallback.currency, "USD")
    }

    func testSumsTheCollectionValuePerDay() throws {
        let v = try XCTUnwrap(PriceHistory.collectionValue(file, ownedByPrinting: ["A": 2, "B": 3, "C": 1, "X": 4, "D": 0], market: .tcgplayer, days: 7))
        XCTAssertEqual(v.currency, "USD")
        XCTAssertEqual(v.points.map(\.value), [30.5, 30.5, 27.5, 27, 27, 33, 33])
        XCTAssertEqual(v.points.first?.date, "2026-12-03")
        XCTAssertEqual(v.unpriced, 5)
    }

    func testCountsAPrintingAtItsFirstPriceBeforeItsHistoryStarts() {
        let late = PriceHistoryFile(updated: "2026-12-05", start: "2026-11-30",
                                    tcgplayer: MarketHistory(currency: "USD", prices: ["A": [0, 100], "E": [3, 400, 4, 500]]))
        XCTAssertEqual(PriceHistory.collectionValue(late, ownedByPrinting: ["A": 1, "E": 1], market: .tcgplayer, days: 365)?.points.map(\.value),
                       [5, 5, 5, 5, 6, 6])
        XCTAssertEqual(PriceHistory.printingHistory(late, "E", market: .tcgplayer, days: 365)?.points.map(\.value),
                       [nil, nil, nil, 4, 5, 5])
    }

    func testNeverMixesCurrencies() throws {
        let v = try XCTUnwrap(PriceHistory.collectionValue(file, ownedByPrinting: ["A": 1, "B": 1], market: .cardmarket, days: 30))
        XCTAssertEqual(v.currency, "EUR")
        XCTAssertEqual(v.points.count, 9)
        XCTAssertEqual(v.points.map(\.value), [9, 9, 9, 9, 9, 9, 9, 9, 8])
        XCTAssertEqual(v.unpriced, 1)
    }

    func testHasNoChartWithoutHistory() {
        XCTAssertNil(PriceHistory.collectionValue(.empty, ownedByPrinting: ["A": 1], market: .tcgplayer, days: 7))
        var noCardmarket = file
        noCardmarket.cardmarket = nil
        XCTAssertNil(PriceHistory.collectionValue(noCardmarket, ownedByPrinting: ["A": 1], market: .cardmarket, days: 7))
        XCTAssertNil(PriceHistory.printingHistory(.empty, "A", market: .tcgplayer, days: 7))
    }

    func testFindsTheWeeksBiggestRisersAndFallersAmongOwnedCards() throws {
        let m = try XCTUnwrap(PriceHistory.movers(file, ownedByPrinting: ["A": 2, "B": 3, "C": 1, "D": 1, "X": 1], market: .tcgplayer))
        XCTAssertEqual(m.currency, "USD")
        XCTAssertEqual(m.risers, [Mover(printing: "A", copies: 2, from: 10, to: 15, change: 5, percent: 50)])
        XCTAssertEqual(m.fallers, [Mover(printing: "B", copies: 3, from: 2, to: 1, change: -1, percent: -50)])
        let tied = PriceHistoryFile(updated: "2026-12-07", start: "2026-11-30", tcgplayer: MarketHistory(currency: "USD", prices: [
            "P": [0, 100, 7, 200], "Q": [0, 1000, 7, 1100], "R": [0, 300, 7, 600], "S": [0, 50, 7, 150],
        ]))
        let ranked = try XCTUnwrap(PriceHistory.movers(tied, ownedByPrinting: ["P": 1, "Q": 1, "R": 1, "S": 1], market: .tcgplayer, days: 7, limit: 3))
        XCTAssertEqual(ranked.risers.map(\.printing), ["R", "S", "P"])
        XCTAssertEqual(ranked.fallers, [])
    }

    func testFormatsPercentages() {
        XCTAssertEqual(PriceHistory.formatPercent(50), "+50%")
        XCTAssertEqual(PriceHistory.formatPercent(-2.5), "-3%")
        XCTAssertEqual(PriceHistory.formatPercent(2.5), "+3%")
        XCTAssertEqual(PriceHistory.formatPercent(0.4), "0%")
        XCTAssertEqual(PriceHistory.formatPercent(-0.4), "0%")
    }

    func testDecodesTheBundledFormat() throws {
        let json = #"{"updated":"2026-12-06","start":"2026-11-30","tcgplayer":{"currency":"USD","prices":{"A":[0,15,5,24]}}}"#
        let decoded = try XCTUnwrap(PriceHistoryStore.decode(Data(json.utf8)))
        XCTAssertEqual(decoded.tcgplayer?.prices["A"], [0, 15, 5, 24])
        XCTAssertNil(decoded.cardmarket)
        XCTAssertEqual(PriceHistoryStore.preferred(cached: decoded, bundled: nil), decoded)
        XCTAssertEqual(PriceHistoryStore.preferred(cached: nil, bundled: nil), .empty)
    }
}
