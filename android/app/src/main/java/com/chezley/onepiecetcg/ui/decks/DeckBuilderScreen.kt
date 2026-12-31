@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.chezley.onepiecetcg.ui.decks

import com.chezley.onepiecetcg.domain.DeckFormat
import com.chezley.onepiecetcg.domain.BanList
import com.chezley.onepiecetcg.domain.BanViolation
import com.chezley.onepiecetcg.domain.Rotation
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.chezley.onepiecetcg.domain.DeckUndo
import com.chezley.onepiecetcg.domain.Shortcuts
import com.chezley.onepiecetcg.navigation.KeyboardShortcuts
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.DeckViewMode
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.unit.Dp
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.Legal
import com.chezley.onepiecetcg.domain.Marketplace
import com.chezley.onepiecetcg.domain.QuickBuy
import com.chezley.onepiecetcg.ui.components.CreditText
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch
import com.chezley.onepiecetcg.domain.CardCategory
import com.chezley.onepiecetcg.domain.CardPlayRate
import com.chezley.onepiecetcg.domain.DeckRules
import com.chezley.onepiecetcg.domain.percent
import com.chezley.onepiecetcg.ui.components.Badge
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.ChipRow
import com.chezley.onepiecetcg.ui.components.RarityChips
import com.chezley.onepiecetcg.ui.components.ListCursor
import com.chezley.onepiecetcg.ui.components.PageKeys
import com.chezley.onepiecetcg.ui.components.SearchShortcut
import com.chezley.onepiecetcg.ui.components.keyCursor
import com.chezley.onepiecetcg.ui.components.rememberListCursor
import com.chezley.onepiecetcg.ui.components.reveal
import com.chezley.onepiecetcg.ui.components.searchFieldKeys
import com.chezley.onepiecetcg.ui.components.ColorDots
import com.chezley.onepiecetcg.ui.components.QuantityStepper

private val OK_GREEN = Color(0xFF1F8A4C)

/**
 * Builds a deck for one Leader. The card pool only contains Characters, Events
 * and Stages sharing a color with the Leader, sorted by how often tournament /
 * OPTCGSim decklists with this Leader play each card. Port of the website's
 * DeckBuilderPage and the iOS DeckBuilderView.
 */
