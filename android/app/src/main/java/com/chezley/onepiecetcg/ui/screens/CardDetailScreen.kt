@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.cardName
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.CardPlayRate
import com.chezley.onepiecetcg.domain.PlayRateStore
import com.chezley.onepiecetcg.domain.Printings
import com.chezley.onepiecetcg.domain.Shortcuts
import com.chezley.onepiecetcg.ui.components.PageKeys
import com.chezley.onepiecetcg.domain.percent
import com.chezley.onepiecetcg.ui.components.CreditText
import com.chezley.onepiecetcg.ui.components.PriceLines
import com.chezley.onepiecetcg.ui.components.CardPriceHistory
import com.chezley.onepiecetcg.ui.components.PrintingCaption
import com.chezley.onepiecetcg.domain.Legal
import com.chezley.onepiecetcg.domain.Marketplace
import com.chezley.onepiecetcg.domain.QuickBuy
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.ui.platform.LocalUriHandler
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.ChipRow
import com.chezley.onepiecetcg.ui.components.ColorDots
import com.chezley.onepiecetcg.ui.components.QuantityStepper

/**
 * One card: its art (with every alternate-art printing), the copies you own
 * per condition, stats, effect and play rates. Port of the website's CardPage
 * and the iOS CardDetailView.
 */
@Composable
fun CardDetailScreen(
    cardId: String,
    onBack: () -> Unit,
    onOpenCard: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    /** Printing shown first (the Collection tab opens the row's printing). */
    initialPrinting: String? = null,
    /** Keyboard ← (-1) / → (1): shows the previous / next card of the list this one was opened from; false when there is none. */
    onStepCard: (Int) -> Boolean = { false },
) {
    val context = LocalContext.current
    val viewModel: CardDetailViewModel = viewModel(
        key = "$cardId|${initialPrinting.orEmpty()}",
        factory = CardDetailViewModel.factory(cardId, context, initialPrinting),
    )
    val state by viewModel.uiState.collectAsState()
    val graph = AppGraph.get(context)

    // Keyboard: ← / → step through the list, + / − add or remove a copy of the art shown.
    PageKeys { key ->
        when (key) {
            Shortcuts.PageKey.LEFT -> onStepCard(-1)
            Shortcuts.PageKey.RIGHT -> onStepCard(1)
            Shortcuts.PageKey.ADD -> { viewModel.increment(); true }
            Shortcuts.PageKey.REMOVE -> { if (state.quantity > 0) viewModel.decrement(); true }
            else -> false
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.card?.name ?: "Card") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        val card = state.card
        when {
            state.isLoading -> Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            card == null -> Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { Text("$cardId isn't in the catalog.") }
            else -> CardDetailContent(card, state, graph.playRates, viewModel, onOpenCard, Modifier.padding(padding))
        }
    }
}

