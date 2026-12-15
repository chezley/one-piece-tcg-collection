import Foundation

// Matchup prep: for the Leaders a deck is most likely to face, its record
// against each, their key cards (most played in that Leader's lists) and
// which cards in the deck can deal with them. "Answers" come from simple
// rules over the card text (K.O. / return to hand / bottom of deck / trash /
// rest effects against the threat's cost and power, Blockers against Rush),
// so they are a hint, not a verdict.
// Port of web/src/lib/matchupPrep.ts; Android: domain/MatchupPrep.kt. Tests
// mirror web/src/lib/matchupPrep.test.ts (OnePieceTCGTests/MatchupPrepTests.swift).
// Foundation-only.

enum MatchupPrep {
    /// How many opposing Leaders the prep covers.
    static let opponentCount = 8
    /// Key cards shown per opposing Leader.
    static let keyCardCount = 8
    /// A card is "key" only if at least this share of the Leader's lists run it.
    static let keyCardMinRate = 0.5

    /// Strongest first: the order answers are listed in and the one a card is shown with.
    enum AnswerKind: String, CaseIterable {
        case ko, bottom, bounce, trash, rest, blocker

        var label: String {
            switch self {
            case .ko: "K.O."
            case .bottom: "Bottom of deck"
            case .bounce: "Return to hand"
            case .trash: "Trash"
            case .rest: "Rest"
            case .blocker: "Blocker vs Rush"
            }
        }
    }

    /// The card fields matchup prep reads.
    struct PrepCard: Equatable {
        let id: String
        /// "Character", "Event", "Stage" or "Leader".
        let category: String
        var cost: Int?
        var power: Int?
        var effect: String?
        var trigger: String?
    }

    /// One removal effect found in a card's text.
    struct Removal: Equatable {
        let kind: AnswerKind
        let characters: Bool
        let stages: Bool
        /// Only hits targets with this cost or less (`nil`: no cost limit).
        var maxCost: Int?
        /// Only hits targets with exactly this cost.
        var exactCost: Int?
        /// Only hits targets with this power or less.
        var maxPower: Int?
        /// Only hits rested targets.
        var restedOnly: Bool
    }

    struct Answer: Equatable {
        let cardID: String
        let kind: AnswerKind
        let restedOnly: Bool
    }

    struct Threat: Equatable, Identifiable {
        let cardID: String
        /// Share (0...1) of the opposing Leader's lists that run it.
        let rate: Double
        /// Average copies in the lists that run it.
        let avgCopies: Double
        /// Characters and Stages can be answered; Events can't.
        let answerable: Bool
        let answers: [Answer]

        var id: String { cardID }
    }

    struct Row: Equatable, Identifiable {
        let opponent: String
        /// Share (0...1) of all Leader appearances.
        let playShare: Double
        /// Decklists the key cards come from.
        let lists: Int
        /// Your Leader's record against it.
        let record: MatchupRow
        let threats: [Threat]

        var id: String { opponent }
    }

    // MARK: - Reading card text

    private static func regex(_ pattern: String, _ options: NSRegularExpression.Options = []) -> NSRegularExpression {
        // swiftlint:disable:next force_try
        try! NSRegularExpression(pattern: pattern, options: options)
    }

