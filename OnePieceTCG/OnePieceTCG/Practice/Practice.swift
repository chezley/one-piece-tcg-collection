import Foundation

// Practice: deal an opening hand from one of your decks, keep or mulligan it,
// play turns 1–3 yourself (no opponent), and get a grade.
// Port of web/src/lib/practice.ts, also ported to
// android/app/src/main/java/com/chezley/onepiecetcg/domain/Practice.kt — keep the three in step.
// Tests: OnePieceTCGTests/PracticeTests.swift ↔ web/src/lib/practice.test.ts ↔ android PracticeTest.kt
// (same cases, same numbers for the same seed).
//
// What is simulated (official rules): 5-card opening hand, one mulligan, Life
// cards set aside, the draw (none on turn 1 going first), DON!! (1 on turn 1
// going first, otherwise 2 a turn, from a 10-card DON!! deck), refreshing at
// the start of each turn, paying costs, up to 5 Characters and 1 Stage.
//
// Card effects are NOT simulated, except effects that set DON!! as active
// (re-stand: "set up to N of your DON!! cards as active") and ramp ("add up
// to N DON!! card from your DON!! deck and set it as active"), parsed from the
// card text below. Unknown wording means no effect, never an error.
//
// Grading:
//  - Keep/Mulligan: the opening hand's score (`handScore`) against the deck's
//    average hand (seeded Monte Carlo): a mulligan gives you a fresh hand, so
//    keeping an above-average hand, or mulliganing a below-average one, is right.
//  - Play: cost of the Characters and Stages you put on the board over turns
//    1–3, against the best line on the same draws (`bestLine`, an exhaustive
//    search; counter value kept in hand breaks ties).
enum Practice {
    static let donDeckSize = 10
    static let maxCharacters = 5
    /// Hands sampled for the deck's average hand.
    static let averageSamples = 1000
    /// Score gap under which keep and mulligan are both fine.
    static let closeCall = 0.5

    /// What practice reads from a card.
    struct PracticeCard: Equatable {
        var id: String
        var name: String
        var category: String
        var cost: Int?
        var power: Int?
        var counter: Int?
        var colors: [String] = []
        var attribute: String?
        var traits: [String] = []
        var effect: String?
        var life: Int?
    }

    // MARK: - Effects that set DON!! as active

    enum Timing: String, Equatable { case onPlay, main, activateMain, playVanilla }

    enum CountKind: String, Equatable { case life, hand, characters, donField }

    enum Condition: Equatable {
        /// "your Leader has the {A} or {B} type" / "… type or the <Strike> attribute"
        case leader(traits: [String], attributes: [String])
        case leaderTypeIncludes(String)
        case leaderName(String)
        case leaderMulticolored
        case count(CountKind, n: Int, atMost: Bool)
        case noOtherNamed(String)
        case characterPower(Int)
        case onlyCharactersWithTrait(String)
        case secondTurnOrLater
    }

    enum EffectKind: String, Equatable { case restand, rampActive, rampRested }

    struct Effect: Equatable {
        var kind: EffectKind
        var amount: Int
        var conditions: [Condition] = []
    }

    enum Restriction: Hashable {
        case noCharacterDonEffects
        case characterCostBelow(Int)
        case noCharacters
        case noCards
    }

    struct Cost: Equatable {
        /// Cards to trash from hand.
        var trash = 0
        var trashTrait: String?
        var trashEvent = false
        var restSelf = false
        var restDon = 0
    }

    struct Ability: Equatable {
        var timing: Timing
        var oncePerTurn = false
        var cost: Cost?
        var effects: [Effect]
        var restrictions: [Restriction] = []
    }

    private static let headerTag = Re(
        "^(On Play|Main|Activate: ?Main|When Attacking|End of Your Turn|End of Your Opponent's Turn|On KO|Your Turn|Opponent's Turn|On Your Opponent's Attack|Counter|On Block|Trigger|Once Per Turn|DON!! x\\d+|Blocker|Rush|Banish|Double Attack|Unblockable)$"
    )
    private static let modifierTag = Re("^(Once Per Turn|Blocker|Rush|Banish|Double Attack|Unblockable)$")
    private static let donXTag = Re("^DON!! x\\d+$")

