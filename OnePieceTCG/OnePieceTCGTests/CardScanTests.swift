import XCTest
@testable import OnePieceTCG

/// Same cases as web/src/lib/cardScan.test.ts and android/.../domain/CardScanTest.kt.
final class CardScanTests: XCTestCase {
    private let catalog: Set<String> = ["OP05-119", "OP01-120", "OP01-001", "ST01-001", "EB01-001", "PRB01-001", "P-001"]
    private func match(_ text: String) -> [String] { CardScan.matchCardIDs(text, catalogIDs: catalog) }

    // MARK: matchCardIDs

    func testReadsCleanCardNumbersOfEveryFormat() {
        XCTAssertEqual(match("OP05-119 SEC"), ["OP05-119"])
        XCTAssertEqual(match("ST01-001"), ["ST01-001"])
        XCTAssertEqual(match("EB01-001"), ["EB01-001"])
        XCTAssertEqual(match("PRB01-001"), ["PRB01-001"])
        XCTAssertEqual(match("P-001 P"), ["P-001"])
        XCTAssertEqual(match("op05-119"), ["OP05-119"])
    }

    func testAllowsForOCRNoise() {
        XCTAssertEqual(match("0P05-ll9"), ["OP05-119"])
        XCTAssertEqual(match("OPO5-1I9"), ["OP05-119"])
        XCTAssertEqual(match("OP05 119"), ["OP05-119"])
        XCTAssertEqual(match("OP05119"), ["OP05-119"])
        XCTAssertEqual(match("OP05 - 119"), ["OP05-119"])
        XCTAssertEqual(match("ST01\u{2013}001"), ["ST01-001"])
        XCTAssertEqual(match("5T01-001"), ["ST01-001"])
        XCTAssertEqual(match("E801-001"), ["EB01-001"])
        XCTAssertEqual(match("PR801-OO1"), ["PRB01-001"])
        XCTAssertEqual(match("P001"), ["P-001"])
        // Real OCR of a card's bottom line: the rarity (SEC) read as digits.
        XCTAssertEqual(match("The Four Emperors/Straw Hat Crew 0P05-11968 @"), ["OP05-119"])
    }

    func testOnlyAcceptsCatalogIDsWholeAndAtTheStartOfAWord() {
        XCTAssertEqual(match("OP99-999"), [])
        XCTAssertEqual(match("UP-001"), [])
        XCTAssertEqual(match("MONKEY.D.LUFFY 5000 +1000"), [])
        XCTAssertEqual(match(""), [])
    }

    func testListsEveryCardNumberOnceInReadingOrder() {
        XCTAssertEqual(match("OP01-120 SR\nST01-001 C\nOP01-120"), ["OP01-120", "ST01-001"])
    }

    // MARK: parseSlabLabel

    func testReadsAPSALabel() {
        let text = "2022 ONE PIECE JAPANESE ROMANCE DAWN\n#120 SHANKS - ALT ART\nGEM MT 10\n71234567\nPSA"
        XCTAssertEqual(CardScan.parseSlabLabel(text), SlabReading(company: .psa, grade: 10, certNumber: "71234567", variety: "ALT ART"))
    }

    func testKnowsABeckettLabelWhenTheNameIsntRead() {
        let luffy = "2025 ONE PIECE\nCARRYING ON HIS WILL JAPANESE\n#OP13118 MONKEY.D.LUFFY\nMANGA ART SEC\n"
            + "CENTERING 9.5 CORNERS 10\nEDGES 10 SURFACE 10\n10\nPRISTINE\n0021000817"
        let bgs = SlabReading(company: .bgs, grade: 10, certNumber: "0021000817", variety: "MANGA")
        XCTAssertEqual(CardScan.parseSlabLabel(luffy), bgs)
        XCTAssertEqual(CardScan.parseSlabLabel(luffy + "\nBECKETT"), bgs)
        XCTAssertEqual(CardScan.parseSlabLabel("B\nBECKET\nGEM MINT 9.5\nOP01-120"), SlabReading(company: .bgs, grade: 9.5))
        // The cert alone, or one subgrade name, is enough / not enough.
        XCTAssertEqual(CardScan.parseSlabLabel("ONE PIECE OP01-120\nGEM MINT 9.5\n0012345678"),
                       SlabReading(company: .bgs, grade: 9.5, certNumber: "0012345678"))
        XCTAssertNil(CardScan.parseSlabLabel("OP01-120 SURFACE 10\n71234567"))
    }