    private static let clause = regex(
        #"(K\.O\.|Return|Place|Rest|Trash) (?:up to (?:a total of )?\d+|all) (of your opponent's )?(rested )?(Characters?|cards?|Stages?)\b"#,
        .caseInsensitive
    )
    private static let conditionStart = regex(#"^ (with|that|other than|except)\b"#)
    private static let costLimit = regex(#"^ with (?:a )?(?:base )?cost of (\d+)( or less| or more)?"#)
    private static let powerOf = regex(#"^ with (?:a )?(?:base )?power of (\d+) or less"#)
    private static let powerOrLess = regex(#"^ with (\d+) (?:base )?power or less"#)
    private static let toHand = regex(#"to the owner's hand"#)
    private static let toBottom = regex(#"bottom of (?:the|their) owner's deck"#)
    private static let sentenceEnd = regex(#"\n|\. "#)
    private static let blocker = regex(#"(^|\n)\[Blocker\]|this Character gains \[Blocker\]"#)
    private static let rush = regex(#"(^|\n)\[Rush\]|this Character gains \[Rush\]"#)

    private static func firstMatch(_ re: NSRegularExpression, _ s: String) -> NSTextCheckingResult? {
        re.firstMatch(in: s, range: NSRange(s.startIndex..., in: s))
    }

    private static func group(_ m: NSTextCheckingResult, _ i: Int, in s: String) -> String? {
        Range(m.range(at: i), in: s).map { String(s[$0]) }
    }

    private struct Limit {
        var maxCost: Int?
        var exactCost: Int?
        var maxPower: Int?
    }

    private static func limit(_ rest: String) -> Limit? {
        guard firstMatch(conditionStart, rest) != nil else { return Limit() }
        if let m = firstMatch(costLimit, rest), let n = group(m, 1, in: rest).flatMap(Int.init) {
            switch group(m, 2, in: rest) {
            case " or more": return nil
            case " or less": return Limit(maxCost: n)
            default: return Limit(exactCost: n)
            }
        }
        if let m = firstMatch(powerOf, rest) ?? firstMatch(powerOrLess, rest), let n = group(m, 1, in: rest).flatMap(Int.init) {
            return Limit(maxPower: n)
        }
        // Any other condition ("with a total cost of…", "that…"): don't guess.
        return nil
    }

    /// Removal effects in a card's text that hit the opponent's Characters or Stages.
    static func removals(_ text: String?) -> [Removal] {
        guard let text, !text.isEmpty else { return [] }
        let t = text.replacingOccurrences(of: "’", with: "'")
        var found: [Removal] = []
        for m in clause.matches(in: t, range: NSRange(t.startIndex..., in: t)) {
            guard let verb = group(m, 1, in: t)?.lowercased(),
                  let target = group(m, 4, in: t)?.lowercased(),
                  let whole = Range(m.range, in: t) else { continue }
            let opponents = group(m, 2, in: t) != nil
            let rest = String(t[whole.upperBound...])
            let sentence = firstMatch(sentenceEnd, rest).flatMap { Range($0.range, in: rest) }.map { String(rest[..<$0.lowerBound]) } ?? rest
            let kind: AnswerKind
            switch verb {
            case "k.o.": kind = .ko
            case "rest": kind = .rest
            case "trash": kind = .trash
            case "return" where firstMatch(toHand, sentence) != nil: kind = .bounce
            case "place" where firstMatch(toBottom, sentence) != nil: kind = .bottom
            default: continue
            }
            // "Place up to 1 Character … at the bottom of the owner's deck" hits either side; others must name the opponent.
            if !opponents && kind != .bottom { continue }
            if target.hasPrefix("card") && !opponents { continue }
            guard let lim = limit(rest) else { continue }
            found.append(Removal(
                kind: kind,
                characters: !target.hasPrefix("stage"),
                stages: !target.hasPrefix("character"),
                maxCost: lim.maxCost,
                exactCost: lim.exactCost,
                maxPower: lim.maxPower,
                restedOnly: group(m, 3, in: t) != nil
            ))
        }
        return found
    }

    static func hasBlocker(_ card: PrepCard) -> Bool {
        firstMatch(blocker, card.effect ?? "") != nil
    }

    static func hasRush(_ card: PrepCard) -> Bool {
        firstMatch(rush, card.effect ?? "") != nil
    }

    /// Whether a removal effect can hit `threat` (by category, cost and power).
    static func canHit(_ removal: Removal, _ threat: PrepCard) -> Bool {
        switch threat.category {
        case "Character": if !removal.characters { return false }
        case "Stage": if !removal.stages { return false }
        default: return false
        }
        if let max = removal.maxCost { guard let cost = threat.cost, cost <= max else { return false } }
        if let exact = removal.exactCost, threat.cost != exact { return false }
        if let max = removal.maxPower { guard let power = threat.power, power <= max else { return false } }
        return true
    }

    private static func rank(_ a: Answer) -> Int {
        let all = AnswerKind.allCases
        return all.firstIndex(of: a.kind)! + (a.restedOnly ? all.count : 0)
    }

    /// Your cards that can deal with `threat`, strongest kind first (then in
    /// the order given). Each card is listed once, with its best answer;
    /// effects that only hit rested targets rank after the rest.
    static func answers(for threat: PrepCard, from yours: [PrepCard]) -> [Answer] {
        var out: [(answer: Answer, order: Int)] = []
        for (order, card) in yours.enumerated() {
            var hits = (removals(card.effect) + removals(card.trigger))
                .filter { canHit($0, threat) }
                .map { Answer(cardID: card.id, kind: $0.kind, restedOnly: $0.restedOnly) }
            if threat.category == "Character" && hasRush(threat) && hasBlocker(card) {
                hits.append(Answer(cardID: card.id, kind: .blocker, restedOnly: false))
            }
            // First of the best rank, as the web's reduce keeps the earlier one on ties.
            guard let best = hits.min(by: { rank($0) < rank($1) }) else { continue }
            out.append((best, order))
        }
        return out.sorted { l, r in
            rank(l.answer) != rank(r.answer) ? rank(l.answer) < rank(r.answer) : l.order < r.order
        }.map(\.answer)
    }

    // MARK: - Opponents and their key cards

    /// The Leaders you are most likely to face: most played first (all
    /// appearances; ties by card ID), at least `Matchups.minPlayShare` of
    /// play, your own Leader left out.
    static func opponents(_ dataset: PlayRateDataset, leaderID: String, count: Int = opponentCount) -> [(id: String, playShare: Double)] {
        let total = dataset.leaders.values.reduce(0) { $0 + $1.appearances }
        guard total > 0 else { return [] }
        // Split into typed steps: one chained expression is too slow for the type checker.
        let candidates: [(id: String, entries: Int)] = dataset.leaders.compactMap { id, stats -> (id: String, entries: Int)? in
            let share = Double(stats.appearances) / Double(total)
            return id != leaderID && share >= Matchups.minPlayShare ? (id: id, entries: stats.appearances) : nil
        }
        let ranked = candidates.sorted { (l: (id: String, entries: Int), r: (id: String, entries: Int)) -> Bool in
            l.entries != r.entries ? l.entries > r.entries : l.id < r.id
        }
        return ranked.prefix(count).map { leader -> (id: String, playShare: Double) in
            (id: leader.id, playShare: Double(leader.entries) / Double(total))
        }
    }

    /// The cards most played with `leaderID`: highest play rate, then average copies, then card ID.
    static func keyCards(
        _ dataset: PlayRateDataset,
        leaderID: String,
        count: Int = keyCardCount,
        minRate: Double = keyCardMinRate
    ) -> [(cardID: String, rate: Double, avgCopies: Double)] {
        let cards: [String: CardPlayRate] = dataset.leaders[leaderID]?.cards ?? [:]
        let played = cards.filter { $0.value.rate >= minRate }
        let ranked = played.sorted { l, r in
            if l.value.rate != r.value.rate { return l.value.rate > r.value.rate }
            if l.value.avgCopies != r.value.avgCopies { return l.value.avgCopies > r.value.avgCopies }
            return l.key < r.key
        }
        return ranked.prefix(count).map { entry -> (cardID: String, rate: Double, avgCopies: Double) in
            (cardID: entry.key, rate: entry.value.rate, avgCopies: entry.value.avgCopies)
        }
    }

    /// Matchup prep for a deck: `yourCardIDs` are the Leader and main-deck
    /// cards (cards missing from `lookup` are skipped, as are threats missing from it).
    static func rows(
        _ dataset: PlayRateDataset,
        leaderID: String,
        yourCardIDs: [String],
        lookup: (String) -> PrepCard?,
        count: Int = opponentCount
    ) -> [Row] {
        let yours = yourCardIDs.compactMap(lookup)
        let opps = opponents(dataset, leaderID: leaderID, count: count)
        let records = Matchups.rows(dataset, leaderID: leaderID, opponents: opps.map(\.id))
        return zip(opps, records).map { opp, record in
            Row(
                opponent: opp.id,
                playShare: opp.playShare,
                lists: dataset.leaders[opp.id]?.decks ?? 0,
                record: record,
                threats: keyCards(dataset, leaderID: opp.id).compactMap { key in
                    guard let card = lookup(key.cardID) else { return nil }
                    let answerable = card.category == "Character" || card.category == "Stage"
                    return Threat(
                        cardID: key.cardID, rate: key.rate, avgCopies: key.avgCopies,
                        answerable: answerable, answers: answerable ? answers(for: card, from: yours) : []
                    )
                }
            )
        }
    }
}

extension Card {
    /// The fields matchup prep reads.
    var prepCard: MatchupPrep.PrepCard {
        MatchupPrep.PrepCard(id: id, category: type ?? "", cost: cost, power: power, effect: effect, trigger: trigger)
    }
}
