import SwiftUI
import UIKit

/// Share as image: renders the deck as a PNG (layout in
/// `DeckBuilding/DeckImage.swift`) with `ImageRenderer` and shares it with
/// the share sheet. Same picture as the website's `DeckImage.tsx` and
/// Android's `DeckImageRenderer`.
struct DeckImageView: View {
    let deckName: String
    let leader: Card?
    let leaderPrinting: String?
    let lines: [DeckBuilderViewModel.DeckLine]
    let art: [String: String]
    let artCopies: [String: Int]
    let mainDeckCount: Int

    @Environment(\.dismiss) private var dismiss
    @State private var layout: DeckImage.Layout = .landscape
    /// Downloaded art by printing ID; missing art is drawn as a coloured tile.
    @State private var images: [String: UIImage]?
    @State private var file: URL?
    @State private var preview: UIImage?

    var body: some View {
        VStack(spacing: 12) {
            Picker("Layout", selection: $layout) {
                ForEach(DeckImage.Layout.allCases) { Text($0.name).tag($0) }
            }
            .pickerStyle(.segmented)
            Text(layout.hint).font(.footnote).foregroundStyle(.secondary)
            Group {
                if let preview {
                    Image(uiImage: preview).resizable().scaledToFit()
                        .clipShape(RoundedRectangle(cornerRadius: 6))
                } else {
                    ProgressView("Drawing…")
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            if let file, let preview {
                ShareLink(item: file, preview: SharePreview(deckName, image: Image(uiImage: preview))) {
                    Label("Share", systemImage: "square.and.arrow.up").frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
            }
        }
        .padding()
        .navigationTitle("Share as image")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } }
        }
        .task(id: layout) { await draw() }
    }

    private var tiles: [DeckImage.Tile] {
        DeckImage.tiles(art: art, artCopies: artCopies, lines: lines.map {
            DeckImage.Line(id: $0.card.id, category: $0.card.type ?? "", cost: $0.card.cost,
                           variants: $0.card.variants, count: $0.count)
        })
    }

    private func draw() async {
        preview = nil
        file = nil
        let tiles = self.tiles
        if images == nil { images = await loadImages(tiles) }
        let canvas = DeckImageCanvas(
            spec: DeckImage.frame(layout, tileCount: tiles.count),
            tiles: tiles,
            cards: Dictionary(lines.map { ($0.card.id, $0.card) }, uniquingKeysWith: { a, _ in a }),
            leader: leader,
            leaderPrinting: leaderPrinting,
            images: images ?? [:],
            caption: DeckImage.caption(deckName: deckName, leaderName: leader?.name,
                                       leaderColors: leader?.colors ?? [], mainDeckCount: mainDeckCount)
        )
        let renderer = ImageRenderer(content: canvas)
        renderer.scale = 1
        guard let image = renderer.uiImage, let png = image.pngData() else { return }
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent(DeckImage.fileName(deckName: deckName, layout: layout))
        try? png.write(to: url, options: .atomic)
        preview = image
        file = url
    }

    /// Downloads the art of the Leader and every tile at once.
    private func loadImages(_ tiles: [DeckImage.Tile]) async -> [String: UIImage] {
        var wanted: [String: String] = [:]
        if let leader, let printing = leaderPrinting, let url = leader.printingImageURL(printing) { wanted[printing] = url }
        let cards = Dictionary(lines.map { ($0.card.id, $0.card) }, uniquingKeysWith: { a, _ in a })
        for tile in tiles {
            if let url = cards[tile.cardID]?.printingImageURL(tile.printing) { wanted[tile.printing] = url }
        }
        return await withTaskGroup(of: (String, UIImage?).self) { group in
            for (printing, urlString) in wanted {
                group.addTask {
                    guard let url = URL(string: urlString),
                          let loaded = try? await URLSession.shared.data(from: url),
                          ((loaded.1 as? HTTPURLResponse)?.statusCode ?? 200) == 200
                    else { return (printing, nil) }
                    return (printing, UIImage(data: loaded.0))
                }
            }
            var result: [String: UIImage] = [:]
            for await (printing, image) in group { if let image { result[printing] = image } }
            return result
        }
    }
}

/// The picture itself, at its real size in points (rendered at scale 1).
private struct DeckImageCanvas: View {
    let spec: DeckImage.Frame
    let tiles: [DeckImage.Tile]
    let cards: [String: Card]
    let leader: Card?
    let leaderPrinting: String?
    let images: [String: UIImage]
    let caption: (title: String, subtitle: String, credit: String)

    private static let background = Color(red: 0x12 / 255, green: 0x15 / 255, blue: 0x1C / 255)
    private static let muted = Color(red: 0xA9 / 255, green: 0xB0 / 255, blue: 0xBF / 255)

