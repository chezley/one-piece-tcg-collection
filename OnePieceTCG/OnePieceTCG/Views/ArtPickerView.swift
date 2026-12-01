import SwiftUI

/// Price and 7-day average of a printing on the marketplace picked in
/// Settings, one per line ("Price €10.82", "7d avg €10.85"); nothing when it
/// has no price. Same as the website's `PriceLines`.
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
/// their deck uses. Same as the website's `ArtPicker`.
struct ArtPickerView: View {
    let card: Card
    let selected: String
    let onPick: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    private let columns = [GridItem(.adaptive(minimum: 110), spacing: 12)]

    var body: some View {
        ScrollView {
            Text("Quick buy asks the marketplace for the art you pick here.")
                .font(.footnote)
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal)
            LazyVGrid(columns: columns, spacing: 12) {
                ForEach(card.printings, id: \.self) { printing in
                    Button {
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
                                .strokeBorder(printing == selected ? Color.accentColor : Color.secondary.opacity(0.3),
                                              lineWidth: printing == selected ? 3 : 1)
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("\(card.printingLabel(printing)), \(printing)")
                    .accessibilityAddTraits(printing == selected ? .isSelected : [])
                }
            }
            .padding()
        }
        .navigationTitle("Art · \(card.name)")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
        }
    }
}
