package com.chezley.onepiecetcg

import com.chezley.onepiecetcg.navigation.OnePieceDestination
import org.junit.Assert.assertEquals
import org.junit.Test

class OnePieceDestinationTest {
    @Test
    fun `has the same six tabs as the website and iOS, in order`() {
        assertEquals(
            listOf("browse", "decks", "tournaments", "collection", "stats", "settings"),
            OnePieceDestination.entries.map { it.route }
        )
    }
}