@Composable
private fun CardDetailContent(
    card: Card,
    state: CardDetailUiState,
    playRates: PlayRateStore,
    viewModel: CardDetailViewModel,
    onOpenCard: (String) -> Unit,
    modifier: Modifier,
) {
    val graph = AppGraph.get(LocalContext.current)
    val shown = state.printing
    val byPrinting = state.byPrinting
    val hasPrintings = card.printings.size > 1
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                GradedCardImage(card, 240.dp, shown, state.bestGrading)
                if (card.printings.size > 1) {
                    Text("${card.printingTitle(shown)} · $shown", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
                PriceLines(shown)
                CardPriceHistory(shown)
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColorDots(card.colors)
                Spacer(Modifier.width(4.dp))
                Text((listOf(card.id) + listOfNotNull(card.traits.joinToString(" / ").ifEmpty { null })).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Section("In your collection · ${state.total}") {
                if (hasPrintings) {
                    if (state.total > 0) {
                        Text(state.split.summary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 4.dp))
                    }
                    // Which printing the stepper edits (also changes the big image).
                    ChipRow(
                        options = card.printings,
                        selected = shown,
                        label = { p -> byPrinting[p]?.let { "${card.printingLabel(p)} · $it" } ?: card.printingLabel(p) },
                        onSelect = { p -> if (p != null) viewModel.showPrinting(p) },
                        modifier = Modifier.semantics { contentDescription = "Printing to edit" },
                    )
                }
                BuyButton(card, shown)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val copies = if (state.graded.isEmpty()) "copies" else "raw copies"
                    Text(if (hasPrintings) "${card.printingLabel(shown)} $copies" else copies.replaceFirstChar { it.uppercase() }, modifier = Modifier.weight(1f))
                    QuantityStepper(
                        value = state.quantity,
                        label = if (hasPrintings) "${card.printingLabel(shown)} copy" else "copy",
                        onDecrement = { viewModel.decrement() },
                        onIncrement = { viewModel.increment() },
                    )
                }
            }
        }
        item { GradedCopiesSection(card, state, viewModel) }
        item { Section(null) { stats(card, state.setName).forEach { (k, v) -> LabeledRow(k, v) } } }
        card.effect?.takeIf { it.isNotBlank() }?.let { effect ->
            item {
                Section("Effect") {
                    Text(effect, style = MaterialTheme.typography.bodyMedium)
                    card.trigger?.takeIf { it.isNotBlank() }?.let {
                        Text("Trigger", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        item {
            if (card.isLeader) {
                LeaderPlayRates(card, playRates, nameOf = { id -> graph.cardName(id) }, onOpenCard = onOpenCard)
            } else {
                PlayedWith(card, playRates, nameOf = { id -> graph.cardName(id) }, onOpenCard = onOpenCard)
            }
        }
        if (hasPrintings) {
            item {
                Section("Alternate arts · ${card.printings.size - 1}") {
                    Text("Tap one to see it bigger and edit how many copies of it you own. Pick the art a deck uses in the deck builder.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(card.printings) { p ->
                            PrintingOption(card, p, selected = p == shown, owned = byPrinting[p] ?: 0) { viewModel.showPrinting(p) }
                        }
                    }
                }
            }
        }
        if (card.products.isNotEmpty()) {
            item {
                Text("Released in: ${card.products.joinToString(", ")}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            val market by graph.settings.marketplace.collectAsState()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CreditText(Legal.Credits.CATALOG)
                CreditText(if (market == Marketplace.CARDMARKET && graph.prices.dataset.cardmarket != null) Legal.Credits.PRICES_CARDMARKET
                           else Legal.Credits.PRICES_TCGPLAYER)
                CreditText(Legal.Credits.PLAY_RATES)
            }
        }
    }
}

/**
 * Opens the shown art on the marketplace picked in Settings: its own product
 * page when the price data links it, else a search for the card. Same as iOS `buyLink`.
 */
@Composable
private fun BuyButton(card: Card, printing: String) {
    val graph = AppGraph.get(LocalContext.current)
    val market by graph.settings.marketplace.collectAsState()
    val uriHandler = LocalUriHandler.current
    val url = QuickBuy.productUrl(market, printing, graph.prices.dataset.links)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Button(
            onClick = { uriHandler.openUri(url) },
            modifier = Modifier.semantics {
                contentDescription = "Buy on ${market.title}" + if (card.printings.size > 1) ", opens the ${card.printingLabel(printing)} art" else ""
            },
        ) {
            Icon(Icons.Filled.ShoppingCart, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Buy on ${market.title}")
        }
    }
}

/**
 * A selectable printing thumbnail, shared with the deck builder's art picker.
 * [owned] > 0 adds "Owned N" (the card screen's copies of that printing).
 */
@Composable
fun PrintingOption(
    card: Card,
    printing: String,
    selected: Boolean,
    width: androidx.compose.ui.unit.Dp = 80.dp,
    owned: Int = 0,
    onClick: () -> Unit,
) {
    OutlinedCard(
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = "${card.printingLabel(printing)}, $printing" + if (owned > 0) ", $owned owned" else ""
            },
    ) {
        Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            CardImage(card, width = width, printing = printing, contentDescription = null)
            PrintingCaption(card, printing)
            if (owned > 0) {
                Text("Owned $owned", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = OwnedGreen)
            }
        }
    }
}

private fun stats(card: Card, setName: String?): List<Pair<String, String>> = listOf(
    "Category" to card.type,
    "Colors" to card.colors.joinToString(" / ").ifEmpty { null },
    (if (card.isLeader) "Life" else "Cost") to (if (card.isLeader) card.life else card.cost)?.toString(),
    "Power" to card.power?.toString(),
    "Counter" to card.counter?.let { "+$it" },
    "Attribute" to card.attribute,
    "Rarity" to card.rarityLabel,
    "Set" to (setName?.let { "${card.setCode} · $it" } ?: card.setCode),
).mapNotNull { (k, v) -> v?.takeIf { it.isNotBlank() }?.let { k to it } }

/** "Owned N" on printing thumbnails (the website's --ok green). */
private val OwnedGreen = androidx.compose.ui.graphics.Color(0xFF2E9E5B)

@Composable
fun Section(title: String?, content: @Composable () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (title != null) {
                Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp))
            }
            content()
        }
    }
}

