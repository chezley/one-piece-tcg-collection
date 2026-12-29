@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)


package com.chezley.onepiecetcg.ui.decks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.DeckDiff
import com.chezley.onepiecetcg.domain.DeckHealth
import com.chezley.onepiecetcg.domain.DeckRules
import com.chezley.onepiecetcg.domain.HandOdds
import com.chezley.onepiecetcg.domain.MatchupPrep
import com.chezley.onepiecetcg.domain.MatchupSplit
import com.chezley.onepiecetcg.domain.Matchups
import com.chezley.onepiecetcg.domain.TournamentEvent
import com.chezley.onepiecetcg.domain.TournamentStanding
import com.chezley.onepiecetcg.domain.Tournaments
import com.chezley.onepiecetcg.domain.healthCard
import com.chezley.onepiecetcg.domain.percent
import com.chezley.onepiecetcg.domain.prepCard
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.DropdownField
import kotlinx.coroutines.flow.map
import kotlin.math.abs
import kotlin.random.Random

/*
 * The deck builder's tools: Test hand (HandOdds), Matchup prep (MatchupPrep),
 * Health check (DeckHealth) and Compare with tournament lists (DeckDiff). Same
 * screens as the website's TestHand / MatchupPrep / HealthCheck / DeckDiff and
 * iOS TestHandView / MatchupPrepView / HealthCheckView / DeckDiffView.
 */

private val GOOD = Color(0xFF1F8A4C)
private val BAD = Color(0xFFC62828)

/** A full-screen sheet with a "Done" button. */
@Composable
private fun ToolSheet(
    title: String,
    onDismiss: () -> Unit,
    /** Keyboard keys of the sheet (its window gets them, not MainActivity): returns whether it used the key. */
    onKey: ((KeyEvent) -> Boolean)? = null,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val focus = remember { FocusRequester() }
        val keys = if (onKey == null) Modifier else Modifier.onKeyEvent(onKey).focusRequester(focus).focusable()
        if (onKey != null) LaunchedEffect(Unit) { focus.requestFocus() }
        Scaffold(modifier = keys, topBar = {
            TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = { TextButton(onClick = onDismiss) { Text("Done") } })
        }) { padding ->
            LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)

// Test hand

/** What the odds panel counts: a built-in group, the player's own group, or one card. */
private sealed interface Target {
    data class Group(val group: HandOdds.Group) : Target
    data object Custom : Target
    data class One(val id: String) : Target
}

private fun newRandom() = HandOdds.SeededRandom(Random.nextInt().toUInt())

/**
 * Deals a random opening hand from the deck, with one mulligan and draws
 * through turns 1–3, and shows the exact odds of seeing a card or a group of cards.
 */
