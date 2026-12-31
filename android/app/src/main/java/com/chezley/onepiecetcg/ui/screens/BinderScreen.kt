@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.OwnedCard
import com.chezley.onepiecetcg.domain.Binder
import com.chezley.onepiecetcg.domain.BinderPocket
import com.chezley.onepiecetcg.domain.PocketsPerPage
import com.chezley.onepiecetcg.domain.Shortcuts
import com.chezley.onepiecetcg.ui.components.PageKeys
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.DropdownField
import kotlinx.coroutines.launch

/**
 * Collection → Binder: one set's cards in pages of 9, 12 or 16 pockets, in
 * card-number order, with an empty outline for each missing card. Swipe or use
 * the arrows to turn pages. Tap a pocket to open the card; "Art" picks which
 * owned art fills it. Port of the website's `BinderView.tsx` and the iOS
 * `BinderView`; logic in `domain/Binder.kt`.
 *
 * [onOpenCard] gets the card ID, the pocket's printing ID (null: standard art)
 * and the IDs of the binder's cards (the card page's ← / →).
 */
@Composable
fun BinderContent(owned: List<OwnedCard>, onOpenCard: (cardId: String, printing: String?, trail: List<String>) -> Unit, modifier: Modifier = Modifier) {
    val graph = AppGraph.get(LocalContext.current)
    val cards by remember { graph.cards.observeCards() }.collectAsState(initial = emptyList())
    val sets by remember { graph.cards.observeSets() }.collectAsState(initial = emptyList())
    val art by graph.binderArt.art.collectAsState()
    val savedSet by graph.settings.binderSet.collectAsState()
    val pocketsPerPage by graph.settings.binderPockets.collectAsState()
    val altArts by graph.settings.binderAltArts.collectAsState()
    val ownedOnly by graph.settings.binderOwnedOnly.collectAsState()

    val refs = remember(cards) { cards.map { Binder.CardRef(it.id, it.setCode, it.variants) } }
    val cardsById = remember(cards) { cards.associateBy { it.id } }
    val ownedByPrinting = remember(owned) {
        owned.filter { it.quantity > 0 }.groupingBy { it.printingId }.fold(0) { sum, entry -> sum + entry.quantity }
    }
    val ownedTotals = remember(owned) {
        owned.filter { it.quantity > 0 }.groupingBy { it.card.id }.fold(0) { sum, entry -> sum + entry.quantity }
    }
    val codes = sets.map { it.code }
    val fallbackSet = remember(codes, refs, ownedTotals) { Binder.defaultSet(codes, refs, ownedTotals) }
    val set = if (savedSet in codes) savedSet else fallbackSet
    val pockets = remember(refs, set, ownedByPrinting, art, altArts, ownedOnly) {
        Binder.pockets(Binder.cards(refs, set), ownedByPrinting, art, altArts, ownedOnly)
    }
    val pages = remember(pockets, pocketsPerPage) { Binder.pages(pockets, pocketsPerPage.count) }
    val progress = Binder.progress(pockets)
    val pager = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    // A new set or layout starts on the first page.
    LaunchedEffect(set, pocketsPerPage, altArts, ownedOnly) { pager.scrollToPage(0) }
    val current = Binder.clampPage(pager.currentPage, pages.size)

    // Keyboard: ← / → turn pages, Home / End go to the first / last. Counts from where a turn under way is going.
    PageKeys { key ->
        val from = Binder.clampPage(pager.targetPage, pages.size)
        val target = when (key) {
            Shortcuts.PageKey.LEFT -> from - 1
            Shortcuts.PageKey.RIGHT -> from + 1
            Shortcuts.PageKey.HOME -> 0
            Shortcuts.PageKey.END -> pages.size - 1
            else -> return@PageKeys false
        }
        scope.launch { pager.animateScrollToPage(Binder.clampPage(target, pages.size)) }
        true
    }

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DropdownField("Set", sets.map { it.code to "${it.code} · ${it.name}" }, set, graph.settings::setBinderSet,
                modifier = Modifier.weight(1.6f))
            DropdownField("Pockets", PocketsPerPage.entries.map { it to "${it.count} per page" }, pocketsPerPage,
                graph.settings::setBinderPockets, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = altArts, onClick = { graph.settings.setBinderAltArts(!altArts) },
                label = { Text("Alt arts in own pockets") })
            FilterChip(selected = ownedOnly, onClick = { graph.settings.setBinderOwnedOnly(!ownedOnly) },
                label = { Text("Owned only") })
        }
        Text("${progress.filled} of ${progress.total} ${if (altArts) "arts" else "cards"} collected",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(current - 1) } }, enabled = current > 0) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous page")
            }
            Text("Page ${current + 1} of ${pages.size}", style = MaterialTheme.typography.bodyMedium)
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(current + 1) } }, enabled = current < pages.size - 1) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next page")
            }
        }
        if (pockets.isEmpty()) {
            Text(if (ownedOnly) "You don't own any cards from this set yet." else "This set has no cards.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().weight(1f)) { index ->
            BinderPage(
                pockets = pages.getOrElse(index) { emptyList() },
                pocketsPerPage = pocketsPerPage,
                cardsById = cardsById,
                onOpenCard = { cardId, printing -> onOpenCard(cardId, printing, pockets.map { it.cardId }.distinct()) },
                onPickArt = { cardId, printing -> graph.binderArt.set(printing, cardId) },
            )
        }
    }
}

