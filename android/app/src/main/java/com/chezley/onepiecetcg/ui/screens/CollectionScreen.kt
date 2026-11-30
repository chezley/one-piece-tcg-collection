@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.chezley.onepiecetcg.data.model.OwnedCard
import com.chezley.onepiecetcg.domain.CollectionList
import com.chezley.onepiecetcg.domain.CollectionSort
import com.chezley.onepiecetcg.domain.PrintingFilter
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.ChipRow
import com.chezley.onepiecetcg.ui.components.ColorDots
import com.chezley.onepiecetcg.ui.components.EmptyState
import com.chezley.onepiecetcg.ui.components.QuantityStepper
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * "Collection" tab: every owned entry (one per card, condition and printing),
 * with search, sorting, an All / Standard / Alternate art filter and +/−
 * steppers. Port of the website's CollectionPage and the iOS CollectionView.
 *
 * [onOpenCard] gets the card ID and the row's printing ID (null: standard art).
 */
@Composable
fun CollectionScreen(onOpenCard: (cardId: String, printing: String?) -> Unit, modifier: Modifier = Modifier) {
    val graph = AppGraph.get(LocalContext.current)
    val owned by remember { graph.cards.observeOwnedCards() }.collectAsState(initial = null)
    val sort by graph.settings.collectionSort.collectAsState()
    var query by remember { mutableStateOf("") }
    var printingFilter by remember { mutableStateOf(PrintingFilter.ALL) }
    var sortMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Applies +/− taps one at a time from the current count, so quick taps are never lost.
    val writes = remember { Mutex() }
    val all = owned.orEmpty()
    val rows = remember(all, query, sort, printingFilter) { CollectionList.rows(all, query, sort, printingFilter) }
    val (unique, copies) = remember(all) { CollectionList.totals(all) }
    val altCopies = remember(all) { CollectionList.alternateArtCopies(all) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Collection") },
                actions = {
                    Box {
                        IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort") }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            CollectionSort.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.title) },
                                    leadingIcon = { if (option == sort) Icon(Icons.Filled.Check, contentDescription = null) },
                                    onClick = { graph.settings.setCollectionSort(option); sortMenu = false },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (owned != null && all.isEmpty()) {
                EmptyState("Your collection is empty", "Open any card in Browse and add the copies you own.")
                return@Column
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search your collection") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            ChipRow(
                options = PrintingFilter.entries,
                selected = printingFilter,
                label = { it.title },
                onSelect = { printingFilter = it ?: PrintingFilter.ALL },
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp)
                    .semantics { contentDescription = "Show printings" },
            )
            val alt = if (altCopies > 0) " · $altCopies alternate art" else ""
            Text("$unique unique cards · $copies copies$alt", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp, 4.dp, 16.dp, 8.dp))
            if (rows.isEmpty()) EmptyState("No owned cards match")
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                items(rows, key = { it.id }) { entry ->
                    CollectionRow(
                        entry,
                        onOpen = { onOpenCard(entry.card.id, entry.printing) },
                        onAdjust = { delta ->
                            scope.launch { writes.withLock { graph.cards.adjustOwnedQuantity(entry.card, entry.condition, delta, entry.printing) } }
                        },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun CollectionRow(entry: OwnedCard, onOpen: () -> Unit, onAdjust: (Int) -> Unit) {
    val label = CollectionList.label(entry)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
            CardImage(entry.card, width = 40.dp, printing = entry.printingId, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(entry.card.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorDots(entry.card.colors)
                    Spacer(Modifier.width(4.dp))
                    Text("${entry.printingId} · ${entry.card.rarity} · $label", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        QuantityStepper(
            value = entry.quantity,
            label = "${entry.card.name} ($label)",
            onDecrement = { onAdjust(-1) },
            onIncrement = { onAdjust(1) },
        )
    }
}
