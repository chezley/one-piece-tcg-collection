import XCTest
@testable import OnePieceTCG

/// Same cases as web/src/lib/artMatch.test.ts and android/.../domain/ArtMatchTest.kt.
final class ArtMatchTests: XCTestCase {
    /// Test arts, 60 × 84 pixels: tiles of 6 × 6 in made-up colours.
    private func art(_ kind: Int, _ x: Int, _ y: Int) -> [Double] {
        let tile = x / 6 * 7 + y / 6 * 13
        func shade(_ n: Int) -> Double { Double((tile + n) * (tile + 3 * kind + n) % 11 * 23) }
        return [shade(1), shade(2 + kind), shade(5)]
    }

    private func image(_ width: Int, _ height: Int, _ color: (Int, Int) -> [Double]) -> ArtMatch.Pixels {
        var data: [UInt8] = []
        for y in 0..<height {
            for x in 0..<width {
                let c = color(x, y)
                data += [UInt8(c[0].rounded()), UInt8(c[1].rounded()), UInt8(c[2].rounded()), 255]
            }
        }
        return ArtMatch.Pixels(data: data, width: width, height: height)
    }

    private let artW = 60
    private let artH = 84
    private func reference(_ kind: Int) -> [Double] { ArtMatch.artDescriptor(image(artW, artH) { art(kind, $0, $1) }) }

    /// A camera frame 72 × 100: the art 2 px off the guide's centre, dimmer, on a grey background.
    private func cameraFrame(_ kind: Int) -> ArtMatch.Pixels {
        image(72, 100) { x, y in
            let ax = x - 8, ay = y - 10
            if ax < 0 || ay < 0 || ax >= artW || ay >= artH { return [90, 90, 90] }
            return art(kind, ax, ay).map { $0 * 0.7 + 20 }
        }
    }

    private let guide = ArtMatch.Rect(x: 6, y: 8, width: 60, height: 84)

    func testMapsTheOnScreenGuideIntoTheCameraFrame() {
        let same = ArtMatch.guideRect(frameW: 720, frameH: 960, viewW: 300, viewH: 400)
        XCTAssertEqual(same.x, 86.4, accuracy: 1e-6)
        XCTAssertEqual(same.y, 96, accuracy: 1e-6)
        XCTAssertEqual(same.width, 547.2, accuracy: 1e-6)
        XCTAssertEqual(same.height, 768, accuracy: 1e-6)
        // A wider frame is cut off left and right.
        let wide = ArtMatch.guideRect(frameW: 1280, frameH: 960, viewW: 300, viewH: 400)
        XCTAssertEqual(wide.x, 366.4, accuracy: 1e-6)
        XCTAssertEqual(wide.y, 96, accuracy: 1e-6)
        XCTAssertEqual(wide.width, 547.2, accuracy: 1e-6)
        XCTAssertEqual(wide.height, 768, accuracy: 1e-6)
    }

    func testDescribesAnImageAsNormalisedOutlines() {
        XCTAssertEqual(reference(0).count, 26 * 38)
        XCTAssertTrue(ArtMatch.artDescriptor(image(30, 40) { _, _ in [120, 50, 200] }).allSatisfy { $0 == 0 })
    }

    func testIgnoresLightingAndTellsDifferentArtsApart() {
        let lit = ArtMatch.artDescriptor(image(artW, artH) { x, y in art(1, x, y).map { $0 * 0.6 + 40 } })
        XCTAssertEqual(ArtMatch.descriptorDistance(reference(1), reference(1)), 0, accuracy: 1e-9)
        XCTAssertLessThan(ArtMatch.descriptorDistance(reference(1), lit), 0.2)
        // Half of the card in deep shadow.
        let shaded = ArtMatch.artDescriptor(image(artW, artH) { x, y in art(1, x, y).map { x < 30 ? $0 : $0 * 0.35 } })
        XCTAssertLessThan(ArtMatch.descriptorDistance(reference(1), shaded), 0.2)
        XCTAssertGreaterThan(ArtMatch.descriptorDistance(reference(0), reference(1)), 0.5)
        XCTAssertGreaterThan(ArtMatch.descriptorDistance(reference(1), reference(2)), 0.5)
    }

