@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.decks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.CardColor
import com.chezley.onepiecetcg.domain.percent
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.ChipRow
import com.chezley.onepiecetcg.ui.components.ColorDots
import com.chezley.onepiecetcg.ui.components.swatch

/**
 * Every Leader in the catalog, most-played first (every tournament / OPTCGSim
 * appearance counts, including events that publish only Leaders), with a
 * search and color filter. Same as the website's LeaderPicker and iOS LeaderPickerView.
 */
@Composable
fun LeaderPickerDialog(
    onDismiss: () -> Unit,
    /**
     * Why a Leader can't be picked (e.g. banned or rotated out in a Competitive deck), as a badge
     * label ("Banned", "Rotated out") and a message: it is marked and explains why when tapped.
     */
    refusal: (Card) -> Pair<String, String>? = { null },
    onPick: (Card) -> Unit,
) {
    var refused by remember { mutableStateOf<String?>(null) }
    val graph = AppGraph.get(LocalContext.current)
    // Follows the catalog, so Leaders seeded after the picker opened (first launch) still appear.
    val cards by remember { graph.cards.observeCards() }.collectAsState(initial = emptyList())
    val leaders = remember(cards) {
        val all = cards.filter { it.isLeader }.associateBy { it.id }
        graph.playRates.sortedLeaders(all.keys.toList()).mapNotNull { all[it] }
    }
    var query by remember { mutableStateOf("") }
    var color by remember { mutableStateOf<String?>(null) }
    val q = query.trim().lowercase()
    val filtered = leaders.filter { l ->
        (color == null || color in l.colors) && (q.isEmpty() || l.name.lowercase().contains(q) || l.id.lowercase().contains(q))
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Choose a Leader") },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Cancel") } },
                )
            },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Leader name or number") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                ChipRow(CardColor.entries.map { it.label }, color, { it }, { color = it }, Modifier.padding(16.dp, 8.dp), tint = ::swatch)
                LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(filtered, key = { it.id }) { leader ->
                        val stats = graph.playRates.leader(leader.id)
                        val why = refusal(leader)
                        Row(
                            Modifier.fillMaxWidth().clickable { if (why != null) refused = why.second else onPick(leader) }.padding(16.dp, 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CardImage(leader, width = 44.dp, contentDescription = null)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(leader.name, fontWeight = FontWeight.SemiBold)
                                    if (why != null) { Spacer(Modifier.width(6.dp)); RedBadge(why.first) }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ColorDots(leader.colors)
                                    Spacer(Modifier.width(4.dp))
                                    Text("${leader.id} · Life ${leader.life ?: "-"} · ${leader.power ?: "-"}",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (stats != null && stats.appearances > 0) {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("${stats.appearances} played", style = MaterialTheme.typography.bodySmall)
                                    stats.winRate?.let { Text("${percent(it)} wins", style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
    refused?.let { message ->
        AlertDialog(
            onDismissRequest = { refused = null },
            title = { Text("Can't use this Leader") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { refused = null }) { Text("OK") } },
        )
    }
}

/** A small red label: "Banned", "Rotated out cards". */
@Composable
fun RedBadge(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error,
        modifier = Modifier.background(MaterialTheme.colorScheme.error.copy(alpha = 0.14f), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}