    /// Card text with reminder text and "K.O." (its dots split sentences) normalised.
    private static func normalise(_ effect: String) -> String {
        var t = Re("\\s*\\([^)]*\\)").replace(effect, with: "")
        t = Re("K\\.O\\.").replace(t, with: "KO")
        t = Re("\\s+").replace(t, with: " ")
        return t.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    struct RawAbility: Equatable {
        var tags: [String]
        var body: String
    }

    /// Splits card text into abilities: a run of header tags ([On Play], [Once Per Turn]…) and the text after it.
    static func splitAbilities(_ effect: String) -> [RawAbility] {
        let text = normalise(effect) as NSString
        var out: [RawAbility] = []
        var cur = RawAbility(tags: [], body: "")
        var pos = 0
        var inHeader = false
        for m in Re("\\[([^\\]]+)\\]").matches(text as String) {
            let between = text.substring(with: NSRange(location: pos, length: m.range.location - pos))
            let tag = m.groups[1] ?? ""
            if headerTag.test(tag) {
                if inHeader && Re("^[\\s/]*$").test(between) {
                    cur.tags.append(tag)
                } else {
                    cur.body += between
                    out.append(cur)
                    cur = RawAbility(tags: [tag], body: "")
                }
                inHeader = true
            } else {
                cur.body += between + text.substring(with: m.range)
                inHeader = false
            }
            pos = m.range.location + m.range.length
        }
        cur.body += text.substring(from: pos)
        out.append(cur)
        return out
            .map { RawAbility(tags: $0.tags, body: $0.body.trimmingCharacters(in: .whitespacesAndNewlines)) }
            .filter { !$0.tags.isEmpty || !$0.body.isEmpty }
    }

    /// An Event that can be used in your Main Phase (not a Counter-only Event).
    static func isMainEvent(category: String, effect: String?) -> Bool {
        category == "Event" && splitAbilities(effect ?? "").contains { $0.tags.contains("Main") }
    }

    /// "Under the rules of this game, your DON!! deck consists of 6 cards."
    static func donDeckSize(leaderEffect: String?) -> Int {
        guard let m = Re("your DON!! deck consists of (\\d+) cards", ci: true).first(leaderEffect ?? "") else { return donDeckSize }
        return Int(m[1] ?? "") ?? donDeckSize
    }

    private static func parseCost(_ text: String) -> Cost? {
        var cost = Cost()
        var rest = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if Re("^[\\u2780-\\u2789]$").test(rest), let scalar = rest.unicodeScalars.first {
            cost.restDon = Int(scalar.value) - 0x2780 + 1
            return cost
        }
        if let m = Re("^(.*) and rest this (?:Character|Stage)$", ci: true).first(rest) {
            cost.restSelf = true
            rest = m[1] ?? ""
        }
        if Re("^You (?:may|can) rest this (?:Character|Stage|Leader)$", ci: true).test(rest) {
            cost.restSelf = true
        } else if let m = Re("^You (?:may|can) rest (\\d+) of your DON!! cards?$", ci: true).first(rest) {
            cost.restDon = Int(m[1] ?? "") ?? 0
        } else if let m = Re("^You (?:may|can) trash (\\d+) cards? from your hand$", ci: true).first(rest) {
            cost.trash = Int(m[1] ?? "") ?? 0
        } else if let m = Re("^You (?:may|can) trash (\\d+) Events? from your hand$", ci: true).first(rest) {
            cost.trash = Int(m[1] ?? "") ?? 0
            cost.trashEvent = true
        } else if let m = Re("^You (?:may|can) trash (\\d+) \\{([^}]+)\\} type cards? from your hand$", ci: true).first(rest) {
            cost.trash = Int(m[1] ?? "") ?? 0
            cost.trashTrait = m[2]
        } else {
            return nil
        }
        return cost
    }

    /// One condition ("your Leader has the {Minks} type"), or nil when it isn't supported or is about the opponent.
    private static func parseCondition(_ text: String) -> Condition? {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if let m = Re("^your Leader has the (.+)$", ci: true).first(t) {
            let what = m[1] ?? ""
            let traits = Re("\\{([^}]+)\\}").matches(what).compactMap { $0.groups[1] }
            let attributes = Re("<([^>]+)>").matches(what).compactMap { $0.groups[1] }
            let leftover = Re("\\{[^}]+\\}|<[^>]+>").replace(what, with: " ")
            if traits.count + attributes.count == 0 || !Re("^(\\s|or|the|type|attribute)*$", ci: true).test(leftover) { return nil }
            return .leader(traits: traits, attributes: attributes)
        }
        if let m = Re("^your Leader's type includes \"(.+)\"$", ci: true).first(t) { return .leaderTypeIncludes(m[1] ?? "") }
        if let m = Re("^your Leader is \\[(.+)\\]$", ci: true).first(t) { return .leaderName(m[1] ?? "") }
        if Re("^your Leader is multicolored$", ci: true).test(t) { return .leaderMulticolored }
        if let m = Re("^you have (\\d+) or (less|more) (Life cards|cards in your hand|Characters|DON!! cards on your field)$", ci: true).first(t) {
            let what = (m[3] ?? "").lowercased()
            let kind: CountKind = what == "life cards" ? .life : what == "cards in your hand" ? .hand : what == "characters" ? .characters : .donField
            return .count(kind, n: Int(m[1] ?? "") ?? 0, atMost: (m[2] ?? "").lowercased() == "less")
        }
        if let m = Re("^you have no other \\[(.+)\\] Characters$", ci: true).first(t) { return .noOtherNamed(m[1] ?? "") }
        if let m = Re("^you have a Character with (\\d+) power or more$", ci: true).first(t) { return .characterPower(Int(m[1] ?? "") ?? 0) }
        if let m = Re("^the only Characters on your field are \\{([^}]+)\\} type Characters$", ci: true).first(t) { return .onlyCharactersWithTrait(m[1] ?? "") }
        if Re("^it is your second turn or later$", ci: true).test(t) { return .secondTurnOrLater }
        return nil
    }

    /// All conditions joined by "and", or nil if any is unsupported (the effect is then not offered).
    private static func parseConditions(_ text: String) -> [Condition]? {
        if Re("opponent", ci: true).test(text) { return nil }
        var out: [Condition] = []
        for part in Re("\\s+and\\s+").split(text) {
            guard let c = parseCondition(part) else { return nil }
            out.append(c)
        }
        return out
    }

    private static let donAction = Re(
        "(set (?:up to )?(\\d+|all) of your DON!! cards? as active)|(add (?:up to )?(\\d+) DON!! cards? (?:from your DON!! deck and set (?:it|them) as active|as active from your DON!! deck))|(add (?:up to )?(\\d+) additional DON!! cards? and rest (?:it|them))",
        ci: true
    )

    private static func parseEffects(_ text: String) -> (effects: [Effect], restrictions: [Restriction]) {
        var effects: [Effect] = []
        var restrictions: [Restriction] = []
        for sentence in Re("\\.(?:\\s+|$)").split(text) {
            var t = Re("^Then,\\s*", ci: true).replace(sentence.trimmingCharacters(in: .whitespacesAndNewlines), with: "")
            if t.isEmpty { continue }
            if Re("you cannot set DON!! cards as active using Character effects during this turn", ci: true).test(t) {
                restrictions.append(.noCharacterDonEffects)
                continue
            }
            if let m = Re("you cannot play Character cards with a base cost of (\\d+) or more during this turn", ci: true).first(t) {
                restrictions.append(.characterCostBelow(Int(m[1] ?? "") ?? 0))
                continue
            }
            if Re("you cannot play Character cards during this turn", ci: true).test(t) {
                restrictions.append(.noCharacters)
                continue
            }
            if Re("you cannot play cards from your hand during this turn", ci: true).test(t) {
                restrictions.append(.noCards)
                continue
            }
            var conditions: [Condition] = []
            if let m = Re("^If (.+?), (.*)$", ci: true).first(t) {
                guard let parsed = parseConditions(m[1] ?? "") else { continue }
                conditions = parsed
                t = m[2] ?? ""
            }
            let ns = t as NSString
            for a in donAction.matches(t) {
                let after = ns.substring(from: a.range.location + a.range.length)
                if Re("^ at the end of this turn", ci: true).test(after) { continue }
                if a.groups[1] != nil {
                    let amount = (a.groups[2] ?? "").lowercased() == "all" ? donDeckSize : Int(a.groups[2] ?? "") ?? 0
                    effects.append(Effect(kind: .restand, amount: amount, conditions: conditions))
                } else if a.groups[3] != nil {
                    effects.append(Effect(kind: .rampActive, amount: Int(a.groups[4] ?? "") ?? 0, conditions: conditions))
                } else {
                    effects.append(Effect(kind: .rampRested, amount: Int(a.groups[6] ?? "") ?? 0, conditions: conditions))
                }
            }
        }
        return (effects, restrictions)
    }

    /// The effects of a card that set DON!! as active and happen during your own
    /// Main Phase: [On Play] (Characters, Stages), [Main] (Events), [Activate:
    /// Main], and a Leader's "When you play a Character with no base effect".
    static func donAbilities(category: String, effect: String?) -> [Ability] {
        var out: [Ability] = []
        for raw in splitAbilities(effect ?? "") {
            let tags = raw.tags
            if tags.contains(where: { donXTag.test($0) }) { continue }
            var body = raw.body
            var timing: Timing?
            if tags.contains(where: { Re("^Activate: ?Main$").test($0) }) {
                timing = .activateMain
            } else if tags.contains("On Play") && category != "Event" {
                timing = .onPlay
            } else if tags.contains("Main") && category == "Event" {
                timing = .main
            } else if category == "Leader" && tags.allSatisfy({ modifierTag.test($0) }) {
                if let m = Re("^When you play a Character with no base effect from your hand, (.*)$", ci: true).first(body) {
                    timing = .playVanilla
                    body = Re("^if ").replace(m[1] ?? "", with: "If ")
                }
            }
            guard let timing else { continue }
            var cost: Cost?
            let ns = body as NSString
            let colon = ns.range(of: ":")
            if colon.location != NSNotFound {
                guard let parsed = parseCost(ns.substring(to: colon.location)) else { continue }
                cost = parsed
                body = ns.substring(from: colon.location + 1).trimmingCharacters(in: .whitespacesAndNewlines)
            }
            let parsed = parseEffects(body)
            if !parsed.effects.contains(where: { $0.kind != .rampRested }) { continue }
            out.append(Ability(timing: timing, oncePerTurn: tags.contains("Once Per Turn"), cost: cost, effects: parsed.effects, restrictions: parsed.restrictions))
        }
        return out
    }

    /// Shown as a badge: the card has a DON!! effect the practice game plays.
    static func hasSimulatedDonEffect(category: String, effect: String?) -> Bool {
        !donAbilities(category: category, effect: effect).isEmpty
    }

    // MARK: - Rules for one deck

    struct Rules {
        var leader: PracticeCard
        var cards: [String: PracticeCard]
        var abilities: [String: [Ability]]
        var leaderAbilities: [Ability]
        var donDeck: Int
        var life: Int
        /// Card ID -> copies in the main deck.
        var counts: [String: Int]

        init(leader: PracticeCard, deck: [(card: PracticeCard, count: Int)]) {
            self.leader = leader
            var cards: [String: PracticeCard] = [:]
            var abilities: [String: [Ability]] = [:]
            var counts: [String: Int] = [:]
            for line in deck {
                cards[line.card.id] = line.card
                abilities[line.card.id] = Practice.donAbilities(category: line.card.category, effect: line.card.effect)
                counts[line.card.id] = line.count
            }
            self.cards = cards
            self.abilities = abilities
            self.counts = counts
            leaderAbilities = Practice.donAbilities(category: leader.category, effect: leader.effect)
            donDeck = Practice.donDeckSize(leaderEffect: leader.effect)
            life = leader.life ?? 5
        }

        func card(_ id: String) -> PracticeCard {
            cards[id] ?? PracticeCard(id: id, name: id, category: "")
        }
    }

    /// Enough cards for an opening hand, the Life cards and three draws.
    static func canPractice(leaderLife: Int?, hasLeader: Bool, deckSize: Int) -> Bool {
        hasLeader && deckSize >= HandOdds.openingHandSize + (leaderLife ?? 5) + HandOdds.lastTurn
    }

    // MARK: - The game

    struct Slot: Hashable {
        var id: String
        var rested = false
    }

    enum Source: Hashable {
        case leader
        case stage
        case character(String)
    }

    enum Action: Hashable {
        /// `pay`: pay the optional cost of the card's effect (`trash`: card IDs to trash from hand).
        case play(card: String, pay: Bool, trash: [String])
        case activate(source: Source, ability: Int, trash: [String])
        case endTurn
    }

    enum Phase: String, Hashable { case decide, play, done }

    struct LogEntry: Equatable {
        var turn: Int
        var action: Action
    }

    struct State: Equatable {
        var seed: UInt32
        var goingFirst: Bool
        var phase: Phase = .decide
        var mulliganed = false
        /// The deck as first shuffled, and as reshuffled by the mulligan (top first).
        var original: [String]
        var reshuffled: [String]
        /// Index in the deck in use of the next card to draw.
        var next: Int
        var hand: [String]
        /// 0 before the first turn, then 1–3.
        var turn = 0
        var donActive = 0
        var donRested = 0
        var donDeck: Int
        var characters: [Slot] = []
        var stage: Slot?
        var trash: [String] = []
        /// Once-per-turn keys used this turn.
        var used: [String] = []
        var restrictions: [Restriction] = []
        /// Cost of the Characters and Stages played.
        var boardCost = 0
        /// Everything done this round, with the turn it was done in.
        var log: [LogEntry] = []

        var deckInUse: [String] { mulliganed ? reshuffled : original }
        /// DON!! cards on the field (active and rested).
        var donOnField: Int { donActive + donRested }
    }

    /// Going first or second, picked by the seed.
    static func goingFirst(seed: UInt32) -> Bool { seed & 1 == 0 }

    /// A new round: the opening hand, waiting for Keep or Mulligan.
    static func newRound(_ rules: Rules, seed: UInt32) -> State {
        var random = HandOdds.SeededRandom(seed: seed)
        let original = HandOdds.shuffled(HandOdds.expandDeck(rules.counts), &random)
        let reshuffled = HandOdds.shuffled(original, &random)
        return State(
            seed: seed,
            goingFirst: goingFirst(seed: seed),
            original: original,
            reshuffled: reshuffled,
            next: HandOdds.openingHandSize + rules.life,
            hand: Array(original.prefix(HandOdds.openingHandSize)),
            donDeck: rules.donDeck
        )
    }

    /// Keep the hand, or mulligan it (the new hand must be kept), then start turn 1.
    static func decide(_ rules: Rules, _ s: State, keep: Bool) -> State {
        guard s.phase == .decide else { return s }
        var next = s
        next.phase = .play
        next.mulliganed = !keep
        next.hand = Array((keep ? s.original : s.reshuffled).prefix(HandOdds.openingHandSize))
        return startTurn(next)
    }

    private static func sortSlots(_ slots: [Slot]) -> [Slot] {
        slots.sorted { a, b in a.id != b.id ? a.id < b.id : (!a.rested && b.rested) }
    }

    private static func startTurn(_ prev: State) -> State {
        var s = prev
        s.turn += 1
        s.donActive += s.donRested
        s.donRested = 0
        s.characters = s.characters.map { Slot(id: $0.id, rested: false) }
        if let stage = s.stage { s.stage = Slot(id: stage.id, rested: false) }
        s.used = []
        s.restrictions = []
        let order = s.deckInUse
        if !(s.goingFirst && s.turn == 1) && s.next < order.count {
            s.hand.append(order[s.next])
            s.next += 1
        }
        let add = min(s.goingFirst && s.turn == 1 ? 1 : 2, s.donDeck)
        s.donActive += add
        s.donDeck -= add
        return s
    }

    /// Why a card in hand can't be played right now, or nil if it can.
    static func cannotPlay(_ rules: Rules, _ s: State, _ id: String) -> String? {
        if s.phase != .play { return "Not your Main Phase" }
        let c = rules.card(id)
        let cost = c.cost ?? 0
        if s.restrictions.contains(.noCards) { return "You can't play cards this turn" }
        if c.category == "Character" {
            if s.restrictions.contains(.noCharacters) { return "You can't play Characters this turn" }
            for r in s.restrictions {
                if case let .characterCostBelow(below) = r, cost >= below {
                    return "You can't play Characters costing \(below) or more this turn"
                }
            }
            if s.characters.count >= maxCharacters { return "Your Character area is full" }
        } else if c.category == "Event" {
            if !isMainEvent(category: c.category, effect: c.effect) { return "Counter Event" }
        } else if c.category != "Stage" {
            return "Not playable"
        }
        if cost > s.donActive { return "Not enough DON!!" }
        return nil
    }

    private static func matchesTrash(_ c: PracticeCard, _ cost: Cost) -> Bool {
        if cost.trashEvent { return c.category == "Event" }
        if let trait = cost.trashTrait { return c.traits.contains(trait) }
        return true
    }

    private struct EffectSource {
        var category: String
        var name: String
        /// For "rest this …".
        var slot: Source
    }

    private static func conditionMet(_ rules: Rules, _ s: State, _ c: Condition, _ source: EffectSource) -> Bool {
        let leader = rules.leader
        switch c {
        case let .leader(traits, attributes):
            let leaderAttributes = (leader.attribute ?? "").split(separator: "/").map(String.init)
            return traits.contains { leader.traits.contains($0) } || attributes.contains { leaderAttributes.contains($0) }
        case let .leaderTypeIncludes(text):
            return leader.traits.contains { $0.contains(text) }
        case let .leaderName(name):
            return leader.name == name
        case .leaderMulticolored:
            return leader.colors.count > 1
        case let .count(kind, n, atMost):
            let value: Int
            switch kind {
            case .life: value = rules.life
            case .hand: value = s.hand.count
            case .characters: value = s.characters.count
            case .donField: value = s.donOnField
            }
            return atMost ? value <= n : value >= n
        case let .noOtherNamed(name):
            let named = s.characters.filter { rules.card($0.id).name == name }.count
            return named <= (source.category == "Character" && source.name == name ? 1 : 0)
        case let .characterPower(n):
            return s.characters.contains { (rules.card($0.id).power ?? 0) >= n }
        case let .onlyCharactersWithTrait(trait):
            return !s.characters.isEmpty && s.characters.allSatisfy { rules.card($0.id).traits.contains(trait) }
        case .secondTurnOrLater:
            return s.turn >= 2
        }
    }

    private static func slotActive(_ s: State, _ slot: Source) -> Bool {
        switch slot {
        case .leader: return true
        case .stage: return s.stage.map { !$0.rested } ?? false
        case let .character(id): return s.characters.contains { $0.id == id && !$0.rested }
        }
    }

    /// Can the ability's cost be paid with these cards trashed?
    private static func canPay(_ rules: Rules, _ s: State, _ cost: Cost?, _ source: EffectSource, _ trash: [String]) -> Bool {
        guard let cost else { return true }
        if cost.restDon > s.donActive { return false }
        if cost.restSelf && !slotActive(s, source.slot) { return false }
        if trash.count != cost.trash { return false }
        var hand = s.hand
        for id in trash {
            guard let i = hand.firstIndex(of: id), matchesTrash(rules.card(id), cost) else { return false }
            hand.remove(at: i)
        }
        return true
    }

    /// Pays the cost and applies the ability. Returns false (and changes nothing) if the cost can't be paid.
    @discardableResult
    private static func resolve(_ rules: Rules, _ s: inout State, _ ability: Ability, _ source: EffectSource, pay: Bool, trash: [String]) -> Bool {
        if let cost = ability.cost {
            if !pay || !canPay(rules, s, cost, source, trash) { return false }
            for id in trash {
                if let i = s.hand.firstIndex(of: id) { s.hand.remove(at: i) }
                s.trash.append(id)
            }
            if cost.restSelf {
                switch source.slot {
                case .stage:
                    if let stage = s.stage { s.stage = Slot(id: stage.id, rested: true) }
                case let .character(id):
                    if let i = s.characters.firstIndex(where: { $0.id == id && !$0.rested }) {
                        s.characters[i].rested = true
                        s.characters = sortSlots(s.characters)
                    }
                case .leader:
                    break
                }
            }
            s.donActive -= cost.restDon
            s.donRested += cost.restDon
        }
        let blocked = source.category == "Character" && s.restrictions.contains(.noCharacterDonEffects)
        for e in ability.effects {
            if blocked || !e.conditions.allSatisfy({ conditionMet(rules, s, $0, source) }) { continue }
            switch e.kind {
            case .restand:
                let n = min(e.amount, s.donRested)
                s.donRested -= n
                s.donActive += n
            case .rampActive, .rampRested:
                let n = min(e.amount, s.donDeck)
                s.donDeck -= n
                if e.kind == .rampActive { s.donActive += n } else { s.donRested += n }
            }
        }
        s.restrictions += ability.restrictions
        return true
    }

    private static func activationKey(_ source: Source, _ ability: Int) -> String {
        switch source {
        case .leader: return "L:\(ability)"
        case .stage: return "S:\(ability)"
        case let .character(id): return "C:\(id):\(ability)"
        }
    }

    private static func activationSource(_ rules: Rules, _ s: State, _ source: Source) -> (source: EffectSource, abilities: [Ability], copies: Int)? {
        switch source {
        case .leader:
            return (EffectSource(category: "Leader", name: rules.leader.name, slot: .leader), rules.leaderAbilities, 1)
        case .stage:
            guard let stage = s.stage else { return nil }
            let c = rules.card(stage.id)
            return (EffectSource(category: "Stage", name: c.name, slot: .stage), rules.abilities[c.id] ?? [], 1)
        case let .character(id):
            let copies = s.characters.filter { $0.id == id }.count
            if copies == 0 { return nil }
            let c = rules.card(id)
            return (EffectSource(category: "Character", name: c.name, slot: .character(id)), rules.abilities[id] ?? [], copies)
        }
    }

    /// Whether an [Activate: Main] ability can be used now (once per turn per copy, cost payable with some cards).
    static func canActivate(_ rules: Rules, _ s: State, _ source: Source, _ ability: Int) -> Bool {
        guard s.phase == .play, let found = activationSource(rules, s, source), found.abilities.indices.contains(ability) else { return false }
        let ab = found.abilities[ability]
        if ab.timing != .activateMain { return false }
        if s.used.filter({ $0 == activationKey(source, ability) }).count >= found.copies { return false }
        return trashChoices(rules, s.hand, ab.cost).contains { canPay(rules, s, ab.cost, found.source, $0) }
    }

    /// Applies an action. Returns the state unchanged if it isn't allowed.
    static func apply(_ rules: Rules, _ prev: State, _ action: Action) -> State {
        guard prev.phase == .play else { return prev }
        var s = prev
        switch action {
        case .endTurn:
            s.log.append(LogEntry(turn: prev.turn, action: action))
            if prev.turn >= HandOdds.lastTurn {
                s.phase = .done
                return s
            }
            return startTurn(s)
        case let .play(id, pay, trash):
            if cannotPlay(rules, s, id) != nil { return prev }
            let c = rules.card(id)
            let cost = c.cost ?? 0
            if let i = s.hand.firstIndex(of: id) { s.hand.remove(at: i) }
            s.donActive -= cost
            s.donRested += cost
            let source: EffectSource
            if c.category == "Character" {
                s.characters = sortSlots(s.characters + [Slot(id: c.id)])
                s.boardCost += cost
                source = EffectSource(category: "Character", name: c.name, slot: .character(c.id))
            } else if c.category == "Stage" {
                if let old = s.stage { s.trash.append(old.id) }
                s.stage = Slot(id: c.id)
                s.boardCost += cost
                source = EffectSource(category: "Stage", name: c.name, slot: .stage)
            } else {
                s.trash.append(c.id)
                source = EffectSource(category: "Event", name: c.name, slot: .leader)
            }
            let timing: Timing = c.category == "Event" ? .main : .onPlay
            for ab in rules.abilities[c.id] ?? [] where ab.timing == timing {
                resolve(rules, &s, ab, source, pay: pay, trash: trash)
            }
            if c.category == "Character" && (c.effect ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                for (i, ab) in rules.leaderAbilities.enumerated() where ab.timing == .playVanilla {
                    let key = "L:\(i)"
                    if ab.oncePerTurn && s.used.contains(key) { continue }
                    let leaderSource = EffectSource(category: "Leader", name: rules.leader.name, slot: .leader)
                    let before = [s.donActive, s.donRested, s.donDeck]
                    if resolve(rules, &s, ab, leaderSource, pay: true, trash: []) && before != [s.donActive, s.donRested, s.donDeck] {
                        s.used.append(key)
                    }
                }
            }
        case let .activate(source, ability, trash):
            if !canActivate(rules, s, source, ability) { return prev }
            guard let found = activationSource(rules, s, source) else { return prev }
            if !resolve(rules, &s, found.abilities[ability], found.source, pay: true, trash: trash) { return prev }
            s.used.append(activationKey(source, ability))
        }
        s.log.append(LogEntry(turn: s.turn, action: action))
        return s
    }

    /// Distinct ways to pick the cards a cost trashes (card IDs, sorted).
    static func trashChoices(_ rules: Rules, _ hand: [String], _ cost: Cost?) -> [[String]] {
        guard let cost, cost.trash > 0 else { return [[]] }
        let pool = hand.filter { matchesTrash(rules.card($0), cost) }.sorted()
        var out: [[String]] = []
        var seen = Set<String>()
        func pick(_ start: Int, _ chosen: [String]) {
            if chosen.count == cost.trash {
                let key = chosen.joined(separator: "|")
                if !seen.contains(key) {
                    seen.insert(key)
                    out.append(chosen)
                }
                return
            }
            var i = start
            while i < pool.count {
                pick(i + 1, chosen + [pool[i]])
                i += 1
            }
        }
        pick(0, [])
        return out
    }

    /// The first ability with an optional cost that playing this card triggers.
    static func playCost(_ rules: Rules, _ id: String) -> Cost? {
        let c = rules.card(id)
        let timing: Timing = c.category == "Event" ? .main : .onPlay
        return (rules.abilities[id] ?? []).first { $0.timing == timing && $0.cost != nil }?.cost
    }

    /// Every allowed action, in a fixed order (plays by card ID, then effects, then End turn).
    static func legalActions(_ rules: Rules, _ s: State) -> [Action] {
        guard s.phase == .play else { return [] }
        var out: [Action] = []
        for id in Set(s.hand).sorted() where cannotPlay(rules, s, id) == nil {
            guard let cost = playCost(rules, id) else {
                out.append(.play(card: id, pay: true, trash: []))
                continue
            }
            var rest = s.hand
            if let i = rest.firstIndex(of: id) { rest.remove(at: i) }
            for trash in trashChoices(rules, rest, cost) { out.append(.play(card: id, pay: true, trash: trash)) }
            out.append(.play(card: id, pay: false, trash: []))
        }
        var sources: [Source] = [.leader]
        if s.stage != nil { sources.append(.stage) }
        sources += Set(s.characters.map(\.id)).sorted().map { .character($0) }
        for source in sources {
            guard let found = activationSource(rules, s, source) else { continue }
            for (i, ab) in found.abilities.enumerated() where ab.timing == .activateMain && canActivate(rules, s, source, i) {
                for trash in trashChoices(rules, s.hand, ab.cost) where canPay(rules, s, ab.cost, found.source, trash) {
                    out.append(.activate(source: source, ability: i, trash: trash))
                }
            }
        }
        out.append(.endTurn)
        return out
    }

    static func counterInHand(_ rules: Rules, _ s: State) -> Int {
        s.hand.reduce(0) { $0 + (rules.card($1).counter ?? 0) }
    }

    private struct StateKey: Hashable {
        var turn: Int
        var phase: Phase
        var hand: [String]
        var characters: [Slot]
        var stage: Slot?
        var donActive: Int
        var donRested: Int
        var donDeck: Int
        var used: [String]
        var restrictions: [Restriction]
        var next: Int

        init(_ s: State) {
            turn = s.turn
            phase = s.phase
            hand = s.hand.sorted()
            characters = s.characters
            stage = s.stage
            donActive = s.donActive
            donRested = s.donRested
            donDeck = s.donDeck
            used = s.used.sorted()
            restrictions = s.restrictions
            next = s.next
        }
    }

    struct BestLine: Equatable {
        /// Cost of the Characters and Stages played.
        var boardCost: Int
        var counter: Int
        var actions: [LogEntry]
    }

    /// The best way to play turns 1–3 from this state: the most cost put on the
    /// board, then the most counter value left in hand. Exhaustive, memoised.
    static func bestLine(_ rules: Rules, _ start: State) -> BestLine {
        var memo: [StateKey: (value: Int, action: Action?)] = [:]
        func search(_ s: State) -> Int {
            if s.phase == .done { return counterInHand(rules, s) }
            let key = StateKey(s)
            if let hit = memo[key] { return hit.value }
            var best = -1
            var bestAction: Action?
            for a in legalActions(rules, s) {
                let next = apply(rules, s, a)
                if case .activate = a, sameDon(s, next) { continue }
                let value = (next.boardCost - s.boardCost) * 100_000 + search(next)
                if value > best {
                    best = value
                    bestAction = a
                }
            }
            memo[key] = (best, bestAction)
            return best
        }
        _ = search(start)
        var s = start
        var actions: [LogEntry] = []
        while s.phase == .play {
            let a = memo[StateKey(s)]?.action ?? .endTurn
            actions.append(LogEntry(turn: s.turn, action: a))
            s = apply(rules, s, a)
        }
        return BestLine(boardCost: s.boardCost, counter: counterInHand(rules, s), actions: actions)
    }

    private static func sameDon(_ a: State, _ b: State) -> Bool {
        a.donActive == b.donActive && a.donRested == b.donRested && a.donDeck == b.donDeck && a.restrictions.count == b.restrictions.count
    }

    /// "Play Nami (1), trashing Usopp" / "Use Leader's effect".
    static func describe(_ rules: Rules, _ action: Action) -> String {
        func trashed(_ ids: [String]) -> String {
            ids.isEmpty ? "" : ", trashing " + ids.map { rules.card($0).name }.joined(separator: " and ")
        }
        switch action {
        case let .play(id, pay, trash):
            let c = rules.card(id)
            let suffix = pay ? trashed(trash) : (playCost(rules, id) != nil ? ", without its effect" : "")
            return "Play \(c.name) (\(c.cost ?? 0))\(suffix)"
        case let .activate(source, _, trash):
            let name: String
            switch source {
            case .leader: name = rules.leader.name
            case .stage: name = "your Stage"
            case let .character(id): name = rules.card(id).name
            }
            return "Use \(name)'s effect\(trashed(trash))"
        case .endTurn:
            return "End turn"
        }
    }

    // MARK: - Grading the opening hand

    /// DON!! you have on turns 1–3.
    static func donBudgets(goingFirst: Bool) -> [Int] { goingFirst ? [1, 3, 5] : [2, 4, 6] }

    /// Most cost of Characters and Stages from the hand you could play on turns
    /// 1–3 with no draws and no effects: every card goes in one turn or none.
    static func curveCost(_ rules: Rules, _ hand: [String], goingFirst: Bool) -> Int {
        let costs = hand.map { rules.card($0) }
            .filter { $0.category == "Character" || $0.category == "Stage" }
            .map { $0.cost ?? 0 }
        var best = 0
        func assign(_ i: Int, _ left: [Int], _ total: Int) {
            if i == costs.count {
                best = max(best, total)
                return
            }
            assign(i + 1, left, total)
            for t in left.indices where costs[i] <= left[t] {
                var next = left
                next[t] -= costs[i]
                assign(i + 1, next, total + costs[i])
            }
        }
        assign(0, donBudgets(goingFirst: goingFirst), 0)
        return best
    }

    /// How good an opening hand is for this deck: the curve it can play, plus 0.5
    /// per 1000 counter (up to 5000), plus 1 with a searcher, minus 1 for every
    /// card costing 5 or more after the first.
    static func handScore(_ rules: Rules, _ hand: [String], goingFirst: Bool) -> Double {
        let cards = hand.map { rules.card($0) }
        let counter = cards.reduce(0) { $0 + ($1.counter ?? 0) }
        let big = cards.filter { ($0.cost ?? 0) >= 5 }.count
        return Double(curveCost(rules, hand, goingFirst: goingFirst))
            + 0.5 * min(Double(counter) / 1000, 5)
            + (cards.contains { HandOdds.isSearcher(effect: $0.effect) } ? 1 : 0)
            - Double(max(0, big - 1))
    }

    /// The deck's average opening hand score, from `samples` seeded hands.
    static func averageHandScore(_ rules: Rules, seed: UInt32, goingFirst: Bool, samples: Int = averageSamples) -> Double {
        var random = HandOdds.SeededRandom(seed: seed ^ 0x9E37_79B9)
        let deck = HandOdds.expandDeck(rules.counts)
        var sum = 0.0
        for _ in 0 ..< samples {
            sum += handScore(rules, Array(HandOdds.shuffled(deck, &random).prefix(HandOdds.openingHandSize)), goingFirst: goingFirst)
        }
        return samples > 0 ? sum / Double(samples) : 0
    }

    enum Verdict: String, Equatable { case right, close, wrong }

    struct RoundGrade: Equatable {
        /// Score of the first hand dealt, and of the deck's average hand.
        var handScore: Double
        var averageScore: Double
        /// The hand the other choice would have given, and its score.
        var otherHand: [String]
        var otherScore: Double
        var verdict: Verdict
        var decisionScore: Int
        var boardCost: Int
        var best: BestLine
        var playScore: Int
        var total: Int
        var grade: String
    }

    static func letterGrade(_ total: Int) -> String {
        if total >= 95 { return "S" }
        if total >= 85 { return "A" }
        if total >= 70 { return "B" }
        if total >= 50 { return "C" }
        return "F"
    }

    /// Keep/Mulligan: 100 when right or a close call, minus 25 per point the hand was on the wrong side of average.
    static func decisionScore(handScore: Double, average: Double, kept: Bool) -> (verdict: Verdict, score: Int) {
        let gap = handScore - average
        if abs(gap) < closeCall { return (.close, 100) }
        if (gap > 0) == kept { return (.right, 100) }
        return (.wrong, max(0, Int((100 - 25 * abs(gap)).rounded())))
    }

    /// Grades a finished round: 40% the Keep/Mulligan choice, 60% the play.
    static func gradeRound(_ rules: Rules, _ s: State, samples: Int = averageSamples) -> RoundGrade {
        let first = Array(s.original.prefix(HandOdds.openingHandSize))
        let other = Array((s.mulliganed ? s.original : s.reshuffled).prefix(HandOdds.openingHandSize))
        let score = handScore(rules, first, goingFirst: s.goingFirst)
        let average = averageHandScore(rules, seed: s.seed, goingFirst: s.goingFirst, samples: samples)
        let decision = decisionScore(handScore: score, average: average, kept: !s.mulliganed)
        let best = bestLine(rules, decide(rules, newRound(rules, seed: s.seed), keep: !s.mulliganed))
        let playScore = best.boardCost == 0 ? 100 : Int((100 * Double(min(s.boardCost, best.boardCost)) / Double(best.boardCost)).rounded())
        let total = Int((0.4 * Double(decision.score) + 0.6 * Double(playScore)).rounded())
        return RoundGrade(
            handScore: score,
            averageScore: average,
            otherHand: other,
            otherScore: handScore(rules, other, goingFirst: s.goingFirst),
            verdict: decision.verdict,
            decisionScore: decision.score,
            boardCost: s.boardCost,
            best: best,
            playScore: playScore,
            total: total,
            grade: letterGrade(total)
        )
    }

    // MARK: - History

    struct Result: Codable, Equatable {
        var date: String
        var deckName: String
        var leaderId: String
        var total: Int
        var grade: String
    }

    struct History: Codable, Equatable {
        var rounds = 0
        var totalSum = 0
        /// Rounds in a row graded B or better.
        var streak = 0
        var bestStreak = 0
        /// Newest first, at most `recentResults`.
        var recent: [Result] = []

        static let storageKey = "optcg.practice.v1"

        /// The average grade, or nil before the first round.
        var averageGrade: String? {
            rounds > 0 ? Practice.letterGrade(Int((Double(totalSum) / Double(rounds)).rounded())) : nil
        }

        func adding(_ r: Result) -> History {
            let streak = r.total >= 70 ? self.streak + 1 : 0
            return History(
                rounds: rounds + 1,
                totalSum: totalSum + r.total,
                streak: streak,
                bestStreak: max(bestStreak, streak),
                recent: Array(([r] + recent).prefix(Practice.recentResults))
            )
        }

        /// Reads saved history, falling back to empty for anything unexpected.
        static func decode(_ data: Data?) -> History {
            guard let data, let raw = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return History() }
            func num(_ v: Any?) -> Int {
                guard let n = v as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID() else { return 0 }
                let d = n.doubleValue
                return d.isFinite && d >= 0 ? Int(d) : 0
            }
            let recent = (raw["recent"] as? [Any] ?? []).compactMap { item -> Result? in
                guard let r = item as? [String: Any],
                      let date = r["date"] as? String, let deckName = r["deckName"] as? String,
                      let leaderId = r["leaderId"] as? String, let total = r["total"] as? NSNumber,
                      let grade = r["grade"] as? String else { return nil }
                return Result(date: date, deckName: deckName, leaderId: leaderId, total: total.intValue, grade: grade)
            }
            return History(
                rounds: num(raw["rounds"]),
                totalSum: num(raw["totalSum"]),
                streak: num(raw["streak"]),
                bestStreak: num(raw["bestStreak"]),
                recent: Array(recent.prefix(Practice.recentResults))
            )
        }

        func encoded() -> Data? { try? JSONEncoder().encode(self) }
    }

