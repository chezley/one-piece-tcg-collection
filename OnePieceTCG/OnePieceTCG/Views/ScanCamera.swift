import AVFoundation
import CoreImage
import SwiftUI
import UIKit
import Vision

// The scanner's camera (Views/ScanView.swift): shows the live picture and reads
// the text in it with Vision, straight from the camera's own frames, like
// ScanPage.tsx on the web and CameraTextReader in ScanScreen.kt on Android.
//
// Not VisionKit's DataScannerViewController: the art comparison needs a picture,
// and taking a photo from the data scanner for every card could leave it frozen
// after the first one. It also reads the whole view only, and often missed the
// small card number. Here one frame gives both the text and the picture, and the
// number's corner of the guide is read on its own.

/// A camera frame the text was read from, upright, and the size of the view showing it.
struct ScanFrame: Sendable {
    let pixels: ArtMatch.Pixels
    let viewW: Double
    let viewH: Double
}

/// Which parts of a camera frame are read, as Vision regions: fractions of the frame, y from the bottom.
enum ScanRegions {
    /// The card number's part of the guide: right 60%, bottom 30%.
    static func number(frameW: Double, frameH: Double, viewW: Double, viewH: Double) -> CGRect {
        let g = ArtMatch.guideRect(frameW: frameW, frameH: frameH, viewW: viewW, viewH: viewH)
        return region(x: g.x + g.width * 0.4, y: g.y + g.height * 0.7, width: g.width * 0.6, height: g.height * 0.3,
                      frameW: frameW, frameH: frameH)
    }

    /// The part of the frame that is on screen (the frame fills the view, the overflow is cut off).
    static func visible(frameW: Double, frameH: Double, viewW: Double, viewH: Double) -> CGRect {
        let scale = max(viewW / frameW, viewH / frameH)
        let width = viewW / scale
        let height = viewH / scale
        return region(x: (frameW - width) / 2, y: (frameH - height) / 2, width: width, height: height, frameW: frameW, frameH: frameH)
    }

    private static func region(x: Double, y: Double, width: Double, height: Double, frameW: Double, frameH: Double) -> CGRect {
        CGRect(x: x / frameW, y: 1 - (y + height) / frameH, width: width / frameW, height: height / frameH)
            // Vision refuses a region that sticks out of the frame, even by a rounding error.
            .intersection(CGRect(x: 0, y: 0, width: 1, height: 1))
    }
}

/// Live camera preview that passes the text in view to `onText` at most every 0.1 s
/// (also when nothing is in view, so the stabiliser sees a card leave), with the frame
/// when it may hold a card number. `onView` gets the picture about every 0.05 s, also
/// while `paused` (text only), so a quickly added copy isn't missed.
struct CameraTextReader: UIViewRepresentable {
    let paused: Bool
    let catalogIDs: Set<String>
    let onText: (String, ScanFrame?) -> Void
    let onView: (ArtMatch.WatchView) -> Void

    func makeCoordinator() -> ScanCamera { ScanCamera() }

    func makeUIView(context: Context) -> CameraPreviewView {
        let view = CameraPreviewView()
        view.previewLayer.videoGravity = .resizeAspectFill
        let camera = context.coordinator
        view.onLayout = { [weak camera] size in camera?.setViewSize(size) }
        camera.onText = onText
        camera.onView = onView
        camera.setPaused(paused)
        camera.setCatalogIDs(catalogIDs)
        camera.start(previewLayer: view.previewLayer)
        return view
    }

    func updateUIView(_ view: CameraPreviewView, context: Context) {
        context.coordinator.onText = onText
        context.coordinator.onView = onView
        context.coordinator.setPaused(paused)
        context.coordinator.setCatalogIDs(catalogIDs)
    }

    static func dismantleUIView(_ view: CameraPreviewView, coordinator: ScanCamera) {
        coordinator.stop()
    }
}

final class CameraPreviewView: UIView {
    var onLayout: (CGSize) -> Void = { _ in }
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    // swiftlint:disable:next force_cast
    var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }

    override func layoutSubviews() {
        super.layoutSubviews()
        onLayout(bounds.size)
    }
}

/// The capture session and the text recognition. The session is set up, started and
/// stopped on `sessionQueue`; frames arrive on `frameQueue`, and their text is read on
/// `textQueue`, one frame at a time.
final class ScanCamera: NSObject, AVCaptureVideoDataOutputSampleBufferDelegate, @unchecked Sendable {
    /// The rear camera: a multi-lens one when there is one, since it switches to the lens that can focus on a close card.
    static var device: AVCaptureDevice? {
        AVCaptureDevice.DiscoverySession(
            deviceTypes: [.builtInTripleCamera, .builtInDualWideCamera, .builtInWideAngleCamera],
            mediaType: .video, position: .back
        ).devices.first
    }