@Composable
fun TestHandSheet(leader: Card?, lines: List<Pair<Card, Int>>, onDismiss: () -> Unit) {
    val life = leader?.life ?: HandOdds.DEFAULT_LIFE
    val cards = remember(lines) { lines.associate { it.first.id to it.second } }
    val byId = remember(lines) { lines.associate { it.first.id to it.first } }
    val deckSize = lines.sumOf { it.second }
    var goingFirst by remember { mutableStateOf(true) }
    // One random sequence per dealt hand: the mulligan continues it.
    var random by remember { mutableStateOf(newRandom()) }
    var hand by remember { mutableStateOf(HandOdds.dealHand(cards, random, true, life)) }
    var target by remember { mutableStateOf<Target>(Target.Group(HandOdds.Group.COST2)) }
    var custom by remember { mutableStateOf(setOf<String>()) }

    fun deal(first: Boolean = goingFirst) {
        random = newRandom()
        hand = HandOdds.dealHand(cards, random, first, life)
    }

    val oddsLines = lines.map { (c, n) -> HandOdds.OddsCard(c.id, c.cost, c.effect) to n }
    val hits = HandOdds.copiesWhere(oddsLines) { card ->
        when (val t = target) {
            is Target.Group -> HandOdds.inGroup(t.group, card)
            Target.Custom -> card.id in custom
            is Target.One -> card.id == t.id
        }
    }
    val status = if (hand.turn == 0) (if (hand.mulliganed) "Opening hand · after mulligan" else "Opening hand") else "Turn ${hand.turn}"
    val drawLabel = when {
        !hand.canDraw -> "Turn ${HandOdds.LAST_TURN} reached"
        hand.turn == 0 && goingFirst -> "Turn 1 (no draw)"
        else -> "Draw · turn ${hand.turn + 1}"
    }
    val left = maxOf(0, deckSize - hand.opening.size - life - hand.drawn.size)

    val shortcutsOn by AppGraph.get(LocalContext.current).settings.shortcutsEnabled.collectAsState()
    // Keyboard: n deals a new hand.
    val onKey = { event: KeyEvent ->
        val isNew = shortcutsOn && event.key == Key.N && event.type == KeyEventType.KeyDown &&
            !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed
        if (isNew) deal()
        isNew
    }

    ToolSheet("Test hand", onDismiss, onKey) {
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(true to "Going first", false to "Going second").forEachIndexed { i, (first, label) ->
                    SegmentedButton(goingFirst == first, { goingFirst = first; deal(first) }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
                }
            }
        }
        item {
            Text(status, style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 8.dp)) {
                hand.opening.forEach { HandCard(byId[it], null) }
                hand.drawn.forEachIndexed { i, id -> HandCard(byId[id], "Turn ${if (goingFirst) i + 2 else i + 1}") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { deal() }) { Text("New hand") }
                OutlinedButton(onClick = { hand = HandOdds.mulligan(hand, random) }, enabled = hand.canMulligan) { Text("Mulligan") }
            }
            OutlinedButton(onClick = { hand = HandOdds.nextTurn(hand) }, enabled = hand.canDraw) { Text(drawLabel) }
            Caption("$life Life cards set aside · $left left in deck")
        }
        item {
            Text("Draw odds", style = MaterialTheme.typography.titleMedium)
            val options: List<Pair<Target, String>> = HandOdds.Group.entries.map { Target.Group(it) to it.title } +
                (Target.Custom to "Your group (${custom.size} ${if (custom.size == 1) "card" else "cards"})") +
                lines.map { (c, n) -> Target.One(c.id) to "$n× ${c.name} (${c.id})" }
            DropdownField("Chance to see at least one", options, target, { target = it })
            Spacer(Modifier.height(8.dp))
            val rows = HandOdds.oddsTable(deckSize, hits, goingFirst)
            OddsRowView("When", "Seen", "No mulligan", "With mulligan", header = true)
            rows.forEach { OddsRowView(it.label, "${it.seen}", HandOdds.formatOdds(it.noMulligan), HandOdds.formatOdds(it.withMulligan)) }
            Caption("$hits of $deckSize cards · ${if (goingFirst) "going first" else "going second"} · with a mulligan means you redraw any hand without one.")
        }
        item { Text("Your group: tick cards", style = MaterialTheme.typography.titleMedium) }
        items(lines, key = { it.first.id }) { (card, n) ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    custom = if (card.id in custom) custom - card.id else custom + card.id
                    target = Target.Custom
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("$n× ${card.name}", style = MaterialTheme.typography.bodyMedium)
                    Caption(card.cost?.let { "${card.id} · Cost $it" } ?: card.id)
                }
                Checkbox(checked = card.id in custom, onCheckedChange = null)
            }
        }
    }
}

