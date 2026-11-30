package com.chezley.onepiecetcg.ui.decks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.BuyLine
import com.chezley.onepiecetcg.domain.Marketplace
import com.chezley.onepiecetcg.domain.QuickBuy
import com.chezley.onepiecetcg.ui.components.Badge
import com.chezley.onepiecetcg.ui.screens.PrintingOption

/** Lets the player pick which printing (standard or alternate art) of a card their deck uses. */
@Composable
fun ArtPickerDialog(card: Card, selected: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Art · ${card.name}") },
        text = {
            Column {
                Text("Quick buy asks the marketplace for the art you pick here.", style = MaterialTheme.typography.bodySmall)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(100.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 8.dp),
                    modifier = Modifier.heightIn(max = 480.dp),
                ) {
                    items(card.printings) { p -> PrintingOption(card, p, selected = p == selected, width = 84.dp) { onPick(p) } }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Sends a deck to Cardmarket or TCGplayer as a wants list, asking for the art
 * the player chose for each card. Same as the website's QuickBuy and iOS QuickBuyView.
 */
@Composable
fun QuickBuyDialog(viewModel: DeckBuilderViewModel, onDismiss: () -> Unit) {
    val graph = AppGraph.get(LocalContext.current)
    val market by graph.settings.marketplace.collectAsState()
    var onlyMissing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val deckState by viewModel.state.collectAsState()
    val lines by produceState(emptyList<BuyLine>(), onlyMissing, deckState.deck) { value = viewModel.buyLines(onlyMissing) }
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val copies = lines.sumOf { it.quantity }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick buy") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pick where to buy. We build a wants list with the art you chose for each card.", style = MaterialTheme.typography.bodySmall)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Marketplace.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = market == m,
                            onClick = { graph.settings.setMarketplace(m); status = null },
                            shape = SegmentedButtonDefaults.itemShape(i, Marketplace.entries.size),
                        ) { Text(m.title) }
                    }
                }
                market?.let { Text("${it.title} · ${it.region}", style = MaterialTheme.typography.labelSmall) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Only cards I don't own yet", modifier = Modifier.weight(1f))
                    Switch(checked = onlyMissing, onCheckedChange = { onlyMissing = it })
                }
                if (lines.isEmpty()) {
                    Text(if (onlyMissing) "You already own every card in this deck." else "This deck has no cards yet.")
                } else {
                    Text("$copies cards · ${lines.size} lines · ${lines.count { it.artNote != null }} alternate arts", style = MaterialTheme.typography.labelMedium)
                    lines.forEach { line ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${line.quantity}× ${line.name}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Text(line.cardId, style = MaterialTheme.typography.labelSmall)
                            line.artNote?.let { Spacer(Modifier.width(6.dp)); Badge(it, color = MaterialTheme.colorScheme.tertiary) }
                        }
                    }
                }
                val m = market
                if (m != null && lines.isNotEmpty()) {
                    val text = QuickBuy.wantsListText(m, lines)
                    Button(onClick = {
                        if (m == Marketplace.TCGPLAYER) {
                            uriHandler.openUri(QuickBuy.tcgplayerMassEntryUrl(lines))
                            status = "TCGplayer Mass Entry opened with your list. Check the matches, then add them to your cart or save them to a list."
                        } else {
                            clipboard.setText(AnnotatedString(text))
                            uriHandler.openUri(QuickBuy.CARDMARKET_WANTS_URL)
                            status = "List copied. On Cardmarket: create a wants list → \"Add deck list\" → paste."
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (m == Marketplace.CARDMARKET) "Copy list & open Cardmarket Wants" else "Open in TCGplayer Mass Entry")
                    }
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(text)); status = "List copied." }, modifier = Modifier.fillMaxWidth()) {
                        Text("Copy list")
                    }
                    status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    Text(
                        if (m == Marketplace.CARDMARKET) "Versions: V.1 is the standard art, V.2 onwards the parallels in release order. Reprints are requested as any version."
                        else "Alternate arts are requested as \"(Parallel)\". Mass Entry shows any line it couldn't match so you can fix it there.",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    SelectionContainer {
                        Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
