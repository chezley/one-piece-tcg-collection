@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.BanList
import com.chezley.onepiecetcg.domain.DeckFormat
import com.chezley.onepiecetcg.domain.DeckRules
import com.chezley.onepiecetcg.domain.Legal
import com.chezley.onepiecetcg.domain.TournamentEvent
import com.chezley.onepiecetcg.domain.TournamentGroup
import com.chezley.onepiecetcg.domain.TournamentStanding
import com.chezley.onepiecetcg.domain.Tournaments
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.CreditText
import com.chezley.onepiecetcg.ui.components.EmptyState
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * "Tournaments" tab: recent official Bandai events, ChinoizeCups, big online
 * events and community events; each published decklist can be imported into
 * Decks. Same screens as web/src/pages/TournamentsPage.tsx and iOS
 * Views/TournamentsView.swift.
 */

/** The catalog by card ID, for Leader names and art. */
@Composable
private fun rememberCatalog(): Map<String, Card> {
    val graph = AppGraph.get(LocalContext.current)
    val cards by remember { graph.cards.observeCards().map { list -> list.associateBy { it.id } } }.collectAsState(initial = emptyMap())
    return cards
}

private fun eventSummary(e: TournamentEvent): String =
    (listOf(formatDay(e.date), Tournaments.kindLabel(e.kind)) + listOfNotNull(e.format, e.players?.let { "$it players" })).joinToString(" · ")

@Composable
private fun SmallCard(card: Card?, width: androidx.compose.ui.unit.Dp) {
    if (card != null) CardImage(card, width = width, contentDescription = null) else Spacer(Modifier.width(width))
}

