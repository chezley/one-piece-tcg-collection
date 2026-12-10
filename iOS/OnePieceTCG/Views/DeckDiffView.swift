import SwiftUI

/// Compare with tournament lists: the published list for the same Leader that
/// is closest to the deck (most cards in common), the changes that would turn
/// the deck into it, each one tap to apply, and the staples of the Leader's top
/// lists the deck is missing. Step to the next-closest lists. Logic in
/// `DeckDiff`. Same as the website's `DeckDiff` (web/src/pages/DeckDiff.tsx).
struct DeckDiffView: View {
    let model: DeckBuilderViewModel
    let repository: DeckRepository
    private let events: [TournamentEvent]
    /// Ranked once when the sheet opens, so applying a change doesn't swap the list being compared.
    private let ranked: [DeckDiff.ReferenceList]

    @State private var index = 0
    @Environment(\.dismiss) private var dismiss

    init(model: DeckBuilderViewModel, repository: DeckRepository, tournaments: TournamentStore = .shared) {
        self.model = model
        self.repository = repository
        events = tournaments.dataset.events
        ranked = model.leader.map { DeckDiff.closestLists(tournaments.dataset.events, leaderID: $0.id, cards: model.counts) } ?? []
    }

    private var ref: DeckDiff.ReferenceList? { ranked.indices.contains(index) ? ranked[index] : nil }

    var body: some View {
        List {
            if let leader = model.leader {
                if let ref {
                    listSection(ref)
                    changesSection(ref)
                } else {
                    Section {
                        Text("No tournament decklists for \(leader.name) yet, so there is nothing to compare with.")
                            .foregroundStyle(.secondary)
                    }
                }
                staplesSection(leaderID: leader.id)
            } else {
                Section { Text("Choose a Leader first.").foregroundStyle(.secondary) }
            }
            if let message = model.errorMessage {
                Section {
                    Label(message, systemImage: "exclamationmark.triangle").font(.footnote)
                }
            }
        }
        .navigationTitle("Compare with tournament lists")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } }
        }
    }

    // MARK: - The list

    private func listSection(_ ref: DeckDiff.ReferenceList) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 4) {
                Text(DeckDiff.listLabel(event: ref.event, standing: ref.standing)).font(.subheadline.bold())
                Text(ref.standing.player).font(.footnote).foregroundStyle(.secondary)
            }
            NavigationLink {
                DecklistView(event: ref.event, standing: ref.standing, repository: repository)
            } label: {
                Label("Open on the Tournaments page", systemImage: "trophy")
            }
            HStack {
                Button("‹ Closer") { index -= 1 }
                    .disabled(index == 0)
                Spacer()
                Button("Next closest ›") { index += 1 }
                    .disabled(index >= ranked.count - 1)
            }
            .buttonStyle(.borderless)
        } header: {
            Text("\(index == 0 ? "Closest list" : "\(Tournaments.placeLabel(index + 1)) closest list") (\(index + 1) of \(ranked.count))")
        } footer: {
            Text("Shares \(DeckDiff.overlap(model.counts, ref.standing.cards ?? [:])) of \(DeckRules.mainDeckSize) cards with your deck.")
        }
    }

    // MARK: - Changes

    private func changesSection(_ ref: DeckDiff.ReferenceList) -> some View {
        let lines = DeckDiff.diff(model.counts, ref.standing.cards ?? [:])
        return Section("Changes") {
            if lines.isEmpty {
                Label("Your deck matches this list.", systemImage: "checkmark.circle")
                    .foregroundStyle(.green)
                    .font(.subheadline)
            } else {
                ForEach(lines) { line in
                    changeRow(id: line.id, delta: line.delta, detail: "You run \(line.ours), the list runs \(line.theirs)")
                }
            }
        }
    }

    // MARK: - Staples

    private func staplesSection(leaderID: String) -> some View {
        let missing = DeckDiff.missingStaples(events, leaderID: leaderID, cards: model.counts)
        return Section("Staples you're missing") {
            if missing.isEmpty {
                Text(ranked.isEmpty
                    ? "No top lists to find staples in."
                    : "Your deck runs every card in at least \(percent(DeckDiff.stapleShare)) of this Leader's top lists.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            } else {
                ForEach(missing) { staple in
                    changeRow(id: staple.id, delta: staple.copies, detail: "In \(percent(staple.share)) of top lists · usually ×\(staple.copies)")
                }
            }
        }
    }

    // MARK: - A change

    private func changeRow(id: String, delta: Int, detail: String) -> some View {
        let card = model.card(id)
        let counts = model.counts
        let leader = model.leader?.deckCard
        let n = DeckDiff.applicableCopies(id: id, delta: delta, card: card?.deckCard, counts: counts, leader: leader)
        let reason: String? = {
            guard n == 0, delta > 0 else { return nil }
            guard let card else { return "Not in the card list yet." }
            return DeckRules.additionViolation(adding: card.deckCard, to: counts, leader: leader)?.description
        }()
        let name = card?.name ?? id
        return HStack(spacing: 10) {
            CardThumbnail(urlString: card?.imageURL, width: 34)
            VStack(alignment: .leading, spacing: 2) {
                Text(DeckDiff.changeLabel(delta, name))
                    .font(.subheadline.bold())
                    .foregroundStyle(delta > 0 ? Color.green : Color.red)
                Text(detail).font(.caption).foregroundStyle(.secondary)
                if let reason { Text(reason).font(.caption2).foregroundStyle(.tertiary) }
            }
            Spacer()
            Button(n > 0 && n < abs(delta) ? "Apply \(delta > 0 ? "+" : "−")\(n)" : "Apply") {
                guard let card else { return }
                if delta > 0 { model.add(card, copies: delta) } else { model.remove(card, copies: -delta) }
            }
            .buttonStyle(.bordered)
            .controlSize(.small)
            .disabled(n == 0 || card == nil)
            .accessibilityLabel("Apply \(DeckDiff.changeLabel(delta, name))")
        }
    }

    private func percent(_ value: Double) -> String { "\(Int((value * 100).rounded()))%" }
}