@Composable
fun DeckBuilderScreen(
    deckId: String,
    onBack: () -> Unit,
    /** Gets the card ID and the IDs of the cards listed (the card page's ← / →). */
    onOpenCard: (String, List<String>) -> Unit,
    modifier: Modifier = Modifier,
    /** Opens a tournament decklist (event ID, index in its standings). */
    onOpenDecklist: (String, Int) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val vm: DeckBuilderViewModel = viewModel(key = deckId, factory = DeckBuilderViewModel.factory(deckId, context))
    val s by vm.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val graph = AppGraph.get(context)
    val market by graph.settings.marketplace.collectAsState()
    val onlyMissing by graph.settings.quickBuyOnlyMissing.collectAsState()
    val deckView by graph.settings.deckView.collectAsState()
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var artFor by remember { mutableStateOf<Card?>(null) }
    var tool by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it); vm.showMessage(null) } }

    // Ctrl+Z / Ctrl+Shift+Z / Ctrl+Y undo and redo (MainActivity → KeyboardShortcuts), except while a text field or dialog
    // has the keys, so Ctrl+Z still undoes typing there.
    var searchFocused by remember { mutableStateOf(false) }
    val keysFree = !searchFocused && !renaming && artFor == null && tool == null
    LaunchedEffect(keysFree) {
        if (keysFree) KeyboardShortcuts.undoActions.collect { if (it == DeckUndo.KeyAction.UNDO) vm.undo() else vm.redo() }
    }

    // Keyboard: arrows mark a card of the pool or the deck, Enter opens it, + / − add or remove one, h opens Test hand,
    // Ctrl+F searches the pool.
    val list = rememberLazyListState()
    val search = remember { FocusRequester() }
    val shown = remember(s, tab, deckView) {
        when {
            tab == 0 -> vm.filteredPool(s)
            deckView == DeckViewMode.GRID -> vm.deckGridLines(s).map { it.first }
            else -> vm.deckLines(s).map { it.first }
        }
    }
    val inGrid = tab == 1 && deckView == DeckViewMode.GRID
    var gridColumns by remember { mutableIntStateOf(1) }
    val openCard = { cardId: String -> onOpenCard(cardId, shown.map { it.id }) }
    val cursor = rememberListCursor(
        ids = { shown.map { it.id } },
        columns = { if (inGrid) gridColumns else 1 },
        // The cards are the last items of the list; the deck grid is one item, whose tiles scroll themselves into view.
        reveal = { index ->
            val total = list.layoutInfo.totalItemsCount
            if (!inGrid) list.reveal(total - shown.size + index)
            else if (list.layoutInfo.visibleItemsInfo.none { it.index == total - 1 }) list.scrollToItem(total - 1)
        },
        onOpen = { openCard(shown[it].id) },
        onStep = { index, delta ->
            val card = shown[index]
            if (delta < 0) { if ((s.deck?.cards?.get(card.id) ?: 0) > 0) vm.remove(card) } else if (vm.canAdd(card)) vm.add(card)
        },
    )
    PageKeys { key ->
        if (key == Shortcuts.PageKey.TEST_HAND && s.deck?.cards?.isNotEmpty() == true) {
            tool = "hand"
            true
        } else {
            cursor.onKey(key)
        }
    }
    SearchShortcut {
        tab = 0
        scope.launch {
            // The search field is in the list: bring it back first.
            withFrameNanos {}
            if (list.layoutInfo.visibleItemsInfo.none { it.key == POOL_SEARCH_KEY }) list.scrollToItem(POOL_SEARCH_INDEX)
            withFrameNanos {}
            runCatching { search.requestFocus() }
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(s.deck?.name ?: "Deck", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = vm::undo, enabled = s.history.canUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(onClick = vm::redo, enabled = s.history.canRedo) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Deck actions") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; renaming = true })
                            s.deck?.format?.let { f ->
                                DropdownMenuItem(text = { Text("Move to ${f.other.title}") }, onClick = { menu = false; vm.switchFormat() })
                            }
                            DropdownMenuItem(text = { Text("Quick buy · ${market.title}") }, enabled = s.leader != null || s.deck?.cards?.isNotEmpty() == true,
                                onClick = {
                                    menu = false
                                    // Opens the marketplace chosen in Settings straight away, like iOS and the website.
                                    scope.launch {
                                        val lines = vm.buyLines(onlyMissing)
                                        if (lines.isEmpty()) {
                                            vm.showMessage(if (onlyMissing) "You already own every card in this deck." else "This deck has no cards yet.")
                                            return@launch
                                        }
                                        if (market == Marketplace.CARDMARKET) {
                                            clipboard.setText(AnnotatedString(QuickBuy.wantsListText(market, lines, graph.prices.dataset.links)))
                                            vm.showMessage("${market.title} opened and your list is copied: create a wants list → \"Add deck list\" → paste.")
                                        } else {
                                            vm.showMessage("${market.title} Mass Entry opened with your list. Check the matches, then add them to your cart.")
                                        }
                                        uriHandler.openUri(QuickBuy.url(market, lines))
                                    }
                                })
                            DropdownMenuItem(text = { Text("Test hand") }, enabled = s.deck?.cards?.isNotEmpty() == true,
                                onClick = { menu = false; tool = "hand" })
                            DropdownMenuItem(text = { Text("Matchup prep") }, enabled = s.leader != null,
                                onClick = { menu = false; tool = "prep" })
                            // Health check and tournament comparison are for Competitive decks only (owner's call), as on web and iOS.
                            if (s.deck?.format == DeckFormat.TOURNAMENT) {
                                DropdownMenuItem(text = { Text("Health check") }, enabled = s.deck?.cards?.isNotEmpty() == true,
                                    onClick = { menu = false; tool = "health" })
                                DropdownMenuItem(text = { Text("Compare with tournament lists") }, enabled = s.leader != null,
                                    onClick = { menu = false; tool = "compare" })
                            }
                            DropdownMenuItem(text = { Text("Copy list") }, enabled = s.deck?.cards?.isNotEmpty() == true, onClick = {
                                menu = false
                                clipboard.setText(AnnotatedString(vm.deckListText()))
                                vm.showMessage("Deck list copied to the clipboard.")
                            })
                            DropdownMenuItem(text = { Text("Share as image") }, enabled = s.leader != null || s.deck?.cards?.isNotEmpty() == true,
                                onClick = { menu = false; tool = "image" })
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (s.isLoading) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        if (s.deck == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { Text("Deck not found. It may have been deleted.") }
            return@Scaffold
        }
        val count = s.deck?.mainDeckCount ?: 0
        val lines = vm.deckLines(s)
        LazyColumn(Modifier.padding(padding).fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Header(vm, s, count, openCard, onPickArt = { artFor = it }) }
            item { BanWarning(vm, s) }
            item {
                TabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Card pool") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Deck ($count)") })
                }
            }
            if (tab == 0) poolSection(vm, s, openCard, cursor, search) { searchFocused = it }
            else deckSection(vm, s, lines, deckView, graph.settings::setDeckView, openCard, cursor, { gridColumns = it }, onPickArt = { artFor = it })
        }
    }

    when (tool) {
        "hand" -> TestHandSheet(s.leader, vm.deckLines(s), onDismiss = { tool = null })
        "prep" -> s.leader?.let { MatchupPrepSheet(it.id, s.deck?.cards.orEmpty(), onDismiss = { tool = null }) }
        "image" -> s.deck?.let { DeckImageSheet(it, s.leader, vm.deckLines(s), onDismiss = { tool = null }) }
        "health" -> HealthCheckSheet(s.leader?.id, s.deck?.cards.orEmpty(), onDismiss = { tool = null })
        "compare" -> DeckDiffSheet(
            s.leader, s.deck?.cards.orEmpty(),
            onApply = { card, delta -> if (delta > 0) vm.add(card, delta) else vm.remove(card, -delta) },
            onOpenList = { event, standing -> tool = null; onOpenDecklist(event.id, event.standings.indexOf(standing)) },
            onDismiss = { tool = null },
        )
    }
    if (renaming) RenameDialog(s.deck?.name.orEmpty(), onDismiss = { renaming = false }) { vm.rename(it); renaming = false }
    artFor?.let { card ->
        val copies = s.deck?.copies(card) ?: 0
        ArtPickerDialog(
            card, main = vm.printing(card, s), count = copies, split = vm.artSplit(card, s),
            onDismiss = { artFor = null },
            onPick = { vm.setArt(card, it); artFor = null },
            canStep = { p, d -> vm.canStepArt(card, p, d, s) },
            onStep = { p, d -> vm.stepArt(card, p, d) },
        )
    }
}