    func testReadsTheArtsVarietyOffTheLabel() {
        let luffy = "2025 ONE PIECE OP13 EN #118\nMONKEY D. LUFFY\nMANGA ALTERNATE ART\nGEM MT 10\n148961967\nPSA\n6 7000\n"
            + "Double Attack\nOn Play If your Leader is multicolored\nMonkey.D.Luffy\nOP13-118"
        XCTAssertEqual(CardScan.parseSlabLabel(luffy),
                       SlabReading(company: .psa, grade: 10, certNumber: "148961967", variety: "MANGA ALTERNATE ART"))
        XCTAssertEqual(CardScan.parseSlabLabel("PSA\nGEM MT 10\nRED  MANGA\nALTERNATE ART\n148961968")?.variety, "RED MANGA ALTERNATE ART")
        XCTAssertEqual(CardScan.parseSlabLabel("PSA GEM MT 10 SHANKS PARALLEL 71234567")?.variety, "PARALLEL")
        XCTAssertEqual(CardScan.parseSlabLabel("PSA GEM MT 10 SP CARD 71234567")?.variety, "SP CARD")
        // A card's own text names no variety.
        XCTAssertNil(CardScan.parseSlabLabel("PSA GEM MT 10 OP05-119 MONKEY.D.LUFFY Rush DON!! -1 71234567")?.variety)
    }

    func testReadsAPSALabelWithOCRNoise() {
        XCTAssertEqual(CardScan.parseSlabLabel("PSA OP05-119 MONKEY.D.LUFFY\nGEM MT 1O\n81234567"),
                       SlabReading(company: .psa, grade: 10, certNumber: "81234567"))
        XCTAssertEqual(CardScan.parseSlabLabel("psa\nNM-MT 8\n61234567"), SlabReading(company: .psa, grade: 8, certNumber: "61234567"))
    }

    func testReadsABGSLabelAndSkipsTheSubgrades() {
        let text = "BECKETT GRADING SERVICES\nONE PIECE OP01-120 SHANKS\nCENTERING 9.5 CORNERS 9.0\nEDGES 9.5 SURFACE 9.5\n9 .5 GEM MINT\n0012345678"
        XCTAssertEqual(CardScan.parseSlabLabel(text), SlabReading(company: .bgs, grade: 9.5, certNumber: "0012345678"))
    }

    func testReadsABGSBlackLabel() {
        XCTAssertEqual(CardScan.parseSlabLabel("BECKETT BLACK LABEL\n10 PRISTINE\n0012345679"),
                       SlabReading(company: .bgs, grade: 10, certNumber: "0012345679", blackLabel: true))
    }

    func testReadsCGCTAGAndARSLabels() {
        XCTAssertEqual(CardScan.parseSlabLabel("CGC\nPRISTINE 10\nONE PIECE\nST01-001 MONKEY.D.LUFFY\n4012345001"),
                       SlabReading(company: .cgc, grade: 10, certNumber: "4012345001"))
        XCTAssertEqual(CardScan.parseSlabLabel("TAG GRADING\nONE PIECE 2023 OP05-119\nMONKEY D LUFFY SEC\n9 MINT\n82345671"),
                       SlabReading(company: .tag, grade: 9, certNumber: "82345671"))
        XCTAssertEqual(CardScan.parseSlabLabel("ARS10+\nOP01-120"), SlabReading(company: .ars, grade: 10))
    }

    func testIsNilWithoutACompanyOrAGrade() {
        XCTAssertNil(CardScan.parseSlabLabel("OP05-119 MONKEY.D.LUFFY 5000 +1000"))
        XCTAssertNil(CardScan.parseSlabLabel("PSA\n12345678"))
        XCTAssertNil(CardScan.parseSlabLabel(""))
    }

