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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.CameraAlt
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.CollectionViewMode
import com.chezley.onepiecetcg.domain.CollectionList
import com.chezley.onepiecetcg.domain.CollectionRow
import com.chezley.onepiecetcg.domain.GradedCollection
import com.chezley.onepiecetcg.domain.CollectionSort
import com.chezley.onepiecetcg.domain.CardSearch
import com.chezley.onepiecetcg.domain.PrintingFilter
import com.chezley.onepiecetcg.domain.Printings
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.ChipRow
import com.chezley.onepiecetcg.ui.components.ColorDots
import com.chezley.onepiecetcg.ui.components.EmptyState
import com.chezley.onepiecetcg.ui.components.QuantityStepper
import com.chezley.onepiecetcg.ui.components.RarityChips
import com.chezley.onepiecetcg.ui.components.PageKeys
import com.chezley.onepiecetcg.ui.components.SearchShortcut
import com.chezley.onepiecetcg.ui.components.keyCursor
import com.chezley.onepiecetcg.ui.components.rememberListCursor
import com.chezley.onepiecetcg.ui.components.reveal
import com.chezley.onepiecetcg.ui.components.searchFieldKeys
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * "Collection" tab: one row per owned card and printing (standard or
 * alternate art; card condition isn't tracked), with search, sorting, an
 * All / Standard / Alternate art filter and +/− steppers that show the card's
 * total across printings as "(N)", or the binder view ([BinderContent]).
 * Port of the website's CollectionPage and the iOS CollectionView.
 *
 * [onOpenCard] gets the card ID, the row's printing ID (null: standard art) and
 * the IDs of the cards listed (the card page's ← / →).
 */
@Composable
fun CollectionScreen(onOpenCard: (cardId: String, printing: String?, trail: List<String>) -> Unit, modifier: Modifier = Modifier, onScan: () -> Unit = {}) {
    val graph = AppGraph.get(LocalContext.current)
    val owned by remember { graph.cards.observeOwnedCards() }.collectAsState(initial = null)
    val sort by graph.settings.collectionSort.collectAsState()
    val view by graph.settings.collectionView.collectAsState()
    var query by remember { mutableStateOf("") }
    var printingFilter by remember { mutableStateOf(PrintingFilter.ALL) }
    var rarities by remember { mutableStateOf(emptyList<String>()) }
    var sortMenu by remember { mutableStateOf(false) }
    var gradedSort by remember { mutableStateOf(GradedCollection.Sort.GRADE) }
    val scope = rememberCoroutineScope()
    // Applies +/− taps one at a time from the current count, so quick taps are never lost.
    val writes = remember { Mutex() }
    val all = owned.orEmpty()
    val rows = remember(all, query, sort, printingFilter, rarities) { CollectionList.rows(all, query, sort, printingFilter, rarities) }
    // Only the rarities you own a card of.
    val ownedRarities = remember(all) { CardSearch.raritiesIn(all.filter { it.quantity > 0 }.map { it.card }) }
    val (unique, copies) = remember(all) { CollectionList.totals(all) }
    val altCopies = remember(all) { CollectionList.alternateArtCopies(all) }
    // Each card's copies across all its printings, shown as "(3)" on its rows.
    val cardTotals = remember(all) { CollectionList.totalsByCard(all) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Collection") },
                actions = {
                    IconButton(onClick = onScan) { Icon(Icons.Filled.CameraAlt, contentDescription = "Scan cards") }
                    if (view == CollectionViewMode.LIST) Box {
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
                    if (view == CollectionViewMode.GRADED) Box {
                        IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort") }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            GradedCollection.Sort.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.title) },
                                    leadingIcon = { if (option == gradedSort) Icon(Icons.Filled.Check, contentDescription = null) },
                                    onClick = { gradedSort = option; sortMenu = false },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            ChipRow(
                options = CollectionViewMode.entries,
                selected = view,
                label = { it.title },
                onSelect = { graph.settings.setCollectionView(it ?: CollectionViewMode.LIST) },
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)
                    .semantics { contentDescription = "Collection view" },
            )
            if (view == CollectionViewMode.BINDER) {
                BinderContent(all, onOpenCard)
                return@Column
            }
            if (view == CollectionViewMode.GRADED) {
                GradedCollectionContent(all, gradedSort, graph.cards, onOpenCard)
                return@Column
            }
            if (owned != null && all.isEmpty()) {
                EmptyState("Your collection is empty", "Open any card in Browse and add the copies you own.")
                return@Column
            }
            // Keyboard: arrows mark a row, Enter opens it, + / − step its copies, Ctrl+F searches.
            val list = rememberLazyListState()
            val search = remember { FocusRequester() }
            val open = { row: CollectionRow ->
                onOpenCard(row.card.id, row.printing.takeIf { row.isAlternateArt }, rows.map { it.card.id }.distinct())
            }
            val adjust = { row: CollectionRow, delta: Int ->
                scope.launch {
                    writes.withLock {
                        val entry = row.gradedEntry
                        if (entry == null) graph.cards.adjustOwnedQuantity(row.card, delta, row.printing)
                        // A slab with a cert number is one of a kind.
                        else if (delta < 0 || row.grading?.certNumber == null) graph.cards.updateOwnedCard(entry, row.quantity + delta)
                    }
                }
            }
            val cursor = rememberListCursor(
                ids = { rows.map { it.key } },
                reveal = { list.reveal(it) },
                onOpen = { open(rows[it]) },
                onStep = { index, delta -> adjust(rows[index], delta) },
            )
            PageKeys(cursor::onKey)
            SearchShortcut { search.requestFocus() }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search your collection") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).searchFieldKeys(search, onDown = cursor::start),
            )
            ChipRow(
                options = PrintingFilter.entries,
                selected = printingFilter,
                label = { it.title },
                onSelect = { printingFilter = it ?: PrintingFilter.ALL },
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp)
                    .semantics { contentDescription = "Show printings" },
            )
            RarityChips(ownedRarities, rarities, { rarities = it }, Modifier.padding(horizontal = 16.dp).padding(top = 4.dp))
            val alt = if (altCopies > 0) " · $altCopies alternate art" else ""
            Text("$unique unique cards · $copies copies$alt", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp, 4.dp, 16.dp, 8.dp))
            if (rows.isEmpty()) EmptyState("No owned cards match")
            LazyColumn(state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
                items(rows, key = { it.key }) { row ->
                    val total = cardTotals[row.card.id]
                    CollectionRowItem(
                        row,
                        // Only when the card is owned in other printings too: otherwise it would repeat the quantity.
                        total = total?.takeIf { it != row.quantity },
                        onOpen = { open(row) },
                        onAdjust = { delta -> adjust(row, delta) },
                        modifier = Modifier.keyCursor(cursor.id == row.key),
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun CollectionRowItem(row: CollectionRow, total: Int?, onOpen: () -> Unit, onAdjust: (Int) -> Unit, modifier: Modifier = Modifier) {
    val card = row.card
    val printingLabel = if (row.isAlternateArt) card.printingLabel(row.printing) else null
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
            GradedCardImage(card, 40.dp, row.printing, row.grading, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(card.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorDots(card.colors)
                    Spacer(Modifier.width(4.dp))
                    row.grading?.let { GradeBadge(it); Spacer(Modifier.width(4.dp)) }
                    Text(listOfNotNull(row.printing, card.rarity, printingLabel).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        QuantityStepper(
            value = row.quantity,
            label = row.grading?.let { "${card.name} ${it.badge}" } ?: printingLabel?.let { "${card.name} ($it)" } ?: card.name,
            onDecrement = { onAdjust(-1) },
            onIncrement = { onAdjust(1) },
            total = total,
        )
    }
}
