package com.chezley.onepiecetcg.ui.screens

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.data.repository.CardRepository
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
    /** Copies owned per (printing ID, condition); entries with none are left out. */
    val copies: Map<Pair<String, CardCondition>, Int> = emptyMap(),
    /**
     * Which printing the big image shows and the condition steppers edit
     * (null: the standard art).
     */
    val shownPrinting: String? = null,
) {
    /** The printing ID being shown and edited. */
    val printing: String get() = shownPrinting ?: card?.id.orEmpty()

    /** Copies across every condition and printing. */
    val total: Int get() = copies.values.sum()

    /** Copies of the shown printing per condition (conditions with none are left out). */
    val owned: Map<CardCondition, Int>
        get() = copies.filterKeys { it.first == printing }.mapKeys { it.key.second }

    /** Printing ID -> copies across conditions, for printings that have any. */
    val byPrinting: Map<String, Int>
        get() = copies.entries.groupingBy { it.key.first }.fold(0) { sum, e -> sum + e.value }

    /** Copies of the shown printing in [condition]. */
    fun quantity(condition: CardCondition): Int = copies[printing to condition] ?: 0
}

/**
 * Loads a card plus the copies owned in each condition and printing and lets
 * the detail screen change those of the shown printing, persisting every
 * change through [CardRepository] immediately. Owned counts follow the
 * database, so changes made elsewhere (Collection tab, a restored backup)
 * show up here too.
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
                val copies = all.filter { it.card.id == cardId }
                    .groupingBy { it.printingId to it.condition }.fold(0) { sum, entry -> sum + entry.quantity }
                _uiState.update { it.copy(isLoading = false, card = card, setName = setName, copies = copies) }
            }
        }
    }

    /** Sets the copies of the shown printing in one condition; zero or less removes that entry. */
    fun setQuantity(condition: CardCondition, quantity: Int) {
        val state = _uiState.value
        val card = state.card ?: return
        val printing = state.printing
        _uiState.update { it.copy(copies = (it.copies + ((printing to condition) to quantity)).filterValues { q -> q > 0 }) }
        viewModelScope.launch {
            writes.withLock { repository.setOwnedQuantity(card, condition, quantity.coerceAtLeast(0), printing) }
        }
    }

    fun increment(condition: CardCondition) = setQuantity(condition, _uiState.value.quantity(condition) + 1)

    fun decrement(condition: CardCondition) = setQuantity(condition, _uiState.value.quantity(condition) - 1)

    fun showPrinting(printingId: String) = _uiState.update { it.copy(shownPrinting = printingId) }

    companion object {
        fun factory(cardId: String, context: Context, initialPrinting: String? = null) = viewModelFactory {
            initializer { CardDetailViewModel(cardId, AppGraph.get(context).cards, initialPrinting) }
        }
    }
}
