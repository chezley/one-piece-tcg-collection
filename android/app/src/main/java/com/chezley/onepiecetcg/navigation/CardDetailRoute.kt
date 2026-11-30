package com.chezley.onepiecetcg.navigation

/** Route for [com.chezley.onepiecetcg.ui.screens.CardDetailScreen], opened from Browse, Collection and decks. */
object CardDetailRoute {
    const val ARG_CARD_ID = "cardId"
    const val ROUTE = "cardDetail/{$ARG_CARD_ID}"

    fun path(cardId: String) = "cardDetail/$cardId"
}

/** Route for [com.chezley.onepiecetcg.ui.decks.DeckBuilderScreen]. */
object DeckRoute {
    const val ARG_DECK_ID = "deckId"
    const val ROUTE = "deck/{$ARG_DECK_ID}"

    fun path(deckId: String) = "deck/$deckId"
}
