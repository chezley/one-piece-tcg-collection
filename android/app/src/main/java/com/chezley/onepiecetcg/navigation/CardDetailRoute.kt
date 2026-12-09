package com.chezley.onepiecetcg.navigation

/** Route for [com.chezley.onepiecetcg.ui.screens.CardDetailScreen], opened from Browse, Collection and decks. */
object CardDetailRoute {
    const val ARG_CARD_ID = "cardId"
    /** Optional printing ID to show first (the Collection tab opens the row's printing). */
    const val ARG_PRINTING = "printing"
    const val ROUTE = "cardDetail/{$ARG_CARD_ID}?$ARG_PRINTING={$ARG_PRINTING}"

    fun path(cardId: String, printing: String? = null) =
        if (printing == null) "cardDetail/$cardId" else "cardDetail/$cardId?$ARG_PRINTING=$printing"
}

/** Route for [com.chezley.onepiecetcg.ui.decks.DeckBuilderScreen]. */
object DeckRoute {
    const val ARG_DECK_ID = "deckId"
    const val ROUTE = "deck/{$ARG_DECK_ID}"

    fun path(deckId: String) = "deck/$deckId"
}

/** Settings → About pages. */
object LegalRoute {
    const val SOURCES = "legal/sources"
    const val PRIVACY = "legal/privacy"
}

/** Browse → Spoilers → a set → one of its cards. */
object SpoilerRoute {
    const val ARG_SET = "setId"
    const val ARG_CARD = "cardId"
    const val LIST = "spoilers"
    const val SET = "spoilers/{$ARG_SET}"
    const val CARD = "spoilers/{$ARG_SET}/{$ARG_CARD}"

    fun set(setId: String) = "spoilers/$setId"
    fun card(setId: String, cardId: String) = "spoilers/$setId/$cardId"
}

/** Tournaments → an event → one placing's decklist (by its index in the standings). */
object TournamentRoute {
    const val ARG_EVENT = "eventId"
    const val ARG_STANDING = "standing"
    const val EVENT = "tournament/{$ARG_EVENT}"
    const val LIST = "tournament/{$ARG_EVENT}/{$ARG_STANDING}"

    fun event(eventId: String) = "tournament/${android.net.Uri.encode(eventId)}"
    fun list(eventId: String, standing: Int) = "tournament/${android.net.Uri.encode(eventId)}/$standing"
}