/** One binder page: a 3×3, 4×3 or 4×4 grid of pockets, sized to fit. */
@Composable
private fun BinderPage(
    pockets: List<BinderPocket>,
    pocketsPerPage: PocketsPerPage,
    cardsById: Map<String, Card>,
    onOpenCard: (String, String?) -> Unit,
    onPickArt: (String, String) -> Unit,
) {
    val spacing = 6.dp
    BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = 8.dp), contentAlignment = Alignment.TopCenter) {
        val columns = pocketsPerPage.columns
        val rows = pocketsPerPage.count / columns
        val byWidth = (maxWidth - spacing * (columns - 1)) / columns
        val byHeight = (maxHeight - spacing * (rows - 1)) / rows / 1.4f
        val width = min(byWidth, byHeight).coerceAtLeast(10.dp)
        Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
            for (row in 0 until rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    for (column in 0 until columns) {
                        val pocket = pockets.getOrNull(row * columns + column)
                        val card = pocket?.let { cardsById[it.cardId] }
                        if (pocket != null && card != null) {
                            Pocket(pocket, card, width, onOpenCard, onPickArt)
                        } else {
                            Box(Modifier.size(width, width * 1.4f).clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pocket(
    pocket: BinderPocket,
    card: Card,
    width: Dp,
    onOpenCard: (String, String?) -> Unit,
    onPickArt: (String, String) -> Unit,
) {
    val missing = pocket.owned == 0
    val alternate = pocket.printing != card.id
    val label = if (alternate) "${card.name} (${card.printingLabel(pocket.printing)})" else card.name
    val outline = MaterialTheme.colorScheme.outline
    var menu by remember { mutableStateOf(false) }
    Box(
        Modifier.size(width, width * 1.4f)
            .clickable { onOpenCard(card.id, pocket.printing.takeIf { alternate }) }
            .semantics { contentDescription = "${card.id} $label" + if (missing) ", missing" else ", ${pocket.owned} owned" },
    ) {
        if (missing) {
            Column(
                Modifier.fillMaxSize().drawBehind {
                    drawRoundRect(outline, cornerRadius = CornerRadius(6.dp.toPx()),
                        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
                }.padding(4.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                Text(card.id, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = muted, textAlign = TextAlign.Center)
                Text(card.name, fontSize = 9.sp, lineHeight = 11.sp, maxLines = 3, color = muted, textAlign = TextAlign.Center)
                if (alternate) Text(card.printingLabel(pocket.printing), fontSize = 9.sp, color = muted, textAlign = TextAlign.Center)
            }
        } else {
            CardImage(card, width = width, printing = pocket.printing, contentDescription = null)
            if (pocket.owned > 1) {
                Text("×${pocket.owned}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)).padding(horizontal = 5.dp))
            }
        }
        if (pocket.choices.size > 1) {
            Box(Modifier.align(Alignment.BottomStart).padding(4.dp)) {
                Text("Art · ${pocket.choices.size}", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(50))
                        .clickable { menu = true }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .semantics { contentDescription = "Choose the art for ${card.name}" })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    pocket.choices.forEach { printing ->
                        DropdownMenuItem(
                            text = { Text(card.printingLabel(printing)) },
                            leadingIcon = {
                                if (printing == pocket.printing) Icon(Icons.Filled.Check, contentDescription = null)
                                else Spacer(Modifier.width(24.dp))
                            },
                            onClick = { onPickArt(card.id, printing); menu = false },
                        )
                    }
                }
            }
        }
    }
}
