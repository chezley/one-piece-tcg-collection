@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.decks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.Deck
import com.chezley.onepiecetcg.domain.DeckRules
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.ColorDots
import com.chezley.onepiecetcg.ui.components.EmptyState
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.saveable.rememberSaveable
import com.chezley.onepiecetcg.domain.BanList
import com.chezley.onepiecetcg.domain.DeckFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Decks" tab: the user's decks and the entry point for a new one (pick a Leader first).
 * Decks are split in two tabs, like the website and iOS: Competitive decks follow the ban
 * list, Casual decks only warn about it (see [DeckFormat]).
 */
@Composable
fun DecksScreen(
    onOpenDeck: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenMatchups: () -> Unit = {},
    onOpenMyGames: () -> Unit = {},
) {
    val graph = AppGraph.get(LocalContext.current)
    val decks by remember { graph.decks.observeDecks() }.collectAsState(initial = null)
    var picking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Deck?>(null) }
    var format by rememberSaveable { mutableStateOf(DeckFormat.TOURNAMENT) }
    val shown = decks.orEmpty().filter { it.format == format }
    val scope = rememberCoroutineScope()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text("Decks") }, actions = {
                androidx.compose.material3.TextButton(onClick = onOpenMatchups) { Text("Matchups") }
                androidx.compose.material3.TextButton(onClick = onOpenMyGames) { Text("My games") }
            })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { picking = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New deck") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                DeckFormat.entries.forEachIndexed { i, f ->
                    SegmentedButton(format == f, { format = f }, SegmentedButtonDefaults.itemShape(i, DeckFormat.entries.size)) {
                        Text("${f.title} (${decks.orEmpty().count { it.format == f }})")
                    }
                }
            }
            Text(
                if (format == DeckFormat.TOURNAMENT) "Competitive decks follow the official ban list and Standard rotation: banned cards, banned pairs and rotated-out cards can't be added."
                else "Casual decks are for fun: anything goes, and banned or rotated-out cards only show a warning.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (decks != null && shown.isEmpty()) EmptyState("No ${format.title.lowercase()} decks yet", "Pick a Leader to start a 50-card deck.")
            LazyColumn {
                items(shown, key = { it.id }) { deck ->
                    val leader by produceState<Card?>(null, deck.leaderId) { value = deck.leaderId?.let { graph.cards.fetchCard(it) } }
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenDeck(deck.id) }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        leader?.let { CardImage(it, width = 40.dp, contentDescription = null) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(deck.name, fontWeight = FontWeight.SemiBold)
                                BanList.violationLabel(BanList.violations(deck.leaderId, deck.cards.keys))?.let { issue ->
                                    Spacer(Modifier.width(6.dp)); RedBadge("$issue cards")
                                }
                            }
                            leader?.let {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ColorDots(it.colors)
                                    Spacer(Modifier.width(4.dp))
                                    Text("${it.id} · ${it.colors.joinToString("/")}", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        val complete = deck.mainDeckCount == DeckRules.MAIN_DECK_SIZE
                        Text("${deck.mainDeckCount}/${DeckRules.MAIN_DECK_SIZE}",
                            color = if (complete) Color(0xFF1F8A4C) else MaterialTheme.colorScheme.onSurfaceVariant)
                        IconButton(onClick = { deleting = deck }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete ${deck.name}") }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    if (picking) {
        LeaderPickerDialog(
            onDismiss = { picking = false },
            refusal = { leader ->
                BanList.refusal(format, leader.id, null, emptyList())?.let { (BanList.violationLabel(listOf(it)) ?: "Banned") to BanList.describeRefusal(it) }
            },
        ) { leader ->
            picking = false
            scope.launch {
                val deck = graph.decks.createDeck(leader, format)
                withContext(Dispatchers.Main) { onOpenDeck(deck.id) } // navigation must run on the main thread
            }
        }
    }
    deleting?.let { deck ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"${deck.name}\"?") },
            confirmButton = {
                TextButton(onClick = { deleting = null; scope.launch { graph.decks.deleteDeck(deck.id) } }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
