package com.chezley.onepiecetcg.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.chezley.onepiecetcg.ui.components.searchFieldKeys
import com.chezley.onepiecetcg.ui.components.reveal
import com.chezley.onepiecetcg.ui.components.rememberListCursor
import com.chezley.onepiecetcg.ui.components.keyCursor
import com.chezley.onepiecetcg.ui.components.SearchShortcut
import com.chezley.onepiecetcg.ui.components.PageKeys
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.OwnedCard
import com.chezley.onepiecetcg.data.repository.CardRepository
import com.chezley.onepiecetcg.domain.GradedCollection
import com.chezley.onepiecetcg.domain.Grading
import com.chezley.onepiecetcg.domain.GradingCompany
import com.chezley.onepiecetcg.ui.components.CardImage
import com.chezley.onepiecetcg.ui.components.ChipRow
import com.chezley.onepiecetcg.ui.components.EmptyState
import kotlinx.coroutines.launch

// Graded copies (slabs): the badge, the card page's graded section and its
// editor, and Collection → Graded. Port of web/src/pages/GradedCopies.tsx,
// `GradeBadge` in web/src/components/ui.tsx and `GradedListView` in
// web/src/pages/CollectionPage.tsx (iOS: Views/GradedViews.swift) — change them together.

/** A small slab-style badge: "PSA 10". */
@Composable
fun GradeBadge(grading: Grading, small: Boolean = false) {
    val shape = RoundedCornerShape(3.dp)
    val background = if (grading.blackLabel) Brush.verticalGradient(listOf(Color(0xFF2A2A2A), Color.Black))
    else Brush.verticalGradient(listOf(Color.White, Color(0xFFDFE3EA)))
    Text(
        grading.badge,
        color = if (grading.blackLabel) Color(0xFFE8C766) else Color(0xFF9B1C1C),
        fontWeight = FontWeight.ExtraBold,
        fontSize = if (small) 7.sp else 11.sp,
        maxLines = 1,
        modifier = Modifier
            .background(background, shape)
            .border(0.5.dp, Color.Gray, shape)
            .padding(horizontal = if (small) 2.dp else 6.dp, vertical = 0.dp)
            .semantics { contentDescription = grading.label?.let { "${grading.badge}, $it" } ?: grading.badge },
    )
}

/** A card image with the slab badge of a graded copy on top. */
@Composable
fun GradedCardImage(card: Card, width: Dp, printing: String?, grading: Grading?, contentDescription: String? = card.name) {
    Box(contentAlignment = Alignment.TopCenter) {
        CardImage(card, width = width, printing = printing, contentDescription = contentDescription)
        if (grading != null) {
            Box(Modifier.padding(top = if (width < 80.dp) 2.dp else 8.dp)) { GradeBadge(grading, small = width < 80.dp) }
        }
    }
}