@Composable
private fun OddsRowView(a: String, b: String, c: String, d: String, header: Boolean = false) {
    val style = if (header) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyMedium
    val color = if (header) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    val bold = if (header) FontWeight.SemiBold else FontWeight.Bold
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(a, style = style, color = color, modifier = Modifier.weight(1.4f))
        Text(b, style = style, color = color, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
        Text(c, style = style, color = color, fontWeight = bold, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        Text(d, style = style, color = color, fontWeight = bold, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

/** One card of the sample hand, with the turn it was drawn on. */
@Composable
private fun HandCard(card: Card?, note: String?) {
    card ?: return
    Column(Modifier.width(60.dp).semantics(mergeDescendants = true) {}) {
        CardImage(card, width = 60.dp, contentDescription = null)
        note?.let { Text(it, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }
        Text(card.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// Health check

/** The whole catalog by ID (tournament lists name cards the deck doesn't hold). */
@Composable
private fun rememberCatalog(): Map<String, Card> {
    val graph = AppGraph.get(LocalContext.current)
    val cards by remember { graph.cards.observeCards().map { list -> list.associateBy { it.id } } }.collectAsState(initial = emptyMap())
    return cards
}

/**
 * The deck's cost curve, counters, Triggers, Blockers and card types next to
 * the average tournament list for the same Leader, with notes where it is far off.
 */
@Composable
fun HealthCheckSheet(leaderId: String?, cards: Map<String, Int>, onDismiss: () -> Unit) {
    val catalog = rememberCatalog()
    val events = AppGraph.get(LocalContext.current).tournaments.dataset.events
    val lookup: (String) -> DeckHealth.HealthCard? = { catalog[it]?.healthCard }
    val deck = remember(cards, catalog) { DeckHealth.metrics(cards, lookup) }
    val bench = remember(leaderId, catalog) { leaderId?.let { DeckHealth.benchmark(events, it, lookup) } }
    val notes = bench?.let { DeckHealth.notes(deck, it) }.orEmpty()
    val avg = bench?.metrics
    val ref = if (bench?.topCut == true) "top-8 list" else "tournament list"
    var summary = if (bench != null)
        "Compared with the average of ${bench.lists} ${if (bench.topCut) "top-8" else "tournament"} ${if (bench.lists == 1) "list" else "lists"} for this Leader."
    else "No tournament decklists for this Leader yet, so this shows your deck’s own numbers only."
    val count = deck.cards.toInt()
    if (count < DeckRules.MAIN_DECK_SIZE) summary += " Your deck has $count/${DeckRules.MAIN_DECK_SIZE} cards so far."

    ToolSheet("Health check", onDismiss) {
        item {
            Caption(summary)
            if (bench != null) {
                if (notes.isEmpty()) Text("✓ Close to the average $ref on every count.", color = GOOD, modifier = Modifier.padding(top = 8.dp))
                notes.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
            }
        }
        item {
            Text("Cost curve", style = MaterialTheme.typography.titleMedium)
            val peak = maxOf(1.0, (deck.curve + avg?.curve.orEmpty()).maxOrNull() ?: 1.0)
            val height = 96.dp
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics {
                    contentDescription = "Cost curve: " + (0..DeckHealth.CURVE_MAX).joinToString(", ") {
                        "${DeckHealth.formatOne(deck.curve[it])} at cost ${DeckHealth.curveLabel(it)}"
                    }
                },
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom,
            ) {
                for (i in 0..DeckHealth.CURVE_MAX) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(DeckHealth.formatOne(deck.curve[i]), style = MaterialTheme.typography.labelSmall)
                        Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.fillMaxWidth().height(maxOf(1.dp, height * (deck.curve[i] / peak).toFloat()))
                                .clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.primary))
                            avg?.let {
                                Box(Modifier.fillMaxWidth().height(2.dp).offset(y = -height * (it.curve[i] / peak).toFloat())
                                    .background(MaterialTheme.colorScheme.outline))
                            }
                        }
                        Text(DeckHealth.curveLabel(i), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Caption("Bars: your deck, by cost (0–${DeckHealth.CURVE_MAX - 1}, then ${DeckHealth.CURVE_MAX}+)." + if (avg != null) " Lines: the average list." else "")
        }
        item {
            Row(Modifier.fillMaxWidth()) {
                Text("Metric", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1.6f))
                Text("Your deck", style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                if (avg != null) Text("Avg $ref", style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            }
            DeckHealth.METRIC_ROWS.forEach { (metric, label) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(label, modifier = Modifier.weight(1.6f))
                    Text(DeckHealth.format(metric, deck[metric]), fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    if (avg != null) Text(DeckHealth.format(metric, avg[metric]), textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

// Compare with tournament lists

/**
 * The published list for the same Leader that is closest to the deck, the
 * changes that would turn the deck into it (each one tap to apply), and the
 * staples of the Leader's top lists the deck is missing.
 */
@Composable
fun DeckDiffSheet(
    leader: Card?,
    counts: Map<String, Int>,
    onApply: (Card, Int) -> Unit,
    onOpenList: (TournamentEvent, TournamentStanding) -> Unit,
    onDismiss: () -> Unit,
) {
    val catalog = rememberCatalog()
    val events = AppGraph.get(LocalContext.current).tournaments.dataset.events
    // Ranked once when the sheet opens, so applying a change doesn't swap the list being compared.
    val ranked = remember(leader?.id) { leader?.let { DeckDiff.closestLists(events, it.id, counts) }.orEmpty() }
    var index by remember { mutableIntStateOf(0) }
    val ref = ranked.getOrNull(index)

    @Composable
    fun ChangeRow(id: String, delta: Int, detail: String) {
        val card = catalog[id]
        val n = DeckDiff.applicableCopies(id, delta, card, counts, leader)
        val reason = if (n == 0 && delta > 0) {
            if (card == null) "Not in the card list yet." else DeckRules.additionViolation(card, counts, leader)?.description
        } else null
        val name = card?.name ?: id
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (card != null) CardImage(card, width = 34.dp, contentDescription = null) else Spacer(Modifier.width(34.dp))
            Column(Modifier.weight(1f)) {
                Text(DeckDiff.changeLabel(delta, name), fontWeight = FontWeight.Bold, color = if (delta > 0) GOOD else BAD)
                Caption(detail)
                reason?.let { Caption(it) }
            }
            OutlinedButton(
                onClick = { card?.let { onApply(it, delta) } },
                enabled = n > 0 && card != null,
                modifier = Modifier.semantics { contentDescription = "Apply ${DeckDiff.changeLabel(delta, name)}" },
            ) { Text(if (n in 1 until abs(delta)) "Apply ${if (delta > 0) "+" else "−"}$n" else "Apply") }
        }
    }

    ToolSheet("Compare with tournament lists", onDismiss) {
        if (leader == null) {
            item { Caption("Choose a Leader first.") }
            return@ToolSheet
        }
        if (ref == null) {
            item { Caption("No tournament decklists for ${leader.name} yet, so there is nothing to compare with.") }
        } else {
            item {
                Text("${if (index == 0) "Closest list" else "${Tournaments.placeLabel(index + 1)} closest list"} (${index + 1} of ${ranked.size})",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(DeckDiff.listLabel(ref.event, ref.standing), style = MaterialTheme.typography.titleSmall)
                Caption(ref.standing.player)
                TextButton(onClick = { onOpenList(ref.event, ref.standing) }, contentPadding = PaddingValues(0.dp)) { Text("Open on the Tournaments page") }
                Row {
                    TextButton(onClick = { index-- }, enabled = index > 0) { Text("‹ Closer") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { index++ }, enabled = index < ranked.size - 1) { Text("Next closest ›") }
                }
                Caption("Shares ${DeckDiff.overlap(counts, ref.standing.cards.orEmpty())} of ${DeckRules.MAIN_DECK_SIZE} cards with your deck.")
            }
            item { Text("Changes", style = MaterialTheme.typography.titleMedium) }
            val lines = DeckDiff.diff(counts, ref.standing.cards.orEmpty())
            if (lines.isEmpty()) item { Text("✓ Your deck matches this list.", color = GOOD) }
            items(lines, key = { "c-" + it.id }) { ChangeRow(it.id, it.delta, "You run ${it.ours}, the list runs ${it.theirs}") }
        }
        item { Text("Staples you're missing", style = MaterialTheme.typography.titleMedium) }
        val missing = DeckDiff.missingStaples(events, leader.id, counts)
        if (missing.isEmpty()) {
            item {
                Caption(if (ranked.isEmpty()) "No top lists to find staples in."
                    else "Your deck runs every card in at least ${percent(DeckDiff.STAPLE_SHARE)} of this Leader's top lists.")
            }
        }
        items(missing, key = { "s-" + it.id }) { ChangeRow(it.id, it.copies, "In ${percent(it.share)} of top lists · usually ×${it.copies}") }
    }
}

// Matchup prep

/** A win rate and its games; green when favoured, red when not, faded when the sample is small. */
@Composable
private fun WinStat(label: String, split: MatchupSplit?, modifier: Modifier = Modifier) {
    val rate = split?.winRate
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Caption(label)
        if (split == null || rate == null) {
            Text("–", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            val low = split.games < Matchups.LOW_SAMPLE_GAMES
            val color = when {
                rate >= 0.55 -> GOOD
                rate <= 0.45 -> BAD
                else -> MaterialTheme.colorScheme.onSurface
            }
            Text(percent(rate), fontWeight = FontWeight.Bold, color = if (low) color.copy(alpha = 0.5f) else color)
            Caption("${split.games} games")
        }
    }
}

/**
 * The Leaders this deck is most likely to face, its record against each,
 * their key cards and which cards in the deck can deal with them.
 */
@Composable
fun MatchupPrepSheet(leaderId: String, cards: Map<String, Int>, onDismiss: () -> Unit) {
    val catalog = rememberCatalog()
    val dataset = AppGraph.get(LocalContext.current).playRates.dataset
    val rows = remember(leaderId, cards, catalog) {
        MatchupPrep.rows(dataset, leaderId, listOf(leaderId) + cards.keys.sorted(), { catalog[it]?.prepCard })
    }
    var expanded by remember(rows.firstOrNull()?.opponent) { mutableStateOf(rows.firstOrNull()?.opponent) }

    ToolSheet("Matchup prep", onDismiss) {
        if (rows.isEmpty()) {
            item { Caption("No play-rate data yet. The daily refresh adds tournament and OPTCGSim results.") }
            return@ToolSheet
        }
        item {
            val which = if (rows.size == MatchupPrep.OPPONENTS) "${MatchupPrep.OPPONENTS} most played" else "most played"
            Caption("The $which Leaders${dataset.set?.let { " in $it" } ?: ""}, your record against them, their key cards and the cards in this deck that can deal with each.")
        }
        rows.forEach { row ->
            val open = expanded == row.opponent
            item(key = row.opponent) {
                val opp = catalog[row.opponent]
                val overall = row.record.overall
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().clickable { expanded = if (open) null else row.opponent }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        opp?.let { CardImage(it, 36.dp, contentDescription = null) }
                        Column(Modifier.weight(1f)) {
                            Text(opp?.name ?: row.opponent, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Caption("${row.opponent} · ${percent(row.playShare)} of play")
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            val rate = overall.winRate
                            if (rate == null) Caption("No games yet") else {
                                Text("${percent(rate)} wins", style = MaterialTheme.typography.bodySmall)
                                Caption("${overall.games} games")
                            }
                        }
                        Text(if (open) "▾" else "▸", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (open) {
                        if (row.record.first != null || row.record.second != null) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                WinStat("Overall", overall, Modifier.weight(1f))
                                WinStat("Going 1st", row.record.first, Modifier.weight(1f))
                                WinStat("Going 2nd", row.record.second, Modifier.weight(1f))
                            }
                        }
                        val rate = overall.winRate
                        if (rate != null && overall.games < Matchups.LOW_SAMPLE_GAMES) {
                            Caption("Only ${overall.games} games on record: treat the win rate with care.")
                        }
                        Text("Their key cards", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                        if (row.threats.isEmpty()) Caption("No decklists for this Leader yet.")
                        row.threats.forEach { threat -> ThreatRow(threat, row.lists, catalog) }
                    }
                }
            }
        }
        item {
            Caption("Answers are a hint from simple rules over the card text (K.O., return to hand, bottom of deck, trash and rest effects by cost and power; Blockers against Rush). Conditions on your side (Leader, Life, DON!!) aren’t checked, and effects with limits the rules can’t read are left out.")
        }
    }
}

@Composable
private fun ThreatRow(threat: MatchupPrep.Threat, lists: Int, catalog: Map<String, Card>) {
    val card = catalog[threat.cardId]
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        card?.let { CardImage(it, 40.dp, contentDescription = null) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(card?.name ?: threat.cardId, fontWeight = FontWeight.Bold)
            val stats = listOfNotNull(card?.type, card?.cost?.let { "cost $it" }, card?.power?.let { "$it power" }).joinToString(" · ")
            if (stats.isNotEmpty()) Caption(stats)
            Caption("In ${percent(threat.rate)} of $lists lists · ${"%.1f".format(threat.avgCopies)} copies")
            when {
                !threat.answerable -> Caption("Event: nothing to remove")
                threat.answers.isEmpty() -> Text("No answer found in your deck", style = MaterialTheme.typography.bodySmall, color = Color(0xFFB26A00))
                else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    threat.answers.forEach { answer ->
                        val name = catalog[answer.cardId]?.name ?: answer.cardId
                        Text(
                            "$name · ${answer.kind.label}${if (answer.restedOnly) " (if rested)" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (answer.restedOnly) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clip(RoundedCornerShape(999.dp))
                                .background(if (answer.restedOnly) MaterialTheme.colorScheme.surfaceVariant else GOOD.copy(alpha = 0.18f))
                                .padding(horizontal = 8.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}