    /// Card colours as the website draws them (`COLOR_SWATCH` in web/src/components/ui.tsx).
    private static func swatch(_ name: String) -> Color {
        let hex: UInt32 = switch name {
        case "Red": 0xD64545
        case "Green": 0x2F9E5B
        case "Blue": 0x2F6FD6
        case "Purple": 0x8A4FD1
        case "Black": 0x3B3B44
        case "Yellow": 0xE0B100
        default: 0x888888
        }
        return Color(red: Double(hex >> 16 & 0xFF) / 255, green: Double(hex >> 8 & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }

    var body: some View {
        ZStack(alignment: .topLeading) {
            Self.background
            if let leader {
                card(leader, printing: leaderPrinting ?? leader.id, rect: spec.leader, radius: spec.leaderRadius)
            } else {
                RoundedRectangle(cornerRadius: CGFloat(spec.leaderRadius))
                    .fill(Color(red: 0x26 / 255, green: 0x2B / 255, blue: 0x36 / 255))
                    .overlay(Text("No Leader").font(.system(size: 32, weight: .bold)).foregroundStyle(.white))
                    .place(spec.leader)
            }
            ForEach(tiles.indices, id: \.self) { i in
                let tile = tiles[i]
                let placed = spec.tiles[i]
                if let card = cards[tile.cardID] {
                    self.card(card, printing: tile.printing, rect: placed.rect, radius: spec.tileRadius)
                    badge(tile.copies, placed.badge)
                }
            }
            let colors = (leader?.colors.isEmpty == false ? leader?.colors : nil) ?? ["Black"]
            let segments = DeckImage.stripeSegments(spec.stripe, count: colors.count)
            ForEach(segments.indices, id: \.self) { i in
                Rectangle().fill(Self.swatch(colors[i])).place(segments[i])
            }
            text(caption.title, spec.title, weight: .bold, color: .white)
            text(caption.subtitle, spec.subtitle, weight: .medium, color: Self.muted)
            text(caption.credit, spec.credit, weight: .medium, color: Self.muted)
        }
        .frame(width: CGFloat(spec.width), height: CGFloat(spec.height), alignment: .topLeading)
        .environment(\.colorScheme, .dark)
    }

    @ViewBuilder
    private func card(_ card: Card, printing: String, rect: DeckImage.Rect, radius: Int) -> some View {
        Group {
            if let image = images[printing] ?? images[card.id] {
                Image(uiImage: image).resizable().scaledToFill()
            } else {
                LinearGradient(colors: card.colors.map(Self.swatch).nonEmpty ?? [.gray],
                               startPoint: .topLeading, endPoint: .bottomTrailing)
                    .overlay(Text(card.name).font(.system(size: CGFloat(max(10, rect.w / 9)), weight: .bold))
                        .foregroundStyle(.white).lineLimit(1).truncationMode(.tail).padding(.horizontal, 4))
            }
        }
        .frame(width: CGFloat(rect.w), height: CGFloat(rect.h))
        .clipShape(RoundedRectangle(cornerRadius: CGFloat(radius)))
        .place(rect)
    }

    private func badge(_ copies: Int, _ b: DeckImage.Badge) -> some View {
        Circle()
            .fill(Color.black.opacity(0.82))
            .overlay(Circle().stroke(.white, lineWidth: CGFloat(max(2, b.r / 8))))
            .overlay(Text(DeckImage.badgeText(copies)).font(.system(size: CGFloat(b.fontSize), weight: .bold)).foregroundStyle(.white))
            .place(DeckImage.Rect(x: b.cx - b.r, y: b.cy - b.r, w: 2 * b.r, h: 2 * b.r))
    }

    /// Text on a baseline: SwiftUI places text by its box, so lift it by the font's ascent.
    private func text(_ string: String, _ spot: DeckImage.TextSpot, weight: Font.Weight, color: Color) -> some View {
        let font = UIFont.systemFont(ofSize: CGFloat(spot.fontSize), weight: weight.uiFontWeight)
        let top = CGFloat(spot.baseline) - font.ascender
        let x = spot.alignRight ? CGFloat(spot.x - spot.maxWidth) : CGFloat(spot.x)
        return Text(string)
            .font(.system(size: CGFloat(spot.fontSize), weight: weight))
            .foregroundStyle(color)
            .lineLimit(1)
            .truncationMode(.tail)
            .frame(width: CGFloat(spot.maxWidth), alignment: spot.alignRight ? .trailing : .leading)
            .fixedSize(horizontal: false, vertical: true)
            .offset(x: x, y: top)
    }
}

private extension View {
    /// Puts the view at `rect` inside a top-leading ZStack.
    func place(_ rect: DeckImage.Rect) -> some View {
        frame(width: CGFloat(rect.w), height: CGFloat(rect.h)).offset(x: CGFloat(rect.x), y: CGFloat(rect.y))
    }
}

private extension Array {
    var nonEmpty: [Element]? { isEmpty ? nil : self }
}

private extension Font.Weight {
    var uiFontWeight: UIFont.Weight {
        switch self {
        case .bold: .bold
        case .medium: .medium
        default: .regular
        }
    }
}
