import Foundation

// Test hand: deal sample opening hands from a deck, and the exact odds of
// seeing a card (or a group of cards) by a given turn.
// Port of web/src/lib/handOdds.ts — keep the two in step. Tests mirror
// web/src/lib/handOdds.test.ts (OnePieceTCGTests/HandOddsTests.swift).
// Foundation-only.
//
// Rules used (official One Piece Card Game rules):
//  - each player draws 5 cards and may mulligan once: the whole hand goes
//    back, the deck is shuffled and 5 new cards are drawn;
//  - then Life cards (the Leader's life, usually 5) are placed from the top
//    of the deck, face down;
//  - the player going first doesn't draw on their first turn; afterwards each
//    player draws 1 card at the start of each of their turns.
//
// The odds are exact (hypergeometric), not simulated. Life cards are a
// random part of the deck nobody sees, so they don't change the chance of
// seeing a card among the cards you do see.
//
// The simulator uses a seeded shuffle (mulberry32 + Fisher–Yates) so tests on
// both platforms get the same hands from the same seed.

enum HandOdds {
    static let openingHandSize = 5
    /// The last turn the simulator and the odds table go to.
    static let lastTurn = 3
    /// Life cards set aside when the Leader's life isn't known.
    static let defaultLife = 5

    /// Binomial coefficient C(n, k) as a Double (exact up to 2^53, plenty for a 50-card deck).
    static func choose(_ n: Int, _ k: Int) -> Double {
        guard k >= 0, n >= 0, k <= n else { return 0 }
        let m = min(k, n - k)
        var r = 1.0
        if m > 0 {
            for i in 1...m { r = r * Double(n - m + i) / Double(i) }
        }
        return r.rounded()
    }

    /// Chance of at least one of `hits` copies among `seen` cards drawn from a
    /// deck of `deckSize`: 1 − C(N−K, n) / C(N, n). `seen` is capped at the deck size.
    static func chanceAtLeastOne(deckSize: Int, hits: Int, seen: Int) -> Double {
        guard deckSize > 0, hits > 0, seen > 0 else { return 0 }
        let n = min(seen, deckSize)
        let k = min(hits, deckSize)
        // C(N−K, n) / C(N, n) as a product, which stays exact for small decks.
        var miss = 1.0
        for i in 0..<n { miss *= Double(max(0, deckSize - k - i)) / Double(deckSize - i) }
        return 1 - miss
    }

    /// Same, when the player mulligans any opening hand without a hit: a hit in
    /// the first 5 cards, or else a hit in the `seen` cards after the redraw.
    static func chanceWithMulligan(deckSize: Int, hits: Int, seen: Int) -> Double {
        let opening = chanceAtLeastOne(deckSize: deckSize, hits: hits, seen: openingHandSize)
        return opening + (1 - opening) * chanceAtLeastOne(deckSize: deckSize, hits: hits, seen: seen)
    }

    /// Cards in hand (not counting cards played) by `turn`: 0 is the opening
    /// hand, 1–3 are the player's own turns. Going first skips the turn-1 draw.
    static func cardsSeen(turn: Int, goingFirst: Bool) -> Int {
        openingHandSize + (goingFirst ? max(0, turn - 1) : max(0, turn))
    }

    struct OddsRow: Equatable, Identifiable {
        /// 0 = opening hand, then turns 1–3.
        let turn: Int
        let label: String
        let seen: Int
        let noMulligan: Double
        let withMulligan: Double
        var id: Int { turn }
    }

    /// Odds of at least one hit in the opening hand and by turns 1–3.
    static func oddsTable(deckSize: Int, hits: Int, goingFirst: Bool) -> [OddsRow] {
        (0...lastTurn).map { turn in
            let seen = cardsSeen(turn: turn, goingFirst: goingFirst)
            return OddsRow(
                turn: turn,
                label: turn == 0 ? "Opening hand" : "By turn \(turn)",
                seen: seen,
                noMulligan: chanceAtLeastOne(deckSize: deckSize, hits: hits, seen: seen),
                withMulligan: chanceWithMulligan(deckSize: deckSize, hits: hits, seen: seen)
            )
        }
    }

    /// "35.3%": one decimal, so close odds are told apart; "0%" and "100%" exactly.
    static func formatOdds(_ chance: Double) -> String {
        if chance <= 0 { return "0%" }
        if chance >= 1 { return "100%" }
        return String(format: "%.1f%%", (chance * 1000).rounded() / 10)
    }

