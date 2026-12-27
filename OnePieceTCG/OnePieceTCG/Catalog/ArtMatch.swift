import CoreGraphics
import Foundation

/// Picks the art (printing) of a scanned card by comparing the camera picture with
/// each printing's art. Same logic as web/src/lib/artMatch.ts on the web and
/// android/app/src/main/java/com/chezley/onepiecetcg/domain/ArtMatch.kt on Android:
/// change them together, and keep ArtMatchTests.swift, artMatch.test.ts and
/// ArtMatchTest.kt on the same cases.
///
/// Once the scanner has read a card number (`CardScan`), only that card's
/// printings are candidates, so a coarse comparison is enough: each image becomes
/// an 8 × 11 grid of average colours, each channel normalised (mean 0, spread 1)
/// so lighting and white balance matter little. The camera picture is cropped to
/// the on-screen card guide, tried at a few sizes and positions (the card is
/// rarely exactly in the guide; in a slab it is smaller and lower), and the
/// closest printing wins — but only when it is clearly closer than any other art.
/// Otherwise the scanner asks. Reprints usually share an art: printings whose
/// arts are nearly identical count as one, and the first of them is picked.
enum ArtMatch {
    static let gridW = 8
    static let gridH = 11
    /// The guide or art is first averaged down to this size (about the card's 63:88 shape).
    private static let workW = 48
    private static let workH = 66
    /// Added to each colour before taking shares.
    private static let dark = 8.0

    /// The card guide drawn on the camera view: inset from the view's edges by these fractions.
    static let guideInsetX = 0.12
    static let guideInsetY = 0.1

    /// Pick only when the best art is at most this far …
    static let maxDistance = 0.65
    /// … and at least this much closer than the next different art.
    static let minMargin = 0.15
    /// Printings whose arts are this close are the same art (a reprint).
    static let sameArt = 0.12

    struct Rect: Equatable, Sendable {
        var x: Double
        var y: Double
        var width: Double
        var height: Double
    }

    /// RGBA pixels, 4 bytes per pixel, row by row.
    struct Pixels: Sendable {
        let data: [UInt8]
        let width: Int
        let height: Int
    }

    struct Reference: Sendable {
        let printing: String
        /// Nil when the art couldn't be loaded.
        let descriptor: [Double]?
    }

    struct Pick: Equatable, Sendable {
        /// The closest printing (the first of its art), or nil when nothing could be compared.
        let printing: String?
        /// Whether it is safe to add without asking.
        let confident: Bool
    }

    /// The guide's rectangle in camera-frame pixels. The frame fills a view of
    /// `viewW` × `viewH` scaled to cover it (centred, the overflow cut off); the
    /// guide is inset from the view's edges.
    static func guideRect(frameW: Double, frameH: Double, viewW: Double, viewH: Double) -> Rect {
        let scale = max(viewW / frameW, viewH / frameH)
        let offX = (frameW * scale - viewW) / 2
        let offY = (frameH * scale - viewH) / 2
        return Rect(
            x: (viewW * guideInsetX + offX) / scale,
            y: (viewH * guideInsetY + offY) / scale,
            width: viewW * (1 - 2 * guideInsetX) / scale,
            height: viewH * (1 - 2 * guideInsetY) / scale
        )
    }

    /// Averages a rectangle of the pixels down to workW × workH RGB values.
    private static func resample(_ px: Pixels, _ r: Rect) -> [Double] {
        var out = [Double](repeating: 0, count: workW * workH * 3)
        for oy in 0..<workH {
            let y0 = max(0, Int(floor(r.y + r.height * Double(oy) / Double(workH))))
            let y1 = min(px.height, max(y0 + 1, Int(ceil(r.y + r.height * Double(oy + 1) / Double(workH)))))
            for ox in 0..<workW {
                let x0 = max(0, Int(floor(r.x + r.width * Double(ox) / Double(workW))))
                let x1 = min(px.width, max(x0 + 1, Int(ceil(r.x + r.width * Double(ox + 1) / Double(workW)))))
                var red = 0.0, green = 0.0, blue = 0.0
                var n = 0
                if y0 < y1 && x0 < x1 {
                    for y in y0..<y1 {
                        for x in x0..<x1 {
                            let i = (y * px.width + x) * 4
                            red += Double(px.data[i])
                            green += Double(px.data[i + 1])
                            blue += Double(px.data[i + 2])
                            n += 1
                        }
                    }
                }
                let o = (oy * workW + ox) * 3
                if n > 0 {
                    out[o] = red / Double(n)
                    out[o + 1] = green / Double(n)
                    out[o + 2] = blue / Double(n)
                }
            }
        }
        return out
    }

