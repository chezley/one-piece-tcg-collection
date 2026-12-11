package com.chezley.onepiecetcg.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Practice: deal an opening hand from one of your decks, keep or mulligan it,
// play turns 1–3 yourself (no opponent), and get a grade.
// Port of web/src/lib/practice.ts and OnePieceTCG/OnePieceTCG/Practice/Practice.swift —
// keep the three in step. Tests: PracticeTest.kt ↔ web/src/lib/practice.test.ts ↔
// OnePieceTCGTests/PracticeTests.swift (same cases, same numbers for the same seed).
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
object Practice {
    const val DON_DECK_SIZE = 10
    const val MAX_CHARACTERS = 5
    /** Hands sampled for the deck's average hand. */
    const val AVERAGE_SAMPLES = 1000
    /** Score gap under which keep and mulligan are both fine. */
    const val CLOSE_CALL = 0.5
    const val RECENT_RESULTS = 10

    /** What practice reads from a card. */
    data class PracticeCard(
        val id: String,
        val name: String,
        val category: String,
        val cost: Int? = null,
        val power: Int? = null,
        val counter: Int? = null,
        val colors: List<String> = emptyList(),
        val attribute: String? = null,
        val traits: List<String> = emptyList(),
        val effect: String? = null,
        val life: Int? = null,
    )

    // Effects that set DON!! as active

    enum class Timing { ON_PLAY, MAIN, ACTIVATE_MAIN, PLAY_VANILLA }

    enum class CountKind { LIFE, HAND, CHARACTERS, DON_FIELD }

    sealed interface Condition {
        /** "your Leader has the {A} or {B} type" / "… type or the <Strike> attribute" */
        data class Leader(val traits: List<String>, val attributes: List<String>) : Condition
        data class LeaderTypeIncludes(val text: String) : Condition
        data class LeaderName(val name: String) : Condition
        data object LeaderMulticolored : Condition
        data class Count(val what: CountKind, val n: Int, val atMost: Boolean) : Condition
        data class NoOtherNamed(val name: String) : Condition
        data class CharacterPower(val n: Int) : Condition
        data class OnlyCharactersWithTrait(val trait: String) : Condition
        data object SecondTurnOrLater : Condition
    }

    enum class EffectKind { RESTAND, RAMP_ACTIVE, RAMP_RESTED }

    data class Effect(val kind: EffectKind, val amount: Int, val conditions: List<Condition> = emptyList())

    sealed interface Restriction {
        data object NoCharacterDonEffects : Restriction
        data class CharacterCostBelow(val cost: Int) : Restriction
        data object NoCharacters : Restriction
        data object NoCards : Restriction
    }

    data class Cost(
        /** Cards to trash from hand. */
        val trash: Int = 0,
        val trashTrait: String? = null,
        val trashEvent: Boolean = false,
        val restSelf: Boolean = false,
        val restDon: Int = 0,
    )

    data class Ability(
        val timing: Timing,
        val oncePerTurn: Boolean = false,
        val cost: Cost? = null,
        val effects: List<Effect>,
        val restrictions: List<Restriction> = emptyList(),
    )

    private fun re(pattern: String, ci: Boolean = false) = if (ci) Regex(pattern, RegexOption.IGNORE_CASE) else Regex(pattern)

    private val HEADER_TAG = re(
        "^(On Play|Main|Activate: ?Main|When Attacking|End of Your Turn|End of Your Opponent's Turn|On KO|Your Turn|Opponent's Turn|On Your Opponent's Attack|Counter|On Block|Trigger|Once Per Turn|DON!! x\\d+|Blocker|Rush|Banish|Double Attack|Unblockable)$"
    )
    private val MODIFIER_TAG = re("^(Once Per Turn|Blocker|Rush|Banish|Double Attack|Unblockable)$")
    private val DON_X_TAG = re("^DON!! x\\d+$")
    private val ACTIVATE_MAIN_TAG = re("^Activate: ?Main$")

    /** Like JavaScript's `split(regex)` (without capture groups). */
    private fun Regex.splitJs(s: String): List<String> {
        val out = mutableListOf<String>()
        var pos = 0
        for (m in findAll(s)) {
            out += s.substring(pos, m.range.first)
            pos = m.range.last + 1
        }
        out += s.substring(pos)
        return out
    }

    /** Group [i] of the first match at the start of the string (`^…` patterns), or null. */
    private fun Regex.first(s: String): MatchResult? = find(s)

    /** Card text with reminder text and "K.O." (its dots split sentences) normalised. */
    private fun normalise(effect: String): String =
        effect.replace(re("\\s*\\([^)]*\\)"), "")
            .replace(re("K\\.O\\."), "KO")
            .replace(re("\\s+"), " ")
            .trim()

    data class RawAbility(val tags: List<String>, val body: String)

    /** Splits card text into abilities: a run of header tags ([On Play], [Once Per Turn]…) and the text after it. */
    fun splitAbilities(effect: String): List<RawAbility> {
        val text = normalise(effect)
        val out = mutableListOf<RawAbility>()
        var tags = mutableListOf<String>()
        var body = StringBuilder()
        var pos = 0
        var inHeader = false
        for (m in re("\\[([^\\]]+)\\]").findAll(text)) {
            val between = text.substring(pos, m.range.first)
            val tag = m.groupValues[1]
            if (HEADER_TAG.containsMatchIn(tag)) {
                if (inHeader && re("^[\\s/]*$").containsMatchIn(between)) {
                    tags += tag
                } else {
                    body.append(between)
                    out += RawAbility(tags, body.toString())
                    tags = mutableListOf(tag)
                    body = StringBuilder()
                }
                inHeader = true
            } else {
                body.append(between).append(m.value)
                inHeader = false
            }
            pos = m.range.last + 1
        }
        body.append(text.substring(pos))
        out += RawAbility(tags, body.toString())
        return out.map { RawAbility(it.tags.toList(), it.body.trim()) }.filter { it.tags.isNotEmpty() || it.body.isNotEmpty() }
    }