@Composable
fun TournamentsScreen(onOpenEvent: (String) -> Unit, modifier: Modifier = Modifier) {
    val store = AppGraph.get(LocalContext.current).tournaments
    val catalog = rememberCatalog()
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf(TournamentGroup.ALL) }
    val format = Tournaments.currentFormat(store.dataset.events)
    val formatEvents = Tournaments.eventsInFormat(store.dataset.events, format)
    val events = Tournaments.filter(formatEvents, group, query) { catalog[it]?.name }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Scaffold(modifier = modifier, topBar = { TopAppBar(title = { Text("Tournaments") }) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                OutlinedTextField(query, { query = it }, placeholder = { Text("Event, country, player or Leader") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp, 8.dp)) {
                    TournamentGroup.entries.forEachIndexed { i, g ->
                        SegmentedButton(group == g, { group = g }, SegmentedButtonDefaults.itemShape(i, TournamentGroup.entries.size)) {
                            Text(g.label, maxLines = 1)
                        }
                    }
                }
            }
            when {
                formatEvents.isEmpty() -> item { EmptyState("No tournament results yet", "The daily refresh adds official Bandai events and ChinoizeCups.") }
                events.isEmpty() -> item { EmptyState("No results for \"$query\"", "Try a different search or event type.") }
                else -> {
                    items(events, key = { it.id }) { event ->
                        val winner = Tournaments.winner(event)
                        val leader = winner?.let { catalog[it.leader] }
                        val lists = Tournaments.listCount(event)
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpenEvent(event.id) }.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SmallCard(leader, 40.dp)
                            Column(Modifier.weight(1f)) {
                                Text("${Tournaments.flagEmoji(event.country)} ${event.name}".trim(), style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(eventSummary(event), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1)
                                if (winner != null) {
                                    Text("🏆 ${winner.player} · ${leader?.name ?: winner.leader}", style = MaterialTheme.typography.bodySmall,
                                        color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Text(if (lists > 0) "$lists lists" else "Leaders only", style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                        HorizontalDivider()
                    }
                    item {
                        Text(
                            (format?.let { "Only events played in the current format ($it) are shown. " } ?: "") +
                                "Results from Limitless TCG, OPTCG.GG and Bandai TCG+: official events (Japan's included), store-run Regionals and community events with the top players' decklists; ChinoizeCups often publish only each player's Leader. Open an event to see its decklists and import one into your decks.",
                            style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(16.dp),
                        )
                        CreditText(Legal.Credits.TOURNAMENTS, Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun BackScaffold(title: String, onBack: () -> Unit, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        })
    }, content = content)
}

/** One event's top placings; tapping a placing with a list opens it. */
@Composable
fun TournamentDetailScreen(eventId: String, onBack: () -> Unit, onOpenList: (Int) -> Unit) {
    val store = AppGraph.get(LocalContext.current).tournaments
    val event = store.dataset.events.firstOrNull { it.id == eventId } ?: return
    val catalog = rememberCatalog()
    val uri = LocalUriHandler.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    BackScaffold(event.name, onBack) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            item {
                Text("${Tournaments.flagEmoji(event.country)} ${eventSummary(event)}".trim(), style = MaterialTheme.typography.labelMedium,
                    color = muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            itemsIndexed(event.standings) { index, standing ->
                val leader = catalog[standing.leader]
                Row(
                    Modifier.fillMaxWidth().then(if (standing.hasList) Modifier.clickable { onOpenList(index) } else Modifier)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(Tournaments.placeLabel(standing.place), style = MaterialTheme.typography.bodyMedium, color = muted,
                        textAlign = TextAlign.End, modifier = Modifier.width(40.dp))
                    SmallCard(leader, 34.dp)
                    Column(Modifier.weight(1f)) {
                        Text(standing.player, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(leader?.name ?: standing.leader, standing.record?.let(Tournaments::recordLabel)).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1)
                    }
                    if (!standing.hasList) Text("No list", style = MaterialTheme.typography.bodySmall, color = muted)
                }
                HorizontalDivider()
            }
            item {
                TextButton(onClick = { uri.openUri(event.url) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("Full results on ${Tournaments.sourceName(event.url)}")
                }
            }
        }
    }
}

private val CATEGORY_ORDER = listOf("Character", "Event", "Stage")

/** A placing's decklist, with "Import to my decks", which asks whether it becomes a Competitive or a Casual deck (same as web and iOS). */
@Composable
fun DecklistScreen(eventId: String, standingIndex: Int, onBack: () -> Unit, onOpenDeck: (String) -> Unit, onOpenCard: (String) -> Unit) {
    val graph = AppGraph.get(LocalContext.current)
    val event = graph.tournaments.dataset.events.firstOrNull { it.id == eventId } ?: return
    val standing: TournamentStanding = event.standings.getOrNull(standingIndex) ?: return
    val catalog = rememberCatalog()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val leader = catalog[standing.leader]
    val result = if (catalog.isEmpty()) null else Tournaments.deckImport(standing) { catalog[it] }
    val skipped = result?.let { DeckRules.totalCards(it.skipped) } ?: 0
    val entries = standing.cards.orEmpty().entries.map { Triple(it.key, it.value, catalog[it.key]) }.sortedWith(
        compareBy<Triple<String, Int, Card?>>({ CATEGORY_ORDER.indexOf(it.third?.type ?: "").let { i -> if (i < 0) 9 else i } },
            { it.third?.cost ?: 99 }, { it.first }),
    )
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    BackScaffold(standing.player, onBack) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SmallCard(leader, 44.dp)
                    Column {
                        Text(leader?.name ?: standing.leader, style = MaterialTheme.typography.titleMedium)
                        Text("${standing.player} · ${Tournaments.placeLabel(standing.place)} ${event.name}", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
            }
            item {
                Button(
                    enabled = result != null && leader != null,
                    onClick = { choosing = true },
                    modifier = Modifier.padding(top = 8.dp).fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Import to my decks")
                }
                Text("${DeckRules.totalCards(standing.cards.orEmpty())} cards + Leader" +
                    if (skipped > 0) " · $skipped can't be imported (not in the card list yet or against deck rules)" else "",
                    style = MaterialTheme.typography.bodySmall, color = muted)
            }
            item { Text("Main deck", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp)) }
            items(entries, key = { it.first }) { (id, count, card) ->
                Row(
                    Modifier.fillMaxWidth().then(if (card != null) Modifier.clickable { onOpenCard(id) } else Modifier).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("$count×", fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.width(30.dp))
                    SmallCard(card, 30.dp)
                    Column(Modifier.weight(1f)) {
                        Text(card?.name ?: "$id (not in the card list yet)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(id, card?.type, card?.cost?.toString()).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
            }
        }
    }
    if (choosing && result != null && leader != null) {
        val cardIds = result.cards.filterValues { it > 0 }.keys
        fun importAs(format: DeckFormat) {
            choosing = false
            scope.launch {
                val imported = runCatching { graph.decks.importDeck(Tournaments.importedDeckName(event, standing, leader.name), leader, result.cards, format) }
                // Navigation must run on the main thread, whichever thread Room resumed on.
                withContext(Dispatchers.Main) {
                    imported.onSuccess { onOpenDeck(it.id) }.onFailure { error = it.message ?: "Something went wrong." }
                }
            }
        }
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Import to which decks?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // A list that breaks the ban list or Standard rotation can only be Casual: Competitive is left out and the reason shown.
                    Text(BanList.importRefusal(DeckFormat.TOURNAMENT, result.leaderId, cardIds) ?: "Competitive follows the ban list and Standard rotation. Casual allows anything.")
                    DeckFormat.entries.filter { BanList.importRefusal(it, result.leaderId, cardIds) == null }.forEach { format ->
                        Button(onClick = { importAs(format) }, modifier = Modifier.fillMaxWidth()) { Text(format.title) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        )
    }
    error?.let {
        AlertDialog(onDismissRequest = { error = null }, title = { Text("Couldn't import deck") }, text = { Text(it) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } })
    }
}