    private static let textInterval: TimeInterval = 0.1
    private static let viewInterval: TimeInterval = 0.05

    /// Main thread only.
    var onText: (String, ScanFrame?) -> Void = { _, _ in }
    var onView: (ArtMatch.WatchView) -> Void = { _ in }

    private let session = AVCaptureSession()
    private let output = AVCaptureVideoDataOutput()
    private let sessionQueue = DispatchQueue(label: "scan.session")
    private let frameQueue = DispatchQueue(label: "scan.frames", qos: .userInitiated)
    private let textQueue = DispatchQueue(label: "scan.text", qos: .userInitiated)
    private let imageContext = CIContext()
    // Main thread only.
    private var rotation: AVCaptureDevice.RotationCoordinator?
    private var rotationObservation: NSKeyValueObservation?
    // sessionQueue only.
    private var stopped = false
    // frameQueue only.
    private var lastRead: TimeInterval = 0
    private var lastView: TimeInterval = 0
    private var reading = false
    // textQueue only. The whole view's text (a slab's label) for the number it was read with: while
    // that number stays, reading its corner again is enough. Not kept for a slab: the next may be another cert.
    private var known: (id: String, text: String)?
    // Shared between the threads.
    private let lock = NSLock()
    private var paused = false
    private var viewSize = CGSize.zero
    private var catalogIDs: Set<String> = []

    func setPaused(_ value: Bool) { lock.withLock { paused = value } }
    func setViewSize(_ value: CGSize) { lock.withLock { viewSize = value } }
    func setCatalogIDs(_ value: Set<String>) { lock.withLock { catalogIDs = value } }
    private var state: (paused: Bool, viewSize: CGSize) { lock.withLock { (paused, viewSize) } }

    /// Call on the main thread, once camera access is granted.
    func start(previewLayer: AVCaptureVideoPreviewLayer) {
        previewLayer.session = session
        guard let device = Self.device else { return }
        NotificationCenter.default.addObserver(self, selector: #selector(runtimeError), name: AVCaptureSession.runtimeErrorNotification, object: session)
        let rotation = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: previewLayer)
        self.rotation = rotation
        sessionQueue.async { [self] in
            configure(device)
            if !stopped { session.startRunning() }
            // The connections exist now: keep the preview and the frames upright.
            DispatchQueue.main.async { [weak self, weak previewLayer] in
                guard let self else { return }
                self.rotationObservation = rotation.observe(\.videoRotationAngleForHorizonLevelPreview, options: [.initial, .new]) { [weak self] coordinator, _ in
                    let angle = coordinator.videoRotationAngleForHorizonLevelPreview
                    if let preview = previewLayer?.connection, preview.isVideoRotationAngleSupported(angle) {
                        preview.videoRotationAngle = angle
                    }
                    self?.rotateFrames(angle)
                }
            }
        }
    }

    func stop() {
        rotationObservation = nil
        rotation = nil
        onText = { _, _ in }
        onView = { _ in }
        setPaused(true)
        NotificationCenter.default.removeObserver(self)
        sessionQueue.async { [self] in
            stopped = true
            session.stopRunning()
        }
    }

    private func rotateFrames(_ angle: CGFloat) {
        sessionQueue.async { [self] in
            if let frames = output.connection(with: .video), frames.isVideoRotationAngleSupported(angle) {
                frames.videoRotationAngle = angle
            }
        }
    }

    private func configure(_ device: AVCaptureDevice) {
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        guard let input = try? AVCaptureDeviceInput(device: device), session.canAddInput(input) else { return }
        session.addInput(input)
        // As sharp as the camera allows: the card number is small.
        if let preset = [AVCaptureSession.Preset.hd4K3840x2160, .hd1920x1080, .high].first(where: session.canSetSessionPreset) {
            session.sessionPreset = preset
        }
        output.alwaysDiscardsLateVideoFrames = true
        output.setSampleBufferDelegate(self, queue: frameQueue)
        if session.canAddOutput(output) { session.addOutput(output) }

        guard (try? device.lockForConfiguration()) != nil else { return }
        defer { device.unlockForConfiguration() }
        if device.isFocusModeSupported(.continuousAutoFocus) { device.focusMode = .continuousAutoFocus }
        if device.isAutoFocusRangeRestrictionSupported { device.autoFocusRangeRestriction = .near }
        if device.isExposureModeSupported(.continuousAutoExposure) { device.exposureMode = .continuousAutoExposure }
        // A multi-lens camera starts at the ultra-wide picture: zoom to the normal lens's.
        if let wide = device.virtualDeviceSwitchOverVideoZoomFactors.first {
            device.videoZoomFactor = min(CGFloat(truncating: wide), device.maxAvailableVideoZoomFactor)
        }
    }