    /** An Event that can be used in your Main Phase (not a Counter-only Event). */
    fun isMainEvent(category: String, effect: String?): Boolean =
        category == "Event" && splitAbilities(effect ?: "").any { "Main" in it.tags }

    /** "Under the rules of this game, your DON!! deck consists of 6 cards." */
    fun donDeckSize(leaderEffect: String?): Int =
        re("your DON!! deck consists of (\\d+) cards", ci = true).find(leaderEffect ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: DON_DECK_SIZE

    private fun parseCost(text: String): Cost? {
        var rest = text.trim()
        if (re("^[\\u2780-\\u2789]$").containsMatchIn(rest)) return Cost(restDon = rest[0].code - 0x2780 + 1)
        var restSelf = false
        re("^(.*) and rest this (?:Character|Stage)$", ci = true).first(rest)?.let {
            restSelf = true
            rest = it.groupValues[1]
        }
        if (re("^You (?:may|can) rest this (?:Character|Stage|Leader)$", ci = true).containsMatchIn(rest)) return Cost(restSelf = true)
        re("^You (?:may|can) rest (\\d+) of your DON!! cards?$", ci = true).first(rest)?.let {
            return Cost(restSelf = restSelf, restDon = it.groupValues[1].toInt())
        }
        re("^You (?:may|can) trash (\\d+) cards? from your hand$", ci = true).first(rest)?.let {
            return Cost(trash = it.groupValues[1].toInt(), restSelf = restSelf)
        }
        re("^You (?:may|can) trash (\\d+) Events? from your hand$", ci = true).first(rest)?.let {
            return Cost(trash = it.groupValues[1].toInt(), trashEvent = true, restSelf = restSelf)
        }
        re("^You (?:may|can) trash (\\d+) \\{([^}]+)\\} type cards? from your hand$", ci = true).first(rest)?.let {
            return Cost(trash = it.groupValues[1].toInt(), trashTrait = it.groupValues[2], restSelf = restSelf)
        }
        return null
    }

    /** One condition ("your Leader has the {Minks} type"), or null when it isn't supported or is about the opponent. */
    private fun parseCondition(text: String): Condition? {
        val t = text.trim()
        re("^your Leader has the (.+)$", ci = true).first(t)?.let { m ->
            val what = m.groupValues[1]
            val traits = re("\\{([^}]+)\\}").findAll(what).map { it.groupValues[1] }.toList()
            val attributes = re("<([^>]+)>").findAll(what).map { it.groupValues[1] }.toList()
            val leftover = what.replace(re("\\{[^}]+\\}|<[^>]+>"), " ")
            if (traits.size + attributes.size == 0 || !re("^(\\s|or|the|type|attribute)*$", ci = true).containsMatchIn(leftover)) return null
            return Condition.Leader(traits, attributes)
        }
        re("^your Leader's type includes \"(.+)\"$", ci = true).first(t)?.let { return Condition.LeaderTypeIncludes(it.groupValues[1]) }
        re("^your Leader is \\[(.+)\\]$", ci = true).first(t)?.let { return Condition.LeaderName(it.groupValues[1]) }
        if (re("^your Leader is multicolored$", ci = true).containsMatchIn(t)) return Condition.LeaderMulticolored
        re("^you have (\\d+) or (less|more) (Life cards|cards in your hand|Characters|DON!! cards on your field)$", ci = true).first(t)?.let { m ->
            val what = when (m.groupValues[3].lowercase()) {
                "life cards" -> CountKind.LIFE
                "cards in your hand" -> CountKind.HAND
                "characters" -> CountKind.CHARACTERS
                else -> CountKind.DON_FIELD
            }
            return Condition.Count(what, m.groupValues[1].toInt(), m.groupValues[2].lowercase() == "less")
        }
        re("^you have no other \\[(.+)\\] Characters$", ci = true).first(t)?.let { return Condition.NoOtherNamed(it.groupValues[1]) }
        re("^you have a Character with (\\d+) power or more$", ci = true).first(t)?.let { return Condition.CharacterPower(it.groupValues[1].toInt()) }
        re("^the only Characters on your field are \\{([^}]+)\\} type Characters$", ci = true).first(t)?.let {
            return Condition.OnlyCharactersWithTrait(it.groupValues[1])
        }
        if (re("^it is your second turn or later$", ci = true).containsMatchIn(t)) return Condition.SecondTurnOrLater
        return null
    }

    /** All conditions joined by "and", or null if any is unsupported (the effect is then not offered). */
    private fun parseConditions(text: String): List<Condition>? {
        if (re("opponent", ci = true).containsMatchIn(text)) return null
        return re("\\s+and\\s+").splitJs(text).map { parseCondition(it) ?: return null }
    }

    private val DON_ACTION = re(
        "(set (?:up to )?(\\d+|all) of your DON!! cards? as active)|(add (?:up to )?(\\d+) DON!! cards? (?:from your DON!! deck and set (?:it|them) as active|as active from your DON!! deck))|(add (?:up to )?(\\d+) additional DON!! cards? and rest (?:it|them))",
        ci = true,
    )

    private fun parseEffects(text: String): Pair<List<Effect>, List<Restriction>> {
        val effects = mutableListOf<Effect>()
        val restrictions = mutableListOf<Restriction>()
        for (sentence in re("\\.(?:\\s+|$)").splitJs(text)) {
            var t = sentence.trim().replace(re("^Then,\\s*", ci = true), "")
            if (t.isEmpty()) continue
            if (re("you cannot set DON!! cards as active using Character effects during this turn", ci = true).containsMatchIn(t)) {
                restrictions += Restriction.NoCharacterDonEffects
                continue
            }
            val below = re("you cannot play Character cards with a base cost of (\\d+) or more during this turn", ci = true).find(t)
            if (below != null) {
                restrictions += Restriction.CharacterCostBelow(below.groupValues[1].toInt())
                continue
            }
            if (re("you cannot play Character cards during this turn", ci = true).containsMatchIn(t)) {
                restrictions += Restriction.NoCharacters
                continue
            }
            if (re("you cannot play cards from your hand during this turn", ci = true).containsMatchIn(t)) {
                restrictions += Restriction.NoCards
                continue
            }
            var conditions = emptyList<Condition>()
            val cond = re("^If (.+?), (.*)$", ci = true).first(t)
            if (cond != null) {
                conditions = parseConditions(cond.groupValues[1]) ?: continue
                t = cond.groupValues[2]
            }
            for (a in DON_ACTION.findAll(t)) {
                val after = t.substring(a.range.last + 1)
                if (re("^ at the end of this turn", ci = true).containsMatchIn(after)) continue
                effects += when {
                    a.groups[1] != null -> Effect(
                        EffectKind.RESTAND,
                        if (a.groupValues[2].lowercase() == "all") DON_DECK_SIZE else a.groupValues[2].toInt(),
                        conditions,
                    )
                    a.groups[3] != null -> Effect(EffectKind.RAMP_ACTIVE, a.groupValues[4].toInt(), conditions)
                    else -> Effect(EffectKind.RAMP_RESTED, a.groupValues[6].toInt(), conditions)
                }
            }
        }
        return effects to restrictions
    }

    /**
     * The effects of a card that set DON!! as active and happen during your own
     * Main Phase: [On Play] (Characters, Stages), [Main] (Events), [Activate:
     * Main], and a Leader's "When you play a Character with no base effect".
     */
    fun donAbilities(category: String, effect: String?): List<Ability> {
        val out = mutableListOf<Ability>()
        for ((tags, rawBody) in splitAbilities(effect ?: "")) {
            if (tags.any { DON_X_TAG.containsMatchIn(it) }) continue
            var body = rawBody
            var timing: Timing? = null
            if (tags.any { ACTIVATE_MAIN_TAG.containsMatchIn(it) }) {
                timing = Timing.ACTIVATE_MAIN
            } else if ("On Play" in tags && category != "Event") {
                timing = Timing.ON_PLAY
            } else if ("Main" in tags && category == "Event") {
                timing = Timing.MAIN
            } else if (category == "Leader" && tags.all { MODIFIER_TAG.containsMatchIn(it) }) {
                val m = re("^When you play a Character with no base effect from your hand, (.*)$", ci = true).first(body)
                if (m != null) {
                    timing = Timing.PLAY_VANILLA
                    body = m.groupValues[1].replace(re("^if "), "If ")
                }
            }
            if (timing == null) continue
            var cost: Cost? = null
            val colon = body.indexOf(':')
            if (colon >= 0) {
                cost = parseCost(body.substring(0, colon)) ?: continue
                body = body.substring(colon + 1).trim()
            }
            val (effects, restrictions) = parseEffects(body)
            if (effects.none { it.kind != EffectKind.RAMP_RESTED }) continue
            out += Ability(timing, "Once Per Turn" in tags, cost, effects, restrictions)
        }
        return out
    }

    /** Shown as a badge: the card has a DON!! effect the practice game plays. */
    fun hasSimulatedDonEffect(category: String, effect: String?): Boolean = donAbilities(category, effect).isNotEmpty()

    // Rules for one deck

    class Rules(val leader: PracticeCard, deck: List<Pair<PracticeCard, Int>>) {
        val cards: Map<String, PracticeCard> = deck.associate { it.first.id to it.first }
        val abilities: Map<String, List<Ability>> = deck.associate { it.first.id to donAbilities(it.first.category, it.first.effect) }
        val leaderAbilities: List<Ability> = donAbilities(leader.category, leader.effect)
        val donDeck: Int = donDeckSize(leader.effect)
        val life: Int = leader.life ?: 5
        /** Card ID -> copies in the main deck. */
        val counts: Map<String, Int> = deck.associate { it.first.id to it.second }

        fun card(id: String): PracticeCard = cards[id] ?: PracticeCard(id, id, "")
    }

    /** Enough cards for an opening hand, the Life cards and three draws. */
    fun canPractice(leaderLife: Int?, hasLeader: Boolean, deckSize: Int): Boolean =
        hasLeader && deckSize >= HandOdds.OPENING_HAND_SIZE + (leaderLife ?: 5) + HandOdds.LAST_TURN

    // The game

    data class Slot(val id: String, val rested: Boolean = false)

    sealed interface Source {
        data object Leader : Source
        data object Stage : Source
        data class Character(val id: String) : Source
    }

    sealed interface Action {
        /** [pay]: pay the optional cost of the card's effect ([trash]: card IDs to trash from hand). */
        data class Play(val card: String, val pay: Boolean = true, val trash: List<String> = emptyList()) : Action
        data class Activate(val source: Source, val ability: Int, val trash: List<String> = emptyList()) : Action
        data object EndTurn : Action
    }

    enum class Phase { DECIDE, PLAY, DONE }

    data class LogEntry(val turn: Int, val action: Action)

    data class State(
        val seed: UInt,
        val goingFirst: Boolean,
        val phase: Phase = Phase.DECIDE,
        val mulliganed: Boolean = false,
        /** The deck as first shuffled, and as reshuffled by the mulligan (top first). */
        val original: List<String>,
        val reshuffled: List<String>,
        /** Index in the deck in use of the next card to draw. */
        val next: Int,
        val hand: List<String>,
        /** 0 before the first turn, then 1–3. */
        val turn: Int = 0,
        val donActive: Int = 0,
        val donRested: Int = 0,
        val donDeck: Int,
        val characters: List<Slot> = emptyList(),
        val stage: Slot? = null,
        val trash: List<String> = emptyList(),
        /** Once-per-turn keys used this turn. */
        val used: List<String> = emptyList(),
        val restrictions: List<Restriction> = emptyList(),
        /** Cost of the Characters and Stages played. */
        val boardCost: Int = 0,
        /** Everything done this round, with the turn it was done in. */
        val log: List<LogEntry> = emptyList(),
    ) {
        val deckInUse: List<String> get() = if (mulliganed) reshuffled else original
        /** DON!! cards on the field (active and rested). */
        val donOnField: Int get() = donActive + donRested
    }

    /** Going first or second, picked by the seed. */
    fun goingFirst(seed: UInt): Boolean = seed and 1u == 0u

    /** A new round: the opening hand, waiting for Keep or Mulligan. */
    fun newRound(rules: Rules, seed: UInt): State {
        val random = HandOdds.SeededRandom(seed)
        val original = HandOdds.shuffled(HandOdds.expandDeck(rules.counts), random)
        val reshuffled = HandOdds.shuffled(original, random)
        return State(
            seed = seed,
            goingFirst = goingFirst(seed),
            original = original,
            reshuffled = reshuffled,
            next = HandOdds.OPENING_HAND_SIZE + rules.life,
            hand = original.take(HandOdds.OPENING_HAND_SIZE),
            donDeck = rules.donDeck,
        )
    }

    /** Keep the hand, or mulligan it (the new hand must be kept), then start turn 1. */
    @Suppress("UNUSED_PARAMETER")
    fun decide(rules: Rules, s: State, keep: Boolean): State {
        if (s.phase != Phase.DECIDE) return s
        return startTurn(
            s.copy(phase = Phase.PLAY, mulliganed = !keep, hand = (if (keep) s.original else s.reshuffled).take(HandOdds.OPENING_HAND_SIZE))
        )
    }

    private fun sortSlots(slots: List<Slot>): List<Slot> =
        slots.sortedWith { a, b -> if (a.id != b.id) a.id.compareTo(b.id) else a.rested.compareTo(b.rested) }

    private fun startTurn(prev: State): State {
        val turn = prev.turn + 1
        var s = prev.copy(
            turn = turn,
            donActive = prev.donActive + prev.donRested,
            donRested = 0,
            characters = prev.characters.map { it.copy(rested = false) },
            stage = prev.stage?.copy(rested = false),
            used = emptyList(),
            restrictions = emptyList(),
        )
        val order = s.deckInUse
        if (!(s.goingFirst && turn == 1) && s.next < order.size) {
            s = s.copy(hand = s.hand + order[s.next], next = s.next + 1)
        }
        val add = min(if (s.goingFirst && turn == 1) 1 else 2, s.donDeck)
        return s.copy(donActive = s.donActive + add, donDeck = s.donDeck - add)
    }

    /** Why a card in hand can't be played right now, or null if it can. */
    fun cannotPlay(rules: Rules, s: State, id: String): String? {
        if (s.phase != Phase.PLAY) return "Not your Main Phase"
        val c = rules.card(id)
        val cost = c.cost ?: 0
        if (Restriction.NoCards in s.restrictions) return "You can't play cards this turn"
        when (c.category) {
            "Character" -> {
                if (Restriction.NoCharacters in s.restrictions) return "You can't play Characters this turn"
                for (r in s.restrictions) {
                    if (r is Restriction.CharacterCostBelow && cost >= r.cost) return "You can't play Characters costing ${r.cost} or more this turn"
                }
                if (s.characters.size >= MAX_CHARACTERS) return "Your Character area is full"
            }
            "Event" -> if (!isMainEvent(c.category, c.effect)) return "Counter Event"
            "Stage" -> {}
            else -> return "Not playable"
        }
        if (cost > s.donActive) return "Not enough DON!!"
        return null
    }

    private fun matchesTrash(c: PracticeCard, cost: Cost): Boolean = when {
        cost.trashEvent -> c.category == "Event"
        cost.trashTrait != null -> cost.trashTrait in c.traits
        else -> true
    }

    private data class EffectSource(val category: String, val name: String, val slot: Source)

    private fun conditionMet(rules: Rules, s: State, c: Condition, source: EffectSource): Boolean {
        val leader = rules.leader
        return when (c) {
            is Condition.Leader -> {
                val leaderAttributes = (leader.attribute ?: "").split("/")
                c.traits.any { it in leader.traits } || c.attributes.any { it in leaderAttributes }
            }
            is Condition.LeaderTypeIncludes -> leader.traits.any { it.contains(c.text) }
            is Condition.LeaderName -> leader.name == c.name
            Condition.LeaderMulticolored -> leader.colors.size > 1
            is Condition.Count -> {
                val n = when (c.what) {
                    CountKind.LIFE -> rules.life
                    CountKind.HAND -> s.hand.size
                    CountKind.CHARACTERS -> s.characters.size
                    CountKind.DON_FIELD -> s.donOnField
                }
                if (c.atMost) n <= c.n else n >= c.n
            }
            is Condition.NoOtherNamed -> {
                val named = s.characters.count { rules.card(it.id).name == c.name }
                named <= (if (source.category == "Character" && source.name == c.name) 1 else 0)
            }
            is Condition.CharacterPower -> s.characters.any { (rules.card(it.id).power ?: 0) >= c.n }
            is Condition.OnlyCharactersWithTrait -> s.characters.isNotEmpty() && s.characters.all { c.trait in rules.card(it.id).traits }
            Condition.SecondTurnOrLater -> s.turn >= 2
        }
    }

    private fun slotActive(s: State, slot: Source): Boolean = when (slot) {
        Source.Leader -> true
        Source.Stage -> s.stage?.rested == false
        is Source.Character -> s.characters.any { it.id == slot.id && !it.rested }
    }

    /** Can the ability's cost be paid with these cards trashed? */
    private fun canPay(rules: Rules, s: State, cost: Cost?, source: EffectSource, trash: List<String>): Boolean {
        if (cost == null) return true
        if (cost.restDon > s.donActive) return false
        if (cost.restSelf && !slotActive(s, source.slot)) return false
        if (trash.size != cost.trash) return false
        val hand = s.hand.toMutableList()
        for (id in trash) {
            val i = hand.indexOf(id)
            if (i < 0 || !matchesTrash(rules.card(id), cost)) return false
            hand.removeAt(i)
        }
        return true
    }

    /** Pays the cost and applies the ability. Returns null (nothing changed) if the cost can't be paid. */
    private fun resolve(rules: Rules, start: State, ability: Ability, source: EffectSource, pay: Boolean, trash: List<String>): State? {
        var s = start
        val cost = ability.cost
        if (cost != null) {
            if (!pay || !canPay(rules, s, cost, source, trash)) return null
            val hand = s.hand.toMutableList()
            for (id in trash) hand.removeAt(hand.indexOf(id))
            s = s.copy(hand = hand, trash = s.trash + trash)
            if (cost.restSelf) {
                when (val slot = source.slot) {
                    Source.Stage -> s = s.copy(stage = s.stage?.copy(rested = true))
                    is Source.Character -> {
                        val i = s.characters.indexOfFirst { it.id == slot.id && !it.rested }
                        if (i >= 0) {
                            val chars = s.characters.toMutableList()
                            chars[i] = chars[i].copy(rested = true)
                            s = s.copy(characters = sortSlots(chars))
                        }
                    }
                    Source.Leader -> {}
                }
            }
            s = s.copy(donActive = s.donActive - cost.restDon, donRested = s.donRested + cost.restDon)
        }
        val blocked = source.category == "Character" && Restriction.NoCharacterDonEffects in s.restrictions
        for (e in ability.effects) {
            if (blocked || !e.conditions.all { conditionMet(rules, s, it, source) }) continue
            s = when (e.kind) {
                EffectKind.RESTAND -> {
                    val n = min(e.amount, s.donRested)
                    s.copy(donRested = s.donRested - n, donActive = s.donActive + n)
                }
                EffectKind.RAMP_ACTIVE -> {
                    val n = min(e.amount, s.donDeck)
                    s.copy(donDeck = s.donDeck - n, donActive = s.donActive + n)
                }
                EffectKind.RAMP_RESTED -> {
                    val n = min(e.amount, s.donDeck)
                    s.copy(donDeck = s.donDeck - n, donRested = s.donRested + n)
                }
            }
        }
        return s.copy(restrictions = s.restrictions + ability.restrictions)
    }

    private fun activationKey(source: Source, ability: Int): String = when (source) {
        Source.Leader -> "L:$ability"
        Source.Stage -> "S:$ability"
        is Source.Character -> "C:${source.id}:$ability"
    }

    private data class Found(val source: EffectSource, val abilities: List<Ability>, val copies: Int)

    private fun activationSource(rules: Rules, s: State, source: Source): Found? = when (source) {
        Source.Leader -> Found(EffectSource("Leader", rules.leader.name, Source.Leader), rules.leaderAbilities, 1)
        Source.Stage -> s.stage?.let { stage ->
            val c = rules.card(stage.id)
            Found(EffectSource("Stage", c.name, Source.Stage), rules.abilities[c.id] ?: emptyList(), 1)
        }
        is Source.Character -> {
            val copies = s.characters.count { it.id == source.id }
            if (copies == 0) null else {
                val c = rules.card(source.id)
                Found(EffectSource("Character", c.name, source), rules.abilities[source.id] ?: emptyList(), copies)
            }
        }
    }

    /** Whether an [Activate: Main] ability can be used now (once per turn per copy, cost payable with some cards). */
    fun canActivate(rules: Rules, s: State, source: Source, ability: Int): Boolean {
        if (s.phase != Phase.PLAY) return false
        val found = activationSource(rules, s, source) ?: return false
        val ab = found.abilities.getOrNull(ability) ?: return false
        if (ab.timing != Timing.ACTIVATE_MAIN) return false
        if (s.used.count { it == activationKey(source, ability) } >= found.copies) return false
        return trashChoices(rules, s.hand, ab.cost).any { canPay(rules, s, ab.cost, found.source, it) }
    }

    /** Applies an action. Returns the state unchanged if it isn't allowed. */
    fun apply(rules: Rules, prev: State, action: Action): State {
        if (prev.phase != Phase.PLAY) return prev
        var s: State
        when (action) {
            Action.EndTurn -> {
                val log = prev.log + LogEntry(prev.turn, action)
                return if (prev.turn >= HandOdds.LAST_TURN) prev.copy(phase = Phase.DONE, log = log) else startTurn(prev.copy(log = log))
            }
            is Action.Play -> {
                if (cannotPlay(rules, prev, action.card) != null) return prev
                val c = rules.card(action.card)
                val cost = c.cost ?: 0
                val hand = prev.hand.toMutableList().apply { removeAt(indexOf(action.card)) }
                s = prev.copy(hand = hand, donActive = prev.donActive - cost, donRested = prev.donRested + cost)
                val source: EffectSource
                when (c.category) {
                    "Character" -> {
                        s = s.copy(characters = sortSlots(s.characters + Slot(c.id)), boardCost = s.boardCost + cost)
                        source = EffectSource("Character", c.name, Source.Character(c.id))
                    }
                    "Stage" -> {
                        s = s.copy(trash = s.trash + listOfNotNull(s.stage?.id), stage = Slot(c.id), boardCost = s.boardCost + cost)
                        source = EffectSource("Stage", c.name, Source.Stage)
                    }
                    else -> {
                        s = s.copy(trash = s.trash + c.id)
                        source = EffectSource("Event", c.name, Source.Leader)
                    }
                }
                val timing = if (c.category == "Event") Timing.MAIN else Timing.ON_PLAY
                for (ab in rules.abilities[c.id] ?: emptyList()) {
                    if (ab.timing == timing) s = resolve(rules, s, ab, source, action.pay, action.trash) ?: s
                }
                if (c.category == "Character" && (c.effect ?: "").isBlank()) {
                    rules.leaderAbilities.forEachIndexed { i, ab ->
                        if (ab.timing != Timing.PLAY_VANILLA) return@forEachIndexed
                        val key = "L:$i"
                        if (ab.oncePerTurn && key in s.used) return@forEachIndexed
                        val leaderSource = EffectSource("Leader", rules.leader.name, Source.Leader)
                        val after = resolve(rules, s, ab, leaderSource, true, emptyList())
                        if (after != null && (after.donActive != s.donActive || after.donRested != s.donRested || after.donDeck != s.donDeck)) {
                            s = after.copy(used = after.used + key)
                        } else if (after != null) {
                            s = after
                        }
                    }
                }
            }
            is Action.Activate -> {
                if (!canActivate(rules, prev, action.source, action.ability)) return prev
                val found = activationSource(rules, prev, action.source) ?: return prev
                val after = resolve(rules, prev, found.abilities[action.ability], found.source, true, action.trash) ?: return prev
                s = after.copy(used = after.used + activationKey(action.source, action.ability))
            }
        }
        return s.copy(log = s.log + LogEntry(s.turn, action))
    }

    /** Distinct ways to pick the cards a cost trashes (card IDs, sorted). */
    fun trashChoices(rules: Rules, hand: List<String>, cost: Cost?): List<List<String>> {
        if (cost == null || cost.trash == 0) return listOf(emptyList())
        val pool = hand.filter { matchesTrash(rules.card(it), cost) }.sorted()
        val out = mutableListOf<List<String>>()
        val seen = mutableSetOf<String>()
        fun pick(start: Int, chosen: List<String>) {
            if (chosen.size == cost.trash) {
                if (seen.add(chosen.joinToString("|"))) out += chosen
                return
            }
            for (i in start until pool.size) pick(i + 1, chosen + pool[i])
        }
        pick(0, emptyList())
        return out
    }

    /** The first ability with an optional cost that playing this card triggers. */
    fun playCost(rules: Rules, id: String): Cost? {
        val timing = if (rules.card(id).category == "Event") Timing.MAIN else Timing.ON_PLAY
        return (rules.abilities[id] ?: emptyList()).firstOrNull { it.timing == timing && it.cost != null }?.cost
    }

    /** Every allowed action, in a fixed order (plays by card ID, then effects, then End turn). */
    fun legalActions(rules: Rules, s: State): List<Action> {
        if (s.phase != Phase.PLAY) return emptyList()
        val out = mutableListOf<Action>()
        for (id in s.hand.toSortedSet()) {
            if (cannotPlay(rules, s, id) != null) continue
            val cost = playCost(rules, id)
            if (cost == null) {
                out += Action.Play(id)
                continue
            }
            val rest = s.hand.toMutableList().apply { removeAt(indexOf(id)) }
            for (trash in trashChoices(rules, rest, cost)) out += Action.Play(id, true, trash)
            out += Action.Play(id, false)
        }
        val sources = listOf<Source>(Source.Leader) + (if (s.stage != null) listOf(Source.Stage) else emptyList()) +
            s.characters.map { it.id }.toSortedSet().map { Source.Character(it) }
        for (source in sources) {
            val found = activationSource(rules, s, source) ?: continue
            found.abilities.forEachIndexed { i, ab ->
                if (ab.timing != Timing.ACTIVATE_MAIN || !canActivate(rules, s, source, i)) return@forEachIndexed
                for (trash in trashChoices(rules, s.hand, ab.cost)) {
                    if (canPay(rules, s, ab.cost, found.source, trash)) out += Action.Activate(source, i, trash)
                }
            }
        }
        out += Action.EndTurn
        return out
    }

    fun counterInHand(rules: Rules, s: State): Int = s.hand.sumOf { rules.card(it).counter ?: 0 }

    private data class StateKey(
        val turn: Int, val phase: Phase, val hand: List<String>, val characters: List<Slot>, val stage: Slot?,
        val donActive: Int, val donRested: Int, val donDeck: Int, val used: List<String>, val restrictions: List<Restriction>, val next: Int,
    )

    private fun key(s: State) = StateKey(
        s.turn, s.phase, s.hand.sorted(), s.characters, s.stage, s.donActive, s.donRested, s.donDeck, s.used.sorted(), s.restrictions, s.next,
    )

    data class BestLine(
        /** Cost of the Characters and Stages played. */
        val boardCost: Int,
        val counter: Int,
        val actions: List<LogEntry>,
    )

    /**
     * The best way to play turns 1–3 from this state: the most cost put on the
     * board, then the most counter value left in hand. Exhaustive, memoised.
     */
    fun bestLine(rules: Rules, start: State): BestLine {
        val memo = HashMap<StateKey, Pair<Int, Action?>>()
        fun search(s: State): Int {
            if (s.phase == Phase.DONE) return counterInHand(rules, s)
            val k = key(s)
            memo[k]?.let { return it.first }
            var best = -1
            var bestAction: Action? = null
            for (a in legalActions(rules, s)) {
                val next = apply(rules, s, a)
                if (a is Action.Activate && sameDon(s, next)) continue
                val value = (next.boardCost - s.boardCost) * 100_000 + search(next)
                if (value > best) {
                    best = value
                    bestAction = a
                }
            }
            memo[k] = best to bestAction
            return best
        }
        search(start)
        var s = start
        val actions = mutableListOf<LogEntry>()
        while (s.phase == Phase.PLAY) {
            val a = memo[key(s)]?.second ?: Action.EndTurn
            actions += LogEntry(s.turn, a)
            s = apply(rules, s, a)
        }
        return BestLine(s.boardCost, counterInHand(rules, s), actions)
    }

    private fun sameDon(a: State, b: State): Boolean =
        a.donActive == b.donActive && a.donRested == b.donRested && a.donDeck == b.donDeck && a.restrictions.size == b.restrictions.size

    /** "Play Nami (1), trashing Usopp" / "Use Leader's effect". */
    fun describe(rules: Rules, action: Action): String {
        fun trashed(ids: List<String>) = if (ids.isEmpty()) "" else ", trashing " + ids.joinToString(" and ") { rules.card(it).name }
        return when (action) {
            is Action.Play -> {
                val c = rules.card(action.card)
                val suffix = if (action.pay) trashed(action.trash) else if (playCost(rules, action.card) != null) ", without its effect" else ""
                "Play ${c.name} (${c.cost ?: 0})$suffix"
            }
            is Action.Activate -> {
                val name = when (val src = action.source) {
                    Source.Leader -> rules.leader.name
                    Source.Stage -> "your Stage"
                    is Source.Character -> rules.card(src.id).name
                }
                "Use $name's effect${trashed(action.trash)}"
            }
            Action.EndTurn -> "End turn"
        }
    }

    // Grading the opening hand

    /** DON!! you have on turns 1–3. */
    fun donBudgets(goingFirst: Boolean): List<Int> = if (goingFirst) listOf(1, 3, 5) else listOf(2, 4, 6)

    /**
     * Most cost of Characters and Stages from the hand you could play on turns
     * 1–3 with no draws and no effects: every card goes in one turn or none.
     */
    fun curveCost(rules: Rules, hand: List<String>, goingFirst: Boolean): Int {
        val costs = hand.map { rules.card(it) }.filter { it.category == "Character" || it.category == "Stage" }.map { it.cost ?: 0 }
        var best = 0
        fun assign(i: Int, left: List<Int>, total: Int) {
            if (i == costs.size) {
                best = max(best, total)
                return
            }
            assign(i + 1, left, total)
            for (t in left.indices) {
                if (costs[i] <= left[t]) {
                    val next = left.toMutableList()
                    next[t] -= costs[i]
                    assign(i + 1, next, total + costs[i])
                }
            }
        }
        assign(0, donBudgets(goingFirst), 0)
        return best
    }

    /**
     * How good an opening hand is for this deck: the curve it can play, plus 0.5
     * per 1000 counter (up to 5000), plus 1 with a searcher, minus 1 for every
     * card costing 5 or more after the first.
     */
    fun handScore(rules: Rules, hand: List<String>, goingFirst: Boolean): Double {
        val cards = hand.map { rules.card(it) }
        val counter = cards.sumOf { it.counter ?: 0 }
        val big = cards.count { (it.cost ?: 0) >= 5 }
        return curveCost(rules, hand, goingFirst).toDouble() +
            0.5 * min(counter / 1000.0, 5.0) +
            (if (cards.any { HandOdds.isSearcher(it.effect) }) 1.0 else 0.0) -
            max(0, big - 1).toDouble()
    }

    /** The deck's average opening hand score, from [samples] seeded hands. */
    fun averageHandScore(rules: Rules, seed: UInt, goingFirst: Boolean, samples: Int = AVERAGE_SAMPLES): Double {
        val random = HandOdds.SeededRandom(seed xor 0x9E3779B9u)
        val deck = HandOdds.expandDeck(rules.counts)
        var sum = 0.0
        repeat(samples) { sum += handScore(rules, HandOdds.shuffled(deck, random).take(HandOdds.OPENING_HAND_SIZE), goingFirst) }
        return if (samples > 0) sum / samples else 0.0
    }

    enum class Verdict { RIGHT, CLOSE, WRONG }

    data class RoundGrade(
        /** Score of the first hand dealt, and of the deck's average hand. */
        val handScore: Double,
        val averageScore: Double,
        /** The hand the other choice would have given, and its score. */
        val otherHand: List<String>,
        val otherScore: Double,
        val verdict: Verdict,
        val decisionScore: Int,
        val boardCost: Int,
        val best: BestLine,
        val playScore: Int,
        val total: Int,
        val grade: String,
    )

    fun letterGrade(total: Int): String = when {
        total >= 95 -> "S"
        total >= 85 -> "A"
        total >= 70 -> "B"
        total >= 50 -> "C"
        else -> "F"
    }

    /** JavaScript's Math.round for the non-negative numbers grading uses (halves round up). */
    private fun round(x: Double): Int = Math.floor(x + 0.5).toInt()

    /** Keep/Mulligan: 100 when right or a close call, minus 25 per point the hand was on the wrong side of average. */
    fun decisionScore(handScore: Double, average: Double, kept: Boolean): Pair<Verdict, Int> {
        val gap = handScore - average
        if (abs(gap) < CLOSE_CALL) return Verdict.CLOSE to 100
        if ((gap > 0) == kept) return Verdict.RIGHT to 100
        return Verdict.WRONG to max(0, round(100 - 25 * abs(gap)))
    }

    /** Grades a finished round: 40% the Keep/Mulligan choice, 60% the play. */
    fun gradeRound(rules: Rules, s: State, samples: Int = AVERAGE_SAMPLES): RoundGrade {
        val first = s.original.take(HandOdds.OPENING_HAND_SIZE)
        val other = (if (s.mulliganed) s.original else s.reshuffled).take(HandOdds.OPENING_HAND_SIZE)
        val score = handScore(rules, first, s.goingFirst)
        val average = averageHandScore(rules, s.seed, s.goingFirst, samples)
        val (verdict, decision) = decisionScore(score, average, !s.mulliganed)
        val best = bestLine(rules, decide(rules, newRound(rules, s.seed), !s.mulliganed))
        val playScore = if (best.boardCost == 0) 100 else round(100.0 * min(s.boardCost, best.boardCost) / best.boardCost)
        val total = round(0.4 * decision + 0.6 * playScore)
        return RoundGrade(
            handScore = score, averageScore = average, otherHand = other, otherScore = handScore(rules, other, s.goingFirst),
            verdict = verdict, decisionScore = decision, boardCost = s.boardCost, best = best, playScore = playScore,
            total = total, grade = letterGrade(total),
        )
    }

    // History

    @Serializable
    data class Result(val date: String, val deckName: String, val leaderId: String, val total: Int, val grade: String)

    @Serializable
    data class History(
        val rounds: Int = 0,
        val totalSum: Int = 0,
        /** Rounds in a row graded B or better. */
        val streak: Int = 0,
        val bestStreak: Int = 0,
        /** Newest first, at most [RECENT_RESULTS]. */
        val recent: List<Result> = emptyList(),
    ) {
        /** The average grade, or null before the first round. */
        val averageGrade: String? get() = if (rounds > 0) letterGrade(round(totalSum.toDouble() / rounds)) else null

        fun adding(r: Result): History {
            val streak = if (r.total >= 70) streak + 1 else 0
            return History(rounds + 1, totalSum + r.total, streak, max(bestStreak, streak), (listOf(r) + recent).take(RECENT_RESULTS))
        }

        fun encoded(): String = Json.encodeToString(this)

        companion object {
            const val STORAGE_KEY = "optcg.practice.v1"

            /** Reads saved history, falling back to empty for anything unexpected. */
            fun decode(raw: String?): History {
                val obj = runCatching { Json.parseToJsonElement(raw ?: "").jsonObject }.getOrNull() ?: return History()
                fun num(key: String): Int {
                    val p = obj[key] as? JsonPrimitive ?: return 0
                    if (p.isString || p.booleanOrNull != null) return 0
                    val d = p.doubleOrNull ?: return 0
                    return if (d.isFinite() && d >= 0) d.toInt() else 0
                }
                val recent = (obj["recent"] as? JsonArray ?: JsonArray(emptyList())).mapNotNull { item ->
                    val r = item as? JsonObject ?: return@mapNotNull null
                    fun str(k: String) = (r[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    val total = (r["total"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
                    val date = str("date"); val deckName = str("deckName"); val leaderId = str("leaderId"); val grade = str("grade")
                    if (date == null || deckName == null || leaderId == null || total == null || grade == null) null
                    else Result(date, deckName, leaderId, total.toInt(), grade)
                }
                return History(num("rounds"), num("totalSum"), num("streak"), num("bestStreak"), recent.take(RECENT_RESULTS))
            }
        }
    }

    // How other players decided (ticket #168)
    //
    // Players practice with their own decks, so the same hand practically never repeats: results are
    // grouped by *kind* of hand. A bucket is the Leader, going first or second, and a rough profile of
    // the first hand dealt. The server (web/worker/practice.ts) keeps running totals per bucket only.

    /** Rounds a bucket needs before its percentages are shown. */
    const val STATS_MIN_ROUNDS = 20
    /** What the server accepts as a bucket (checked again there). */
    val BUCKET_PATTERN = Regex("^[A-Z0-9]{1,8}-\\d{3}:[fs]:l[0-4]:c[0-3]:b[0-2]$")

    /**
     * "OP01-001:f:l2:c1:b0": Leader, going (f)irst or (s)econd, Characters and Stages costing 2 or
     * less (l, up to 4), counter band (c: 0–1000, 2000–3000, 4000–5000, 6000+) and cards costing 5 or
     * more (b, up to 2). Null for a Leader ID the server wouldn't take.
     */
    fun handBucket(rules: Rules, hand: List<String>, goingFirst: Boolean): String? {
        val cards = hand.map { rules.card(it) }
        val low = cards.count { (it.category == "Character" || it.category == "Stage") && (it.cost ?: 0) <= 2 }
        val counter = cards.sumOf { it.counter ?: 0 }
        val big = cards.count { (it.cost ?: 0) >= 5 }
        val bucket = "${rules.leader.id}:${if (goingFirst) "f" else "s"}:l${min(low, 4)}:c${min(counter, 6000) / 2000}:b${min(big, 2)}"
        return if (BUCKET_PATTERN.matches(bucket)) bucket else null
    }

    private val COUNTER_BANDS = listOf("0–1000 counter", "2000–3000 counter", "4000–5000 counter", "6000+ counter")

    /** "Going first, 2 Characters/Stages costing 2 or less, 2000–3000 counter, no cards costing 5+". */
    fun describeBucket(bucket: String): String {
        val m = Regex(":([fs]):l(\\d):c(\\d):b(\\d)$").find(bucket) ?: return ""
        val low = m.groupValues[2].toInt()
        val big = m.groupValues[4].toInt()
        return listOf(
            if (m.groupValues[1] == "f") "Going first" else "Going second",
            "${if (low == 4) "4+" else "$low"} ${if (low == 1) "Character/Stage" else "Characters/Stages"} costing 2 or less",
            COUNTER_BANDS.getOrNull(m.groupValues[3].toInt()) ?: return "",
            when (big) { 0 -> "no cards costing 5+"; 1 -> "1 card costing 5+"; else -> "2+ cards costing 5+" },
        ).joinToString(", ")
    }

    /** Running totals for one bucket, as the server returns them. */
    data class Stats(
        val kept: Int,
        val mulliganed: Int,
        /** Sums of the round grades (0–100) of each choice. */
        val keptTotal: Int,
        val mulliganedTotal: Int,
    )

    /** Reads the server's answer, or null if it isn't one. */
    fun parseStats(raw: String?): Stats? {
        val obj = runCatching { Json.parseToJsonElement(raw ?: "").jsonObject }.getOrNull() ?: return null
        fun n(key: String): Int? {
            val p = obj[key] as? JsonPrimitive ?: return null
            if (p.isString || p.booleanOrNull != null) return null
            val d = p.doubleOrNull ?: return null
            return if (d.isFinite() && d >= 0 && d == Math.floor(d)) d.toInt() else null
        }
        return Stats(n("kept") ?: return null, n("mulliganed") ?: return null, n("keptTotal") ?: return null, n("mulliganedTotal") ?: return null)
    }

    /** The lines shown on the results screen: how others decided, and how each choice went for them. */
    fun statsSummary(stats: Stats, kept: Boolean): List<String> {
        val rounds = stats.kept + stats.mulliganed
        if (rounds < STATS_MIN_ROUNDS) return listOf("Not enough players yet: $rounds of $STATS_MIN_ROUNDS rounds with hands like this.")
        val keptShare = round(100.0 * stats.kept / rounds)
        val lines = mutableListOf("$keptShare% of players kept hands like this and ${100 - keptShare}% mulliganed ($rounds rounds).")
        val mostKept = stats.kept > stats.mulliganed
        lines += when {
            stats.kept == stats.mulliganed -> "Players are split on hands like this."
            mostKept == kept -> "You ${if (kept) "kept" else "mulliganed"}, like most players."
            else -> "You ${if (kept) "kept" else "mulliganed"}; most players ${if (kept) "mulliganed" else "kept"}."
        }
        val grades = mutableListOf<String>()
        if (stats.kept > 0) {
            val a = round(stats.keptTotal.toDouble() / stats.kept)
            grades += "players who kept averaged ${letterGrade(a)} ($a)"
        }
        if (stats.mulliganed > 0) {
            val a = round(stats.mulliganedTotal.toDouble() / stats.mulliganed)
            grades += "players who mulliganed averaged ${letterGrade(a)} ($a)"
        }
        lines += grades.joinToString(" and ").replaceFirstChar { it.uppercaseChar() } + "."
        return lines
    }
}
