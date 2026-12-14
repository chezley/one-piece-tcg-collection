import Foundation

/// Share a deck as an image: the layout maths behind the deck builder's
/// "Share as image".
///
/// The picture shows the Leader large (left in landscape, top in portrait),
/// then a grid of the main deck with one tile per art played and a copy-count
/// badge on each, then a footer with the deck's name, the Leader's colours and
/// name, the card count and the app's name and address.
///
/// Everything here is plain numbers so every platform draws the same picture:
/// iOS renders `DeckImageView` with `ImageRenderer`, the website draws on a
/// canvas, Android on a Bitmap. Port of `web/src/lib/deckImage.ts`, also
/// ported to `android/app/src/main/java/com/chezley/onepiecetcg/domain/DeckImage.kt` —
/// change them together with their tests (DeckImageTests.swift,
/// deckImage.test.ts, DeckImageTest.kt).
enum DeckImage {
    enum Layout: String, CaseIterable, Identifiable {
        case landscape, portrait
        var id: String { rawValue }
        var name: String { self == .landscape ? "Landscape" : "Portrait" }
        var hint: String { self == .landscape ? "For X and Discord" : "For phone stories" }
    }

    /// Address printed in the footer: the public website.
    static let url = "optcg.chezley-1997.workers.dev"

    /// Cards are 5 wide by 7 tall (63 × 88 mm, rounded).
    private static let aspectW = 5
    private static let aspectH = 7
    /// Space between tiles.
    static let tileGap = 12
    /// Space between the Leader and the grid, and above the footer.
    private static let sectionGap = 32
    private static let footerGap = 24
    private static let mainDeckSize = 50

    struct Rect: Equatable {
        var x: Int, y: Int, w: Int, h: Int
    }

    /// A deck line as the picture needs it.
    struct Line {
        var id: String
        var category: String
        var cost: Int?
        var variants: [String]
        var count: Int
    }

    /// One tile of the grid: one art of one card and the copies played in it.
    struct Tile: Equatable {
        var cardID: String
        /// Printing shown (`OP01-025_p1`, or the card ID for the standard art).
        var printing: String
        var copies: Int
    }

    struct Badge: Equatable {
        /// Centre and radius of the copy-count circle.
        var cx: Int, cy: Int, r: Int
        var fontSize: Int
    }

    struct TextSpot: Equatable {
        var x: Int, baseline: Int, fontSize: Int, maxWidth: Int
        /// Right-aligned at `x` (else left-aligned).
        var alignRight = false
    }

    struct PlacedTile: Equatable {
        var rect: Rect
        var badge: Badge
    }

    struct Frame: Equatable {
        var width: Int, height: Int
        var leader: Rect
        var tiles: [PlacedTile]
        /// Corner radius of the grid's cards and of the Leader.
        var tileRadius: Int
        var leaderRadius: Int
        /// Leader colours as a thin bar above the footer (see `stripeSegments`).
        var stripe: Rect
        var footer: Rect
        var title: TextSpot
        var subtitle: TextSpot
        /// Right-aligned at `x` in landscape, left-aligned in portrait.
        var credit: TextSpot
    }

    private static let categoryOrder = ["Character", "Event", "Stage"]

    private static func categoryRank(_ category: String) -> Int {
        categoryOrder.firstIndex(of: category) ?? categoryOrder.count
    }

    /// The grid's tiles: Characters, then Events, then Stages (anything else
    /// last), each by cost (no cost last), then card number. A card played in
    /// several arts gets one tile per art, in printing order.
    static func tiles(art: [String: String], artCopies: [String: Int], lines: [Line]) -> [Tile] {
        gridOrder(lines)
            .flatMap { line in
                Printings.split(art: art, artCopies: artCopies, id: line.id, variants: line.variants, count: line.count)
                    .map { Tile(cardID: line.id, printing: $0.printing, copies: $0.copies) }
            }
    }