@Composable
private fun Header(vm: DeckBuilderViewModel, s: DeckBuilderUiState, count: Int, onOpenCard: (String) -> Unit, onPickArt: (Card) -> Unit) {
    val leader = s.leader
    if (leader == null) {
        Text("This deck has no Leader yet.", modifier = Modifier.padding(16.dp))
        return
    }
    val complete = count == DeckRules.MAIN_DECK_SIZE
    val stats = vm.leaderStats
    Row(Modifier.padding(16.dp)) {
        Box(Modifier.clickable { onOpenCard(leader.id) }) { CardImage(leader, width = 64.dp, printing = vm.printing(leader, s)) }
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(leader.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                if (leader.variants.isNotEmpty()) ArtButton(vm.artSummary(leader, s), leader) { onPickArt(leader) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColorDots(leader.colors)
                Spacer(Modifier.width(4.dp))
                Text("${leader.colors.joinToString("/")} · ${leader.id} · ${s.deck?.format?.title ?: ""} deck", style = MaterialTheme.typography.bodySmall)
            }
            Text("$count/${DeckRules.MAIN_DECK_SIZE} cards + Leader = ${count + 1}/${DeckRules.MAIN_DECK_SIZE + 1}",
                color = if (complete) OK_GREEN else MaterialTheme.colorScheme.onSurface)
            LinearProgressIndicator(progress = { count.toFloat() / DeckRules.MAIN_DECK_SIZE },
                color = if (complete) OK_GREEN else MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth())
            val ds = vm.playRates.dataset
            Text(
                if (stats != null) "Play rates from ${stats.decks} decklists (${stats.simDecks} OPTCGSim, ${stats.tournamentDecks} tournament) · ${ds.from} – ${ds.to}"
                else "No tournament or OPTCGSim decklists for this Leader yet — cards are sorted by number.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (stats != null) CreditText(Legal.Credits.PLAY_RATES)
        }
    }
}

private fun LazyListScope.poolSection(
    vm: DeckBuilderViewModel,
    s: DeckBuilderUiState,
    onOpenCard: (String) -> Unit,
    cursor: ListCursor,
    search: FocusRequester,
    onSearchFocus: (Boolean) -> Unit,
) {
    val pool = vm.filteredPool(s)
    item(key = POOL_SEARCH_KEY) {
        Column(Modifier.padding(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = s.query, onValueChange = vm::setQuery, singleLine = true,
                placeholder = { Text("Name, number or type") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth().onFocusChanged { onSearchFocus(it.isFocused) }.searchFieldKeys(search, onDown = cursor::start),
            )
            ChipRow(CategoryFilter.entries, s.category, { it.title }, { vm.setCategory(it ?: CategoryFilter.ALL) })
            RarityChips(vm.poolRarities(s), s.rarities, vm::setRarities)
            if (vm.leaderStats != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show ${vm.unplayedCount(s)} cards without play rate", modifier = Modifier.weight(1f))
                    Switch(checked = s.showUnplayed, onCheckedChange = vm::setShowUnplayed)
                }
            }
            Text("${pool.size} ${if (vm.hidesUnplayed(s)) "played cards" else "cards"} · sorted by play rate",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    items(pool, key = { "pool-${it.id}" }) { card ->
        CardRow(card, vm.playRate(card), s.deck?.cards?.get(card.id) ?: 0, vm.canAdd(card, s),
            onAdd = { vm.add(card) }, onRemove = { vm.remove(card) },
            onAddMany = { vm.add(card, DeckRules.BULK_COPIES) }, onRemoveMany = { vm.remove(card, DeckRules.BULK_COPIES) },
            onOpen = { onOpenCard(card.id) }, modifier = Modifier.keyCursor(cursor.id == card.id))
        HorizontalDivider()
    }
}

private fun LazyListScope.deckSection(
    vm: DeckBuilderViewModel,
    s: DeckBuilderUiState,
    lines: List<Pair<Card, Int>>,
    view: DeckViewMode,
    onViewChange: (DeckViewMode) -> Unit,
    onOpenCard: (String) -> Unit,
    cursor: ListCursor,
    onGridColumns: (Int) -> Unit,
    onPickArt: (Card) -> Unit,
) {
    val issues = vm.issues(s)
    if (issues.isNotEmpty()) {
        item {
            ElevatedCard(Modifier.fillMaxWidth().padding(16.dp, 8.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("To finish this deck", fontWeight = FontWeight.SemiBold)
                    issues.forEach { v ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = Color(0xFFB86E00))
                            Spacer(Modifier.width(6.dp))
                            Text(v.description, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
    item {
        val breakdown = CardCategory.MAIN_DECK.mapNotNull { c ->
            lines.filter { it.first.type == c.label }.sumOf { it.second }.takeIf { it > 0 }?.let { "$it ${c.label}s" }
        }.joinToString(" · ")
        Text(if (lines.isEmpty()) "No cards yet — add some from the card pool." else breakdown,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp, 8.dp))
    }
    if (lines.isNotEmpty()) {
        item {
            SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 16.dp).width(220.dp)) {
                DeckViewMode.entries.forEachIndexed { i, mode ->
                    SegmentedButton(
                        selected = view == mode, onClick = { onViewChange(mode) },
                        shape = SegmentedButtonDefaults.itemShape(i, DeckViewMode.entries.size),
                    ) { Text(mode.title) }
                }
            }
        }
    }
    if (view == DeckViewMode.GRID) {
        if (lines.isNotEmpty()) item { DeckGrid(vm, s, onOpenCard, cursor, onGridColumns) }
        return
    }
    items(lines, key = { "deck-${it.first.id}" }) { (card, copies) ->
        CardRow(card, vm.playRate(card), copies, vm.canAdd(card, s), onAdd = { vm.add(card) }, onRemove = { vm.remove(card) },
            onAddMany = { vm.add(card, DeckRules.BULK_COPIES) }, onRemoveMany = { vm.remove(card, DeckRules.BULK_COPIES) },
            onOpen = { onOpenCard(card.id) }, printing = vm.printing(card, s), artSummary = vm.artSummary(card, s),
            onPickArt = { onPickArt(card) }, modifier = Modifier.keyCursor(cursor.id == card.id))
        HorizontalDivider()
    }
}

/** The card pool's search field in the deck builder's list: after the Leader, the ban list and the tabs. */
private const val POOL_SEARCH_KEY = "pool-search"
private const val POOL_SEARCH_INDEX = 3

private val TILE_MIN = 52.dp
private val TILE_GAP = 5.dp

/** The deck as a grid of pictures, filled row by row, small enough that a whole deck fits on screen. */
@Composable
private fun DeckGrid(
    vm: DeckBuilderViewModel,
    s: DeckBuilderUiState,
    onOpenCard: (String) -> Unit,
    cursor: ListCursor,
    onColumns: (Int) -> Unit,
) {
    val lines = vm.deckGridLines(s)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val columns = maxOf(1, ((maxWidth + TILE_GAP) / (TILE_MIN + TILE_GAP)).toInt())
        LaunchedEffect(columns) { onColumns(columns) }
        val tileWidth: Dp = (maxWidth - TILE_GAP * (columns - 1)) / columns
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            lines.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(TILE_GAP)) {
                    row.forEach { (card, copies) ->
                        DeckTile(card, copies, vm.printing(card, s), tileWidth, vm.canAdd(card, s),
                            onAdd = { vm.add(card) }, onRemove = { vm.remove(card) }, onOpen = { onOpenCard(card.id) },
                            marked = cursor.id == card.id)
                    }
                }
            }
        }
    }
}

/** One card of the grid: its picture with the copy count, and − / + underneath. */
@Composable
private fun DeckTile(
    card: Card,
    copies: Int,
    printing: String,
    width: Dp,
    canAdd: Boolean,
    onAdd: () -> Unit,
    onRemove: () -> Unit,
    onOpen: () -> Unit,
    /** The keyboard's arrows are on this card. */
    marked: Boolean,
) {
    val intoView = remember { BringIntoViewRequester() }
    LaunchedEffect(marked) { if (marked) intoView.bringIntoView() }
    Column(Modifier.width(width).bringIntoViewRequester(intoView).keyCursor(marked), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.clickable(onClick = onOpen).semantics { contentDescription = "${card.name}, $copies copies" }) {
            CardImage(card, width = width, printing = printing, contentDescription = null)
            Text(
                "×$copies",
                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp)
                    .background(Color.Black.copy(alpha = 0.82f), RoundedCornerShape(50))
                    .padding(horizontal = 5.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            val pad = PaddingValues(0.dp)
            val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            OutlinedButton(onClick = onRemove, contentPadding = pad, border = border, shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f).height(22.dp).semantics { contentDescription = "Remove one ${card.name}" }) { Text("−") }
            OutlinedButton(onClick = onAdd, enabled = canAdd, contentPadding = pad, border = border, shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f).height(22.dp).semantics { contentDescription = "Add one ${card.name}" }) { Text("+") }
        }
    }
}