    func testTurnsAReadingIntoAGrading() {
        XCTAssertEqual(SlabReading(company: .psa, grade: 10, certNumber: "71234567").grading,
                       Grading(company: .psa, grade: 10, certNumber: "71234567"))
        XCTAssertEqual(SlabReading(company: .bgs, grade: 10, blackLabel: true).grading,
                       Grading(company: .bgs, grade: 10, blackLabel: true))
    }

    // MARK: ScanStabilizer

    func testCountsACardOnceItIsReadTwiceInARow() {
        let s = ScanStabilizer(requiredReads: 2, clearFrames: 3)
        XCTAssertNil(s.push(["A"]))
        XCTAssertEqual(s.push(["A"]), "A")
        XCTAssertNil(s.push(["A"]))
    }

    func testIgnoresAReadThatFlickersBetweenCards() {
        let s = ScanStabilizer(requiredReads: 2, clearFrames: 3)
        XCTAssertNil(s.push(["A"]))
        XCTAssertNil(s.push(["B"]))
        XCTAssertNil(s.push(["A"]))
        XCTAssertNil(s.push([]))
    }

    func testCountsTheSameCardAgainOnlyAfterItWasOutOfView() {
        let s = ScanStabilizer(requiredReads: 2, clearFrames: 3)
        _ = s.push(["A"])
        XCTAssertEqual(s.push(["A"]), "A")
        // Out of view for two frames only: still the same copy.
        XCTAssertNil(s.push([]))
        XCTAssertNil(s.push([]))
        XCTAssertNil(s.push(["A"]))
        XCTAssertNil(s.push(["A"]))
        // Out of view for three frames: the next copy counts.
        _ = s.push([])
        _ = s.push([])
        _ = s.push([])
        XCTAssertNil(s.push(["A"]))
        XCTAssertEqual(s.push(["A"]), "A")
    }

    func testCountsAnotherCardRightAwayAndStartsOverAfterAReset() {
        let s = ScanStabilizer(requiredReads: 2, clearFrames: 3)
        _ = s.push(["A"])
        XCTAssertEqual(s.push(["A"]), "A")
        XCTAssertNil(s.push(["B", "A"]))
        XCTAssertEqual(s.push(["B"]), "B")
        s.reset()
        XCTAssertNil(s.push(["B"]))
        XCTAssertEqual(s.push(["B"]), "B")
    }

    func testStaysTheSameCopyWhileItsNameIsInView() {
        let s = ScanStabilizer(requiredReads: 2, clearFrames: 3)
        _ = s.push(["A"])
        XCTAssertEqual(s.push(["A"]), "A")
        for _ in 0..<5 { XCTAssertNil(s.push([], sure: false, shows: { $0 == "A" })) }
        XCTAssertNil(s.push(["A"]))
        XCTAssertNil(s.push(["A"]))
        // Another card still counts, whatever name is in view.
        XCTAssertNil(s.push(["B"], shows: { $0 == "A" }))
        XCTAssertEqual(s.push(["B"], shows: { $0 == "A" }), "B")
    }

    func testFindsTheNameDespiteCaseSpacesAndPunctuation() {
        XCTAssertTrue(CardScan.showsName("CHARACTER\nMarco\nWhitebeard Pirates", name: "Marco"))
        XCTAssertTrue(CardScan.showsName("MONKEY D LUFFY", name: "Monkey.D.Luffy"))
        XCTAssertFalse(CardScan.showsName("Portgas.D.Ace", name: "Marco"))
        XCTAssertFalse(CardScan.showsName("", name: "Marco"))
        XCTAssertFalse(CardScan.showsName("Marco", name: nil))
        XCTAssertFalse(CardScan.showsName("Marco", name: ""))
    }

    // MARK: confirmIDs

