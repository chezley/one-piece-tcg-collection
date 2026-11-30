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
    /** Copies owned per condition (conditions with none are left out). */
    val owned: Map<CardCondition, Int> = emptyMap(),
    /** Which printing the big image shows (null: the standard art). */
    val shownPrinting: String? = null,
) {
    val total: Int get() = owned.values.sum()
    fun quantity(condition: CardCondition): Int = owned[condition] ?: 0
}

/**
 * Loads a card plus the copies owned in each condition and lets the detail
 * screen change them, persisting every change through [CardRepository]
 * immediately. Owned counts follow the database, so changes made elsewhere
 * (Collection tab, a restored backup) show up here too.
 */
class CardDetailViewModel(
    private val cardId: String,
    private val repository: CardRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CardDetailUiState())
    /** Applies quantity changes one at a time, in tap order (two quick taps must not race). */
    private val writes = Mutex()
    val uiState: StateFlow<CardDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val card = repository.fetchCard(cardId)
            val setName = card?.let { c -> repository.fetchSets().firstOrNull { it.code == c.setCode }?.name }
            repository.observeOwnedCards().collect { all ->
                val owned = all.filter { it.card.id == cardId }
                    .groupingBy { it.condition }.fold(0) { sum, entry -> sum + entry.quantity }
                _uiState.update { it.copy(isLoading = false, card = card, setName = setName, owned = owned) }
            }
        }
    }

    /** Sets the copies in one condition; zero or less removes that entry. */
    fun setQuantity(condition: CardCondition, quantity: Int) {
        val card = _uiState.value.card ?: return
        _uiState.update { it.copy(owned = (it.owned + (condition to quantity)).filterValues { q -> q > 0 }) }
        viewModelScope.launch { writes.withLock { repository.setOwnedQuantity(card, condition, quantity.coerceAtLeast(0)) } }
    }

    fun increment(condition: CardCondition) = setQuantity(condition, _uiState.value.quantity(condition) + 1)

    fun decrement(condition: CardCondition) = setQuantity(condition, _uiState.value.quantity(condition) - 1)

    fun showPrinting(printingId: String) = _uiState.update { it.copy(shownPrinting = printingId) }

    companion object {
        fun factory(cardId: String, context: Context) = viewModelFactory {
            initializer { CardDetailViewModel(cardId, AppGraph.get(context).cards) }
        }
    }
}
