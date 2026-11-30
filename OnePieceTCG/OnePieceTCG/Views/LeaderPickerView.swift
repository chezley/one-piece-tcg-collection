import SwiftUI

/// Lists every Leader in the catalog. Leaders with the most sampled
/// decklists (i.e. the most-played Leaders) come first.
struct LeaderPickerView: View {
    let repository: DeckRepository
    var playRates: PlayRateStore = .shared
    let onPick: (Card) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var leaders: [Card] = []
    @State private var searchText = ""
    @State private var colorFilter: CardColor?

    private var filtered: [Card] {
        let query = searchText.trimmingCharacters(in: .whitespaces).lowercased()
        return leaders.filter { leader in
            if let colorFilter, !leader.colors.contains(colorFilter.rawValue) { return false }
            return query.isEmpty || leader.name.lowercased().contains(query) || leader.id.lowercased().contains(query)
        }
    }

    var body: some View {
        List {
            Section {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack {
                        FilterChip(title: "All colors", isSelected: colorFilter == nil) { colorFilter = nil }
                        ForEach(CardColor.allCases) { color in
                            FilterChip(title: color.rawValue, tint: color.swatch, isSelected: colorFilter == color) {
                                colorFilter = colorFilter == color ? nil : color
                            }
                        }
                    }
                }
            }
            ForEach(filtered) { leader in
                Button { onPick(leader) } label: {
                    HStack(spacing: 12) {
                        CardThumbnail(urlString: leader.imageURL, width: 44)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(leader.name).font(.headline).foregroundStyle(.primary)
                            HStack(spacing: 4) {
                                ColorDots(colors: leader.colors)
                                Text("\(leader.id) · Life \(leader.life.map(String.init) ?? "-") · \(leader.power.map(String.init) ?? "-")")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                        Spacer()
                        let decks = playRates.sampleSize(for: leader.id)
                        if decks > 0 {
                            Text("\(decks) lists").font(.caption.monospacedDigit()).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .searchable(text: $searchText, prompt: "Leader name or number")
        .navigationTitle("Choose a Leader")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
        }
        .onAppear {
            let all = (try? repository.fetchLeaders()) ?? []
            leaders = all.sorted { lhs, rhs in
                let l = playRates.sampleSize(for: lhs.id), r = playRates.sampleSize(for: rhs.id)
                return l != r ? l > r : lhs.id < rhs.id
            }
        }
    }
}

struct FilterChip: View {
    let title: String
    var tint: Color = .accentColor
    let isSelected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.subheadline)
                .padding(.horizontal, 10).padding(.vertical, 5)
                .background(isSelected ? tint.opacity(0.25) : Color.secondary.opacity(0.1), in: Capsule())
                .overlay(Capsule().stroke(isSelected ? tint : .clear))
        }
        .buttonStyle(.plain)
    }
}

struct ColorDots: View {
    let colors: [String]

    var body: some View {
        HStack(spacing: 2) {
            ForEach(colors, id: \.self) { name in
                Circle().fill(CardColor(rawValue: name)?.swatch ?? .gray).frame(width: 9, height: 9)
            }
        }
        .accessibilityLabel(colors.joined(separator: " and "))
    }
}

extension CardColor {
    var swatch: Color {
        switch self {
        case .red: return .red
        case .green: return .green
        case .blue: return .blue
        case .purple: return .purple
        case .black: return .primary
        case .yellow: return .yellow
        }
    }
}

extension PlayRateStore {
    /// Bundled play-rate data, loaded once.
    static let shared = PlayRateStore.bundled()
}
