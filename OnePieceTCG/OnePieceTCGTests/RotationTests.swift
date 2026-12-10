import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/rotation.test.ts.
final class RotationTests: XCTestCase {
    private func day(_ y: Int, _ m: Int, _ d: Int) -> Date {
        Calendar.current.date(from: DateComponents(year: y, month: m, day: d))!
    }

    private var today: Date { day(2026, 12, 10) }

    private let blocks: [String: Int] = [
        "OP01-001": 1, // Roronoa Zoro
        "OP01-004": 1,
        "OP01-016": 1, // Super Parallel Rare: always legal
        "OP01-039": 1, // Bandai counts it as block 4
        "OP03-040": 1, // also banned
        "OP05-001": 2,
        "OP06-116": 2, // banned
    ]

    override func setUp() {
        super.setUp()
        Rotation.setCardBlocks(blocks)
    }

    override func tearDown() {
        Rotation.setCardBlocks([:])
        super.tearDown()
    }

    func testMovesTheOldestLegalBlockUpEveryAprilFrom2026() {
        XCTAssertEqual(Rotation.firstLegalBlock(on: day(2026, 3, 31)), 1)
        XCTAssertEqual(Rotation.firstLegalBlock(on: day(2026, 4, 1)), 2)
        XCTAssertEqual(Rotation.firstLegalBlock(on: day(2026, 12, 10)), 2)
        XCTAssertEqual(Rotation.firstLegalBlock(on: day(2027, 3, 31)), 2)
        XCTAssertEqual(Rotation.firstLegalBlock(on: day(2027, 4, 1)), 3)
        XCTAssertEqual(Rotation.firstLegalBlock(on: day(2020, 6, 1)), 1)
    }

    func testNamesTheDayABlockLeavesStandard() {
        XCTAssertEqual(Rotation.rotationDate(block: 1), "April 1, 2026")
        XCTAssertEqual(Rotation.rotationDate(block: 2), "April 1, 2027")
    }

    func testUsesBandaisFixedBlocksAndSuperParallelRaresOverThePrintedBlock() {
        XCTAssertEqual(Rotation.standardBlock("OP01-001"), 1)
        XCTAssertEqual(Rotation.standardBlock("OP01-039"), 4)
        XCTAssertNil(Rotation.standardBlock("OP01-016"))
        XCTAssertNil(Rotation.standardBlock("OP99-001"))
    }

    func testKnowsWhichCardsHaveRotatedOut() {
        XCTAssertTrue(Rotation.isRotatedOut("OP01-001", on: today))
        XCTAssertFalse(Rotation.isRotatedOut("OP05-001", on: today))
        XCTAssertFalse(Rotation.isRotatedOut("OP01-039", on: today))
        XCTAssertFalse(Rotation.isRotatedOut("OP01-016", on: today))
        XCTAssertFalse(Rotation.isRotatedOut("OP99-001", on: today))
        XCTAssertFalse(Rotation.isRotatedOut("OP01-001", on: day(2026, 3, 31)))
        XCTAssertTrue(Rotation.isRotatedOut("OP05-001", on: day(2027, 4, 1)))
        XCTAssertFalse(Rotation.isRotatedOut("OP01-039", on: day(2029, 3, 31)))
        XCTAssertTrue(Rotation.isRotatedOut("OP01-039", on: day(2029, 4, 1)))
    }

    func testReadsTheBundledBlockTable() {
        let bundled = Rotation.bundledBlocks()
        XCTAssertGreaterThan(bundled.count, 2000)
        XCTAssertEqual(bundled["OP01-001"], 1)
    }

    func testFlagsRotatedOutCardsAfterBansLeaderFirstAndABannedCardOnlyAsBanned() {
        XCTAssertEqual(
            BanList.violations(leaderID: "OP01-001", cardIDs: ["OP06-116", "OP05-001", "OP01-004", "OP03-040", "OP01-016"], on: today),
            [.banned("OP03-040"), .banned("OP06-116"), .rotated("OP01-001", block: 1), .rotated("OP01-004", block: 1)]
        )
        XCTAssertEqual(BanList.violations(leaderID: "OP05-001", cardIDs: ["OP01-039", "OP01-016"], on: today), [])
        XCTAssertEqual(BanList.violations(leaderID: "OP01-001", cardIDs: ["OP01-004"], on: day(2026, 3, 31)), [])
    }