@Composable
fun LabeledRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.Medium)
    }
}

/** "Name — 62% · Tourn. 70% · Sim 55%". */
@Composable
private fun RateRow(name: String, rate: CardPlayRate, suffix: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Text(name, color = MaterialTheme.colorScheme.primary, maxLines = 1, modifier = Modifier.weight(1f))
        val parts = listOf(percent(rate.rate) + (suffix?.let { " $it" } ?: "")) +
            listOfNotNull(rate.tournamentRate?.let { "Tourn. ${percent(it)}" }, rate.simRate?.let { "Sim ${percent(it)}" })
        Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LeaderPlayRates(card: Card, playRates: PlayRateStore, nameOf: suspend (String) -> String, onOpenCard: (String) -> Unit) {
    val all = playRates.leader(card.id)
    val sample = playRates.cardPlayRates(card.id)
    val ds = playRates.dataset
    Section("Play rates") {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        if (all != null && all.appearances > 0) {
            val win = all.winRate?.let { " · ${percent(it)} game win rate" } ?: ""
            Text("Played ${all.appearances} times: ${all.tournamentEntries ?: all.tournamentDecks} tournament · " +
                "${all.simEntries ?: all.simDecks} OPTCGSim$win (${ds.from} – ${ds.to})", color = muted, style = MaterialTheme.typography.bodySmall)
        }
        if (sample != null) {
            Text("Card play rates from ${sample.decks} full decklists: ${sample.tournamentDecks} tournament · ${sample.simDecks} OPTCGSim",
                color = muted, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("Most-played cards", style = MaterialTheme.typography.labelLarge)
            playRates.sortedByPlayRate(sample.cards.keys.toList(), card.id).take(8).forEach { id ->
                val name by produceName(id, nameOf)
                RateRow(name, sample.cards.getValue(id)) { onOpenCard(id) }
            }
        } else {
            Text(
                when {
                    ds.from.isEmpty() -> "Play-rate data is not available."
                    all != null -> "No full decklists for this Leader yet (only events that publish Leaders), so there are no card play rates."
                    else -> "No tournament or OPTCGSim decklists for this Leader between ${ds.from} and ${ds.to}."
                },
                color = muted, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun PlayedWith(card: Card, playRates: PlayRateStore, nameOf: suspend (String) -> String, onOpenCard: (String) -> Unit) {
    val leaders = remember(card.id) {
        playRates.dataset.leaders.mapNotNull { (id, stats) ->
            val rate = stats.cards[card.id]
            if (stats.decks >= 5 && rate != null && rate.rate > 0) Triple(id, stats, rate) else null
        }.sortedWith(compareByDescending<Triple<String, *, CardPlayRate>> { it.third.rate }.thenBy { it.first }).take(5)
    }
    if (leaders.isEmpty()) return
    Section("Most played with") {
        leaders.forEach { (id, stats, rate) ->
            val name by produceName(id, nameOf)
            RateRow(name, rate, suffix = "of ${stats.decks} lists") { onOpenCard(id) }
        }
    }
}

@Composable
private fun produceName(id: String, nameOf: suspend (String) -> String) =
    androidx.compose.runtime.produceState(initialValue = id, id) { value = nameOf(id) }