    static let recentResults = 10
}

// MARK: - How other players decided (ticket #168)
//
// Players practice with their own decks, so the same hand practically never repeats: results are
// grouped by *kind* of hand. A bucket is the Leader, going first or second, and a rough profile of
// the first hand dealt. The server (web/worker/practice.ts) keeps running totals per bucket only.
extension Practice {
    /// Rounds a bucket needs before its percentages are shown.
    static let statsMinRounds = 20
    /// What the server accepts as a bucket (checked again there).
    static let bucketPattern = "^[A-Z0-9]{1,8}-\\d{3}:[fs]:l[0-4]:c[0-3]:b[0-2]$"

    /// "OP01-001:f:l2:c1:b0": Leader, going (f)irst or (s)econd, Characters and Stages costing 2 or
    /// less (l, up to 4), counter band (c: 0–1000, 2000–3000, 4000–5000, 6000+) and cards costing 5
    /// or more (b, up to 2). Nil for a Leader ID the server wouldn't take.
    static func handBucket(_ rules: Rules, _ hand: [String], goingFirst: Bool) -> String? {
        let cards = hand.map { rules.card($0) }
        let low = cards.filter { ($0.category == "Character" || $0.category == "Stage") && ($0.cost ?? 0) <= 2 }.count
        let counter = cards.reduce(0) { $0 + ($1.counter ?? 0) }
        let big = cards.filter { ($0.cost ?? 0) >= 5 }.count
        let bucket = "\(rules.leader.id):\(goingFirst ? "f" : "s"):l\(min(low, 4)):c\(min(counter, 6000) / 2000):b\(min(big, 2))"
        return Re(bucketPattern).test(bucket) ? bucket : nil
    }