    /// The grid descriptor of a crop of the working image (in working-image pixels):
    /// the shares of red and blue in each cell's light. Shares, not brightness, so a
    /// shadow, a bright stripe or glare on the card changes little.
    private static func grid(_ work: [Double], _ cx: Double, _ cy: Double, _ cw: Double, _ ch: Double) -> [Double] {
        var reds: [Double] = []
        var blues: [Double] = []
        reds.reserveCapacity(gridW * gridH)
        blues.reserveCapacity(gridW * gridH)
        for gy in 0..<gridH {
            let y0 = Int(floor(cy + ch * Double(gy) / Double(gridH)))
            let y1 = min(workH, max(y0 + 1, Int(ceil(cy + ch * Double(gy + 1) / Double(gridH)))))
            for gx in 0..<gridW {
                let x0 = Int(floor(cx + cw * Double(gx) / Double(gridW)))
                let x1 = min(workW, max(x0 + 1, Int(ceil(cx + cw * Double(gx + 1) / Double(gridW)))))
                var red = 0.0, green = 0.0, blue = 0.0
                var n = 0
                if y0 < y1 && x0 < x1 {
                    for y in y0..<y1 {
                        for x in x0..<x1 {
                            let o = (y * workW + x) * 3
                            red += work[o]
                            green += work[o + 1]
                            blue += work[o + 2]
                            n += 1
                        }
                    }
                }
                let count = Double(max(1, n))
                // `dark` keeps the noise of nearly black cells small.
                let light = (red + green + blue) / count + 3 * dark
                reds.append((red / count + dark) / light)
                blues.append((blue / count + dark) / light)
            }
        }
        return normalized(reds) + normalized(blues)
    }

    /// Mean 0, spread 1; a plain picture (no spread but rounding) stays flat.
    private static func normalized(_ values: [Double]) -> [Double] {
        let mean = values.reduce(0, +) / Double(values.count)
        let sd = (values.reduce(0) { $0 + ($1 - mean) * ($1 - mean) } / Double(values.count)).squareRoot()
        return values.map { sd < 1e-6 ? 0 : ($0 - mean) / sd }
    }

    /// The descriptor of a whole image (a printing's art), or of `rect` of it.
    static func artDescriptor(_ px: Pixels, rect: Rect? = nil) -> [Double] {
        let r = rect ?? Rect(x: 0, y: 0, width: Double(px.width), height: Double(px.height))
        return grid(resample(px, r), 0, 0, Double(workW), Double(workH))
    }

    // Crops tried inside the guide: size, x positions, y positions (positions as a
    // fraction of the leftover room: 0 = left/top, 1 = right/bottom).
    private static let rawCrops: [(Double, [Double], [Double])] = [
        (1, [0.5], [0.5]),
        (0.92, [0, 0.5, 1], [0, 0.5, 1]),
        (0.84, [0, 0.25, 0.5, 0.75, 1], [0, 0.25, 0.5, 0.75, 1]),
        (0.78, [0, 0.25, 0.5, 0.75, 1], [0, 0.25, 0.5, 0.75, 1]),
    ]
    // In a slab the card is about two thirds of the guide's width, below the label.
    private static let slabCrops: [(Double, [Double], [Double])] =
        [0.76, 0.72, 0.68, 0.64, 0.6].map { ($0, [0.25, 0.5, 0.75], [0.5, 0.75, 1]) }

    /// Descriptors of the crops of the guide `rect` to compare (raw card, or card in a slab).
    static func scanDescriptors(_ px: Pixels, rect: Rect, slab: Bool = false) -> [[Double]] {
        let work = resample(px, rect)
        var out: [[Double]] = []
        for (s, xs, ys) in slab ? slabCrops : rawCrops {
            let cw = Double(workW) * s
            let ch = Double(workH) * s
            for fy in ys {
                for fx in xs {
                    out.append(grid(work, (Double(workW) - cw) * fx, (Double(workH) - ch) * fy, cw, ch))
                }
            }
        }
        return out
    }

    /// Mean squared difference of two descriptors: 0 for the same picture, about 2 for unrelated ones.
    static func descriptorDistance(_ a: [Double], _ b: [Double]) -> Double {
        var sum = 0.0
        for i in a.indices { sum += (a[i] - b[i]) * (a[i] - b[i]) }
        return sum / Double(a.count)
    }

