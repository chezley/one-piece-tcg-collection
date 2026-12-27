package com.chezley.onepiecetcg.ui.decks

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.Deck
import com.chezley.onepiecetcg.data.repository.CardRepository
import com.chezley.onepiecetcg.data.repository.DeckRepository
import com.chezley.onepiecetcg.data.repository.DeckBanException
import com.chezley.onepiecetcg.data.repository.DeckFormatException
import com.chezley.onepiecetcg.data.repository.DeckNameException
import com.chezley.onepiecetcg.data.repository.DeckRuleException
import com.chezley.onepiecetcg.domain.BanList
import com.chezley.onepiecetcg.domain.BanViolation
import com.chezley.onepiecetcg.domain.DeckFormat
import com.chezley.onepiecetcg.domain.ArtCopies
import com.chezley.onepiecetcg.domain.BuyLine
import com.chezley.onepiecetcg.domain.WantedCard
import com.chezley.onepiecetcg.domain.CardPlayRate
import com.chezley.onepiecetcg.domain.CardSearch
import com.chezley.onepiecetcg.domain.DeckRuleViolation
import com.chezley.onepiecetcg.domain.DeckImage
import com.chezley.onepiecetcg.domain.DeckRules
import com.chezley.onepiecetcg.domain.DeckUndo
import com.chezley.onepiecetcg.domain.LeaderPlayRates
import com.chezley.onepiecetcg.domain.PlayRateStore
import com.chezley.onepiecetcg.domain.Printings
import com.chezley.onepiecetcg.domain.QuickBuy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class CategoryFilter(val title: String) { ALL("All"), CHARACTER("Character"), EVENT("Event"), STAGE("Stage") }

data class DeckBuilderUiState(
    val isLoading: Boolean = true,
    val deck: Deck? = null,
    val leader: Card? = null,
    /** Eligible cards for the Leader, already sorted by play rate. */
    val pool: List<Card> = emptyList(),
    /** Every card the deck references, by ID. */
    val cardsById: Map<String, Card> = emptyMap(),
    val query: String = "",
    val category: CategoryFilter = CategoryFilter.ALL,
    /** Rarities to show in the pool; empty means all. */
    val rarities: List<String> = emptyList(),
    /** Cards without a play rate are hidden by default when the Leader has data. */
    val showUnplayed: Boolean = false,
    val message: String? = null,
    /** Undo / redo of card and art changes ([DeckUndo]), kept while the builder is open. */
    val history: DeckUndo.History = DeckUndo.History(),
)

/**
 * Drives the deck builder: the card pool for the deck's Leader (Characters /
 * Events / Stages sharing a Leader color) sorted by play rate with that
 * Leader, add / remove with rule enforcement, alternate-art choice and Quick
 * buy lines. Port of the iOS DeckBuilderViewModel and the website's DeckBuilderPage.
 */