    /// The order of a deck shown as a grid (the shared picture and the deck
    /// builder's grid view): Characters, then Events, then Stages (anything
    /// else last), each by cost (no cost last), then card number. Lines
    /// without copies are dropped.
    static func gridOrder(_ lines: [Line]) -> [Line] {
        lines
            .filter { $0.count > 0 }
            .sorted { a, b in
                let ra = categoryRank(a.category), rb = categoryRank(b.category)
                if ra != rb { return ra < rb }
                let ca = a.cost ?? Int.max, cb = b.cost ?? Int.max
                if ca != cb { return ca < cb }
                return a.id < b.id
            }
    }

    /// Integer division rounding down, as JavaScript's `Math.floor(a / b)`.
    private static func floorDiv(_ a: Int, _ b: Int) -> Int {
        let q = a / b
        return (a % b != 0 && (a < 0) != (b < 0)) ? q - 1 : q
    }

    /// Columns, rows and tile width that make `count` tiles as large as
    /// possible (but no wider than `maxWidth`) inside `width` × `height`. Ties
    /// go to more columns (a short deck fills a row first). Integer maths only, so every platform gets the
    /// same numbers.
    static func fitGrid(count: Int, width: Int, height: Int, maxWidth: Int, gap: Int = tileGap)
        -> (columns: Int, rows: Int, tileWidth: Int) {
        guard count > 0 else { return (0, 0, 0) }
        var best = (columns: 1, rows: count, tileWidth: -1)
        for columns in 1...count {
            let rows = (count + columns - 1) / columns
            let byWidth = floorDiv(width - (columns - 1) * gap, columns)
            let byHeight = floorDiv((height - (rows - 1) * gap) * aspectW, rows * aspectH)
            let tileWidth = max(0, min(byWidth, byHeight, maxWidth))
            if tileWidth >= best.tileWidth { best = (columns, rows, tileWidth) }
        }
        return best
    }

    /// Height of a card `width` wide.
    static func cardHeight(_ width: Int) -> Int { floorDiv(width * aspectH, aspectW) }

    /// Width of a card `height` tall.
    static func cardWidth(_ height: Int) -> Int { floorDiv(height * aspectW, aspectH) }

    private static func badge(for rect: Rect) -> Badge {
        let r = max(12, rect.w / 6)
        let inset = r / 3
        return Badge(cx: rect.x + rect.w - r - inset, cy: rect.y + rect.h - r - inset, r: r, fontSize: r * 9 / 10)
    }

    /// Lays `count` tiles (at most `maxWidth` wide) out in `area` from its top-left corner, filling rows left to right.
    static func gridRects(count: Int, area: Rect, maxWidth: Int, gap: Int = tileGap) -> [Rect] {
        let fit = fitGrid(count: count, width: area.w, height: area.h, maxWidth: maxWidth, gap: gap)
        guard fit.columns > 0 else { return [] }
        let tileHeight = cardHeight(fit.tileWidth)
        let x0 = area.x
        let y0 = area.y
        return (0..<count).map { i in
            Rect(x: x0 + (i % fit.columns) * (fit.tileWidth + gap),
                 y: y0 + (i / fit.columns) * (tileHeight + gap),
                 w: fit.tileWidth, h: tileHeight)
        }
    }

