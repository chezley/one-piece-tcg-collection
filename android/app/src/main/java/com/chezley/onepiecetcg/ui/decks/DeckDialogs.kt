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
import androidx.compose.ui.text.font.FontWeight
import com.chezley.onepiecetcg.domain.ArtCopies
import com.chezley.onepiecetcg.domain.Printings
import com.chezley.onepiecetcg.ui.components.QuantityStepper
import com.chezley.onepiecetcg.ui.screens.PrintingOption

/**
 * Lets the player pick which printing (standard or alternate art) of a card
 * their deck uses. Tapping an art plays every copy in it. With more than one
 * copy, the other arts get − / + steppers that move copies to and from that
 * main art, to mix arts ("2× Standard, 1× TR, 1× SP"). Same as the website's
 * `ArtPicker` and iOS `ArtPickerView`.
 */
@Composable
fun ArtPickerDialog(
    card: Card,
    /** The deck's main art for the card. */
    main: String,
    /** Copies the deck plays (1 for the Leader). */
    count: Int,
    /** How those copies split across the card's arts. */
    split: List<ArtCopies>,
    onDismiss: () -> Unit,
    /** Plays every copy in a printing. */
    onPick: (String) -> Unit,
    canStep: (String, Int) -> Boolean = { _, _ -> false },
    onStep: (String, Int) -> Unit = { _, _ -> },
) {
    val mixing = count > 1
    fun copies(p: String) = split.firstOrNull { it.printing == p }?.copies ?: 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Art · ${card.name}") },
        text = {
            Column {
                Text(
                    if (mixing) "Tap an art to play all $count copies in it, or use − and + to mix arts. Copies you add come from the ${card.printingLabel(main)} art."
                    else "Quick buy asks the marketplace for the art you pick here.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (mixing) {
                    Text(Printings.summary(split, card.id, card::printingLabel) ?: "$count× Standard",
                        style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(100.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 8.dp),
                    modifier = Modifier.heightIn(max = 480.dp),
                ) {
                    items(card.printings) { p ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            PrintingOption(card, p, selected = if (mixing) copies(p) > 0 else p == main, width = 84.dp) { onPick(p) }
                            if (mixing) {
                                if (p == main) {
                                    Text("${copies(p)}× · main art", style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(vertical = 12.dp))
                                } else {
                                    QuantityStepper(
                                        copies(p), card.printingLabel(p),
                                        onDecrement = { onStep(p, -1) }, onIncrement = { onStep(p, 1) },
                                        canIncrement = canStep(p, 1), canDecrement = canStep(p, -1),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { if (mixing) TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = { if (!mixing) TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