class DeckBuilderViewModel(
    private val deckId: String,
    private val decks: DeckRepository,
    private val cards: CardRepository,
    val playRates: PlayRateStore,
) : ViewModel() {

    private val _state = MutableStateFlow(DeckBuilderUiState())
    val state: StateFlow<DeckBuilderUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            decks.observeDeck(deckId).collect { deck ->
                val current = _state.value
                var leader = current.leader
                var pool = current.pool
                if (deck?.leaderId != current.leader?.id || current.isLoading) {
                    leader = deck?.leaderId?.let { cards.fetchCard(it) }
                    pool = leader?.let { l ->
                        val eligible = decks.eligibleCards(l).associateBy { it.id }
                        playRates.sortedByPlayRate(eligible.keys.toList(), l.id).mapNotNull { eligible[it] }
                    }.orEmpty()
                }
                val known = pool.associateBy { it.id } + listOfNotNull(leader).associateBy { it.id }
                val missing = deck?.cards?.keys.orEmpty().filter { it !in known }
                val byId = known + cards.fetchCards(missing).associateBy { it.id }
                _state.update { it.copy(isLoading = false, deck = deck, leader = leader, pool = pool, cardsById = byId) }
            }
        }
    }

    // Pool

    fun setQuery(query: String) = _state.update { it.copy(query = query) }
    fun setCategory(category: CategoryFilter) = _state.update { it.copy(category = category) }
    fun setRarities(rarities: List<String>) = _state.update { it.copy(rarities = rarities) }
    fun setShowUnplayed(show: Boolean) = _state.update { it.copy(showUnplayed = show) }

    fun playRate(card: Card): CardPlayRate? = _state.value.leader?.let { playRates.playRate(card.id, it.id) }

    /** The Leader's card play rates; null when it has no full decklists. */
    val leaderStats: LeaderPlayRates? get() = _state.value.leader?.let { playRates.cardPlayRates(it.id) }

    private fun inCategory(card: Card, category: CategoryFilter) = category == CategoryFilter.ALL || card.type == category.title

    /** Category and rarity filters together. */
    private fun inFilters(card: Card, s: DeckBuilderUiState) = inCategory(card, s.category) && CardSearch.matchesRarities(card.rarity, s.rarities)

    /** The rarities in this Leader's pool, for the rarity chips. */
    fun poolRarities(s: DeckBuilderUiState = _state.value): List<String> = CardSearch.raritiesIn(s.pool)

    fun hidesUnplayed(s: DeckBuilderUiState = _state.value): Boolean =
        s.leader?.let { playRates.cardPlayRates(it.id) } != null && !s.showUnplayed

    fun filteredPool(s: DeckBuilderUiState = _state.value): List<Card> {
        val leaderId = s.leader?.id ?: return emptyList()
        val hide = hidesUnplayed(s)
        return s.pool.filter { card ->
            inFilters(card, s) &&
                !(hide && playRates.playRate(card.id, leaderId) == null) &&
                CardSearch.matchesQuery(card, s.query)
        }
    }

    /** Eligible cards with no play rate (respecting the category and rarity filters), i.e. what the toggle reveals. */
    fun unplayedCount(s: DeckBuilderUiState = _state.value): Int {
        val leaderId = s.leader?.id ?: return 0
        return s.pool.count { inFilters(it, s) && playRates.playRate(it.id, leaderId) == null }
    }

    // Deck

    /** Deck cards with counts, sorted the same way as the pool (by play rate). */
    fun deckLines(s: DeckBuilderUiState = _state.value): List<Pair<Card, Int>> {
        val deck = s.deck ?: return emptyList()
        val ids = s.leader?.let { playRates.sortedByPlayRate(deck.cards.keys.toList(), it.id) } ?: deck.cards.keys.sorted()
        return ids.mapNotNull { id -> s.cardsById[id]?.let { it to (deck.cards[id] ?: 0) } }
    }

    /** Deck cards for the grid view: Characters, Events, Stages by cost then number ([DeckImage.gridOrder], the shared picture's order). */
    fun deckGridLines(s: DeckBuilderUiState = _state.value): List<Pair<Card, Int>> {
        val lines = deckLines(s)
        val byId = lines.associateBy { it.first.id }
        return DeckImage.gridOrder(lines.map { (c, n) -> DeckImage.Line(c.id, c.type.orEmpty(), c.cost, c.variants, n) })
            .mapNotNull { byId[it.id] }
    }

    fun issues(s: DeckBuilderUiState = _state.value): List<DeckRuleViolation> = DeckRules.validate(s.leader, deckLines(s))

    fun canAdd(card: Card, s: DeckBuilderUiState = _state.value): Boolean =
        DeckRules.additionViolation(card, s.deck?.cards.orEmpty(), s.leader) == null &&
            BanList.refusal(s.deck?.format ?: DeckFormat.TOURNAMENT, card.id, s.leader?.id, s.deck?.cards?.keys.orEmpty()) == null

    // Format (Competitive / Casual) and the ban list

    /** Moves the deck to the other Decks tab (refused for a deck that breaks the ban list becoming Competitive). */
    fun switchFormat() {
        val target = (_state.value.deck?.format ?: return).other
        viewModelScope.launch {
            try {
                decks.setFormat(deckId, target)
                _state.update { it.copy(message = "Moved to ${target.title} decks.") }
            } catch (e: DeckFormatException) {
                _state.update { it.copy(message = e.message) }
            }
        }
    }

    /** Bans the deck breaks (banned cards, banned pairs, rotated-out cards); shown as a warning, like the website. */
    fun banIssues(s: DeckBuilderUiState = _state.value): List<BanViolation> =
        BanList.violations(s.leader?.id, s.deck?.cards?.keys.orEmpty())

    fun describe(ban: BanViolation, s: DeckBuilderUiState = _state.value): String = BanList.describe(ban) { s.cardsById[it]?.name }

    /** The printing (standard or alternate art) the deck uses for [card]. */
    fun printing(card: Card, s: DeckBuilderUiState = _state.value): String =
        Printings.chosen(s.deck?.art.orEmpty(), card.id, card.variants)

    /**
     * Adds [copies] (the "+4" button passes [DeckRules.BULK_COPIES]), capped by the copy limit and
     * the 50-card deck size. A Casual deck adds banned cards with a notice (as on the website).
     */
    fun add(card: Card, copies: Int = 1) {
        val s = _state.value
        val newBans = BanList.bansAdded(card.id, s.leader?.id, s.deck?.cards?.keys.orEmpty())
        perform(notice = BanList.violationLabel(newBans)?.let { label -> "$label: " + newBans.joinToString(" ") { describe(it, s) } }) {
            recorded { decks.addCopies(deckId, card, copies) }
        }
    }
    fun remove(card: Card, copies: Int = 1) = perform { recorded { decks.removeCopies(deckId, card, copies) } }

    /** Plays every copy of [card] in [printingId]. */
    fun setArt(card: Card, printingId: String) = perform { recorded { decks.setArt(deckId, card, printingId) } }

    /** Moves one copy of [card] from its main art to [printingId] (delta 1) or back (-1). */
    fun stepArt(card: Card, printingId: String, delta: Int) = perform { recorded { decks.stepArt(deckId, card, printingId, delta) } }

    // Undo / redo (Ctrl+Z, Ctrl+Shift+Z or Ctrl+Y, and the top bar buttons)

    /** One change or undo at a time, so each records the deck exactly before and after it. */
    private val editing = Mutex()

    private suspend fun snapshot(): DeckUndo.Snapshot? =
        decks.deck(deckId)?.let { DeckUndo.snapshot(it.cards, it.art, it.artCopies) }

    /** Runs a change and records what it actually did (an add can be capped or refused by the rules). */
    private suspend fun recorded(action: suspend () -> Unit) = editing.withLock {
        val before = snapshot()
        action()
        val after = snapshot()
        if (before != null && after != null) _state.update { it.copy(history = DeckUndo.record(it.history, before, after)) }
    }

    /** Undoes the last change; does nothing with nothing to undo. */
    fun undo() = step(undo = true)

    /** Redoes the last undone change; does nothing with nothing to redo. */
    fun redo() = step(undo = false)

    private fun step(undo: Boolean) {
        viewModelScope.launch {
            editing.withLock {
                val current = snapshot() ?: return@withLock
                val history = _state.value.history
                val step = (if (undo) DeckUndo.undo(history, current) else DeckUndo.redo(history, current)) ?: return@withLock
                decks.restore(deckId, step.restore.cards, step.restore.art, step.restore.artCopies)
                _state.update { it.copy(history = step.history, message = if (undo) "Undone." else "Redone.") }
            }
        }
    }

    /** How the deck's copies of [card] split across its arts. */
    fun artSplit(card: Card, s: DeckBuilderUiState = _state.value): List<ArtCopies> = s.deck?.artSplit(card).orEmpty()

    /** What the art button says: "SP", "2× Standard · 1× TR · 1× SP"; null for "Choose art". */
    fun artSummary(card: Card, s: DeckBuilderUiState = _state.value): String? =
        Printings.summary(artSplit(card, s), card.id, card::printingLabel)

    fun canStepArt(card: Card, printingId: String, delta: Int, s: DeckBuilderUiState = _state.value): Boolean =
        s.deck?.canStepArt(printingId, delta, card) == true
    fun rename(name: String) = perform { decks.rename(deckId, name) }

    fun showMessage(message: String?) = _state.update { it.copy(message = message) }

    /** "1xOP01-001" lines, Leader first; the website's "Copy list" format. */
    fun deckListText(s: DeckBuilderUiState = _state.value): String =
        (listOfNotNull(s.leader?.let { "1x${it.id}" }) + deckLines(s).map { (card, count) -> "${count}x${card.id}" }).joinToString("\n")

    /** Quick buy lines: the Leader and every deck card in its chosen art(s), optionally minus the copies already owned. */
    suspend fun buyLines(onlyMissing: Boolean): List<BuyLine> {
        val s = _state.value
        val owned = if (onlyMissing) decks.ownedCopies() else null
        return QuickBuy.lines(
            leader = s.leader?.let { WantedCard(it, artSplit(it, s)) },
            cards = deckLines(s).map { (card, _) -> WantedCard(card, artSplit(card, s)) },
            owned = owned,
        )
    }

    private fun perform(notice: String? = null, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
                _state.update { it.copy(message = notice) }
            } catch (e: DeckRuleException) {
                _state.update { it.copy(message = e.violation.description) }
            } catch (e: DeckBanException) {
                _state.update { st -> st.copy(message = BanList.describeRefusal(e.violation) { st.cardsById[it]?.name }) }
            } catch (e: DeckNameException) {
                _state.update { it.copy(message = e.message) }
            }
        }
    }

    companion object {
        fun factory(deckId: String, context: Context) = viewModelFactory {
            initializer {
                val graph = AppGraph.get(context)
                DeckBuilderViewModel(deckId, graph.decks, graph.cards, graph.playRates)
            }
        }
    }
}
