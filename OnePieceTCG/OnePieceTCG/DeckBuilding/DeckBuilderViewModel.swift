import Foundation
import Observation

/// Drives `DeckBuilderView`: the card pool for the deck's Leader (only
/// Characters/Events/Stages sharing a Leader color), sorted by play rate
/// with that Leader, highest first, plus add/remove with rule enforcement.
@Observable
final class DeckBuilderViewModel {
    enum CategoryFilter: String, CaseIterable, Identifiable {
        case all = "All", character = "Character", event = "Event", stage = "Stage"
        var id: String { rawValue }
    }

    let deck: Deck
    let playRates: PlayRateStore
    private let repository: DeckRepository

    private(set) var leader: Card?
    /// Eligible cards for the Leader, already sorted by play rate.
    private(set) var pool: [Card] = []
    private(set) var cardsByID: [String: Card] = [:]
    var searchText = ""
    var categoryFilter: CategoryFilter = .all
    /// Cards with no play rate for this Leader are hidden by default;
    /// this reveals them. Ignored when the Leader has no play-rate data at
    /// all (then every eligible card is shown).
    var showUnplayedCards = false
    var errorMessage: String?

    init(deck: Deck, repository: DeckRepository, playRates: PlayRateStore) {
        self.deck = deck
        self.repository = repository
        self.playRates = playRates
        self.format = deck.format
        reload()
    }