/** Adds or edits a slab: company, grade, certification number. */
@Composable
fun GradingDialog(
    title: String,
    initial: Grading? = null,
    /** Raw copies of the printing; when above 0, offers to grade one of them instead of adding a copy. */
    rawCopies: Int = 0,
    onDismiss: () -> Unit,
    onSave: (Grading, Boolean) -> Unit,
) {
    var company by remember { mutableStateOf(initial?.company ?: GradingCompany.PSA) }
    var companyName by remember { mutableStateOf(initial?.companyName.orEmpty()) }
    var gradeText by remember { mutableStateOf(initial?.let { Grading.formatGradeNumber(it.grade) } ?: "10") }
    var certNumber by remember { mutableStateOf(initial?.certNumber.orEmpty()) }
    var blackLabel by remember { mutableStateOf(initial?.blackLabel ?: false) }
    var fromRaw by remember { mutableStateOf(false) }
    var companyMenu by remember { mutableStateOf(false) }
    val grading = Grading.parseGrade(gradeText)?.let { Grading(company, companyName, it, certNumber, blackLabel) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton(onClick = { companyMenu = true }) { Text("Company: ${company.pickerTitle}") }
                    DropdownMenu(expanded = companyMenu, onDismissRequest = { companyMenu = false }) {
                        GradingCompany.entries.forEach { c ->
                            DropdownMenuItem(text = { Text(c.pickerTitle) }, onClick = { company = c; companyMenu = false })
                        }
                    }
                }
                if (company == GradingCompany.OTHER) {
                    OutlinedTextField(companyName, { companyName = it }, label = { Text("Company name") }, singleLine = true)
                }
                OutlinedTextField(
                    gradeText, { gradeText = it },
                    label = { Text("Grade") },
                    singleLine = true,
                    isError = grading == null,
                    supportingText = {
                        Text(grading?.label ?: if (grading == null) "1 to 10, halves allowed (e.g. 9.5)" else "")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(certNumber, { certNumber = it }, label = { Text("Cert number (optional)") }, singleLine = true)
                if (company == GradingCompany.BGS && Grading.parseGrade(gradeText) == 10.0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(blackLabel, { blackLabel = it })
                        Text("Black Label")
                    }
                }
                if (rawCopies > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(fromRaw, { fromRaw = it })
                        Text("One of my raw copies")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { grading?.let { onSave(it, fromRaw) }; onDismiss() }, enabled = grading != null) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The card page's graded copies of one card; new slabs go to the printing shown. */
@Composable
fun GradedCopiesSection(card: Card, state: CardDetailUiState, viewModel: CardDetailViewModel) {
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<OwnedCard?>(null) }
    val count = state.graded.sumOf { it.quantity }
    Section(if (count > 0) "Graded copies · $count" else "Graded copies") {
        state.graded.forEach { entry ->
            val g = entry.grading ?: return@forEach
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                GradeBadge(g)
                Spacer(Modifier.width(8.dp))
                Text(
                    listOfNotNull(g.label, entry.printing?.let { card.printingLabel(it) }, g.certNumber?.let { "Cert $it" },
                        if (entry.quantity > 1) "×${entry.quantity}" else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { editing = entry }) { Text("Edit") }
                TextButton(onClick = { viewModel.removeGraded(entry) }) { Text("Remove") }
            }
        }
        OutlinedButton(onClick = { adding = true }) { Text("Add graded copy") }
    }
    if (adding) {
        GradingDialog("Add graded copy", rawCopies = state.quantity, onDismiss = { adding = false }) { g, fromRaw -> viewModel.addGraded(g, fromRaw) }
    }
    editing?.let { entry ->
        GradingDialog("Edit graded copy", initial = entry.grading, onDismiss = { editing = null }) { g, _ -> viewModel.editGrading(entry, g) }
    }
}

/** Collection → Graded: only the graded copies, with sorting and a company filter. */
@Composable
fun GradedCollectionContent(
    owned: List<OwnedCard>,
    sort: GradedCollection.Sort,
    repository: CardRepository,
    /** Gets the card ID, the printing (null: standard art) and the IDs of the cards listed. */
    onOpenCard: (cardId: String, printing: String?, trail: List<String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var company by remember { mutableStateOf<GradingCompany?>(null) }
    val scope = rememberCoroutineScope()
    val slabs = owned.filter { it.isGraded }.sumOf { it.quantity }
    val rows = remember(owned, query, sort, company) { GradedCollection.rows(owned, query, sort, company) }
    if (slabs == 0) {
        EmptyState("No graded cards yet", "Open a card you own and choose Add graded copy to add a slab (PSA, BGS, CGC…).")
        return
    }
    val companies = GradingCompany.entries.filter { c -> owned.any { it.grading?.company == c } }
    // Keyboard: arrows mark a row, Enter opens it, − removes a copy, Ctrl+F searches.
    val list = rememberLazyListState()
    val search = remember { FocusRequester() }
    val open = { row: GradedCollection.Row -> onOpenCard(row.card.id, row.printing.takeIf { it != row.card.id }, rows.map { it.card.id }.distinct()) }
    val cursor = rememberListCursor(
        ids = { rows.map { it.key } },
        reveal = { list.reveal(it) },
        onOpen = { open(rows[it]) },
        onStep = { index, delta ->
            val row = rows[index]
            if (delta < 0) scope.launch { repository.updateOwnedCard(row.entry, row.quantity - 1) }
        },
    )
    PageKeys(cursor::onKey)
    SearchShortcut { search.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search graded cards") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).searchFieldKeys(search, onDown = cursor::start),
        )
        if (companies.size > 1) {
            ChipRow(
                options = companies,
                selected = company,
                label = { it.label },
                onSelect = { company = it },
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp).semantics { contentDescription = "Grading company" },
            )
        }
        Text("$slabs graded ${if (slabs == 1) "card" else "cards"}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp, 4.dp, 16.dp, 8.dp))
        if (rows.isEmpty()) EmptyState("No graded cards match")
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
            items(rows, key = { it.key }) { row ->
                Row(Modifier.keyCursor(cursor.id == row.key).fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).clickable { open(row) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GradedCardImage(row.card, 40.dp, row.printing, row.grading, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(row.card.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GradeBadge(row.grading)
                                Spacer(Modifier.width(4.dp))
                                Text(listOfNotNull(row.grading.label, row.printing, row.grading.certNumber?.let { "Cert $it" }).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (row.quantity > 1) Text("×${row.quantity}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { scope.launch { repository.updateOwnedCard(row.entry, row.quantity - 1) } }) { Text("Remove") }
                }
                HorizontalDivider()
            }
        }
    }
}
