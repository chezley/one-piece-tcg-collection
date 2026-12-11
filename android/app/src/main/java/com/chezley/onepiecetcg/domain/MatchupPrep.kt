package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card

/*
 * Matchup prep: for the Leaders a deck is most likely to face, its record
 * against each, their key cards (most played in that Leader's lists) and
 * which cards in the deck can deal with them. "Answers" come from simple
 * rules over the card text (K.O. / return to hand / bottom of deck / trash /
 * rest effects against the threat's cost and power, Blockers against Rush),
 * so they are a hint, not a verdict.
 * Port of web/src/lib/matchupPrep.ts and iOS DeckBuilding/MatchupPrep.swift;
 * MatchupPrepTest mirrors their tests.
 */
object MatchupPrep {
    /** How many opposing Leaders the prep covers. */
    const val OPPONENTS = 8
    /** Key cards shown per opposing Leader. */
    const val KEY_CARDS = 8
    /** A card is "key" only if at least this share of the Leader's lists run it. */
    const val KEY_CARD_MIN_RATE = 0.5

    /** Strongest first: the order answers are listed in and the one a card is shown with. */
    enum class AnswerKind(val label: String) {
        KO("K.O."),
        BOTTOM("Bottom of deck"),
        BOUNCE("Return to hand"),
        TRASH("Trash"),
        REST("Rest"),
        BLOCKER("Blocker vs Rush"),
    }

    /** The card fields matchup prep reads. */
    data class PrepCard(
        val id: String,
        /** "Character", "Event", "Stage" or "Leader". */
        val category: String,
        val cost: Int?,
        val power: Int?,
        val effect: String? = null,
        val trigger: String? = null,
    )

    /** One removal effect found in a card's text. */
    data class Removal(
        val kind: AnswerKind,
        val characters: Boolean,
        val stages: Boolean,
        /** Only hits targets with this cost or less (null: no cost limit). */
        val maxCost: Int? = null,
        /** Only hits targets with exactly this cost. */
        val exactCost: Int? = null,
        /** Only hits targets with this power or less. */
        val maxPower: Int? = null,
        /** Only hits rested targets. */
        val restedOnly: Boolean = false,
    )

    data class Answer(val cardId: String, val kind: AnswerKind, val restedOnly: Boolean)

    data class Threat(
        val cardId: String,
        /** Share (0..1) of the opposing Leader's lists that run it. */
        val rate: Double,
        /** Average copies in the lists that run it. */
        val avgCopies: Double,
        /** Characters and Stages can be answered; Events can't. */
        val answerable: Boolean,
        val answers: List<Answer>,
    )

    data class Opponent(val id: String, val playShare: Double)

    data class KeyCard(val cardId: String, val rate: Double, val avgCopies: Double)

    data class Row(
        val opponent: String,
        /** Share (0..1) of all Leader appearances. */
        val playShare: Double,
        /** Decklists the key cards come from. */
        val lists: Int,
        /** Your Leader's record against it. */
        val record: MatchupRow,
        val threats: List<Threat>,
    )

    // Reading card text

