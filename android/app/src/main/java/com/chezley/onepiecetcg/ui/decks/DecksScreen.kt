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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Decks" tab: the user's decks and the entry point for a new one (pick a Leader first). */
@Composable
fun DecksScreen(onOpenDeck: (String) -> Unit, modifier: Modifier = Modifier, onOpenMatchups: () -> Unit = {}) {
    val graph = AppGraph.get(LocalContext.current)
    val decks by remember { graph.decks.observeDecks() }.collectAsState(initial = null)
    var picking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Deck?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text("Decks") }, actions = { androidx.compose.material3.TextButton(onClick = onOpenMatchups) { Text("Matchups") } })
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
            if (decks?.isEmpty() == true) EmptyState("No decks yet", "Pick a Leader to start a 50-card deck.")
            LazyColumn {
                items(decks.orEmpty(), key = { it.id }) { deck ->
                    val leader by produceState<Card?>(null, deck.leaderId) { value = deck.leaderId?.let { graph.cards.fetchCard(it) } }
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenDeck(deck.id) }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        leader?.let { CardImage(it, width = 40.dp, contentDescription = null) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(deck.name, fontWeight = FontWeight.SemiBold)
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
        LeaderPickerDialog(onDismiss = { picking = false }) { leader ->
            picking = false
            scope.launch {
                val deck = graph.decks.createDeck(leader)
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
