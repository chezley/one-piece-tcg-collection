@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import com.chezley.onepiecetcg.ui.components.CollectionValueSection
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.CardCategory
import com.chezley.onepiecetcg.domain.CardColor
import com.chezley.onepiecetcg.domain.CardSearch
import com.chezley.onepiecetcg.domain.CollectionList
import com.chezley.onepiecetcg.domain.CollectionStats
import com.chezley.onepiecetcg.ui.components.swatch
import kotlin.math.roundToInt

/**
 * "Stats" tab: how much of the catalog you own, overall and per color,
 * category, rarity and set. Port of the website's StatsPage and iOS StatsView.
 */
@Composable
fun StatsScreen(modifier: Modifier = Modifier, onOpenCard: (String, String?) -> Unit = { _, _ -> }) {
    val graph = AppGraph.get(LocalContext.current)
    val cards by remember { graph.cards.observeCards() }.collectAsState(initial = emptyList())
    val sets by remember { graph.cards.observeSets() }.collectAsState(initial = emptyList())
    val owned by remember { graph.cards.observeOwnedCards() }.collectAsState(initial = emptyList())
    val stats = remember(cards, owned) { CollectionStats.of(cards, CollectionList.totalsByCard(owned)) }
    // Printing ID -> copies owned, for the collection value.
    val ownedByPrinting = remember(owned) {
        owned.groupingBy { it.printing ?: it.card.id }.fold(0) { sum, o -> sum + o.quantity }
    }
    val cardsById = remember(cards) { cards.associateBy { it.id } }

    Scaffold(modifier = modifier, topBar = { TopAppBar(title = { Text("Stats") }) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tile("${stats.unique}", "Unique cards", Modifier.weight(1f))
                    Tile("${stats.copies}", "Total copies", Modifier.weight(1f))
                    Tile("${stats.completion}%", "Catalog completion", Modifier.weight(1f))
                }
            }
            item {
                Section(null) {
                    CollectionValueSection(ownedByPrinting, cardsById) { cardId, printing -> onOpenCard(cardId, printing.takeIf { it != cardId }) }
                }
            }
            item {
                Section("By color") {
                    CardColor.entries.forEach { Bar(it.label, stats.byColor[it.label], swatch(it.label)) }
                }
            }
            item {
                Section("By category") { CardCategory.entries.forEach { Bar(it.label, stats.byCategory[it.label]) } }
            }
            item {
                Section("By rarity") {
                    CardSearch.RARITY_ORDER.filter { it in stats.byRarity }.forEach { Bar(Card.RARITY_LABELS[it] ?: it, stats.byRarity[it]) }
                }
            }
            item {
                Section("Set completion") { sets.forEach { Bar("${it.code} · ${it.name}", stats.bySet[it.code]) } }
            }
        }
    }
}

@Composable
private fun Tile(value: String, label: String, modifier: Modifier) {
    ElevatedCard(modifier) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/** "Red   12/340" with a progress bar. */
@Composable
private fun Bar(label: String, completion: CollectionStats.Completion?, tint: Color = MaterialTheme.colorScheme.primary) {
    val c = completion ?: CollectionStats.Completion()
    Column(
        Modifier.padding(vertical = 4.dp).semantics(mergeDescendants = true) {
            contentDescription = "$label, ${c.collected} of ${c.total}, ${(c.fraction * 100).roundToInt()} percent"
        },
    ) {
        Row {
            Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, modifier = Modifier.weight(1f))
            Text("${c.collected}/${c.total}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(progress = { c.fraction }, color = tint, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}