    /// Where everything goes in a picture of `tileCount` tiles.
    static func frame(_ layout: Layout, tileCount: Int) -> Frame {
        let landscape = layout == .landscape
        let width = landscape ? 1600 : 1080
        let height = landscape ? 900 : 1920
        let pad = landscape ? 40 : 48
        let footerH = landscape ? 100 : 140
        let footer = Rect(x: pad, y: height - pad - footerH, w: width - 2 * pad, h: footerH)
        let contentBottom = footer.y - footerGap

        let leader: Rect
        let area: Rect
        if landscape {
            let h = contentBottom - pad
            leader = Rect(x: pad, y: pad, w: cardWidth(h), h: h)
            let x = pad + leader.w + sectionGap
            area = Rect(x: x, y: pad, w: width - pad - x, h: h)
        } else {
            let h = 640
            let w = cardWidth(h)
            leader = Rect(x: (width - w) / 2, y: pad, w: w, h: h)
            let y = pad + h + sectionGap
            area = Rect(x: pad, y: y, w: width - 2 * pad, h: contentBottom - y)
        }

        // Capped so a deck of a few cards doesn't get tiles larger than its Leader.
        let rects = gridRects(count: tileCount, area: area, maxWidth: landscape ? 240 : 300)
        return Frame(
            width: width,
            height: height,
            leader: leader,
            tiles: rects.map { PlacedTile(rect: $0, badge: badge(for: $0)) },
            tileRadius: rects.first.map { max(4, $0.w / 20) } ?? 4,
            leaderRadius: leader.w / 20,
            stripe: Rect(x: pad, y: footer.y - footerGap / 2 - 3, w: footer.w, h: 6),
            footer: footer,
            title: TextSpot(x: pad, baseline: footer.y + (landscape ? 42 : 52), fontSize: landscape ? 40 : 52, maxWidth: footer.w),
            subtitle: TextSpot(x: pad, baseline: footer.y + (landscape ? 84 : 94), fontSize: landscape ? 24 : 30,
                           maxWidth: landscape ? footer.w / 2 - 16 : footer.w),
            credit: landscape
                ? TextSpot(x: width - pad, baseline: footer.y + 84, fontSize: 24, maxWidth: footer.w / 2 - 16, alignRight: true)
                : TextSpot(x: pad, baseline: footer.y + 132, fontSize: 26, maxWidth: footer.w)
        )
    }

    /// The stripe split into one equal segment per colour; the last takes the remainder.
    static func stripeSegments(_ stripe: Rect, count: Int) -> [Rect] {
        guard count > 0 else { return [] }
        let w = stripe.w / count
        return (0..<count).map { i in
            Rect(x: stripe.x + i * w, y: stripe.y, w: i == count - 1 ? stripe.w - i * w : w, h: stripe.h)
        }
    }

    /// The text on a copy-count badge.
    static func badgeText(_ copies: Int) -> String { "×\(copies)" }

    /// The footer's three lines.
    static func caption(deckName: String, leaderName: String?, leaderColors: [String], mainDeckCount: Int)
        -> (title: String, subtitle: String, credit: String) {
        let cards = mainDeckCount == mainDeckSize ? "\(mainDeckSize) cards" : "\(mainDeckCount)/\(mainDeckSize) cards"
        let parts = leaderName.map { name in [leaderColors.joined(separator: "/"), name, cards].filter { !$0.isEmpty } }
            ?? ["No Leader", cards]
        let title = deckName.trimmingCharacters(in: .whitespacesAndNewlines)
        return (title.isEmpty ? "Untitled deck" : title, parts.joined(separator: " · "),
                "Made with \(Legal.appName) · \(url)")
    }

    /// File name for the saved picture: `red-zoro-landscape.png`.
    static func fileName(deckName: String, layout: Layout) -> String {
        let folded = deckName.lowercased().folding(options: .diacriticInsensitive, locale: Locale(identifier: "en_US_POSIX"))
        var slug = ""
        var dash = false
        for ch in folded.unicodeScalars {
            if ("a"..."z").contains(ch) || ("0"..."9").contains(ch) {
                if dash && !slug.isEmpty { slug.append("-") }
                slug.unicodeScalars.append(ch)
                dash = false
            } else {
                dash = true
            }
        }
        if slug.count > 60 {
            slug = String(slug.prefix(60))
            while slug.hasSuffix("-") { slug.removeLast() }
        }
        return "\(slug.isEmpty ? "deck" : slug)-\(layout.rawValue).png"
    }
}