    private static let counterBands = ["0–1000 counter", "2000–3000 counter", "4000–5000 counter", "6000+ counter"]

    /// "Going first, 2 Characters/Stages costing 2 or less, 2000–3000 counter, no cards costing 5+".
    static func describeBucket(_ bucket: String) -> String {
        guard let m = Re(":([fs]):l(\\d):c(\\d):b(\\d)$").first(bucket),
              let side = m[1], let low = m[2].flatMap({ Int($0) }), let band = m[3].flatMap({ Int($0) }),
              let big = m[4].flatMap({ Int($0) }), band < counterBands.count else { return "" }
        return [
            side == "f" ? "Going first" : "Going second",
            "\(low == 4 ? "4+" : String(low)) \(low == 1 ? "Character/Stage" : "Characters/Stages") costing 2 or less",
            counterBands[band],
            big == 0 ? "no cards costing 5+" : big == 1 ? "1 card costing 5+" : "2+ cards costing 5+",
        ].joined(separator: ", ")
    }

    /// Running totals for one bucket, as the server returns them.
    struct Stats: Equatable {
        var kept: Int
        var mulliganed: Int
        /// Sums of the round grades (0–100) of each choice.
        var keptTotal: Int
        var mulliganedTotal: Int
    }

    /// Reads the server's answer, or nil if it isn't one.
    static func parseStats(_ data: Data?) -> Stats? {
        guard let data, let raw = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        func n(_ v: Any?) -> Int? {
            guard let num = v as? NSNumber, CFGetTypeID(num) != CFBooleanGetTypeID() else { return nil }
            let d = num.doubleValue
            return d.isFinite && d >= 0 && d == d.rounded() ? Int(d) : nil
        }
        guard let kept = n(raw["kept"]), let mulliganed = n(raw["mulliganed"]),
              let keptTotal = n(raw["keptTotal"]), let mulliganedTotal = n(raw["mulliganedTotal"]) else { return nil }
        return Stats(kept: kept, mulliganed: mulliganed, keptTotal: keptTotal, mulliganedTotal: mulliganedTotal)
    }

