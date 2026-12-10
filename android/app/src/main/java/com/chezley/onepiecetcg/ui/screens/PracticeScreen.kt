@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.chezley.onepiecetcg.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card as CatalogCard
import com.chezley.onepiecetcg.data.model.Deck
import com.chezley.onepiecetcg.data.remote.PracticeStatsClient
import com.chezley.onepiecetcg.domain.Practice
import com.chezley.onepiecetcg.domain.Practice.Action
import com.chezley.onepiecetcg.domain.Practice.Source
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.DropdownField
import com.chezley.onepiecetcg.ui.components.EmptyState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.time.Instant
import java.util.Date
import kotlin.random.Random

/**
 * Practice: keep or mulligan an opening hand from one of your decks, play
 * turns 1–3, and get graded. Same screen as web/src/pages/PracticePage.tsx and
 * iOS PracticeView; the game itself is [Practice]. After a round it sends the anonymous practice
 * statistics ([PracticeStatsClient]) and shows how other players decided.
 */
@Composable
fun PracticeScreen() {
    val context = LocalContext.current
    val graph = AppGraph.get(context)
    val decks by remember { graph.decks.observeDecks() }.collectAsState(initial = emptyList())
    val catalog by remember { graph.cards.observeCards().map { l -> l.associateBy { it.id } } }.collectAsState(initial = emptyMap())
    val playable = remember(decks, catalog) {
        decks.mapNotNull { deck ->
            val leader = deck.leaderId?.let { catalog[it] }
            if (Practice.canPractice(leader?.life, leader != null, deck.mainDeckCount)) Triple(deck, leader!!, deck.updatedAt) else null
        }.sortedByDescending { it.third }.map { it.first to it.second }
    }
    var deckId by remember { mutableStateOf<String?>(null) }
    val chosen = playable.firstOrNull { it.first.id == deckId } ?: playable.firstOrNull()
    var history by remember { mutableStateOf(PracticeHistoryStore.load(context)) }
    var round by remember { mutableStateOf<PracticeRound?>(null) }

    fun start(deck: Deck, leader: CatalogCard) {
        val lines = deck.cards.mapNotNull { (id, count) -> catalog[id]?.takeIf { count > 0 }?.let { practiceCard(it) to count } }
        val rules = Practice.Rules(practiceCard(leader), lines)
        round = PracticeRound(deck, leader, rules, Practice.newRound(rules, Random.nextInt().toUInt()))
    }

    val current = round
    if (current != null) {
        PracticeRoundScreen(
            round = current,
            catalog = catalog,
            onFinish = { grade ->
                history = history.adding(
                    Practice.Result(Instant.now().toString(), current.deck.name, current.deck.leaderId ?: "", grade.total, grade.grade),
                )
                PracticeHistoryStore.save(context, history)
            },
            onAgain = { start(current.deck, current.leader) },
            onQuit = { round = null },
        )
        return
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Practice") }) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Keep or mulligan an opening hand from one of your decks, play your first three turns, and get graded against the best possible line.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (playable.isEmpty()) {
                EmptyState("No deck to practice with", "Build a deck with a Leader and at least 13 cards on the Decks tab first.")
            } else {
                DropdownField(
                    label = "Deck",
                    options = playable.map { (deck, leader) -> deck.id to "${deck.name} · ${leader.name}" },
                    selected = chosen?.first?.id ?: "",
                    onSelect = { deckId = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = { chosen?.let { start(it.first, it.second) } }) { Text("Deal a hand") }
            }
            EffectsNote()
            if (history.rounds > 0) HistoryPanel(history)
        }
    }
}

/** Saved practice history (rounds, streaks, recent grades), as JSON like the website's localStorage. */
private object PracticeHistoryStore {
    private fun prefs(context: Context) = context.getSharedPreferences("practice", Context.MODE_PRIVATE)
    fun load(context: Context): Practice.History = Practice.History.decode(prefs(context).getString(Practice.History.STORAGE_KEY, null))
    fun save(context: Context, history: Practice.History) {
        prefs(context).edit().putString(Practice.History.STORAGE_KEY, history.encoded()).apply()
    }
}

private fun practiceCard(c: CatalogCard) = Practice.PracticeCard(
    id = c.id, name = c.name, category = c.type ?: "", cost = c.cost, power = c.power, counter = c.counter,
    colors = c.colors, attribute = c.attribute, traits = c.traits, effect = c.effect, life = c.life,
)

private data class PracticeRound(val deck: Deck, val leader: CatalogCard, val rules: Practice.Rules, val start: Practice.State)