    /// The session stopped by itself (e.g. the media services restarted): start it again.
    /// Interruptions (a call, the app in the background) end by themselves.
    @objc private func runtimeError(_ notification: Notification) {
        sessionQueue.asyncAfter(deadline: .now() + 1) { [weak self] in
            guard let self, !self.stopped, !self.session.isRunning else { return }
            self.session.startRunning()
        }
    }

    // MARK: Reading frames (frameQueue, textQueue)

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        let (paused, size) = state
        let now = ProcessInfo.processInfo.systemUptime
        guard size.width > 0, size.height > 0, let buffer = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        if now - lastView >= Self.viewInterval, let frame = picture(buffer, viewSize: size, maxWidth: 240) {
            lastView = now
            let view = ArtMatch.watchView(frame.pixels, rect: ArtMatch.guideRect(
                frameW: Double(frame.pixels.width), frameH: Double(frame.pixels.height), viewW: frame.viewW, viewH: frame.viewH))
            DispatchQueue.main.async { [weak self] in self?.onView(view) }
        }
        guard !paused, !reading, now - lastRead >= Self.textInterval else { return }
        lastRead = now
        reading = true
        textQueue.async { [self] in
            let text = readText(buffer, viewSize: size)
            // The picture is only needed when there's a card number to go with it.
            let frame = text.contains(where: \.isNumber) ? picture(buffer, viewSize: size, maxWidth: 480) : nil
            frameQueue.async { [weak self] in self?.reading = false }
            DispatchQueue.main.async { [weak self] in
                guard let self, !self.state.paused else { return }
                self.onText(text, frame)
            }
        }
    }

    /// The text in the number's corner first, then everything on screen (a slab's label).
    private func readText(_ buffer: CVPixelBuffer, viewSize: CGSize) -> String {
        let frameW = Double(CVPixelBufferGetWidth(buffer))
        let frameH = Double(CVPixelBufferGetHeight(buffer))
        let number = Self.textRequest(
            ScanRegions.number(frameW: frameW, frameH: frameH, viewW: viewSize.width, viewH: viewSize.height), minimumTextHeight: 0.015)
        let whole = Self.textRequest(
            ScanRegions.visible(frameW: frameW, frameH: frameH, viewW: viewSize.width, viewH: viewSize.height), minimumTextHeight: 0.008)
        let handler = VNImageRequestHandler(cvPixelBuffer: buffer, orientation: .up)
        func read(_ request: VNRecognizeTextRequest) -> String {
            try? handler.perform([request])
            return (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }.joined(separator: "\n")
        }
        let numberText = read(number)
        let id = CardScan.matchCardIDs(numberText, catalogIDs: lock.withLock { catalogIDs }).first
        if let known, known.id == id { return numberText + "\n" + known.text }
        let wholeText = read(whole)
        known = nil
        if let id, CardScan.parseSlabLabel(wholeText) == nil { known = (id: id, text: wholeText) }
        return numberText + "\n" + wholeText
    }

    private static func textRequest(_ region: CGRect, minimumTextHeight: Float) -> VNRecognizeTextRequest {
        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.recognitionLanguages = ["en-US"]
        // Card numbers aren't words: correction would spoil them.
        request.usesLanguageCorrection = false
        request.minimumTextHeight = minimumTextHeight
        request.regionOfInterest = region
        return request
    }

    /// The frame, small: the comparisons are coarse.
    private func picture(_ buffer: CVPixelBuffer, viewSize: CGSize, maxWidth: Int) -> ScanFrame? {
        let image = CIImage(cvPixelBuffer: buffer)
        let scale = min(1, CGFloat(maxWidth) / image.extent.width)
        let small = image.transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        guard let cgImage = imageContext.createCGImage(small, from: small.extent.integral),
              let pixels = ArtMatch.pixels(of: cgImage, maxWidth: maxWidth) else { return nil }
        return ScanFrame(pixels: pixels, viewW: viewSize.width, viewH: viewSize.height)
    }
}