    /// The lines shown on the results screen: how others decided, and how each choice went for them.
    static func statsSummary(_ stats: Stats, kept: Bool) -> [String] {
        let rounds = stats.kept + stats.mulliganed
        if rounds < statsMinRounds { return ["Not enough players yet: \(rounds) of \(statsMinRounds) rounds with hands like this."] }
        let keptShare = jsRound(100 * Double(stats.kept) / Double(rounds))
        var lines = ["\(keptShare)% of players kept hands like this and \(100 - keptShare)% mulliganed (\(rounds) rounds)."]
        let mostKept = stats.kept > stats.mulliganed
        if stats.kept == stats.mulliganed {
            lines.append("Players are split on hands like this.")
        } else if mostKept == kept {
            lines.append("You \(kept ? "kept" : "mulliganed"), like most players.")
        } else {
            lines.append("You \(kept ? "kept" : "mulliganed"); most players \(kept ? "mulliganed" : "kept").")
        }
        var grades: [String] = []
        if stats.kept > 0 {
            let a = jsRound(Double(stats.keptTotal) / Double(stats.kept))
            grades.append("players who kept averaged \(letterGrade(a)) (\(a))")
        }
        if stats.mulliganed > 0 {
            let a = jsRound(Double(stats.mulliganedTotal) / Double(stats.mulliganed))
            grades.append("players who mulliganed averaged \(letterGrade(a)) (\(a))")
        }
        let text = grades.joined(separator: " and ")
        lines.append(String(text.prefix(1)).uppercased() + String(text.dropFirst()) + ".")
        return lines
    }

