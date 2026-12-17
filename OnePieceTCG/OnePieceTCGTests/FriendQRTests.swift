import XCTest
import CoreImage
@testable import OnePieceTCG

/// Friend QR codes (ticket #214). Same cases as web/src/components/FriendQr.test.ts and
/// android/.../ui/decks/FriendQrTest.kt.
final class FriendQRTests: XCTestCase {
    /// Reads a QR code back the way a camera would, with a white quiet zone around it.
    private func read(_ text: String) throws -> String? {
        let image = try XCTUnwrap(FriendQRCodeView.image(for: text))
        let qr = try XCTUnwrap(CIImage(image: image))
        let margin: CGFloat = 32
        let white = CIImage(color: .white).cropped(to: qr.extent.insetBy(dx: -margin, dy: -margin))
        let padded = qr.composited(over: white)
        let detector = try XCTUnwrap(CIDetector(ofType: CIDetectorTypeQRCode, context: nil, options: [CIDetectorAccuracy: CIDetectorAccuracyHigh]))
        return (detector.features(in: padded).first as? CIQRCodeFeature)?.messageString
    }

    func testAFriendQRCodeHoldsTheInviteLink() throws {
        XCTAssertEqual(try read(Friends.inviteLink("K7QM2XPA")), "https://logposedeck.com/friend/K7QM2XPA")
    }

    func testScanningAFriendQRCodeGivesTheFriendCode() throws {
        XCTAssertEqual(Friends.parseCode(try XCTUnwrap(read(Friends.inviteLink("K7QM2XPA")))), "K7QM2XPA")
        XCTAssertEqual(Friends.parseCode(try XCTUnwrap(read(Friends.inviteLink("K7QM2XPA", origin: "https://optcg-develop.chezley-1997.workers.dev")))), "K7QM2XPA")
    }

    func testOtherQRCodesGiveNoFriendCode() throws {
        XCTAssertNil(Friends.parseCode(try XCTUnwrap(read("https://logposedeck.com/scan"))))
        XCTAssertNil(Friends.parseCode(try XCTUnwrap(read("WIFI:S:home;T:WPA;P:secret;;"))))
    }
}