/** One card with its play-rate badge and +/− controls (plus the art choice in the deck list). */
@Composable
private fun CardRow(
    card: Card,
    rate: CardPlayRate?,
    copies: Int,
    canAdd: Boolean,
    onAdd: () -> Unit,
    onRemove: () -> Unit,
    /** Add / remove [DeckRules.BULK_COPIES] (4) at once, capped by the rules. */
    onAddMany: () -> Unit,
    onRemoveMany: () -> Unit,
    onOpen: () -> Unit,
    printing: String? = null,
    /** What the art button says: "SP", "2× Standard · 1× TR · 1× SP"; null for "Choose art". */
    artSummary: String? = null,
    onPickArt: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
            CardImage(card, width = 40.dp, printing = printing, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(card.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorDots(card.colors)
                    Spacer(Modifier.width(4.dp))
                    Text(details(card), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (rate != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val tone = when {
                            rate.rate >= 0.75 -> OK_GREEN
                            rate.rate >= 0.35 -> Color(0xFFB86E00)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Badge(percent(rate.rate), color = tone)
                        val muted = MaterialTheme.colorScheme.onSurfaceVariant
                        Text("×${"%.1f".format(rate.avgCopies)}", style = MaterialTheme.typography.labelSmall, color = muted)
                        rate.simRate?.let { Text("Sim ${percent(it)}", style = MaterialTheme.typography.labelSmall, color = muted) }
                        rate.tournamentRate?.let { Text("Tourn. ${percent(it)}", style = MaterialTheme.typography.labelSmall, color = muted) }
                    }
                } else {
                    Text("Not played", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            QuantityStepper(copies, card.name, onDecrement = onRemove, onIncrement = onAdd, canIncrement = canAdd)
            BulkButtons(card.name, canRemove = copies > 0, canAdd = canAdd, onRemoveMany = onRemoveMany, onAddMany = onAddMany)
            if (onPickArt != null && card.variants.isNotEmpty()) ArtButton(artSummary, card, onPickArt)
        }
    }
}

/** "Choose art" / "SP" / "2× Standard · 1× TR · 1× SP": opens the art picker. */
@Composable
private fun ArtButton(summary: String?, card: Card, onClick: () -> Unit) {
    TextButton(
        onClick = onClick, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
        modifier = Modifier.semantics { contentDescription = "Choose art for ${card.name}, ${summary ?: "Standard"}" },
    ) {
        Text(summary ?: "Choose art", style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End)
    }
}

/** −4 / +4: removes or adds [DeckRules.BULK_COPIES] copies at once. */
@Composable
fun BulkButtons(name: String, canRemove: Boolean, canAdd: Boolean, onRemoveMany: () -> Unit, onAddMany: () -> Unit) {
    val n = DeckRules.BULK_COPIES
    Row {
        TextButton(onClick = onRemoveMany, enabled = canRemove, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier.semantics { contentDescription = "Remove $n $name" }) { Text("−$n", style = MaterialTheme.typography.labelMedium) }
        TextButton(onClick = onAddMany, enabled = canAdd, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier.semantics { contentDescription = "Add $n $name" }) { Text("+$n", style = MaterialTheme.typography.labelMedium) }
    }
}

private fun details(card: Card): String =
    listOfNotNull(card.id, card.type, card.cost?.let { "Cost $it" }, card.power?.toString(), card.counter?.let { "+$it" }).joinToString(" · ")

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Deck name") },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onRename(name) }, enabled = name.isNotBlank()) { Text("Rename") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Warns when the deck breaks the official ban list or Standard rotation (same as the website and iOS). */
@Composable
private fun BanWarning(vm: DeckBuilderViewModel, s: DeckBuilderUiState) {
    val bans = vm.banIssues(s)
    if (bans.isEmpty()) return
    val uriHandler = LocalUriHandler.current
    val competitive = s.deck?.format == DeckFormat.TOURNAMENT
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            if (competitive) "This ${DeckFormat.TOURNAMENT.title} deck breaks ${BanList.brokenRules(bans)}: remove these cards or move it to ${DeckFormat.CASUAL.title}"
            else "Not tournament legal: this deck breaks ${BanList.brokenRules(bans)}",
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error,
        )
        bans.forEach { Text("⊘ ${vm.describe(it, s)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp)) }
        Row {
            if (bans.any { it !is BanViolation.Rotated }) TextButton(onClick = { uriHandler.openUri(BanList.URL) }) { Text("Official banned cards list") }
            if (bans.any { it is BanViolation.Rotated }) TextButton(onClick = { uriHandler.openUri(Rotation.URL) }) { Text("Standard rotation") }
            if (competitive) TextButton(onClick = { vm.switchFormat() }) { Text("Move to ${DeckFormat.CASUAL.title}") }
        }
    }
}
