import CoreGraphics
import Foundation

/// Picks the art (printing) of a scanned card by comparing the camera picture with
/// each printing's art. Same logic as web/src/lib/artMatch.ts on the web and
/// android/app/src/main/java/com/chezley/onepiecetcg/domain/ArtMatch.kt on Android:
/// change them together, and keep ArtMatchTests.swift, artMatch.test.ts and
/// ArtMatchTest.kt on the same cases.
///
/// Once the scanner has read a card number (`CardScan`), only that card's
/// printings are candidates. Images are compared by their outlines: each becomes a
/// 32 × 44 grid of how much lighter or darker every cell is than the cells around
/// it. Brightness and colour drop out, so shadows, a light stripe, or a coloured
/// box around the card matter little. The camera picture is cropped to
/// the on-screen card guide, tried at a few sizes and many positions (the card is
/// rarely exactly in the guide; in a slab it is smaller and lower), and the
/// closest printing wins — but only when it is clearly closer than any other art.
/// Otherwise the scanner asks. Reprints usually share an art: printings whose
/// arts are nearly identical count as one, and the first of them is picked.
enum ArtMatch {
    /// The card guide drawn on the camera view: inset from the view's edges by these fractions.
    static let guideInsetX = 0.12
    static let guideInsetY = 0.1

    /// Pick only when the best art is at most this far …
    static let maxDistance = 0.8
    /// … and at least this much closer than the next different art.
    static let minMargin = 0.08
    /// Printings whose arts are this close are the same art (a reprint).
    static let sameArt = 0.25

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

    /// Sums of red, green and blue over everything above and left of each pixel, so the mean of any rectangle is quick to get.
    private struct Sums {
        let width: Int
        let height: Int
        /// (width + 1) × (height + 1) × 3.
        let data: [Double]
    }

    /// Averages a rectangle of the pixels down to `w` × `h` and sums it up.
    private static func resample(_ px: Pixels, _ r: Rect, _ w: Int, _ h: Int) -> Sums {
        let row = (w + 1) * 3
        var sums = [Double](repeating: 0, count: row * (h + 1))
        // Straight through pointers: this runs many times a second, also in debug builds.
        px.data.withUnsafeBufferPointer { pixels in
            sums.withUnsafeMutableBufferPointer { data in
                for oy in 0..<h {
                    let y0 = max(0, Int(floor(r.y + r.height * Double(oy) / Double(h))))
                    let y1 = min(px.height, max(y0 + 1, Int(ceil(r.y + r.height * Double(oy + 1) / Double(h)))))
                    for ox in 0..<w {
                        let x0 = max(0, Int(floor(r.x + r.width * Double(ox) / Double(w))))
                        let x1 = min(px.width, max(x0 + 1, Int(ceil(r.x + r.width * Double(ox + 1) / Double(w)))))
                        var red = 0, green = 0, blue = 0
                        var y = y0
                        while y < y1 {
                            var i = (y * px.width + x0) * 4
                            let end = (y * px.width + x1) * 4
                            while i < end {
                                red += Int(pixels[i])
                                green += Int(pixels[i + 1])
                                blue += Int(pixels[i + 2])
                                i += 4
                            }
                            y += 1
                        }
                        let n = Double(max(1, max(0, y1 - y0) * max(0, x1 - x0)))
                        let o = (oy + 1) * row + (ox + 1) * 3
                        data[o] = Double(red) / n + data[o - 3] + data[o - row] - data[o - row - 3]
                        data[o + 1] = Double(green) / n + data[o - 2] + data[o - row + 1] - data[o - row - 2]
                        data[o + 2] = Double(blue) / n + data[o - 1] + data[o - row + 2] - data[o - row - 1]
                    }
                }
            }
        }
        return Sums(width: w, height: h, data: sums)
    }

