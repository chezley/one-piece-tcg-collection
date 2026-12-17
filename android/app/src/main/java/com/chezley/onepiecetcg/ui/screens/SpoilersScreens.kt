@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.domain.Legal
import com.chezley.onepiecetcg.domain.SpoilerEntry
import com.chezley.onepiecetcg.domain.SpoilerSet
import com.chezley.onepiecetcg.domain.Spoilers
import com.chezley.onepiecetcg.ui.components.CreditText
import com.chezley.onepiecetcg.ui.components.EmptyState
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/*
 * Spoilers: the next sets Bandai has announced, soonest first, and each set's
 * revealed cards. Reached from the banner at the top of Browse. Same screens
 * as web/src/pages/SpoilersPage.tsx and iOS Views/SpoilersView.swift.
 */

/** "Dec 18, 2026" for a `YYYY-MM-DD` day. */
fun formatDay(day: String): String =
    runCatching { LocalDate.parse(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) }.getOrDefault(day)

@Composable
private fun BackScaffold(title: String, onBack: () -> Unit, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        })
    }, content = content)
}

/** A picture loaded from Bandai's site (product art, reveal art, spoiler card art). */
@Composable
fun RemoteImage(url: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Fit) {
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = contentScale, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun CardArt(url: String?, width: Dp) {
    RemoteImage(url, Modifier.width(width).aspectRatio(5f / 7f), ContentScale.Crop)
}

/** Browse's link to Spoilers, naming the next release. Nothing when no set is announced. */
@Composable
fun SpoilersBanner(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val store = AppGraph.get(LocalContext.current).spoilers
    val today = Spoilers.todayISO()
    val sets = Spoilers.upcomingSets(store.dataset.sets, today)
    val next = sets.firstOrNull() ?: return
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onOpen).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Spoilers", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary).padding(horizontal = 8.dp, vertical = 2.dp))
        Column(Modifier.weight(1f)) {
            Text("Next: ${next.code} ${next.name}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${Spoilers.countdownLabel(next.releaseDate, today)} · ${sets.size} upcoming ${if (sets.size == 1) "set" else "sets"}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

@Composable
fun SpoilersScreen(onBack: () -> Unit, onOpenSet: (String) -> Unit) {
    val store = AppGraph.get(LocalContext.current).spoilers
    val today = Spoilers.todayISO()
    val sets = Spoilers.upcomingSets(store.dataset.sets, today)
    BackScaffold("Spoilers", onBack) { padding ->
        if (sets.isEmpty()) {
            EmptyState("No upcoming sets announced", "The daily refresh adds new sets as soon as Bandai announces them.", Modifier.padding(padding))
            return@BackScaffold
        }
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(sets, key = { it.id }) { set ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenSet(set.id) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RemoteImage(set.images.firstOrNull()?.url, Modifier.size(56.dp), ContentScale.Crop)
                    Column(Modifier.weight(1f)) {
                        Text("${set.code} · ${set.name}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${set.kind} · ${formatDay(set.releaseDate)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Spoilers.revealLabel(set) + if (set.revealURL != null) " · Bandai's reveal site is open" else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    Text(Spoilers.countdownLabel(set.releaseDate, today), style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider()
            }
            item {
                Text("From Bandai's official site, plus unofficial spoilers tracked by Card Kaizoku and OPTCG.GG (marked \"via Card Kaizoku\" or \"via OPTCG.GG\"). Each set links to Bandai's reveal site and card list as soon as they open.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                CreditText(Legal.Credits.SPOILERS, Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

private enum class SpoilerLayout { List, Grid }

/** "OP19-001 · L · Leader · Life 5 · 5000" for full cards, the number and Bandai's caption for reveal-only ones. */
fun spoilerSummary(e: SpoilerEntry): String {
    val c = e.card ?: return listOf(e.id, e.reveal?.caption ?: "On the reveal site").joinToString(" · ")
    val amount = c.life?.let { "Life $it" } ?: c.cost?.let { "Cost $it" }
    val source = Spoilers.sourceName(c)?.let { "via $it" }
    return listOfNotNull(e.id, c.rarity, c.category, amount, c.power?.toString(), source).filter { it.isNotEmpty() }.joinToString(" · ")
}

private fun entryImage(e: SpoilerEntry): String? = e.card?.imageURL ?: e.reveal?.image?.url

/** One upcoming set: dates, contents, Bandai's highlights, art and links, and its card list. */
@Composable
fun SpoilerSetScreen(setId: String, onBack: () -> Unit, onOpenCard: (String) -> Unit) {
    val store = AppGraph.get(LocalContext.current).spoilers
    val set = store.dataset.sets.firstOrNull { it.id == setId } ?: return
    val uri = LocalUriHandler.current
    val today = Spoilers.todayISO()
    var query by rememberSaveable { mutableStateOf("") }
    var color by rememberSaveable { mutableStateOf<String?>(null) }
    var layout by rememberSaveable { mutableStateOf(SpoilerLayout.List) }
    val entries = Spoilers.cardList(set)
    val shown = Spoilers.filterCardList(entries, query, color)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    BackScaffold("${set.code} ${set.name}", onBack) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Section(null) {
                    set.description?.let { Text(it) }
                    Fact("Release", "${formatDay(set.releaseDate)} (${Spoilers.countdownLabel(set.releaseDate, today).lowercase()})")
                    set.preReleaseDate?.let { Fact("Pre-release", formatDay(it)) }
                    Fact("Type", set.kind)
                    set.price?.let { Fact("Price", it) }
                    set.contents?.let { Fact("Contents", it) }
                    set.highlights.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    Spoilers.setLinks(set).forEach { link ->
                        TextButton(onClick = { uri.openUri(link.url) }, contentPadding = PaddingValues(0.dp)) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(link.label)
                        }
                    }
                    if (set.revealURL == null) {
                        Text("Bandai hasn't opened a reveal site for ${set.code} yet; it's linked here once it does.",
                            style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
            }
            items(set.images, key = { it.id }) { RemoteImage(it.url, Modifier.fillMaxWidth()) }
            item { Text("Card list", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp)) }
            if (entries.isEmpty()) {
                item {
                    EmptyState("No cards revealed yet", "Cards appear here as soon as Bandai shows them on its reveal site or card list for ${set.code}.")
                }
                return@LazyColumn
            }
            item {
                OutlinedTextField(query, { query = it }, placeholder = { Text("Name, number, trait or effect") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SpoilerLayout.entries.forEachIndexed { i, l ->
                        SegmentedButton(layout == l, { layout = l }, SegmentedButtonDefaults.itemShape(i, SpoilerLayout.entries.size)) { Text(l.name) }
                    }
                }
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spoilers.filterColors(set).forEach { c ->
                        FilterChip(selected = color == c, onClick = { color = if (color == c) null else c }, label = { Text(c) })
                    }
                }
            }
            item { Text(Spoilers.revealLabel(set), style = MaterialTheme.typography.bodySmall, color = muted) }
            if (shown.isEmpty()) {
                item { EmptyState("No cards match", "Try a different search or color.") }
            } else if (layout == SpoilerLayout.List) {
                items(shown, key = { it.id }) { e ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenCard(e.id) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CardArt(entryImage(e), 40.dp)
                        Column(Modifier.weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(spoilerSummary(e), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 2)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = muted)
                    }
                    HorizontalDivider()
                }
            } else {
                items(shown.chunked(3)) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { e ->
                            Column(Modifier.weight(1f).clickable { onOpenCard(e.id) }.semantics(mergeDescendants = true) { contentDescription = "${e.name}, ${e.id}" }) {
                                CardArt(entryImage(e), 104.dp)
                                Text(e.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(e.card?.let { "${e.id} · ${it.rarity}" } ?: e.id, style = MaterialTheme.typography.labelSmall, color = muted)
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(90.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** A card-list entry's art, Bandai's caption and, once listed, full text. */
@Composable
fun SpoilerCardScreen(setId: String, cardId: String, onBack: () -> Unit) {
    val store = AppGraph.get(LocalContext.current).spoilers
    val set: SpoilerSet = store.dataset.sets.firstOrNull { it.id == setId } ?: return
    val entry = Spoilers.cardList(set).firstOrNull { it.id == cardId } ?: return
    val uri = LocalUriHandler.current
    val card = entry.card
    val stats = if (card != null) listOf(
        "Number" to card.id,
        "Rarity" to card.rarity,
        "Category" to card.category,
        "Colors" to card.colors.joinToString(" / "),
        (if (card.life != null) "Life" else "Cost") to (card.life ?: card.cost)?.toString(),
        "Power" to card.power?.toString(),
        "Counter" to card.counter?.toString(),
        "Attribute" to card.attribute,
        "Types" to card.traits.joinToString(" / "),
    ).filter { !it.second.isNullOrEmpty() } else listOf("Number" to entry.id)
    BackScaffold(entry.name, onBack) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    RemoteImage(entryImage(entry), Modifier.widthIn(max = 500.dp).fillMaxWidth().aspectRatio(5f / 7f))
                }
            }
            entry.reveal?.caption?.let { item { Text(it, style = MaterialTheme.typography.titleMedium) } }
            item {
                Section(null) {
                    stats.forEach { LabeledRow(it.first, it.second ?: "") }
                    if (card == null) {
                        Text("Full card text comes once Bandai adds ${set.code} to its card list.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            card?.effect?.let { item { Section("Effect") { Text(it) } } }
            card?.trigger?.let { item { Section("Trigger") { Text(it) } } }
            val reveal = set.revealURL
            if (entry.reveal != null && reveal != null) {
                item { TextButton(onClick = { uri.openUri(reveal) }) { Text("See it on Bandai's reveal site") } }
            }
            Spoilers.sourceName(card)?.let { name ->
                item {
                    Column {
                        card?.sourceURL?.let { link -> TextButton(onClick = { uri.openUri(link) }) { Text("See it on $name") } }
                        Text("Unofficial spoiler from $name, mostly from Bandai's Japanese reveals; details can change before release.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
