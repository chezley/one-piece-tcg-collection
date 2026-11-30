import SwiftUI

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
                            Text(card.printingLabel(printing)).font(.caption.weight(.semibold))
                            Text(printing).font(.caption2).foregroundStyle(.secondary)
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