    func reload() {
        do {
            leader = try deck.leaderID.flatMap { try repository.card(withID: $0) }
            guard let leader else {
                pool = []
                return
            }
            let eligible = try repository.eligibleCards(for: leader)
            cardsByID = Dictionary(eligible.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            pool = playRates.sortedByPlayRate(eligible.map(\.id), leaderID: leader.id).compactMap { cardsByID[$0] }
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    // MARK: - Pool

    var filteredPool: [Card] {
        let query = searchText.trimmingCharacters(in: .whitespaces).lowercased()
        return pool.filter { card in
            if categoryFilter != .all, card.type != categoryFilter.rawValue { return false }
            if hidesUnplayedCards, playRate(of: card) == nil { return false }
            if query.isEmpty { return true }
            return card.name.lowercased().contains(query)
                || card.id.lowercased().contains(query)
                || card.traitsRaw.lowercased().contains(query)
        }
    }

    /// Whether the Leader has any play-rate data to filter on.
    var hasPlayRateData: Bool { leaderStats != nil }

    var hidesUnplayedCards: Bool { hasPlayRateData && !showUnplayedCards }

    /// Eligible cards with no play rate for this Leader (respecting the
    /// category filter), i.e. what the toggle reveals.
    var unplayedCardCount: Int {
        pool.filter { (categoryFilter == .all || $0.type == categoryFilter.rawValue) && playRate(of: $0) == nil }.count
    }

    func playRate(of card: Card) -> CardPlayRate? {
        guard let leaderID = leader?.id else { return nil }
        return playRates.playRate(of: card.id, with: leaderID)
    }

    /// The Leader's card play rates; `nil` when it has no full decklists
    /// (e.g. it only appears in events that publish Leaders, not lists).
    var leaderStats: LeaderPlayRates? {
        leader.flatMap { playRates.cardPlayRates(for: $0.id) }
    }

    // MARK: - Deck contents

    var counts: [String: Int] { deck.counts }
    var mainDeckCount: Int { deck.mainDeckCount }
    var isComplete: Bool { mainDeckCount == DeckRules.mainDeckSize }

    func copies(of card: Card) -> Int { counts[card.id, default: 0] }

    func canAdd(_ card: Card) -> Bool {
        DeckRules.additionViolation(adding: card.deckCard, to: counts, leader: leader?.deckCard) == nil
            && BanList.refusal(format: format, adding: card.id, leaderID: leader?.id, cardIDs: Array(counts.keys)) == nil
    }

    // MARK: - Format (Competitive / Casual)

    /// Competitive decks refuse banned cards; casual decks add them with a notice.
    private(set) var format: DeckFormat = .tournament

    /// Moves the deck to the other Decks tab (refused for a deck that breaks
    /// the ban list becoming a tournament deck).
    func switchFormat() {
        let target = format.other
        perform { try repository.setFormat(target, for: deck) }
        format = deck.format
        if errorMessage == nil, format == target { errorMessage = "Moved to \(target.name) decks." }
    }

    /// Why the Leader picker refuses `newLeader` for this deck (a tournament
    /// deck and a banned Leader, or one banned with a card the deck keeps).
    func leaderRefusal(_ newLeader: Card) -> String? {
        let kept = counts.keys.filter { id in card(id).map { DeckRules.isEligible($0.deckCard, for: newLeader.deckCard) } ?? false }
        return BanList.refusal(format: format, adding: newLeader.id, leaderID: nil, cardIDs: kept)
            .map { BanList.describeRefusal($0, names: { self.card($0)?.name }) }
    }

    struct DeckLine: Identifiable {
        let card: Card
        let count: Int
        var id: String { card.id }
    }

    /// Deck cards, sorted the same way as the pool (by play rate).
    var deckCards: [DeckLine] {
        let counts = self.counts
        let ids = leader.map { playRates.sortedByPlayRate(Array(counts.keys), leaderID: $0.id) } ?? counts.keys.sorted()
        return ids.compactMap { id in
            guard let card = cardsByID[id] ?? (try? repository.card(withID: id)) else { return nil }
            return DeckLine(card: card, count: counts[id, default: 0])
        }
    }

    /// A card by ID: from the pool, else the catalog (tournament lists can play any card).
    func card(_ id: String) -> Card? {
        cardsByID[id] ?? (try? repository.card(withID: id))
    }

    /// A card for the health check (see `card(_:)`).
    func healthCard(_ id: String) -> DeckHealth.HealthCard? {
        card(id)?.healthCard
    }

    var validationIssues: [DeckRuleViolation] {
        let cards = Dictionary(deckCards.map { ($0.card.deckCard, $0.count) }, uniquingKeysWith: +)
        return DeckRules.validate(leader: leader?.deckCard, cards: cards)
    }

    /// Bans the deck breaks (banned cards, banned pairs); shown as a warning
    /// above the tabs, like the website's deck builder.
    var banIssues: [BanViolation] {
        BanList.violations(leaderID: leader?.id, cardIDs: Array(counts.keys))
    }

    func describe(_ ban: BanViolation) -> String {
        BanList.describe(ban, names: { self.card($0)?.name })
    }

    /// The notice shown when a change newly breaks the ban list; nil when it breaks none.
    private func banNotice(_ bans: [BanViolation]) -> String? {
        bans.isEmpty ? nil : "Banned: " + bans.map(describe).joined(separator: " ")
    }

    /// Adds `copies` (default 1; the "+4" button passes `DeckRules.bulkCopies`),
    /// capped by the copy limit and the 50-card deck size. Banned cards can
    /// still be added, with a notice (as on the website).
    func add(_ card: Card, copies: Int = 1) {
        let newBans = BanList.bansAdded(by: card.id, leaderID: leader?.id, cardIDs: Array(counts.keys))
        perform { try repository.addCopies(copies, of: card, to: deck) }
        if errorMessage == nil { errorMessage = banNotice(newBans) }
    }

    func remove(_ card: Card, copies: Int = 1) {
        perform { try repository.removeCopies(copies, of: card, from: deck) }
    }

    // MARK: - Art and Quick buy

    /// The main printing (standard or alternate art) the deck uses for `card`.
    func printing(of card: Card) -> String { deck.printing(of: card) }

    /// How the deck's copies of `card` split across its arts.
    func artSplit(of card: Card) -> [ArtCopies] { deck.artSplit(of: card) }

    /// What the art button says: "SP", "2× Standard · 1× TR · 1× SP"; nil for "Choose art".
    func artSummary(of card: Card) -> String? {
        Printings.summary(artSplit(of: card), id: card.id, label: card.printingLabel)
    }

    /// Plays every copy of `card` in `printingID`.
    func setArt(_ printingID: String, for card: Card) {
        perform { try repository.setArt(printingID, for: card, in: deck) }
    }

    /// Moves one copy of `card` from its main art to `printingID` (delta 1) or back (-1).
    func stepArt(_ printingID: String, delta: Int, for card: Card) {
        perform { try repository.stepArt(printingID, delta: delta, for: card, in: deck) }
    }

    func canStepArt(_ printingID: String, delta: Int, for card: Card) -> Bool {
        deck.canStepArt(printingID, delta: delta, for: card)
    }

    /// Quick buy lines: the Leader and every deck card in its chosen art(s),
    /// optionally minus the copies already in the collection.
    func buyLines(onlyMissing: Bool) -> [BuyLine] {
        let owned = onlyMissing ? ((try? repository.ownedCopies()) ?? [:]) : nil
        return QuickBuy.lines(
            leader: leader.map { (card: $0, split: artSplit(of: $0)) },
            cards: deckCards.map { (card: $0.card, split: artSplit(of: $0.card)) },
            owned: owned
        )
    }

    func changeLeader(to newLeader: Card) {
        perform { try repository.setLeader(newLeader, for: deck) }
        reload()
        if errorMessage == nil {
            errorMessage = banNotice(BanList.bansAdded(by: newLeader.id, leaderID: nil, cardIDs: Array(counts.keys)))
        }
    }

    private func perform(_ action: () throws -> Void) {
        do {
            try action()
            errorMessage = nil
        } catch DeckRepositoryError.rule(let violation) {
            errorMessage = violation.description
        } catch DeckRepositoryError.banned(let violation) {
            errorMessage = BanList.describeRefusal(violation, names: { self.card($0)?.name })
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}