    private val CLAUSE = Regex(
        """(K\.O\.|Return|Place|Rest|Trash) (?:up to (?:a total of )?\d+|all) (of your opponent's )?(rested )?(Characters?|cards?|Stages?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val CONDITION_START = Regex("""^ (with|that|other than|except)\b""")
    private val COST_LIMIT = Regex("""^ with (?:a )?(?:base )?cost of (\d+)( or less| or more)?""")
    private val POWER_OF = Regex("""^ with (?:a )?(?:base )?power of (\d+) or less""")
    private val POWER_OR_LESS = Regex("""^ with (\d+) (?:base )?power or less""")
    private val TO_HAND = Regex("""to the owner's hand""")
    private val TO_BOTTOM = Regex("""bottom of (?:the|their) owner's deck""")
    private val SENTENCE_END = Regex("""\n|\. """)
    private val BLOCKER = Regex("""(^|\n)\[Blocker\]|this Character gains \[Blocker\]""")
    private val RUSH = Regex("""(^|\n)\[Rush\]|this Character gains \[Rush\]""")

    private data class Limit(val maxCost: Int? = null, val exactCost: Int? = null, val maxPower: Int? = null)

    private fun limit(rest: String): Limit? {
        if (CONDITION_START.find(rest) == null) return Limit()
        COST_LIMIT.find(rest)?.let { m ->
            val n = m.groupValues[1].toInt()
            return when (m.groupValues[2]) {
                " or more" -> null
                " or less" -> Limit(maxCost = n)
                else -> Limit(exactCost = n)
            }
        }
        (POWER_OF.find(rest) ?: POWER_OR_LESS.find(rest))?.let { return Limit(maxPower = it.groupValues[1].toInt()) }
        // Any other condition ("with a total cost of…", "that…"): don't guess.
        return null
    }

    /** Removal effects in a card's text that hit the opponent's Characters or Stages. */
    fun removals(text: String?): List<Removal> {
        if (text.isNullOrEmpty()) return emptyList()
        val t = text.replace('’', '\'')
        val found = mutableListOf<Removal>()
        for (m in CLAUSE.findAll(t)) {
            val verb = m.groupValues[1].lowercase()
            val opponents = m.groups[2] != null
            val target = m.groupValues[4].lowercase()
            val rest = t.substring(m.range.last + 1)
            val sentence = SENTENCE_END.find(rest)?.let { rest.substring(0, it.range.first) } ?: rest
            val kind = when {
                verb == "k.o." -> AnswerKind.KO
                verb == "rest" -> AnswerKind.REST
                verb == "trash" -> AnswerKind.TRASH
                verb == "return" && TO_HAND.containsMatchIn(sentence) -> AnswerKind.BOUNCE
                verb == "place" && TO_BOTTOM.containsMatchIn(sentence) -> AnswerKind.BOTTOM
                else -> continue
            }
            // "Place up to 1 Character … at the bottom of the owner's deck" hits either side; others must name the opponent.
            if (!opponents && kind != AnswerKind.BOTTOM) continue
            if (target.startsWith("card") && !opponents) continue
            val lim = limit(rest) ?: continue
            found += Removal(
                kind = kind,
                characters = !target.startsWith("stage"),
                stages = !target.startsWith("character"),
                maxCost = lim.maxCost,
                exactCost = lim.exactCost,
                maxPower = lim.maxPower,
                restedOnly = m.groups[3] != null,
            )
        }
        return found
    }

    fun hasBlocker(card: PrepCard): Boolean = BLOCKER.containsMatchIn(card.effect.orEmpty())

    fun hasRush(card: PrepCard): Boolean = RUSH.containsMatchIn(card.effect.orEmpty())

    /** Whether a removal effect can hit [threat] (by category, cost and power). */
    fun canHit(removal: Removal, threat: PrepCard): Boolean {
        when (threat.category) {
            "Character" -> if (!removal.characters) return false
            "Stage" -> if (!removal.stages) return false
            else -> return false
        }
        removal.maxCost?.let { max -> if (threat.cost == null || threat.cost > max) return false }
        removal.exactCost?.let { exact -> if (threat.cost != exact) return false }
        removal.maxPower?.let { max -> if (threat.power == null || threat.power > max) return false }
        return true
    }

    private fun rank(a: Answer): Int = a.kind.ordinal + if (a.restedOnly) AnswerKind.entries.size else 0

    /**
     * Your cards that can deal with [threat], strongest kind first (then in
     * the order given). Each card is listed once, with its best answer;
     * effects that only hit rested targets rank after the rest.
     */
    fun answersFor(threat: PrepCard, yours: List<PrepCard>): List<Answer> =
        yours.mapIndexedNotNull { order, card ->
            val hits = (removals(card.effect) + removals(card.trigger))
                .filter { canHit(it, threat) }
                .map { Answer(card.id, it.kind, it.restedOnly) }
                .toMutableList()
            if (threat.category == "Character" && hasRush(threat) && hasBlocker(card)) {
                hits += Answer(card.id, AnswerKind.BLOCKER, false)
            }
            // minByOrNull keeps the first of the best rank, as the web's reduce does.
            hits.minByOrNull { rank(it) }?.let { it to order }
        }
            .sortedWith(compareBy<Pair<Answer, Int>> { rank(it.first) }.thenBy { it.second })
            .map { it.first }

    // Opponents and their key cards

    /**
     * The Leaders you are most likely to face: most played first (all
     * appearances; ties by card ID), at least [Matchups.MIN_PLAY_SHARE] of
     * play, your own Leader left out.
     */
    fun opponents(dataset: PlayRateDataset, leaderId: String, count: Int = OPPONENTS): List<Opponent> {
        val total = dataset.leaders.values.sumOf { it.appearances }
        if (total <= 0) return emptyList()
        return dataset.leaders.entries
            .filter { (id, s) -> id != leaderId && s.appearances.toDouble() / total >= Matchups.MIN_PLAY_SHARE }
            .sortedWith(compareByDescending<Map.Entry<String, LeaderPlayRates>> { it.value.appearances }.thenBy { it.key })
            .take(count)
            .map { Opponent(it.key, it.value.appearances.toDouble() / total) }
    }

    /** The cards most played with [leaderId]: highest play rate, then average copies, then card ID. */
    fun keyCards(
        dataset: PlayRateDataset,
        leaderId: String,
        count: Int = KEY_CARDS,
        minRate: Double = KEY_CARD_MIN_RATE,
    ): List<KeyCard> =
        dataset.leaders[leaderId]?.cards.orEmpty().entries
            .filter { it.value.rate >= minRate }
            .sortedWith(
                compareByDescending<Map.Entry<String, CardPlayRate>> { it.value.rate }
                    .thenByDescending { it.value.avgCopies }
                    .thenBy { it.key },
            )
            .take(count)
            .map { KeyCard(it.key, it.value.rate, it.value.avgCopies) }

    /**
     * Matchup prep for a deck: [yourCardIds] are the Leader and main-deck
     * cards (cards missing from [lookup] are skipped, as are threats missing from it).
     */
    fun rows(
        dataset: PlayRateDataset,
        leaderId: String,
        yourCardIds: List<String>,
        lookup: (String) -> PrepCard?,
        count: Int = OPPONENTS,
    ): List<Row> {
        val yours = yourCardIds.mapNotNull(lookup)
        val opps = opponents(dataset, leaderId, count)
        val records = Matchups.rows(dataset, leaderId, opps.map { it.id })
        return opps.zip(records) { opp, record ->
            Row(
                opponent = opp.id,
                playShare = opp.playShare,
                lists = dataset.leaders[opp.id]?.decks ?: 0,
                record = record,
                threats = keyCards(dataset, opp.id).mapNotNull { key ->
                    val card = lookup(key.cardId) ?: return@mapNotNull null
                    val answerable = card.category == "Character" || card.category == "Stage"
                    Threat(key.cardId, key.rate, key.avgCopies, answerable, if (answerable) answersFor(card, yours) else emptyList())
                },
            )
        }
    }
}

/** The fields matchup prep reads. */
val Card.prepCard: MatchupPrep.PrepCard
    get() = MatchupPrep.PrepCard(id, type.orEmpty(), cost, power, effect, trigger)
