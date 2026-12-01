import SwiftUI

/// Minimum price of a printing on the marketplace picked in Settings
/// ("Price €10.82", or "Low $13.25" plus "TCGplayer" as a fallback); nothing
/// when it has no price. Same as the website's `PriceLines`.
struct PriceLinesView: View {
    let printingID: String
    var prices: PriceStore = .shared
    @AppStorage(Marketplace.storageKey) private var marketRaw = Marketplace.default.rawValue

    var body: some View {
        let lines = prices.lines(printingID, market: Marketplace(rawValue: marketRaw) ?? .default)
        if !lines.isEmpty {
            VStack(spacing: 1) {
                ForEach(lines, id: \.self) { Text($0) }
            }
            .font(.caption2.monospacedDigit())
            .foregroundStyle(.secondary)
            .multilineTextAlignment(.center)
        }
    }
}

/// Caption under an art tile: its name (rarity, or the set a reprint is
/// from) and its prices. No card number: it is the same for every art of a card.
/// Same as the website's `PrintingCaption`.
struct PrintingCaption: View {
    let card: Card
    let printingID: String

    var body: some View {
        Text(card.printingLabel(printingID)).font(.caption.weight(.semibold))
            .multilineTextAlignment(.center)
        PriceLinesView(printingID: printingID)
    }
}

/// Lets the player pick which printing (standard or alternate art) of a card
/// their deck uses. Tapping an art plays every copy in it. With more than one
/// copy, the other arts get − / + steppers that move copies to and from that
/// main art, to mix arts ("2× Standard, 1× TR, 1× SP"). Same as the website's
/// `ArtPicker`.
struct ArtPickerView: View {
    let card: Card
    /// The deck's main art for the card.
    let main: String
    /// Copies the deck plays (1 for the Leader).
    let count: Int
    /// How those copies split across the card's arts.
    let split: [ArtCopies]
    /// Plays every copy in a printing.
    let onPick: (String) -> Void
    /// Whether a printing can take a copy from the main art (1) or give one back (-1).
    var canStep: (String, Int) -> Bool = { _, _ in false }
    /// Moves one copy from the main art to a printing (1) or back (-1).
    var onStep: (String, Int) -> Void = { _, _ in }
    @Environment(\.dismiss) private var dismiss

    private let columns = [GridItem(.adaptive(minimum: 110), spacing: 12)]

    private var mixing: Bool { count > 1 }

    private func copies(_ printing: String) -> Int {
        split.first { $0.printing == printing }?.copies ?? 0
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 6) {
                Text(mixing
                     ? "Tap an art to play all \(count) copies in it, or use − and + to mix arts. Copies you add come from the \(card.printingLabel(main)) art."
                     : "Quick buy asks the marketplace for the art you pick here.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                if mixing {
                    Text(Printings.summary(split, id: card.id, label: card.printingLabel) ?? "\(count)× Standard")
                        .font(.footnote.weight(.semibold))
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal)
            LazyVGrid(columns: columns, spacing: 12) {
                ForEach(card.printings, id: \.self) { printing in
                    VStack(spacing: 6) {
                        tile(printing)
                        if mixing { copiesControl(printing) }
                    }
                }
            }
            .padding()
        }
        .navigationTitle("Art · \(card.name)")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: mixing ? .confirmationAction : .cancellationAction) {
                Button(mixing ? "Done" : "Cancel") { dismiss() }
            }
        }
    }

    private func tile(_ printing: String) -> some View {
        let selected = mixing ? copies(printing) > 0 : printing == main
        return Button {
            onPick(printing)
        } label: {
            VStack(spacing: 4) {
                CardThumbnail(urlString: card.printingImageURL(printing), width: 100)
                PrintingCaption(card: card, printingID: printing)
            }
            .padding(8)
            .frame(maxWidth: .infinity)
            .background(
                RoundedRectangle(cornerRadius: 12)
                    .strokeBorder(selected ? Color.accentColor : Color.secondary.opacity(0.3),
                                  lineWidth: selected ? 3 : 1)
            )
        }
        .buttonStyle(.plain)
        .accessibilityLabel(mixing ? "Play all \(count) copies as \(card.printingLabel(printing))"
                                   : "\(card.printingLabel(printing)), \(printing)")
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    @ViewBuilder private func copiesControl(_ printing: String) -> some View {
        let n = copies(printing)
        let label = card.printingLabel(printing)
        if printing == main {
            Text("\(n)× · main art")
                .font(.caption.monospacedDigit())
                .foregroundStyle(.secondary)
                .frame(minHeight: 28)
                .accessibilityLabel("\(n) \(label), the main art")
        } else {
            HStack(spacing: 8) {
                Button { onStep(printing, -1) } label: { Image(systemName: "minus.circle") }
                    .disabled(!canStep(printing, -1))
                    .accessibilityLabel("Remove one \(label)")
                Text("\(n)").font(.body.monospacedDigit()).frame(minWidth: 18)
                Button { onStep(printing, 1) } label: { Image(systemName: "plus.circle.fill") }
                    .disabled(!canStep(printing, 1))
                    .accessibilityLabel("Add one \(label)")
            }
            .font(.title3)
            .buttonStyle(.borderless)
            .frame(minHeight: 28)
            .accessibilityElement(children: .contain)
            .accessibilityLabel(label)
        }
    }
}
