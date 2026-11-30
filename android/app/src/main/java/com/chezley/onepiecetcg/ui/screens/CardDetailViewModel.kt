package com.chezley.onepiecetcg.ui.screens

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.repository.CardRepository
import com.chezley.onepiecetcg.domain.CollectionList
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
    /** Printing ID -> copies owned, for printings that have any (conditions added together). */
    val byPrinting: Map<String, Int> = emptyMap(),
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

    /** Copies of the shown printing. */
    val quantity: Int get() = byPrinting[printing] ?: 0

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
                _uiState.update { it.copy(isLoading = false, card = card, setName = setName, byPrinting = byPrinting) }
            }
        }
    }

    /** Sets the copies of the shown printing; zero or less removes them. */
    fun setQuantity(quantity: Int) {
        val state = _uiState.value
        val card = state.card ?: return
        val printing = state.printing
        _uiState.update { it.copy(byPrinting = (it.byPrinting + (printing to quantity)).filterValues { q -> q > 0 }) }
        viewModelScope.launch {
            writes.withLock { repository.setOwnedQuantity(card, quantity.coerceAtLeast(0), printing) }
        }
    }

    fun increment() = setQuantity(_uiState.value.quantity + 1)

    fun decrement() = setQuantity(_uiState.value.quantity - 1)

    fun showPrinting(printingId: String) = _uiState.update { it.copy(shownPrinting = printingId) }

    companion object {
        fun factory(cardId: String, context: Context, initialPrinting: String? = null) = viewModelFactory {
            initializer { CardDetailViewModel(cardId, AppGraph.get(context).cards, initialPrinting) }
        }
    }
}