    /// Average red, green and blue of each cell of a `cols` × `rows` grid over a crop, cell after cell.
    private static func cells(_ sums: Sums, _ cx: Double, _ cy: Double, _ cw: Double, _ ch: Double, _ cols: Int, _ rows: Int) -> [Double] {
        let row = (sums.width + 1) * 3
        let stride = (cols + 1) * 3
        // The sums at the grid's corners, between pixels in proportion.
        var corners = [Double](repeating: 0, count: stride * (rows + 1))
        var out = [Double](repeating: 0, count: cols * rows * 3)
        let area = cw / Double(cols) * ch / Double(rows)
        sums.data.withUnsafeBufferPointer { data in
            corners.withUnsafeMutableBufferPointer { corners in
                var k = 0
                for gy in 0...rows {
                    let y = min(Double(sums.height), max(0, cy + ch * Double(gy) / Double(rows)))
                    let y0 = min(sums.height - 1, Int(y))
                    let fy = y - Double(y0)
                    for gx in 0...cols {
                        let x = min(Double(sums.width), max(0, cx + cw * Double(gx) / Double(cols)))
                        let x0 = min(sums.width - 1, Int(x))
                        let fx = x - Double(x0)
                        for o in (y0 * row + x0 * 3)..<(y0 * row + x0 * 3 + 3) {
                            let above: Double = data[o] * (1 - fx) + data[o + 3] * fx
                            let below: Double = data[o + row] * (1 - fx) + data[o + row + 3] * fx
                            corners[k] = above * (1 - fy) + below * fy
                            k += 1
                        }
                    }
                }
                out.withUnsafeMutableBufferPointer { out in
                    for gy in 0..<rows {
                        for gx in 0..<cols {
                            for c in 0..<3 {
                                let o = gy * stride + gx * 3 + c
                                let sum: Double = corners[o] + corners[o + stride + 3] - corners[o + 3] - corners[o + stride]
                                out[(gy * cols + gx) * 3 + c] = sum / area
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    /// Cells around a cell it is compared with, each way.
    private static let around = 3
    /// Added to the spread around a cell, so the noise of plain parts stays small.
    private static let plain = 4.0

    /// How much lighter or darker each cell is than those around it, without the outer `border` cells; mean 0, spread 1.
    private static func outlines(_ rgb: [Double], _ cols: Int, _ rows: Int, border: Int) -> [Double] {
        let w = cols + 1
        var sum = [Double](repeating: 0, count: w * (rows + 1))
        var squares = [Double](repeating: 0, count: w * (rows + 1))
        var grey = [Double](repeating: 0, count: cols * rows)
        for y in 0..<rows {
            for x in 0..<cols {
                let i = y * cols + x
                let v = (rgb[i * 3] + rgb[i * 3 + 1] + rgb[i * 3 + 2]) / 3
                grey[i] = v
                let o = (y + 1) * w + x + 1
                sum[o] = v + sum[o - 1] + sum[o - w] - sum[o - w - 1]
                squares[o] = v * v + squares[o - 1] + squares[o - w] - squares[o - w - 1]
            }
        }
        var out: [Double] = []
        out.reserveCapacity((cols - 2 * border) * (rows - 2 * border))
        for y in border..<(rows - border) {
            let y0 = max(0, y - around)
            let y1 = min(rows, y + around + 1)
            for x in border..<(cols - border) {
                let x0 = max(0, x - around)
                let x1 = min(cols, x + around + 1)
                let n = Double((y1 - y0) * (x1 - x0))
                let a = y0 * w + x0, b = y0 * w + x1, c = y1 * w + x0, d = y1 * w + x1
                let mean: Double = (sum[d] - sum[b] - sum[c] + sum[a]) / n
                let square: Double = (squares[d] - squares[b] - squares[c] + squares[a]) / n
                let spread = max(0, square - mean * mean).squareRoot()
                out.append((grey[y * cols + x] - mean) / (spread + plain))
            }
        }
        return normalized(out)
    }

    /// Mean 0, spread 1; a plain picture (no spread but rounding) stays flat.
    private static func normalized(_ values: [Double]) -> [Double] {
        let mean = values.reduce(0, +) / Double(values.count)
        let sd = (values.reduce(0) { $0 + ($1 - mean) * ($1 - mean) } / Double(values.count)).squareRoot()
        return values.map { sd < 1e-6 ? 0 : ($0 - mean) / sd }
    }

    /// The guide or art is first averaged down to this size (about the card's 63:88 shape).
    private static let workW = 96
    private static let workH = 132
    private static let cols = 32
    private static let rows = 44
    /// The card's edge and what's around it don't count.
    private static let border = 3

    private static func artCrop(_ work: Sums, _ x: Double, _ y: Double, _ w: Double, _ h: Double) -> [Double] {
        outlines(cells(work, x, y, w, h, cols, rows), cols, rows, border: border)
    }

    /// The descriptor of a whole image (a printing's art), or of `rect` of it.
    static func artDescriptor(_ px: Pixels, rect: Rect? = nil) -> [Double] {
        let r = rect ?? Rect(x: 0, y: 0, width: Double(px.width), height: Double(px.height))
        return artCrop(resample(px, r, workW, workH), 0, 0, Double(workW), Double(workH))
    }

    /// Sizes of the crops tried inside the guide, and the part of the leftover room they are tried over (0 = left/top, 1 = right/bottom).
    private struct Crops {
        let sizes: [Double]
        let x: (from: Double, to: Double)
        let y: (from: Double, to: Double)
    }
    private static let rawCrops = Crops(sizes: [1, 0.94, 0.88, 0.82, 0.76], x: (0, 1), y: (0, 1))
    // In a slab the card is about two thirds of the guide's width, below the label.
    private static let slabCrops = Crops(sizes: [0.78, 0.72, 0.66, 0.6], x: (0.25, 0.75), y: (0.5, 1))
    /// Crops of one size are about this far apart, as a part of the guide.
    private static let cropStep = 0.03

    /// Descriptors of the crops of the guide `rect` to compare (raw card, or card in a slab).
    static func scanDescriptors(_ px: Pixels, rect: Rect, slab: Bool = false) -> [[Double]] {
        let work = resample(px, rect, workW, workH)
        let crops = slab ? slabCrops : rawCrops
        var out: [[Double]] = []
        for s in crops.sizes {
            let steps = Int(((1 - s) * (crops.x.to - crops.x.from) / cropStep).rounded())
            func at(_ range: (from: Double, to: Double), _ i: Int) -> Double {
                let part = steps == 0 ? (range.from + range.to) / 2 : range.from + (range.to - range.from) * Double(i) / Double(steps)
                return (1 - s) * part
            }
            for iy in 0...steps {
                for ix in 0...steps {
                    out.append(artCrop(work, Double(workW) * at(crops.x, ix), Double(workH) * at(crops.y, iy), Double(workW) * s, Double(workH) * s))
                }
            }
        }
        return out
    }

    /// How different two descriptors are: 0 for the same picture, about 1 for unrelated ones.
    static func descriptorDistance(_ a: [Double], _ b: [Double]) -> Double {
        var sum = 0.0
        a.withUnsafeBufferPointer { a in
            b.withUnsafeBufferPointer { b in
                for i in 0..<a.count { sum += a[i] * b[i] }
            }
        }
        return 1 - sum / Double(a.count)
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

    private static let gridW = 8
    private static let gridH = 11
    /// Added to each colour before taking shares: keeps the noise of nearly black cells small.
    private static let dark = 8.0

    /// The shares of red and blue in the light of each cell of a coarse grid over a crop.
    private static func colours(_ work: Sums, _ x: Double, _ y: Double, _ w: Double, _ h: Double) -> [Double] {
        let rgb = cells(work, x, y, w, h, gridW, gridH)
        var reds: [Double] = []
        var blues: [Double] = []
        for i in stride(from: 0, to: rgb.count, by: 3) {
            let light: Double = rgb[i] + rgb[i + 1] + rgb[i + 2] + 3 * dark
            reds.append((rgb[i] + dark) / light)
            blues.append((rgb[i + 2] + dark) / light)
        }
        return normalized(reds) + normalized(blues)
    }

    /// A picture of the guide for `CopyWatch`.
    struct WatchView: Sendable {
        /// The outlines of the whole guide: shows whether anything moved, even slightly.
        let rest: [Double]
        /// The coarse colours of its middle, and of crops around it that allow for a small move.
        let middle: [Double]
        let crops: [[Double]]
    }

    private static let watchW = 48
    private static let watchH = 66

    /// The guide `rect` of a camera picture, for `CopyWatch`.
    static func watchView(_ px: Pixels, rect: Rect) -> WatchView {
        let work = resample(px, rect, watchW, watchH)
        let w = Double(watchW)
        let h = Double(watchH)
        func crop(_ s: Double, _ fx: Double, _ fy: Double) -> [Double] {
            colours(work, w * (1 - s) * fx, h * (1 - s) * fy, w * s, h * s)
        }
        let positions = [0, 0.25, 0.5, 0.75, 1]
        var crops: [[Double]] = []
        for s in [0.64, 0.7, 0.76] {
            for fy in positions { for fx in positions { crops.append(crop(s, fx, fy)) } }
        }
        let rest = outlines(cells(work, 0, 0, w, h, watchW, watchH), watchW, watchH, border: 0)
        return WatchView(rest: rest, middle: crop(0.7, 0.5, 0.5), crops: crops)
    }

    /// How different a picture is from an earlier one, allowing for a small move: 0 the same, about 2 unrelated.
    static func watchDistance(_ earlier: WatchView, _ now: WatchView) -> Double {
        var best = Double.infinity
        earlier.middle.withUnsafeBufferPointer { middle in
            for crop in now.crops {
                var sum = 0.0
                crop.withUnsafeBufferPointer { crop in
                    for i in 0..<crop.count {
                        let d = middle[i] - crop[i]
                        sum += d * d
                    }
                }
                best = min(best, sum / Double(crop.count))
            }
        }
        return best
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
/// Its number never leaves the view for long, but the picture tells. `see` gets a
/// picture about every 0.05 s, more often than text can be read.
///
/// With the phone on a stand every card comes to rest, never exactly where the
/// last one did: the picture changed a lot and what rests there now lies differently.
/// A phone held by hand never rests: there the card is covered, then the same
/// picture is back.
struct CopyWatch {
    enum Event {
        /// Another copy of the card has come.
        case copy
        /// Something has come that looks different.
        case other
        /// What lay there was nudged.
        case moved
    }

    /// A picture further than this from the card's no longer shows it: a hand or another card is over it.
    private static let awayDistance = 0.55
    /// So different that one picture is enough when the phone is held by hand.
    private static let goneDistance = 1.0
    /// A picture at most this far shows the card again.
    private static let backDistance = 0.42
    /// Two pictures in a row at most this far apart: nothing moves much.
    private static let stillDistance = 0.15
    /// Pictures (one per 0.05 s or so) in a row that decide the card went, or came back.
    private static let count = 2
    /// Still pictures of something else until that becomes the picture to watch.
    private static let restartCount = 15
    /// Outlines at most this far apart: nothing moved at all. On real footage a card
    /// lying still gives 0.01, also after a hand's shadow; another copy dropped on it 0.10 or more.
    private static let restSame = 0.03
    /// The same while nothing came over it.
    private static let restFlicker = 0.08
    /// Pictures in a row without any move: what lies there has come to rest.
    private static let restCount = 3
    /// Pictures a flicker may last.
    private static let restGap = 10
    /// Pictures without a rest until the phone counts as held by hand.
    private static let restLost = 100
    /// Something that came to rest at most this far from the card's picture is another copy; anything else must be read first.
    private static let copyDistance = 0.5
    /// Resting pictures remembered: taking the top card off the pile shows the one before.
    private static let restsKept = 4

    private var card: ArtMatch.WatchView?
    private var last: ArtMatch.WatchView?
    private var away = false
    private var streak = 0
    private var still = 0
    /// What came to rest since the card counted, the latest last.
    private var rests: [ArtMatch.WatchView] = []
    private var resting = 0
    private var sinceRest = 0

    /// Watches a new card, from the next still picture on.
    mutating func restart() {
        card = nil
        away = false
        streak = 0
        still = 0
        rests = []
        resting = 0
        sinceRest = 0
    }

    /// What rests there now was read as the same card.
    mutating func accept() {
        card = rests.last ?? card
    }

    /// Whether what lies there came to rest and nothing happened since: nothing new can be in the picture.
    var unchanged: Bool { !rests.isEmpty && sinceRest < Self.restGap && !away }

    /// The next picture; what has come since the one before, if anything.
    mutating func see(_ now: ArtMatch.WatchView) -> Event? {
        let previous = last
        last = now
        guard let previous else { return nil }
        resting = ArtMatch.descriptorDistance(previous.rest, now.rest) <= Self.restSame ? resting + 1 : 0
        if resting >= Self.restCount { return rested(now) }
        if !rests.isEmpty {
            sinceRest += 1
            if sinceRest < Self.restLost {
                if !away, let card, ArtMatch.watchDistance(card, now) > Self.awayDistance { away = true }
                return nil
            }
            rests = []
        }
        return held(now, isStill: ArtMatch.watchDistance(previous, now) <= Self.stillDistance) ? .copy : nil
    }

    /// Something lies still.
    private mutating func rested(_ now: ArtMatch.WatchView) -> Event? {
        sinceRest = 0
        let first = rests.isEmpty
        // Without anything over it, a small change is only a flicker of the light or the focus.
        let same = away ? Self.restSame : Self.restFlicker
        let known = rests.lastIndex { ArtMatch.descriptorDistance($0.rest, now.rest) <= same }
        let came = away && known == nil
        away = false
        streak = 0
        still = 0
        if let known {
            // Nothing new, or the top card was taken off again. Follow slow changes of the light.
            rests = rests.prefix(known) + [now]
            return nil
        }
        let watched = card ?? now
        card = watched
        // Moved without anything coming over it: the phone or the card was nudged.
        rests = came || first ? Array((rests + [now]).suffix(Self.restsKept)) : [now]
        if !came { return first ? nil : .moved }
        if ArtMatch.watchDistance(watched, now) > Self.copyDistance { return .other }
        card = now
        return .copy
    }

    /// The phone is held by hand; true when another copy has come.
    private mutating func held(_ now: ArtMatch.WatchView, isStill: Bool) -> Bool {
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
