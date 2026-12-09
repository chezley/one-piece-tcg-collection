import XCTest
@testable import OnePieceTCG

// Same cases as web/src/lib/banList.test.ts.
final class BanListTests: XCTestCase {
    func testKnowsBannedCards() {
        XCTAssertTrue(BanList.isBanned("OP06-116"))
        XCTAssertTrue(BanList.isBanned("ST10-001"))
        XCTAssertFalse(BanList.isBanned("OP01-001"))
    }

    func testAcceptsADeckWithoutBannedCards() {
        XCTAssertEqual(BanList.violations(leaderID: "OP01-001", cardIDs: ["OP01-004", "OP01-016"]), [])
        XCTAssertEqual(BanList.violations(leaderID: nil, cardIDs: []), [])
    }

    func testFlagsABannedLeaderFirstThenBannedCardsByNumber() {
        XCTAssertEqual(
            BanList.violations(leaderID: "ST10-001", cardIDs: ["OP06-116", "OP03-040", "OP01-004"]),
            [.banned("ST10-001"), .banned("OP03-040"), .banned("OP06-116")]
        )
    }

    func testFlagsBannedPairsWithEitherCardAsTheLeader() {
        XCTAssertEqual(BanList.violations(leaderID: "EB05-001", cardIDs: ["OP13-001"]), [.bannedPair("EB05-001", "OP13-001")])
        XCTAssertEqual(
            BanList.violations(leaderID: "OP11-040", cardIDs: ["OP11-067", "OP08-069"]),
            [.bannedPair("OP11-040", "OP11-067"), .bannedPair("OP11-040", "OP08-069")]
        )
        XCTAssertEqual(BanList.violations(leaderID: "OP01-001", cardIDs: ["OP07-115", "EB04-058"]), [.bannedPair("EB04-058", "OP07-115")])
        XCTAssertEqual(BanList.violations(leaderID: "OP01-001", cardIDs: ["OP07-115"]), [])
    }

    func testWarnsOnlyAboutBansAnAdditionNewlyBreaks() {
        XCTAssertEqual(BanList.bansAdded(by: "OP06-116", leaderID: "OP01-001", cardIDs: []), [.banned("OP06-116")])
        XCTAssertEqual(BanList.bansAdded(by: "OP06-116", leaderID: "OP01-001", cardIDs: ["OP06-116"]), [])
        XCTAssertEqual(BanList.bansAdded(by: "OP11-067", leaderID: "OP11-040", cardIDs: []), [.bannedPair("OP11-040", "OP11-067")])
        XCTAssertEqual(BanList.bansAdded(by: "OP11-040", leaderID: nil, cardIDs: ["OP11-067", "OP08-069"]).count, 2)
        XCTAssertEqual(BanList.bansAdded(by: "OP01-004", leaderID: "OP11-040", cardIDs: ["OP11-067"]), [])
    }

    func testDescribesBansWithCardNames() {
        XCTAssertEqual(BanList.describe(.banned("OP06-116")), "Reject (OP06-116) is banned and can't be played in official events.")
        let names = ["EB05-001": "Jewelry Bonney", "OP13-001": "Monkey.D.Luffy"]
        XCTAssertEqual(
            BanList.describe(.bannedPair("EB05-001", "OP13-001"), names: { names[$0] }),
            "Jewelry Bonney (EB05-001) and Monkey.D.Luffy (OP13-001) are banned together and can't be in the same deck."
        )
        XCTAssertEqual(BanList.describe(.bannedPair("X-1", "X-2")), "X-1 and X-2 are banned together and can't be in the same deck.")
    }
}
