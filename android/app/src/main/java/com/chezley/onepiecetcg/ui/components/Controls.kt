package com.chezley.onepiecetcg.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.CardSearch

/**
 * − value + with the plus disabled when [canIncrement] is false. [total] is
 * shown in brackets after the value, e.g. a card's copies across all its
 * printings.
 */
@Composable
fun QuantityStepper(
    value: Int,
    label: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    canIncrement: Boolean = true,
    total: Int? = null,
    canDecrement: Boolean = value > 0,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onDecrement, enabled = canDecrement) {
            Icon(Icons.Outlined.RemoveCircleOutline, contentDescription = "Remove one $label")
        }
        Text("$value", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 20.dp))
        if (total != null) {
            Text("($total)", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = "$total in total" })
        }
        IconButton(onClick = onIncrement, enabled = canIncrement) {
            Icon(Icons.Filled.AddCircle, contentDescription = "Add one $label", tint = if (canIncrement) MaterialTheme.colorScheme.primary else Color.Gray)
        }
    }
}

/** A horizontally scrolling row of single-select chips; tapping the selected chip clears it. */
@Composable
fun <T> ChipRow(
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T?) -> Unit,
    modifier: Modifier = Modifier,
    tint: ((T) -> Color)? = null,
) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(if (isSelected) null else option) },
                label = { Text(label(option)) },
                colors = tint?.let { FilterChipDefaults.filterChipColors(selectedContainerColor = it(option).copy(alpha = 0.3f)) }
                    ?: FilterChipDefaults.filterChipColors(),
            )
        }
    }
}

/**
 * Multi-select rarity chips: tap rarities to show only those (none = all).
 * Used by Browse, Collection and the deck builder. Port of `RarityChips` in
 * web/src/components/ui.tsx and iOS LeaderPickerView.swift.
 */
@Composable
fun RarityChips(options: List<String>, selected: List<String>, onChange: (List<String>) -> Unit, modifier: Modifier = Modifier) {
    if (options.size < 2) return
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { rarity ->
            val name = Card.RARITY_LABELS[rarity] ?: rarity
            FilterChip(
                selected = rarity in selected,
                onClick = { onChange(CardSearch.toggleRarity(selected, rarity)) },
                label = { Text(if (rarity == "SP CARD") "SP" else rarity) },
                modifier = Modifier.semantics { contentDescription = name },
            )
        }
        if (selected.isNotEmpty()) TextButton(onClick = { onChange(emptyList()) }) { Text("All rarities") }
    }
}

/** Centered title + message for empty screens. */
@Composable
fun EmptyState(title: String, message: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (message != null) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