    // MARK: - Groups

    /// What the groups read from a card.
    struct OddsCard: Equatable {
        let id: String
        let cost: Int?
        let effect: String?
    }

    enum Group: String, CaseIterable, Identifiable {
        case cost2, cost1to2, searcher
        var id: String { rawValue }
        var name: String {
            switch self {
            case .cost2: "Any 2-cost"
            case .cost1to2: "Any 1–2 cost"
            case .searcher: "Any searcher"
            }
        }
    }

    /// "Look at 5 cards from the top of your deck…": the card digs for others.
    static func isSearcher(effect: String?) -> Bool {
        guard let effect else { return false }
        return effect.range(of: #"look at (up to )?\d+ cards? from the top of your deck"#,
                            options: [.regularExpression, .caseInsensitive]) != nil
    }

    static func inGroup(_ group: Group, _ card: OddsCard) -> Bool {
        switch group {
        case .cost2: card.cost == 2
        case .cost1to2: card.cost == 1 || card.cost == 2
        case .searcher: isSearcher(effect: card.effect)
        }
    }

    /// Copies in the deck of the cards that pass `test`.
    static func copiesWhere<C>(_ lines: [(card: C, count: Int)], _ test: (C) -> Bool) -> Int {
        lines.reduce(0) { $0 + (test($1.card) ? $1.count : 0) }
    }

    // MARK: - Simulator

    /// Seeded random numbers in [0, 1) (mulberry32). Same sequence as the website's `seededRandom`.
    struct SeededRandom {
        private var state: UInt32
        init(seed: UInt32) { state = seed }

        mutating func next() -> Double {
            state = state &+ 0x6D2B_79F5
            var t = state
            t = (t ^ (t >> 15)) &* (t | 1)
            t ^= t &+ ((t ^ (t >> 7)) &* (t | 61))
            return Double(t ^ (t >> 14)) / 4_294_967_296
        }
    }

    /// A shuffled copy (Fisher–Yates).
    static func shuffled<T>(_ items: [T], _ random: inout SeededRandom) -> [T] {
        var out = items
        var i = out.count - 1
        while i > 0 {
            let j = Int((random.next() * Double(i + 1)).rounded(.down))
            out.swapAt(i, j)
            i -= 1
        }
        return out
    }

    /// One entry per copy, card IDs sorted, so a seed always gives the same deck order.
    static func expandDeck(_ cards: [String: Int]) -> [String] {
        cards.keys.sorted().flatMap { Array(repeating: $0, count: max(0, cards[$0] ?? 0)) }
    }

    struct TestHand: Equatable {
        /// The shuffled deck, top first.
        var order: [String]
        var goingFirst: Bool
        /// Life cards set aside after the opening hand.
        var life: Int
        var mulliganed = false
        /// 0 = opening hand, then turns 1–3.
        var turn = 0

        /// The one mulligan: only before the first turn.
        var canMulligan: Bool { !mulliganed && turn == 0 }
        var canDraw: Bool { turn < HandOdds.lastTurn }

        /// Cards drawn so far: the opening hand, then the draws, which come after the Life cards.
        var opening: [String] { Array(order.prefix(HandOdds.openingHandSize)) }
        var drawn: [String] {
            let draws = HandOdds.cardsSeen(turn: turn, goingFirst: goingFirst) - HandOdds.openingHandSize
            let start = min(order.count, HandOdds.openingHandSize + life)
            return Array(order[start..<min(order.count, start + draws)])
        }
    }

    static func dealHand(_ cards: [String: Int], _ random: inout SeededRandom, goingFirst: Bool, life: Int = defaultLife) -> TestHand {
        TestHand(order: shuffled(expandDeck(cards), &random), goingFirst: goingFirst, life: life)
    }

    /// Puts the hand back, shuffles the whole deck and draws 5 new cards.
    static func mulligan(_ hand: TestHand, _ random: inout SeededRandom) -> TestHand {
        guard hand.canMulligan else { return hand }
        var next = hand
        next.order = shuffled(hand.order, &random)
        next.mulliganed = true
        return next
    }

    /// Moves to the next turn (going first, turn 1 draws nothing).
    static func nextTurn(_ hand: TestHand) -> TestHand {
        guard hand.canDraw else { return hand }
        var next = hand
        next.turn += 1
        return next
    }
}