    /// JavaScript's Math.round for non-negative numbers (halves round up).
    private static func jsRound(_ x: Double) -> Int { Int((x + 0.5).rounded(.down)) }
}

/// NSRegularExpression with the JavaScript-like helpers practice needs, so the
/// patterns read the same as in practice.ts.
fileprivate struct Re {
    struct Match {
        var range: NSRange
        /// Group 0 is the whole match; nil for groups that didn't take part.
        var groups: [String?]
    }

    private let regex: NSRegularExpression

    init(_ pattern: String, ci: Bool = false) {
        // The patterns are constants: a typo is a programming error.
        regex = try! NSRegularExpression(pattern: pattern, options: ci ? [.caseInsensitive] : [])
    }

    func matches(_ s: String) -> [Match] {
        let ns = s as NSString
        return regex.matches(in: s, range: NSRange(location: 0, length: ns.length)).map { m in
            Match(range: m.range, groups: (0 ..< m.numberOfRanges).map { i in
                let r = m.range(at: i)
                return r.location == NSNotFound ? nil : ns.substring(with: r)
            })
        }
    }

    func first(_ s: String) -> [String?]? { matches(s).first?.groups }

    func test(_ s: String) -> Bool { first(s) != nil }

    func replace(_ s: String, with template: String) -> String {
        regex.stringByReplacingMatches(in: s, range: NSRange(location: 0, length: (s as NSString).length), withTemplate: template)
    }

    /// Like JavaScript's `split(regex)` (without capture groups).
    func split(_ s: String) -> [String] {
        let ns = s as NSString
        var out: [String] = []
        var pos = 0
        for m in matches(s) {
            out.append(ns.substring(with: NSRange(location: pos, length: m.range.location - pos)))
            pos = m.range.location + m.range.length
        }
        out.append(ns.substring(from: pos))
        return out
    }
}
