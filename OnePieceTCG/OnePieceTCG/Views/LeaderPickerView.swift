import SwiftUI

/// Lists every Leader in the catalog, most-played first: every tournament /
/// OPTCGSim appearance counts, including events that publish only Leaders.
struct LeaderPickerView: View {
    let repository: DeckRepository
    var playRates: PlayRateStore = .shared
    /// Why a Leader can't be picked (e.g. banned or rotated out in a tournament
    /// deck); such Leaders are marked with `label` ("Banned", "Rotated out") and
    /// explain why when tapped.
    var refusal: (Card) -> (label: String, message: String)? = { _ in nil }
    let onPick: (Card) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var leaders: [Card] = []
    @State private var searchText = ""
    @State private var colorFilter: CardColor?
    @State private var refused: String?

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
                let why = refusal(leader)
                Button { if let why { refused = why.message } else { onPick(leader) } } label: {
                    HStack(spacing: 12) {
                        CardThumbnail(urlString: leader.imageURL, width: 44)
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 6) {
                                Text(leader.name).font(.headline).foregroundStyle(.primary)
                                if let why {
                                    Text(why.label).font(.caption2.bold()).foregroundStyle(.red)
                                        .padding(.horizontal, 6).padding(.vertical, 1)
                                        .background(.red.opacity(0.14), in: Capsule())
                                }
                            }
                            HStack(spacing: 4) {
                                ColorDots(colors: leader.colors)
                                Text("\(leader.id) · Life \(leader.life.map(String.init) ?? "-") · \(leader.power.map(String.init) ?? "-")")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                        Spacer()
                        if let stats = playRates.leader(leader.id), stats.appearances > 0 {
                            VStack(alignment: .trailing, spacing: 1) {
                                Text("\(stats.appearances) played")
                                if let winRate = stats.winRate {
                                    Text("\(Int((winRate * 100).rounded()))% wins")
                                }
                            }
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .alert("Can't use this Leader", isPresented: Binding(get: { refused != nil }, set: { if !$0 { refused = nil } })) {
            Button("OK") { refused = nil }
        } message: { Text(refused ?? "") }
        .searchable(text: $searchText, prompt: "Leader name or number")
        .navigationTitle("Choose a Leader")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
        }
        .onAppear {
            let all = (try? repository.fetchLeaders()) ?? []
            let byID = Dictionary(all.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            leaders = playRates.sortedLeaders(Array(byID.keys)).compactMap { byID[$0] }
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

/// Multi-select rarity chips: tap rarities to show only those (none = all).
/// Used by Browse, Collection and the deck builder. Port of `RarityChips` in
/// `web/src/components/ui.tsx` (Android: `RarityChips` in `ui/components/Controls.kt`).
struct RarityChips: View {
    let options: [String]
    @Binding var selected: [String]

    var body: some View {
        if options.count > 1 {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack {
                    ForEach(options, id: \.self) { rarity in
                        FilterChip(title: rarity == "SP CARD" ? "SP" : rarity, isSelected: selected.contains(rarity)) {
                            selected = CardSearch.toggleRarity(selected, rarity)
                        }
                        .accessibilityLabel(Card.rarityLabels[rarity] ?? rarity)
                    }
                    if !selected.isEmpty {
                        Button("All rarities") { selected = [] }.font(.subheadline)
                    }
                }
            }
        }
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
    /// Play-rate data, loaded once per launch: the last download from the
    /// website if it is newer than the bundled copy.
    static let shared = PlayRateStore.cachedOrBundled()
}
