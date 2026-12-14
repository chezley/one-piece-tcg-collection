@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.chezley.onepiecetcg.ui.decks

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.Deck
import com.chezley.onepiecetcg.domain.DateRange
import com.chezley.onepiecetcg.domain.GameLog
import com.chezley.onepiecetcg.domain.MatchupSplit
import com.chezley.onepiecetcg.domain.Matchups
import com.chezley.onepiecetcg.domain.Venue
import com.chezley.onepiecetcg.domain.Verdict
import com.chezley.onepiecetcg.domain.percent
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.DropdownField
import com.chezley.onepiecetcg.ui.components.EmptyState
import kotlinx.coroutines.flow.map
import java.time.LocalDate

private val Good = Color(0xFF1F8A4C)
private val Bad = Color(0xFFC62828)

/**
 * My games (ticket #129): log games by hand and compare your matchups with the meta.
 * Same screen as web/src/pages/MyGamesPage.tsx and iOS MyGamesView.
 */
@Composable
fun MyGamesScreen(onBack: () -> Unit) {
    val graph = AppGraph.get(LocalContext.current)
    val dataset = graph.playRates.dataset
    val games by graph.gameLog.games.collectAsState()
    val decks by remember { graph.decks.observeDecks() }.collectAsState(initial = emptyList())
    val catalog by remember { graph.cards.observeCards().map { l -> l.associateBy { it.id } } }.collectAsState(initial = emptyMap())
    var logging by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var deckFilter by rememberSaveable { mutableStateOf("") }
    var range by rememberSaveable { mutableStateOf(DateRange.ALL) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    fun name(id: String) = catalog[id]?.name ?: id

    val filtered = GameLog.filter(
        games, deckId = deckFilter.ifEmpty { null },
        from = GameLog.rangeStart(range, LocalDate.now().toString(), dataset.from),
    )
    val record = GameLog.record(filtered)
    val rows = GameLog.myMatchups(filtered, dataset)
    val severalLeaders = filtered.map { it.leaderId }.toSet().size > 1
    val deckNames = decks.associate { it.id to it.name }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("My games") }, navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { logging = true }, icon = { Icon(Icons.Filled.Add, contentDescription = null) }, text = { Text("Log a game") })
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (games.isEmpty()) {
                item { EmptyState("No games logged yet", "Log your games from locals, Regionals or OPTCGSim to see your win rate per matchup next to the meta's.") }
            } else {
                item {
                    val loggedDecks = decks.filter { d -> games.any { it.deckId == d.id } }
                    DropdownField("Deck", listOf("" to "All decks") + loggedDecks.map { it.id to it.name }, deckFilter, { deckFilter = it })
                }
                item {
                    val ranges = DateRange.entries.filter { it != DateRange.SET || dataset.from.isNotEmpty() }
                    DropdownField("Dates", ranges.map { it to if (it == DateRange.SET && dataset.set != null) "This set (${dataset.set})" else it.label }, range, { range = it })
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Stat("Games", "${record.overall.games} (${record.overall.wins}–${record.overall.games - record.overall.wins})")
                        Stat("Win rate", record.overall.winRate?.let(::percent) ?: "–")
                        Stat("Going first", record.first.winRate?.let { "${percent(it)} of ${record.first.games}" } ?: "–")
                        Stat("Going second", record.second.winRate?.let { "${percent(it)} of ${record.second.games}" } ?: "–")
                    }
                }
                if (rows.isNotEmpty()) {
                    item { Text("My matchups", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
                    item {
                        Row(Modifier.fillMaxWidth()) {
                            Text("vs", Modifier.weight(2f), style = MaterialTheme.typography.labelMedium, color = muted)
                            listOf("You", "Meta", "You vs meta").forEach {
                                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        }
                        HorizontalDivider()
                    }
                    items(rows, key = { "${it.leaderId}|${it.opponentId}" }) { row ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(2f), verticalAlignment = Alignment.CenterVertically) {
                                catalog[row.opponentId]?.let { CardImage(it, width = 24.dp, contentDescription = null) }
                                Spacer(Modifier.width(6.dp))
                                Column {
                                    if (severalLeaders) Text("${name(row.leaderId)} vs", style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(name(row.opponentId), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            RateCell(row.record.overall, GameLog.MIN_MY_GAMES, Modifier.weight(1f))
                            RateCell(row.meta, GameLog.MIN_META_GAMES, Modifier.weight(1f))
                            Text(
                                row.verdict?.label ?: "–", Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                style = MaterialTheme.typography.bodySmall,
                                color = when (row.verdict) { Verdict.BETTER -> Good; Verdict.WORSE -> Bad; else -> muted },
                            )
                        }
                    }
                    item {
                        Text(
                            "Meta: the same Leaders' games in this set's tournaments and OPTCGSim events (Matchups). Better or worse: at least ${(GameLog.VERDICT_MARGIN * 100).toInt()} points apart, once you have ${GameLog.MIN_MY_GAMES} games and the meta ${GameLog.MIN_META_GAMES}.",
                            style = MaterialTheme.typography.bodySmall, color = muted,
                        )
                    }
                }
                item { Text("Games", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
                if (filtered.isEmpty()) item { Text("No games for these filters.", color = muted) }
                items(filtered, key = { it.id }) { game ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp).background(if (game.won) Good else Bad, CircleShape), contentAlignment = Alignment.Center) {
                            Text(if (game.won) "W" else "L", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${name(game.leaderId)} vs ${name(game.opponentId)}", fontWeight = FontWeight.SemiBold)
                            Text(
                                listOfNotNull(game.date, if (game.wentFirst) "First" else "Second", Venue.from(game.venue).label, game.deckId?.let { deckNames[it] })
                                    .joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = muted,
                            )
                            game.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                        IconButton(onClick = { deleting = game.id }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete game") }
                    }
                    HorizontalDivider()
                }
            }
            item {
                Text("Games are saved on this device and in your backup file. OPTCGSim has no way to export your games, so log them here by hand.",
                    style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }

    if (logging) LogGameDialog(decks = decks.filter { it.leaderId != null }, catalog = catalog, onDismiss = { logging = false })

    deleting?.let { id ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this game?") },
            confirmButton = {
                TextButton(onClick = { graph.gameLog.delete(id); deleting = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

/** A win rate and its games; faded under [lowBelow] games. */
@Composable
private fun RateCell(split: MatchupSplit?, lowBelow: Int, modifier: Modifier = Modifier) {
    val rate = split?.winRate
    val games = split?.games ?: 0
    Column(
        modifier.alpha(if (rate != null && games < lowBelow) 0.5f else 1f)
            .semantics { contentDescription = if (rate == null) "No data" else "${percent(rate)} in $games games" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (rate == null) {
            Text("–", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(percent(rate), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall,
                color = if (rate >= 0.55) Good else if (rate <= 0.45) Bad else MaterialTheme.colorScheme.onSurface)
            Text("$games", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The form: deck (remembered), opponent's Leader, won/lost, first/second, where, date, note. */
@Composable
private fun LogGameDialog(decks: List<Deck>, catalog: Map<String, Card>, onDismiss: () -> Unit) {
    val graph = AppGraph.get(LocalContext.current)
    val games = graph.gameLog.games.value
    val last = remember { GameLog.lastLogged(games) }
    // Start from the deck and venue of the last game logged.
    var deckId by remember {
        mutableStateOf(last?.deckId?.takeIf { id -> decks.any { it.id == id } } ?: if (last != null && last.deckId == null) "" else decks.firstOrNull()?.id.orEmpty())
    }
    var ownLeader by remember { mutableStateOf(last?.takeIf { it.deckId == null }?.leaderId) }
    var opponent by remember { mutableStateOf<String?>(null) }
    var won by remember { mutableStateOf<Boolean?>(null) }
    var wentFirst by remember { mutableStateOf<Boolean?>(null) }
    var venue by remember { mutableStateOf(last?.let { Venue.from(it.venue) } ?: Venue.LOCALS) }
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var note by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf<String?>(null) } // "own" | "opponent"
    val meta = remember { Matchups.metaLeaders(graph.playRates.dataset) }

    val deck = decks.firstOrNull { it.id == deckId }
    val leaderId = deck?.leaderId ?: ownLeader
    val dateOk = GameLog.isDay(date) && runCatching { LocalDate.parse(date) }.isSuccess
    val ready = leaderId != null && opponent != null && won != null && wentFirst != null && dateOk

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log a game") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    DropdownField(
                        "Your deck",
                        decks.map { it.id to it.name } + ("" to (ownLeader?.let { "${catalog[it]?.name ?: it} (no saved deck)" } ?: "No saved deck")),
                        deckId, { deckId = it },
                    )
                    TextButton(onClick = { picking = "own" }) { Text("Another Leader…") }
                }
                item {
                    Text("Opponent's Leader", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        meta.forEach { l ->
                            val card = catalog[l.id]
                            val selected = opponent == l.id
                            Box(
                                Modifier
                                    .border(BorderStroke(3.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent), RoundedCornerShape(6.dp))
                                    .padding(3.dp)
                                    .clickable { opponent = l.id }
                                    .semantics { this.selected = selected; contentDescription = card?.name ?: l.id },
                            ) {
                                if (card != null) CardImage(card, width = 36.dp, contentDescription = null) else Text(l.id, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    OutlinedButton(onClick = { picking = "opponent" }) { Text("Other…") }
                    opponent?.let { Text("vs ${catalog[it]?.name ?: it} ($it)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                item {
                    Choice(listOf(true to "Won", false to "Lost"), won) { won = it }
                }
                item {
                    Choice(listOf(true to "Went first", false to "Went second"), wentFirst) { wentFirst = it }
                }
                item {
                    Choice(Venue.entries.map { it to it.label }, venue) { venue = it }
                }
                item {
                    OutlinedTextField(date, { date = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, isError = !dateOk,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                item {
                    OutlinedTextField(note, { note = it.take(GameLog.MAX_NOTE_LENGTH) }, label = { Text("Note (optional)") })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ready, onClick = {
                graph.gameLog.log(date, leaderId!!, deck?.id, opponent!!, won!!, wentFirst!!, venue, note)
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    picking?.let { target ->
        LeaderPickerDialog(onDismiss = { picking = null }) { leader ->
            if (target == "own") {
                ownLeader = leader.id
                deckId = ""
            } else {
                opponent = leader.id
            }
            picking = null
        }
    }
}

@Composable
private fun <T> Choice(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(selected == value, { onSelect(value) }, SegmentedButtonDefaults.itemShape(i, options.size)) {
                Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
