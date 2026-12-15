package com.chezley.onepiecetcg.ui.screens

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.OwnedCard
import com.chezley.onepiecetcg.data.repository.CardRepository
import com.chezley.onepiecetcg.domain.CollectionList
import com.chezley.onepiecetcg.domain.Grading
import com.chezley.onepiecetcg.domain.PrintingSplit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** UI state for [CardDetailScreen]. */
data class CardDetailUiState(
    val isLoading: Boolean = true,
    val card: Card? = null,
    val setName: String? = null,
    /** Printing ID -> copies owned, graded ones included, for printings that have any (conditions added together). */
    val byPrinting: Map<String, Int> = emptyMap(),
    /** Printing ID -> raw (ungraded) copies, which the stepper edits. */
    val rawByPrinting: Map<String, Int> = emptyMap(),
    /** Graded copies (slabs) of the card, any printing. */
    val graded: List<OwnedCard> = emptyList(),
    /**
     * Which printing the big image shows and the stepper edits (null: the
     * standard art).
     */
    val shownPrinting: String? = null,
) {
    /** The printing ID being shown and edited. */
    val printing: String get() = shownPrinting ?: card?.id.orEmpty()

    /** Copies across every printing. */
    val total: Int get() = byPrinting.values.sum()

    /** Raw copies of the shown printing. */
    val quantity: Int get() = rawByPrinting[printing] ?: 0

    /** The best slab of the printing shown, as a badge on the big image. */
    val bestGrading: Grading?
        get() = graded.filter { it.printingId == printing }.mapNotNull { it.grading }
            .maxWithOrNull(compareBy<Grading>({ it.grade }, { it.blackLabel }))

    /** Copies split into standard and alternate art. */
    val split: PrintingSplit
        get() = byPrinting.entries.fold(PrintingSplit(0, 0)) { s, (p, q) ->
            if (p == card?.id) s.copy(standard = s.standard + q) else s.copy(alternate = s.alternate + q)
        }
}

/**
 * Loads a card plus the copies owned of each printing and lets the detail
 * screen change those of the shown printing, persisting every change through
 * [CardRepository] immediately. Card condition isn't tracked (copies saved in
 * different conditions are added together), like the website and iOS. Owned
 * counts follow the database, so changes made elsewhere (Collection tab, a
 * restored backup) show up here too.
 *
 * [initialPrinting] is the printing shown first (the Collection tab opens a
 * row's printing); it is ignored unless it is a printing of the card.
 */
class CardDetailViewModel(
    private val cardId: String,
    private val repository: CardRepository,
    private val initialPrinting: String? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CardDetailUiState())
    /** Applies quantity changes one at a time, in tap order (two quick taps must not race). */
    private val writes = Mutex()
    val uiState: StateFlow<CardDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val card = repository.fetchCard(cardId)
            val setName = card?.let { c -> repository.fetchSets().firstOrNull { it.code == c.setCode }?.name }
            val linked = initialPrinting?.takeIf { card != null && it != card.id && it in card.printings }
            _uiState.update { it.copy(shownPrinting = it.shownPrinting ?: linked) }
            repository.observeOwnedCards().collect { all ->
                val byPrinting = CollectionList.quantitiesByPrinting(all, cardId)
                val raw = CollectionList.quantitiesByPrinting(all.filter { !it.isGraded }, cardId)
                val graded = all.filter { it.isGraded && it.card.id == cardId }
                _uiState.update {
                    it.copy(isLoading = false, card = card, setName = setName, byPrinting = byPrinting, rawByPrinting = raw, graded = graded)
                }
            }
        }
    }

    /** Sets the copies of the shown printing; zero or less removes them. */
    fun setQuantity(quantity: Int) {
        val state = _uiState.value
        val card = state.card ?: return
        val printing = state.printing
        _uiState.update {
            val delta = quantity.coerceAtLeast(0) - it.quantity
            it.copy(
                rawByPrinting = (it.rawByPrinting + (printing to quantity)).filterValues { q -> q > 0 },
                byPrinting = (it.byPrinting + (printing to (it.byPrinting[printing] ?: 0) + delta)).filterValues { q -> q > 0 },
            )
        }
        viewModelScope.launch {
            writes.withLock { repository.setOwnedQuantity(card, quantity.coerceAtLeast(0), printing) }
        }
    }

    fun increment() = setQuantity(_uiState.value.quantity + 1)

    fun decrement() = setQuantity(_uiState.value.quantity - 1)

    /** Adds a slab of the shown printing, or grades one of its raw copies ([fromRaw]). */
    fun addGraded(grading: Grading, fromRaw: Boolean) {
        val state = _uiState.value
        val card = state.card ?: return
        viewModelScope.launch {
            writes.withLock {
                if (fromRaw) repository.gradeRawCopy(card, grading, state.printing) else repository.addGradedCopy(card, grading, state.printing)
            }
        }
    }

    fun editGrading(entry: OwnedCard, grading: Grading) {
        viewModelScope.launch { writes.withLock { repository.editGrading(entry, grading) } }
    }

    /** Removes one copy of a graded entry. */
    fun removeGraded(entry: OwnedCard) {
        viewModelScope.launch { writes.withLock { repository.updateOwnedCard(entry, entry.quantity - 1) } }
    }

    fun showPrinting(printingId: String) = _uiState.update { it.copy(shownPrinting = printingId) }

    companion object {
        fun factory(cardId: String, context: Context, initialPrinting: String? = null) = viewModelFactory {
            initializer { CardDetailViewModel(cardId, AppGraph.get(context).cards, initialPrinting) }
        }
    }
}
