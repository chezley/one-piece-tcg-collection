@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.CardSet
import com.chezley.onepiecetcg.domain.CardCategory
import com.chezley.onepiecetcg.domain.CardColor
import com.chezley.onepiecetcg.domain.CardFilters
import com.chezley.onepiecetcg.domain.CardSearch
import com.chezley.onepiecetcg.domain.CollectionList
import com.chezley.onepiecetcg.ui.components.Badge
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.ChipRow
import com.chezley.onepiecetcg.ui.components.DropdownField
import com.chezley.onepiecetcg.ui.components.EmptyState
import com.chezley.onepiecetcg.ui.components.swatch
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.runtime.rememberCoroutineScope
import com.chezley.onepiecetcg.domain.DeckRules
import com.chezley.onepiecetcg.domain.Legal
import com.chezley.onepiecetcg.ui.components.CreditText
import kotlinx.coroutines.launch

/**
 * "Browse" tab: the full catalog as a grid with search (name, number, trait,
 * effect) and filters (set, rarity, cost, color, category, owned). Port of the
 * website's BrowsePage and the iOS BrowseView.
 */
@Composable
fun BrowseScreen(onOpenCard: (String) -> Unit, modifier: Modifier = Modifier, onOpenSpoilers: () -> Unit = {}) {
    val graph = AppGraph.get(LocalContext.current)
    val cards by remember { graph.cards.observeCards() }.collectAsState(initial = null)
    val sets by remember { graph.cards.observeSets() }.collectAsState(initial = emptyList())
    val ownedEntries by remember { graph.cards.observeOwnedCards() }.collectAsState(initial = emptyList())
    val owned = remember(ownedEntries) { CollectionList.totalsByCard(ownedEntries) }
    // Standard-art copies per card: what the −4 / +4 buttons change.
    val ownedStandard = remember(ownedEntries) {
        ownedEntries.filter { it.printing == null }.groupingBy { it.card.id }.fold(0) { sum, o -> sum + o.quantity }
    }
    val scope = rememberCoroutineScope()
    var filters by remember { mutableStateOf(CardFilters()) }
    var showFilters by remember { mutableStateOf(false) }
    val results = remember(cards, filters, owned) { CardSearch.filter(cards.orEmpty(), filters, owned) }

    Scaffold(modifier = modifier, topBar = { TopAppBar(title = { Text("Browse") }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SpoilersBanner(onOpenSpoilers, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = filters.query,
                    onValueChange = { filters = filters.copy(query = it) },
                    placeholder = { Text("Name, number, trait or effect") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showFilters = true }) {
                    Icon(Icons.Filled.FilterList, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (filters.activeCount > 0) "Filters (${filters.activeCount})" else "Filters")
                }
            }
            Text(
                "${results.size} cards",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            if (results.isEmpty() && !cards.isNullOrEmpty()) {
                EmptyState("No cards match", "Try a different search or clear the filters.")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(104.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(results, key = { it.id }) { card ->
                        Column {
                            BrowseCell(card, owned[card.id] ?: 0) { onOpenCard(card.id) }
                            BulkCopiesButtons(card, ownedStandard[card.id] ?: 0) { delta ->
                                scope.launch { graph.cards.adjustOwnedQuantity(card, delta) }
                            }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) { CreditText(Legal.Credits.CATALOG) }
                }
            }
        }
    }

    if (showFilters) {
        ModalBottomSheet(onDismissRequest = { showFilters = false }) {
            BrowseFilters(filters, sets, cards.orEmpty(), onChange = { filters = it })
        }
    }
}

/** −4 / +4 under a Browse card: changes its standard-art copies in the collection. */
@Composable
private fun BulkCopiesButtons(card: Card, standardCopies: Int, onChange: (Int) -> Unit) {
    val n = DeckRules.BULK_COPIES
    Row(Modifier.fillMaxWidth()) {
        TextButton(onClick = { onChange(-n) }, enabled = standardCopies > 0, contentPadding = PaddingValues(horizontal = 4.dp),
            modifier = Modifier.semantics { contentDescription = "Remove $n ${card.name} from your collection" }) { Text("−$n") }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { onChange(n) }, contentPadding = PaddingValues(horizontal = 4.dp),
            modifier = Modifier.semantics { contentDescription = "Add $n ${card.name} to your collection" }) { Text("+$n") }
    }
}

@Composable
private fun BrowseCell(card: Card, owned: Int, onClick: () -> Unit) {
    Column(
        Modifier
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "${card.name}, ${card.id}" + if (owned > 0) ", $owned owned" else ""
            },
    ) {
        Box {
            CardImage(card, width = 104.dp, modifier = Modifier.fillMaxWidth(), contentDescription = null)
            if (owned > 0) Badge("×$owned", modifier = Modifier.align(Alignment.TopEnd).padding(4.dp))
        }
        Text(card.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${card.id} · ${card.rarity}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun BrowseFilters(filters: CardFilters, sets: List<CardSet>, cards: List<Card>, onChange: (CardFilters) -> Unit) {
    val rarities = remember(cards) { cards.map { it.rarity }.toSet().let { present -> CardSearch.RARITY_ORDER.filter { it in present } } }
    Column(
        Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Filters", style = MaterialTheme.typography.titleLarge)
        DropdownField("Set", listOf<Pair<String?, String>>(null to "All sets") + sets.map { it.code to "${it.code} · ${it.name}" },
            filters.setCode, { onChange(filters.copy(setCode = it)) })
        DropdownField("Rarity", listOf<Pair<String?, String>>(null to "All rarities") + rarities.map { it to (Card.RARITY_LABELS[it] ?: it) },
            filters.rarity, { onChange(filters.copy(rarity = it)) })
        DropdownField("Cost / life", listOf<Pair<Int?, String>>(null to "Any") + CardSearch.COSTS.map { it to if (it == 10) "10+" else "$it" },
            filters.cost, { onChange(filters.copy(cost = it)) })
        Text("Color", style = MaterialTheme.typography.labelLarge)
        ChipRow(CardColor.entries.map { it.label }, filters.color, { it }, { onChange(filters.copy(color = it)) }, tint = ::swatch)
        Text("Category", style = MaterialTheme.typography.labelLarge)
        ChipRow(CardCategory.entries.map { it.label }, filters.category, { it }, { onChange(filters.copy(category = it)) })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Owned only", modifier = Modifier.weight(1f))
            Switch(checked = filters.ownedOnly, onCheckedChange = { onChange(filters.copy(ownedOnly = it)) })
        }
        if (filters.activeCount > 0) {
            TextButton(onClick = { onChange(filters.cleared()) }) { Text("Clear filters") }
        }
    }
}