    private func confirm(_ ids: [String], _ text: String) -> (ids: [String], sure: Bool) {
        let names = ["OP12-043": "Kuzan", "OP12-047": "Sengoku", "OP12-048": "Donquixote Rosinante", "OP12-046": "Zephyr(Navy)",
                     "OP06-047": "Charlotte Pudding", "OP05-047": "Basil Hawkins"]
        return CardScan.confirmIDs(ids, text: text) { names[$0] }
    }

    func testReplacesAMisreadNumberByTheLookalikeWhoseNameIsShown() {
        for (read, text, expected) in [
            ("OP12-048", "OP12-048\nCHARACTER\nKuzan\nNavy", "OP12-043"),
            ("OP12-043", "OP12-043\nKuzan", "OP12-043"),
            ("OP12-046", "OP12-046\nZephyr", "OP12-046"),
        ] {
            let result = confirm([read], text)
            XCTAssertEqual(result.ids, [expected])
            XCTAssertTrue(result.sure)
        }
    }

    func testAlsoCorrectsADigitOfTheSet() {
        let result = confirm(["OP05-047"], "OP05-047\nCharlotte Pudding")
        XCTAssertEqual(result.ids, ["OP06-047"])
        XCTAssertTrue(result.sure)
    }

    func testPutsTheNumberWhoseNameIsShownFirst() {
        let result = confirm(["OP12-048", "OP12-043"], "Kuzan")
        XCTAssertEqual(result.ids, ["OP12-043", "OP12-048"])
        XCTAssertTrue(result.sure)
    }

    func testIsNotSureWithoutANameAndIgnoresNamesInTheEffectText() {
        for text in ["OP12-048", "cards other than [Kuzan]"] {
            let result = confirm(["OP12-048"], text)
            XCTAssertEqual(result.ids, ["OP12-048"])
            XCTAssertFalse(result.sure)
        }
        XCTAssertEqual(confirm([], "Kuzan").ids, [])
    }

    func testNeedsMoreReadsWhenNotSure() {
        let s = ScanStabilizer(requiredReads: 2, clearFrames: 3)
        for _ in 0..<3 { XCTAssertNil(s.push(["A"], sure: false)) }
        XCTAssertEqual(s.push(["A"], sure: false), "A")
    }

    // MARK: another copy put on top of the last

    /// A made-up card picture: `seed` picks the art, `shift` moves it, `covered` puts a hand over most of it.
    private func view(_ seed: Double, shift: Double = 0, covered: Bool = false) -> ArtMatch.WatchView {
        let width = 96
        let height = 132
        var data = [UInt8](repeating: 255, count: width * height * 4)
        for y in 0..<height {
            for x in 0..<width {
                let i = (y * width + x) * 4
                let u = (Double(x) + shift) / 9
                let v = Double(y) / 11
                let hand = covered && x > 20
                let red: Double = 128 + 120 * sin(u + seed) * cos(v)
                let green: Double = 128 + 120 * sin(v + seed * 2)
                let blue: Double = 128 + 120 * cos(u * 0.7 + v * 0.5 + seed * 3)
                data[i] = hand ? 205 : UInt8(red)
                data[i + 1] = hand ? 150 : UInt8(green)
                data[i + 2] = hand ? 120 : UInt8(blue)
            }
        }
        return ArtMatch.watchView(ArtMatch.Pixels(data: data, width: width, height: height),
                                  rect: ArtMatch.Rect(x: 0, y: 0, width: Double(width), height: Double(height)))
    }

    private func see(_ s: ScanStabilizer, _ view: ArtMatch.WatchView, times: Int) {
        for _ in 0..<times { s.see(view) }
    }

    /// "A" counted, and lies still.
    private func counted() -> ScanStabilizer {
        let s = ScanStabilizer(requiredReads: 2, clearFrames: 3)
        _ = s.push(["A"])
        XCTAssertEqual(s.push(["A"]), "A")
        see(s, view(1), times: 4)
        return s
    }

    func testCountsAnotherCopyOnceItLiesStill() {
        let s = counted()
        see(s, view(1, covered: true), times: 3)
        // Still covered: not yet, even if the number shows.
        XCTAssertNil(s.push(["A"]))
        see(s, view(1, shift: 4), times: 4)
        XCTAssertEqual(s.push(["A"]), "A")
        XCTAssertNil(s.push(["A"]))
    }