    func testTournamentDecksRefuseRotatedOutCardsCasualDecksAllowThem() {
        XCTAssertEqual(BanList.bansAdded(by: "OP01-004", leaderID: "OP05-001", cardIDs: [], on: today), [.rotated("OP01-004", block: 1)])
        XCTAssertEqual(BanList.bansAdded(by: "OP01-004", leaderID: "OP05-001", cardIDs: ["OP01-004"], on: today), [])
        XCTAssertEqual(BanList.refusal(format: .tournament, adding: "OP01-004", leaderID: "OP05-001", cardIDs: [], on: today), .rotated("OP01-004", block: 1))
        XCTAssertEqual(BanList.refusal(format: .tournament, adding: "OP01-001", leaderID: nil, cardIDs: [], on: today), .rotated("OP01-001", block: 1))
        XCTAssertNil(BanList.refusal(format: .casual, adding: "OP01-004", leaderID: "OP05-001", cardIDs: [], on: today))
    }

    func testDescribesRotatedOutCards() {
        let v = BanViolation.rotated("OP01-001", block: 1)
        XCTAssertEqual(BanList.describe(v, names: { _ in "Roronoa Zoro" }), "Roronoa Zoro (OP01-001) is a block 1 card and left Standard on April 1, 2026.")
        XCTAssertEqual(BanList.describe(v), "OP01-001 is a block 1 card and left Standard on April 1, 2026.")
        XCTAssertEqual(
            BanList.describeRefusal(v),
            "OP01-001 is a block 1 card and left Standard on April 1, 2026. Competitive decks follow Standard rotation: make it a Casual deck to play it anyway."
        )
    }

    func testLabelsAListOfProblems() {
        XCTAssertNil(BanList.violationLabel([]))
        XCTAssertEqual(BanList.violationLabel([.rotated("OP01-001", block: 1)]), "Rotated out")
        XCTAssertEqual(BanList.violationLabel([.rotated("OP01-001", block: 1), .banned("OP06-116")]), "Banned")
    }

    func testOnlyLetsAStandardLegalDeckBecomeATournamentDeck() {
        XCTAssertEqual(
            BanList.formatChangeRefusal(to: .tournament, leaderID: "OP01-001", cardIDs: ["OP01-004"], on: today),
            "This deck breaks Standard rotation (2 problems). Remove the rotated-out cards before making it a Competitive deck."
        )
        XCTAssertEqual(
            BanList.formatChangeRefusal(to: .tournament, leaderID: "OP05-001", cardIDs: ["OP06-116", "OP01-004"], on: today),
            "This deck breaks the ban list and Standard rotation (2 problems). Remove the banned and rotated-out cards before making it a Competitive deck."
        )
        XCTAssertEqual(
            BanList.formatChangeRefusal(to: .tournament, leaderID: "OP05-001", cardIDs: ["OP06-116"], on: today),
            "This deck breaks the ban list (1 problem). Remove the banned cards before making it a Competitive deck."
        )
        XCTAssertNil(BanList.formatChangeRefusal(to: .casual, leaderID: "OP01-001", cardIDs: ["OP01-004"], on: today))
    }

    func testImportsListsWithRotatedOutCardsAsCasualDecks() {
        XCTAssertEqual(BanList.importFormat(leaderID: "OP05-001", cardIDs: ["OP01-004"], on: today), .casual)
        XCTAssertEqual(BanList.importFormat(leaderID: "OP05-001", cardIDs: ["OP01-039"], on: today), .tournament)
        XCTAssertEqual(
            BanList.importRefusal(as: .tournament, leaderID: "OP05-001", cardIDs: ["OP01-004"], on: today),
            "This list breaks Standard rotation (1 problem), so it can only be a Casual deck."
        )
        XCTAssertNil(BanList.importRefusal(as: .casual, leaderID: "OP05-001", cardIDs: ["OP01-004"], on: today))
    }
}
