package com.chezley.onepiecetcg.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card

/**
 * Minimum price of a printing on the marketplace picked in Settings ("Low
 * €10.82", or "Low $13.25" plus "TCGplayer" as a fallback); nothing when it
 * has no price. Same as the website's `PriceLines` and iOS `PriceLinesView`.
 */
@Composable
fun PriceLines(printingId: String, modifier: Modifier = Modifier) {
    val graph = AppGraph.get(LocalContext.current)
    val market by graph.settings.marketplace.collectAsState()
    val lines = graph.prices.lines(printingId, market)
    if (lines.isEmpty()) return
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        lines.forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/**
 * Caption under an art tile: its name (rarity, or the set a reprint is from)
 * and its prices. No card number: it is the same for every art of a card.
 * Same as the website's and iOS `PrintingCaption`.
 */
@Composable
fun PrintingCaption(card: Card, printingId: String) {
    Text(card.printingLabel(printingId), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center)
    PriceLines(printingId)
}

/** A small "Data from …" credit line under the data it is about. Same as iOS `CreditText`. */
@Composable
fun CreditText(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = modifier)
}