    func testCountsWhenOnlyTheNameIsRead() {
        let s = counted()
        see(s, view(1, covered: true), times: 3)
        see(s, view(1, shift: 4), times: 4)
        XCTAssertEqual(s.push([], sure: false, shows: { $0 == "A" }), "A")
        XCTAssertNil(s.push([], sure: false, shows: { $0 == "A" }))
    }

    func testCountsEveryCopyAlsoWhenTheyComeFasterThanTextIsRead() {
        let s = counted()
        for shift in [4.0, 8.0] {
            see(s, view(1, covered: true), times: 3)
            see(s, view(1, shift: shift), times: 4)
        }
        // Frames without any text lose nothing.
        for _ in 0..<5 { XCTAssertNil(s.push([])) }
        XCTAssertEqual(s.push(["A"]), "A")
        XCTAssertEqual(s.push(["A"]), "A")
        XCTAssertNil(s.push(["A"]))
    }

    func testDoesNotCountACardThatLiesStillOrMovesALittle() {
        let s = counted()
        see(s, view(1), times: 5)
        see(s, view(1, shift: 4), times: 5)
        see(s, view(1), times: 5)
        XCTAssertNil(s.push(["A"]))
    }

    func testDoesNotCountAHandThatPassesOrTheCopyBelowWhenTheTopOneIsTakenOff() {
        let s = counted()
        let hand = view(1, covered: true)
        see(s, hand, times: 3)
        see(s, view(1), times: 4)
        XCTAssertNil(s.push(["A"]))
        see(s, hand, times: 3)
        see(s, view(1, shift: 4), times: 4)
        XCTAssertEqual(s.push(["A"]), "A")
        see(s, hand, times: 3)
        see(s, view(1), times: 4)
        XCTAssertNil(s.push(["A"]))
    }

    func testCountsNothingWhileTheCardLiesStillWhateverIsRead() {
        let s = counted()
        let card = view(1)
        for i in 0..<20 {
            see(s, card, times: 2)
            XCTAssertNil(s.push([i % 10 < 5 ? "B" : "A"], sure: i % 2 == 0))
        }
        for _ in 0..<5 { XCTAssertNil(s.push([])) }
        XCTAssertNil(s.push(["A"]))
    }

    func testCountsSomethingThatLooksDifferentOnlyByItsNumber() {
        let s = counted()
        see(s, view(1, covered: true), times: 3)
        see(s, view(3), times: 15)
        // This text may be from before.
        XCTAssertNil(s.push(["A"]))
        XCTAssertNil(s.push(["B"]))
        XCTAssertEqual(s.push(["B"]), "B")
        // A copy that landed askew.
        let t = counted()
        see(t, view(1, covered: true), times: 3)
        see(t, view(3), times: 4)
        XCTAssertNil(t.push(["A"]))
        XCTAssertEqual(t.push(["A"]), "A")
        XCTAssertNil(t.push(["A"]))
    }

    func testCountsOnceTheSamePictureIsBackWhenThePhoneIsHeldByHand() {
        let s = ScanStabilizer(requiredReads: 2, clearFrames: 3)
        _ = s.push(["A"])
        _ = s.push(["A"])
        func held() {
            for i in 0..<6 { s.see(view(1, shift: Double(i % 2 * 3))) }
        }
        held()
        XCTAssertNil(s.push(["A"]))
        see(s, view(1, covered: true), times: 3)
        held()
        XCTAssertEqual(s.push(["A"]), "A")
        XCTAssertNil(s.push(["A"]))
    }

    // MARK: ScanRegions (iOS only)

