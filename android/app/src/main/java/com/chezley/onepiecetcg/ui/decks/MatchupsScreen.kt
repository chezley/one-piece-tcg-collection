@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.decks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.domain.Legal
import com.chezley.onepiecetcg.domain.MatchupRow
import com.chezley.onepiecetcg.domain.MatchupSplit
import com.chezley.onepiecetcg.domain.Matchups
import com.chezley.onepiecetcg.domain.percent
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.ColorDots
import com.chezley.onepiecetcg.ui.components.CreditText
import com.chezley.onepiecetcg.ui.components.EmptyState
import kotlinx.coroutines.flow.map

/**
 * The current set's best 20 Leaders; tapping one shows its head-to-head win
 * rates (overall, going 1st, going 2nd) against the other 19. Same screen as
 * web/src/pages/MatchupsPage.tsx and iOS MatchupsView.
 */
@Composable
fun MatchupsScreen(onBack: () -> Unit) {
    val graph = AppGraph.get(LocalContext.current)
    val dataset = graph.playRates.dataset
    val catalog by remember { graph.cards.observeCards().map { l -> l.associateBy { it.id } } }.collectAsState(initial = emptyMap())
    val meta = remember(dataset) { Matchups.metaLeaders(dataset) }
    val ids = meta.map { it.id }
    val turnOrder = Matchups.hasTurnOrderData(dataset)
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Scaffold(topBar = {
        TopAppBar(title = { Text("Matchups" + (dataset.set?.let { " · $it" } ?: "")) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        })
    }) { padding ->
        if (meta.isEmpty()) {
            EmptyState("No matchup data yet", "The daily refresh adds results from tournaments and OPTCGSim.", Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            itemsIndexed(meta, key = { _, l -> l.id }) { index, leader ->
                val card = catalog[leader.id]
                val open = expanded == leader.id
                Row(
                    Modifier.fillMaxWidth().clickable { expanded = if (open) null else leader.id }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("${index + 1}", style = MaterialTheme.typography.labelMedium, color = muted, textAlign = TextAlign.End, modifier = Modifier.width(20.dp))
                    if (card != null) CardImage(card, width = 36.dp, contentDescription = null) else Spacer(Modifier.width(36.dp))
                    Column(Modifier.weight(1f)) {
                        Text(card?.name ?: leader.id, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            card?.let { ColorDots(it.colors); Spacer(Modifier.width(4.dp)) }
                            Text(leader.id, style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${percent(leader.winRate)} wins", style = MaterialTheme.typography.bodySmall)
                        Text("${percent(leader.playShare)} play · ${leader.games} games", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    Icon(if (open) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = muted)
                }
                if (open) {
                    MatchupTable(Matchups.rows(dataset, leader.id, ids), card?.name ?: leader.id, turnOrder) { catalog[it]?.name ?: it }
                }
                HorizontalDivider()
            }
            item {
                Text(
                    "${dataset.set ?: "Current set"} since ${dataset.from}. The top ${meta.size} Leaders by win rate adjusted for how often they were played " +
                        "(as if each also had ${Matchups.PRIOR_GAMES} games at 50%); Leaders under ${percent(Matchups.MIN_PLAY_SHARE)} of play are left out. Tap a Leader for its matchups.",
                    style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(16.dp),
                )
                CreditText(Legal.Credits.PLAY_RATES, Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
private fun MatchupTable(rows: List<MatchupRow>, leaderName: String, turnOrderKnown: Boolean, name: (String) -> String) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row {
            Text("vs", style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.weight(2f))
            listOf("Overall", "Going 1st", "Going 2nd").forEach {
                Text(it, style = MaterialTheme.typography.labelSmall, color = muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        rows.forEach { row ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name(row.opponent), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(2f))
                WinCell(row.overall, Modifier.weight(1f))
                WinCell(row.first, Modifier.weight(1f))
                WinCell(row.second, Modifier.weight(1f))
            }
        }
        Text(
            "Win rate of $leaderName and games played. Faded: under ${Matchups.LOW_SAMPLE_GAMES} games." +
                if (turnOrderKnown) "" else " Going 1st / 2nd: none of the current sources record who went first yet.",
            style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Green when the row's Leader is favoured, red when it isn't; faded when the sample is small. */
@Composable
private fun WinCell(split: MatchupSplit?, modifier: Modifier) {
    val rate = split?.winRate
    if (split == null || rate == null) {
        Text("–", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = modifier.clearAndSetSemantics { contentDescription = "No data" })
        return
    }
    Column(
        modifier.alpha(if (split.games < Matchups.LOW_SAMPLE_GAMES) 0.5f else 1f)
            .clearAndSetSemantics { contentDescription = "${percent(rate)} in ${split.games} games" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(percent(rate), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
            color = when {
                rate >= 0.55 -> Color(0xFF1F8A4C)
                rate <= 0.45 -> Color(0xFFC62828)
                else -> MaterialTheme.colorScheme.onSurface
            })
        Text("${split.games}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