    func testTries165CropsOfARawCardAnd174OfASlab() {
        let frame = cameraFrame(0)
        XCTAssertEqual(ArtMatch.scanDescriptors(frame, rect: guide).count, 165)
        XCTAssertEqual(ArtMatch.scanDescriptors(frame, rect: guide, slab: true).count, 174)
    }

    func testPicksTheArtInTheCameraFrame() {
        let refs = (0...2).map { ArtMatch.Reference(printing: "C_\($0)", descriptor: reference($0)) }
        for kind in 0...2 {
            XCTAssertEqual(
                ArtMatch.pickArt(refs, scans: ArtMatch.scanDescriptors(cameraFrame(kind), rect: guide)),
                ArtMatch.Pick(printing: "C_\(kind)", confident: true)
            )
        }
    }

    func testPicksTheFirstPrintingOfAnArtSharedByAReprint() {
        let refs = [
            ArtMatch.Reference(printing: "C", descriptor: reference(0)),
            ArtMatch.Reference(printing: "C_p1", descriptor: reference(1)),
            ArtMatch.Reference(printing: "C_r1", descriptor: reference(0)),
        ]
        XCTAssertEqual(
            ArtMatch.pickArt(refs, scans: ArtMatch.scanDescriptors(cameraFrame(0), rect: guide)),
            ArtMatch.Pick(printing: "C", confident: true)
        )
    }

    func testAsksWhenAnArtIsMissingThePictureIsUnclearOrThereIsNothingToCompare() {
        let scans = ArtMatch.scanDescriptors(cameraFrame(1), rect: guide)
        XCTAssertEqual(
            ArtMatch.pickArt([
                ArtMatch.Reference(printing: "C", descriptor: reference(0)),
                ArtMatch.Reference(printing: "C_p1", descriptor: reference(1)),
                ArtMatch.Reference(printing: "C_p2", descriptor: nil),
            ], scans: scans),
            ArtMatch.Pick(printing: "C_p1", confident: false)
        )
        let blank = ArtMatch.scanDescriptors(image(72, 100) { _, _ in [90, 90, 90] }, rect: guide)
        XCTAssertFalse(ArtMatch.pickArt([
            ArtMatch.Reference(printing: "C", descriptor: reference(0)),
            ArtMatch.Reference(printing: "C_p1", descriptor: reference(1)),
        ], scans: blank).confident)
        XCTAssertEqual(
            ArtMatch.pickArt([
                ArtMatch.Reference(printing: "C", descriptor: nil),
                ArtMatch.Reference(printing: "C_p1", descriptor: nil),
            ], scans: scans),
            ArtMatch.Pick(printing: nil, confident: false)
        )
    }

    func testGuessesTheStandardArtWhenAnotherIsHardlyCloser() {
        // Two different arts, the second a little closer to the scan.
        func at(_ angle: Double) -> [Double] { [2.0.squareRoot() * cos(angle), 2.0.squareRoot() * sin(angle)] }
        let a = ArtMatch.Reference(printing: "C", descriptor: at(0.8))
        let b = ArtMatch.Reference(printing: "C_p1", descriptor: at(-0.78))
        XCTAssertEqual(ArtMatch.pickArt([a, b], scans: [at(0)]), ArtMatch.Pick(printing: "C", confident: false))
        XCTAssertEqual(ArtMatch.pickArt([b, a], scans: [at(0)]), ArtMatch.Pick(printing: "C_p1", confident: false))
    }

    func testNeedsNoPictureForACardWithOnePrinting() {
        XCTAssertEqual(
            ArtMatch.pickArt([ArtMatch.Reference(printing: "C", descriptor: nil)], scans: []),
            ArtMatch.Pick(printing: "C", confident: true)
        )
    }
}