/** The practice statistics for this round's kind of hand. */
private sealed interface CrowdState {
    data object Loading : CrowdState
    data object Unavailable : CrowdState
    data class Loaded(val stats: Practice.Stats) : CrowdState
}

/** A choice of cards to trash (or DON!! to rest) for an effect's cost. */
private data class Pending(val title: String, val choices: List<List<String>>, val allowSkip: Boolean, val onPick: (List<String>?) -> Unit)

@Composable
private fun EffectsNote() {
    Text(
        "Card effects aren't simulated, except effects that set DON!! as active (marked DON!!).",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun HistoryPanel(history: Practice.History) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Your practice", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("Rounds", "${history.rounds}")
            Tile("Average grade", history.averageGrade ?: "–")
            Tile("Streak (B or better)", "${history.streak}")
            Tile("Best streak", "${history.bestStreak}")
        }
        history.recent.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GradeBadge(r.grade, big = false)
                Text(r.deckName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${r.total} · ${formatDate(r.date)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun formatDate(iso: String): String =
    runCatching { DateFormat.getDateInstance(DateFormat.SHORT).format(Date.from(Instant.parse(iso))) }.getOrDefault(iso.take(10))

@Composable
private fun Tile(label: String, value: String) {
    Card(Modifier.width(150.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun gradeColor(grade: String): Color = when (grade) {
    "S" -> Color(0xFFC79100)
    "A" -> Color(0xFF1F8A4C)
    "B" -> Color(0xFF1565C0)
    "C" -> Color(0xFFE07B00)
    else -> Color(0xFFC62828)
}

@Composable
private fun GradeBadge(grade: String, big: Boolean) {
    Box(
        Modifier.size(if (big) 64.dp else 28.dp).clip(RoundedCornerShape(if (big) 12.dp else 6.dp)).background(gradeColor(grade))
            .semantics { contentDescription = "Grade $grade" },
        contentAlignment = Alignment.Center,
    ) {
        Text(grade, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (big) 34.sp else 15.sp)
    }
}

@Composable
private fun PracticeRoundScreen(
    round: PracticeRound,
    catalog: Map<String, CatalogCard>,
    onFinish: (Practice.RoundGrade) -> Unit,
    onAgain: () -> Unit,
    onQuit: () -> Unit,
) {
    val rules = round.rules
    var s by remember(round) { mutableStateOf(round.start) }
    var pending by remember(round) { mutableStateOf<Pending?>(null) }
    val state = s
    // Grading runs the best-line search: off the main thread.
    val grade by produceState<Practice.RoundGrade?>(null, round, state.phase) {
        value = if (state.phase == Practice.Phase.DONE) withContext(Dispatchers.Default) { Practice.gradeRound(rules, state) } else null
    }
    var recorded by remember(round) { mutableStateOf(false) }
    // How other players decided with hands like this one (ticket #168).
    var crowd by remember(round) { mutableStateOf<CrowdState>(CrowdState.Loading) }
    val bucket = remember(round) { Practice.handBucket(rules, round.start.original.take(5), round.start.goingFirst) }
    LaunchedEffect(grade) {
        val g = grade
        if (g != null && !recorded) {
            recorded = true
            onFinish(g)
            crowd = bucket?.let { PracticeStatsClient.send(it, !state.mulliganed, g.total) }?.let { CrowdState.Loaded(it) } ?: CrowdState.Unavailable
        }
    }

    fun act(a: Action) { s = Practice.apply(rules, s, a) }
    fun trashTitle(cost: Practice.Cost): String {
        val what = if (cost.trashEvent) "Event" else cost.trashTrait?.let { "{$it} card" } ?: "card"
        return "Trash ${cost.trash} $what${if (cost.trash > 1) "s" else ""} from your hand?"
    }
    fun play(id: String) {
        val cost = Practice.playCost(rules, id)
        if (cost == null || (cost.trash == 0 && cost.restDon == 0)) return act(Action.Play(id))
        val rest = s.hand.toMutableList().apply { removeAt(indexOf(id)) }
        pending = Pending(
            title = if (cost.trash > 0) trashTitle(cost) else "Rest ${cost.restDon} DON!! for its effect?",
            choices = if (cost.trash > 0) Practice.trashChoices(rules, rest, cost) else listOf(emptyList()),
            allowSkip = true,
            onPick = { trash -> act(Action.Play(id, trash != null, trash ?: emptyList())) },
        )
    }
    fun activate(source: Source, ability: Int, cost: Practice.Cost?) {
        if (cost == null || cost.trash == 0) return act(Action.Activate(source, ability))
        pending = Pending(trashTitle(cost), Practice.trashChoices(rules, s.hand, cost), false) { trash -> trash?.let { act(Action.Activate(source, ability, it)) } }
    }
    val turnOrder = if (state.goingFirst) "Going first" else "Going second"
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Scaffold(topBar = {
        TopAppBar(title = { Text("Practice") }, actions = {
            TextButton(onClick = onQuit) { Text(if (state.phase == Practice.Phase.DONE) "Done" else "Quit") }
        })
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "${round.deck.name} · ${rules.leader.name} · $turnOrder",
                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            when (state.phase) {
                Practice.Phase.DECIDE -> {
                    Text("Keep or mulligan?", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "$turnOrder: you'll have ${if (state.goingFirst) "1, 3 and 5" else "2, 4 and 6"} DON!! on turns 1–3. " +
                            "A mulligan shuffles the hand back and gives you a new one, which you must keep.",
                        style = MaterialTheme.typography.bodySmall, color = muted,
                    )
                    CardRow(state.hand, catalog, rules)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { s = Practice.decide(rules, state, true) }) { Text("Keep") }
                        OutlinedButton(onClick = { s = Practice.decide(rules, state, false) }) { Text("Mulligan") }
                    }
                }
                Practice.Phase.PLAY -> {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Turn ${state.turn} of 3", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${state.donActive} active DON!! · ${state.donRested} rested · ${state.donDeck} in DON!! deck",
                                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "${rules.life} Life · ${state.deckInUse.size - state.next} in deck · ${state.boardCost} cost on board",
                                style = MaterialTheme.typography.bodySmall, color = muted,
                            )
                        }
                    }
                    if (state.mulliganed && state.turn == 1) Text("You mulliganed: this is your new hand.", style = MaterialTheme.typography.bodySmall, color = muted)
                    Text("Your board", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BoardSlot(catalog[rules.leader.id], rules, "Leader", false, Source.Leader, rules.leaderAbilities, state, ::activate)
                        state.stage?.let { BoardSlot(catalog[it.id], rules, "Stage", it.rested, Source.Stage, rules.abilities[it.id] ?: emptyList(), state, ::activate) }
                        state.characters.forEachIndexed { i, c ->
                            val first = state.characters.indexOfFirst { it.id == c.id } == i
                            BoardSlot(
                                catalog[c.id], rules, if (c.rested) "Rested" else null, c.rested, Source.Character(c.id),
                                if (first) rules.abilities[c.id] ?: emptyList() else emptyList(), state, ::activate,
                            )
                        }
                    }
                    Text("Your hand", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.hand.forEach { id ->
                            val why = Practice.cannotPlay(rules, state, id)
                            PracticeCardView(
                                catalog[id], rules, note = why,
                                modifier = Modifier.alpha(if (why == null) 1f else 0.5f)
                                    .then(if (why == null) Modifier.clickable(onClickLabel = "Play this card") { play(id) } else Modifier),
                            )
                        }
                    }
                    Button(onClick = { act(Action.EndTurn) }) { Text(if (state.turn >= 3) "Finish and see your grade" else "End turn ${state.turn}") }
                    EffectsNote()
                    if (state.log.isNotEmpty()) {
                        Text("What you did", style = MaterialTheme.typography.titleSmall)
                        state.log.forEach { Text("Turn ${it.turn}: ${Practice.describe(rules, it.action)}", style = MaterialTheme.typography.bodySmall) }
                    }
                }
                Practice.Phase.DONE -> {
                    val g = grade
                    if (g == null) Text("Grading…", color = muted) else Results(rules, state, g, catalog, bucket, crowd, onAgain, onQuit)
                }
            }
        }
    }

    pending?.let { p ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(p.title) },
            text = {
                Column {
                    p.choices.forEach { trash ->
                        TextButton(onClick = { p.onPick(trash); pending = null }) {
                            Text(if (trash.isEmpty()) "Pay and use the effect" else "Trash " + trash.joinToString(" and ") { rules.card(it).name })
                        }
                    }
                    if (p.allowSkip) TextButton(onClick = { p.onPick(null); pending = null }) { Text("Play without its effect") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun BoardSlot(
    card: CatalogCard?,
    rules: Practice.Rules,
    label: String?,
    rested: Boolean,
    source: Source,
    abilities: List<Practice.Ability>,
    s: Practice.State,
    onActivate: (Source, Int, Practice.Cost?) -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PracticeCardView(card, rules, note = label, modifier = if (rested) Modifier.rotate(8f).alpha(0.7f) else Modifier)
        abilities.forEachIndexed { i, ab ->
            if (ab.timing == Practice.Timing.ACTIVATE_MAIN) {
                TextButton(onClick = { onActivate(source, i, ab.cost) }, enabled = Practice.canActivate(rules, s, source, i)) { Text("Use effect") }
            }
        }
    }
}

@Composable
private fun PracticeCardView(card: CatalogCard?, rules: Practice.Rules, note: String? = null, modifier: Modifier = Modifier) {
    if (card == null) return
    Column(modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            CardImage(card, width = 76.dp, contentDescription = null)
            if (Practice.hasSimulatedDonEffect(card.type ?: "", card.effect)) {
                Text(
                    "DON!!", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF6A1B9A)).padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        if (note != null) Text(note, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
        Text(rules.card(card.id).name.ifEmpty { card.name }, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CardRow(ids: List<String>, catalog: Map<String, CatalogCard>, rules: Practice.Rules) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ids.forEach { PracticeCardView(catalog[it], rules) }
    }
}

@Composable
private fun Results(
    rules: Practice.Rules,
    state: Practice.State,
    grade: Practice.RoundGrade,
    catalog: Map<String, CatalogCard>,
    bucket: String?,
    crowd: CrowdState,
    onAgain: () -> Unit,
    onQuit: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val kept = !state.mulliganed
    val verdict = when (grade.verdict) {
        Practice.Verdict.CLOSE -> "A close call: keeping and mulliganing were both fine."
        Practice.Verdict.RIGHT -> if (kept) "Right call: the hand was better than this deck’s average hand." else "Right call: the hand was worse than this deck’s average hand."
        Practice.Verdict.WRONG -> if (kept) "A mulligan was better: the hand was worse than this deck’s average hand." else "Keeping was better: the hand was better than this deck’s average hand."
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GradeBadge(grade.grade, big = true)
        Column {
            Text("${grade.total} / 100", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("40% your Keep/Mulligan choice, 60% how you played.", style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
    HorizontalDivider()
    Text("Keep or mulligan: ${grade.decisionScore} / 100", style = MaterialTheme.typography.titleMedium)
    Text(verdict)
    Text(
        "Your first hand scored ${"%.1f".format(grade.handScore)}; this deck's average hand scores ${"%.1f".format(grade.averageScore)}. " +
            "(Score: the cost of Characters and Stages it can play on curve, plus counters and searchers, minus extra cards costing 5 or more.)",
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("How other players decided", style = MaterialTheme.typography.titleSmall)
            bucket?.let { Text("Hands like this: ${Practice.describeBucket(it)}.", style = MaterialTheme.typography.bodySmall, color = muted) }
            when (crowd) {
                CrowdState.Loading -> Text("Loading…", style = MaterialTheme.typography.bodySmall, color = muted)
                CrowdState.Unavailable -> Text("Other players’ choices aren’t available right now.", style = MaterialTheme.typography.bodySmall, color = muted)
                is CrowdState.Loaded -> Practice.statsSummary(crowd.stats, kept).forEachIndexed { i, line ->
                    Text(line, style = if (i == 0) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    Text(
        (if (kept) "If you had mulliganed, you would have drawn" else "The hand you sent back") + " (scores ${"%.1f".format(grade.otherScore)})",
        style = MaterialTheme.typography.titleSmall,
    )
    CardRow(grade.otherHand, catalog, rules)
    HorizontalDivider()
    Text("Your play: ${grade.playScore} / 100", style = MaterialTheme.typography.titleMedium)
    Text("You put ${grade.boardCost} cost of Characters and Stages on the board. The best line with the same draws puts ${grade.best.boardCost}.")
    Text("The best line", style = MaterialTheme.typography.titleSmall)
    (1..3).forEach { turn ->
        val steps = grade.best.actions.filter { it.turn == turn && it.action != Action.EndTurn }.map { Practice.describe(rules, it.action) }
        Text("Turn $turn: " + if (steps.isEmpty()) "nothing to play" else steps.joinToString(", "))
    }
    Text("DON!! on the field at the end: ${state.donOnField}.", style = MaterialTheme.typography.bodySmall, color = muted)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onAgain) { Text("Play again") }
        OutlinedButton(onClick = onQuit) { Text("Change deck") }
    }
}