    /// Picks the printing whose art the scan shows. `references` are the card's
    /// printings in printing order (standard art first). Confident only when every
    /// art could be compared, the best is close enough and clearly closer than any
    /// other art. When it isn't clearly closer than the standard art, the standard
    /// art is the guess. A card with one printing needs no picture at all.
    static func pickArt(_ references: [Reference], scans: [[Double]]) -> Pick {
        if references.count == 1 { return Pick(printing: references[0].printing, confident: true) }
        let known = references.compactMap { r in r.descriptor.map { (printing: r.printing, descriptor: $0) } }
        guard !known.isEmpty, !scans.isEmpty else { return Pick(printing: nil, confident: false) }
        let scored = known.map { r in (ref: r, d: scans.map { descriptorDistance($0, r.descriptor) }.min()!) }
        var best = scored[0]
        for s in scored.dropFirst() where s.d < best.d { best = s }
        let bestArt = best.ref.descriptor
        func isSameArt(_ descriptor: [Double]) -> Bool { descriptorDistance(descriptor, bestArt) <= sameArt }
        // The first printing (in order) with the best art: the standard art over its reprints.
        let closest = known.first { isSameArt($0.descriptor) }!.printing
        let second = scored.filter { !isSameArt($0.ref.descriptor) }.map(\.d).min() ?? .infinity
        let confident = known.count == references.count && best.d <= maxDistance && second - best.d >= minMargin
        let standard = scored[0]
        let isStandard = !confident && standard.ref.printing == references[0].printing && standard.d - best.d < minMargin
        return Pick(printing: isStandard ? standard.ref.printing : closest, confident: confident)
    }

    // MARK: Another copy of the same card (CopyWatch)

    /// A picture of the guide for `CopyWatch`: its middle, and crops around it that allow for a small move.
    struct WatchView: Sendable {
        let middle: [Double]
        let crops: [[Double]]
    }

    /// The guide `rect` of a camera picture, for `CopyWatch`.
    static func watchView(_ px: Pixels, rect: Rect) -> WatchView {
        let work = resample(px, rect)
        func crop(_ s: Double, _ fx: Double, _ fy: Double) -> [Double] {
            grid(work, Double(workW) * (1 - s) * fx, Double(workH) * (1 - s) * fy, Double(workW) * s, Double(workH) * s)
        }
        let positions = [0, 0.25, 0.5, 0.75, 1]
        var crops: [[Double]] = []
        for s in [0.64, 0.7, 0.76] {
            for fy in positions { for fx in positions { crops.append(crop(s, fx, fy)) } }
        }
        return WatchView(middle: crop(0.7, 0.5, 0.5), crops: crops)
    }

    /// How different a picture is from an earlier one, allowing for a small move.
    static func watchDistance(_ earlier: WatchView, _ now: WatchView) -> Double {
        now.crops.map { descriptorDistance(earlier.middle, $0) }.min() ?? .infinity
    }

    /// The pixels of an image, drawn at most `maxWidth` wide (the comparison is coarse).
    static func pixels(of image: CGImage, maxWidth: Int) -> Pixels? {
        let width = min(image.width, maxWidth)
        let height = max(1, image.height * width / max(1, image.width))
        var data = [UInt8](repeating: 0, count: width * height * 4)
        let drawn: Bool = data.withUnsafeMutableBytes { buffer in
            guard let context = CGContext(
                data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
            ) else { return false }
            context.interpolationQuality = .medium
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        return drawn ? Pixels(data: data, width: width, height: height) : nil
    }
}

/// Notices the next copy of a card put on top of (or in place of) the last one.
/// Its number never leaves the view for long, but the picture tells: the card is
/// covered, then the same picture is back and still. `see` gets a picture about
/// every 0.05 s, more often than text can be read.
struct CopyWatch {
    /// A picture further than this from the card's no longer shows it: a hand or another card is over it.
    private static let awayDistance = 0.6
    /// So different that one picture is enough.
    private static let goneDistance = 1.0
    /// A picture at most this far shows the card again. On real footage a hand's shadow gives up to 0.51, a card dropped on top 1.2 or more.
    private static let backDistance = 0.42
    /// Two pictures in a row at most this far apart: nothing moves.
    private static let stillDistance = 0.15
    /// Pictures (one per 0.05 s or so) in a row that decide the card went, or came back.
    private static let count = 2
    /// Still pictures of something else until that becomes the picture to watch.
    private static let restartCount = 15

    private var card: ArtMatch.WatchView?
    private var last: ArtMatch.WatchView?
    private var away = false
    private var streak = 0
    private var still = 0

    /// Watches a new card, from the next still picture on.
    mutating func restart() {
        card = nil
        away = false
        streak = 0
        still = 0
    }

    /// The next picture; true when another copy of the card has come.
    mutating func see(_ now: ArtMatch.WatchView) -> Bool {
        let isStill = last.map { ArtMatch.watchDistance($0, now) <= Self.stillDistance } ?? false
        last = now
        guard let card else {
            if isStill { self.card = now }
            return false
        }
        let distance = ArtMatch.watchDistance(card, now)
        if !away {
            streak = distance > Self.awayDistance ? streak + 1 : 0
            if streak >= Self.count || distance > Self.goneDistance {
                away = true
                streak = 0
                still = 0
            }
            return false
        }
        still = isStill ? still + 1 : 0
        streak = isStill && distance <= Self.backDistance ? streak + 1 : 0
        if streak >= Self.count {
            away = false
            streak = 0
            return true
        }
        // Something else stays (the card was moved, or the first picture had a hand in it): watch that.
        if still >= Self.restartCount {
            restart()
            self.card = now
        }
        return false
    }
}