    func testReadsTheNumbersCornerOfTheGuide() {
        // A 4K portrait frame in a 3:4 view: the full width shows, 360 px are cut off above and below.
        let visible = ScanRegions.visible(frameW: 2160, frameH: 3840, viewW: 300, viewH: 400)
        XCTAssertEqual(visible.minX, 0, accuracy: 1e-9)
        XCTAssertEqual(visible.width, 1, accuracy: 1e-9)
        XCTAssertEqual(visible.minY, 0.125, accuracy: 1e-9)
        XCTAssertEqual(visible.height, 0.75, accuracy: 1e-9)
        let number = ScanRegions.number(frameW: 2160, frameH: 3840, viewW: 300, viewH: 400)
        XCTAssertEqual(number.minX, 0.12 + 0.76 * 0.4, accuracy: 1e-9)
        XCTAssertEqual(number.maxX, 0.88, accuracy: 1e-9)
        XCTAssertEqual(number.minY, 0.125 + 0.75 * 0.1, accuracy: 1e-9)
        XCTAssertEqual(number.height, 0.75 * 0.8 * 0.3, accuracy: 1e-9)
    }

    // MARK: tallyLabel

    func testNamesThePrintingAndTheSlab() {
        XCTAssertEqual(CardScan.tallyLabel("OP05-119"), "OP05-119")
        XCTAssertEqual(CardScan.tallyLabel("OP05-119_p1"), "OP05-119_p1")
        XCTAssertEqual(CardScan.tallyLabel("OP05-119", grading: Grading(company: .psa, grade: 10)), "OP05-119 · PSA 10")
        XCTAssertEqual(CardScan.tallyLabel("OP05-119", grading: Grading(company: .bgs, grade: 9.5)), "OP05-119 · BGS 9.5")
        XCTAssertEqual(CardScan.tallyLabel("OP05-119", grading: Grading(company: .other, companyName: "SGC", grade: 8)), "OP05-119 · SGC 8")
    }
}

/// Same cases as android/.../AppLinksTest.kt.
final class AppLinksTests: XCTestCase {
    func testOpensTheScannerForTheScanLink() {
        XCTAssertTrue(AppLinks.isScanLink(URL(string: "https://logposedeck.com/scan")!))
        XCTAssertTrue(AppLinks.isScanLink(URL(string: "https://www.logposedeck.com/scan/")!))
        XCTAssertTrue(AppLinks.isScanLink(URL(string: "https://LogPoseDeck.com/scan")!))
    }

    func testIgnoresOtherLinks() {
        XCTAssertFalse(AppLinks.isScanLink(URL(string: "http://logposedeck.com/scan")!))
        XCTAssertFalse(AppLinks.isScanLink(URL(string: "https://example.com/scan")!))
        XCTAssertFalse(AppLinks.isScanLink(URL(string: "https://logposedeck.com/")!))
        XCTAssertFalse(AppLinks.isScanLink(URL(string: "https://logposedeck.com/scanner")!))
        XCTAssertFalse(AppLinks.isScanLink(URL(string: "logposedeck://auth")!))
        XCTAssertFalse(AppLinks.isScanLink(URL(string: "https://logposedeck.com/friend/K7QM2XPA")!))
    }

    func testReadsTheCodeOfAFriendLink() {
        XCTAssertEqual(AppLinks.friendCode(URL(string: "https://logposedeck.com/friend/K7QM2XPA")!), "K7QM2XPA")
        XCTAssertEqual(AppLinks.friendCode(URL(string: "https://www.logposedeck.com/friend/k7qm-2xpa/")!), "K7QM2XPA")
        XCTAssertEqual(AppLinks.friendCode(URL(string: Friends.inviteLink("K7QM2XPA"))!), "K7QM2XPA")
        XCTAssertNil(AppLinks.friendCode(URL(string: "https://logposedeck.com/friend/NOPE")!))
        XCTAssertNil(AppLinks.friendCode(URL(string: "https://logposedeck.com/friend/")!))
        XCTAssertNil(AppLinks.friendCode(URL(string: "https://example.com/friend/K7QM2XPA")!))
        XCTAssertNil(AppLinks.friendCode(URL(string: "http://logposedeck.com/friend/K7QM2XPA")!))
        XCTAssertNil(AppLinks.friendCode(URL(string: "https://logposedeck.com/scan")!))
    }
}
