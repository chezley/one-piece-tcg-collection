import SwiftUI
import UIKit
import VisionKit
import CoreImage.CIFilterBuiltins

/// Friend QR codes (ticket #214): your invite link as a QR code, and a camera scanner that reads a
/// friend's. The code is read with `Friends.parseCode`, like a typed or pasted one.
/// Same as web/src/components/FriendQr.tsx and Android's ui/decks/FriendQr.kt.

/// Your invite link as a QR code, with the code printed underneath for reading out.
struct FriendQRCodeView: View {
    let code: String

    var body: some View {
        let link = Friends.inviteLink(code)
        VStack(spacing: 8) {
            if let image = Self.image(for: link) {
                Image(uiImage: image)
                    .interpolation(.none)
                    .resizable()
                    .scaledToFit()
                    .frame(maxWidth: 220)
                    .padding(10)
                    .background(Color.white, in: RoundedRectangle(cornerRadius: 12))
                    .accessibilityLabel("QR code for your invite link \(link)")
            }
            Text(Friends.formatCode(code)).font(.title3.monospaced().weight(.semibold))
            Text("Your friend scans this in Add friend, or with their phone's camera.")
                .font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
    }

    /// The QR code of `text`, black on white, one pixel per module (scaled up without smoothing).
    static func image(for text: String) -> UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage?.transformed(by: CGAffineTransform(scaleX: 8, y: 8)),
              let cg = CIContext().createCGImage(output, from: output.extent) else { return nil }
        return UIImage(cgImage: cg)
    }
}

/// The camera, reading QR codes until one holds a friend code: `onCode` gets the code. A QR code
/// that isn't one calls `onOther` (once per different code) and scanning goes on.
struct FriendQRScannerView: View {
    let onCode: (String) -> Void
    let onOther: () -> Void

    private var available: Bool { DataScannerViewController.isSupported && DataScannerViewController.isAvailable }

    var body: some View {
        if available {
            FriendQRScanner(onPayload: handle)
                .aspectRatio(1, contentMode: .fit)
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .overlay(alignment: .bottom) {
                    Text("Point the camera at your friend’s QR code")
                        .font(.footnote).foregroundStyle(.white)
                        .padding(8).frame(maxWidth: .infinity).background(.black.opacity(0.55))
                }
        } else {
            Text(DataScannerViewController.isSupported
                 ? "Camera access is off. Allow it in Settings → LogPoseDeck, or type the code instead."
                 : "This device can't scan QR codes. Type your friend’s code instead.")
                .font(.footnote).foregroundStyle(.secondary)
        }
    }

    private func handle(_ payload: String) {
        if let code = Friends.parseCode(payload) { onCode(code) } else { onOther() }
    }
}

private struct FriendQRScanner: UIViewControllerRepresentable {
    let onPayload: (String) -> Void

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(
            recognizedDataTypes: [.barcode(symbologies: [.qr])],
            qualityLevel: .balanced,
            recognizesMultipleItems: false,
            isHighFrameRateTrackingEnabled: false,
            isHighlightingEnabled: true
        )
        scanner.delegate = context.coordinator
        context.coordinator.onPayload = onPayload
        try? scanner.startScanning()
        return scanner
    }

    func updateUIViewController(_ scanner: DataScannerViewController, context: Context) {
        context.coordinator.onPayload = onPayload
    }

    static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) {
        scanner.stopScanning()
    }

    @MainActor
    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        var onPayload: (String) -> Void = { _ in }
        private var last = ""

        func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]) {
            for item in addedItems {
                guard case .barcode(let barcode) = item, let payload = barcode.payloadStringValue, payload != last else { continue }
                last = payload
                onPayload(payload)
            }
        }
    }
}
