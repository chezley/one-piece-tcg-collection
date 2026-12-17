@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import com.chezley.onepiecetcg.domain.Marketplace
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.account.AccountStore
import com.chezley.onepiecetcg.ThemeSetting
import com.chezley.onepiecetcg.domain.Backup
import com.chezley.onepiecetcg.domain.BackupCodec
import com.chezley.onepiecetcg.ui.components.DropdownField
import com.chezley.onepiecetcg.ui.components.ShortcutsSheet
import com.chezley.onepiecetcg.navigation.OnePieceDestination
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Settings" tab: theme, marketplace (prices and Quick buy), backup export / import (the same file as the website
 * and iOS app, so data moves between them), delete all data, catalog info and
 * version, data sources and privacy policy. Port of the website's SettingsPage and iOS SettingsView.
 */
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onOpenDataSources: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onOpenAccount: () -> Unit = {},
) {
    val context = LocalContext.current
    val graph = AppGraph.get(context)
    val scope = rememberCoroutineScope()
    val theme by graph.settings.theme.collectAsState()
    val market by graph.settings.marketplace.collectAsState()
    val onlyMissing by graph.settings.quickBuyOnlyMissing.collectAsState()
    val shortcutsOn by graph.settings.shortcutsEnabled.collectAsState()
    var showingShortcuts by remember { mutableStateOf(false) }
    val ownedCount by remember { graph.cards.observeOwnedCards().map { it.size } }.collectAsState(initial = 0)
    val deckCount by remember { graph.decks.observeDecks().map { it.size } }.collectAsState(initial = 0)
    val loggedGames by graph.gameLog.games.collectAsState()
    val cardCount by remember { graph.cards.observeCards().map { it.size } }.collectAsState(initial = 0)
    val setCount by remember { graph.cards.observeSets().map { it.size } }.collectAsState(initial = 0)
    var message by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<Backup?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val version = remember { appVersion(context) }
    val accountState by graph.account.state.collectAsState()
    // Said before replacing or deleting data: while signed in, sync changes the other devices too.
    val syncNote = if (accountState.status == AccountStore.Status.SIGNED_IN) " While you’re signed in, this also changes them on your other devices." else ""

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching {
                val text = BackupCodec.encode(graph.backups.makeBackup(version))
                withContext(Dispatchers.IO) { write(context, uri, text) }
                "Backup exported."
            }.getOrElse { it.message ?: "Couldn't export the backup." }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { BackupCodec.decode(withContext(Dispatchers.IO) { read(context, uri) }) }
                .onSuccess { pendingImport = it }
                .onFailure { message = it.message ?: "That file isn't a One Piece TCG backup." }
        }
    }

    Scaffold(modifier = modifier, topBar = { TopAppBar(title = { Text("Settings") }) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { AccountSection(onOpenAccount) }
            item {
                Section("Appearance") {
                    DropdownField("Theme", ThemeSetting.entries.map { it to it.title }, theme, { graph.settings.setTheme(it) })
                }
            }
            item {
                Section("Keyboard") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Keyboard shortcuts", modifier = Modifier.weight(1f))
                        Switch(checked = shortcutsOn, onCheckedChange = { graph.settings.setShortcutsEnabled(it) })
                    }
                    OutlinedButton(onClick = { showingShortcuts = true }) { Text("Show all shortcuts") }
                    Text("With a hardware keyboard, Ctrl+1 to Ctrl+7 switch tabs and Ctrl+/ shows every shortcut.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Section("Marketplace") {
                    DropdownField("Marketplace", Marketplace.entries.map { it to "${it.title} (${it.region})" }, market, { graph.settings.setMarketplace(it) })
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Only cards I don't own yet", modifier = Modifier.weight(1f))
                        Switch(checked = onlyMissing, onCheckedChange = { graph.settings.setQuickBuyOnlyMissing(it) })
                    }
                    Text(
                        if (market == Marketplace.TCGPLAYER) "Card prices come from TCGplayer. Quick buy in the deck builder opens TCGplayer Mass Entry straight away with your list filled in. Alternate arts are requested as \"(Parallel)\"."
                        else "Prices are the lowest Cardmarket listing; arts Cardmarket can’t be matched to (some alternate arts, reprints, promos) show TCGplayer prices. Quick buy in the deck builder opens Cardmarket straight away and copies your list: create a wants list → \"Add deck list\" → paste. Each line names the art’s version and expansion on Cardmarket, e.g. \"1x Sanji OP12-070 (V.2) (Legacy of the Master)\"; reprints are requested as any version.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Section("Your data") {
                    Text("Your collection, decks and logged games are saved on this device. A backup is the same file the website and iOS app use, so you can move your data between them.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LabeledRow("Collection entries", "$ownedCount")
                    LabeledRow("Decks", "$deckCount")
                    LabeledRow("Logged games", "${loggedGames.size}")
                    OutlinedButton(onClick = { exporter.launch("logposedeck-backup-${BackupCodec.formatDate(System.currentTimeMillis()).take(10)}.json") }) {
                        Text("Export backup")
                    }
                    OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                        Text("Import backup")
                    }
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete all data", color = MaterialTheme.colorScheme.error) }
                    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                }
            }
            item {
                Section("Catalog") {
                    val ds = graph.playRates.dataset
                    LabeledRow("Cards", "%,d".format(cardCount))
                    LabeledRow("Sets", "$setCount")
                    LabeledRow("Play-rate window", if (ds.from.isEmpty()) "Not available" else "${ds.set?.let { "$it · " } ?: ""}${ds.from} – ${ds.to}")
                    val pd = graph.prices.dataset
                    LabeledRow("Prices", if (pd.updated.isEmpty()) "Not available"
                        else "${pd.updated} · ${if (market == Marketplace.CARDMARKET && pd.cardmarket != null) "Cardmarket (EUR)" else "TCGplayer (USD)"}")
                }
            }
            item {
                Section("About") {
                    LabeledRow("Version", version)
                    TextButton(onClick = onOpenDataSources) { Text("Data sources and credits") }
                    TextButton(onClick = onOpenPrivacy) { Text("Privacy policy") }
                    Text("The website, iOS app and Android app are always released on the same version.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    DisclaimerText()
                }
            }
        }
    }

    if (showingShortcuts) ShortcutsSheet(OnePieceDestination.entries.map { it.label }) { showingShortcuts = false }

    pendingImport?.let { backup ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Replace your collection, decks and logged games with this backup?") },
            text = { Text("The backup has ${backup.collection.size} collection entries, ${backup.decks.size} decks and ${backup.games?.size ?: 0} logged games.$syncNote") },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    scope.launch {
                        message = runCatching { graph.backups.restore(backup) }.fold(
                            onSuccess = { r ->
                                if (r.skippedCards > 0) "Backup restored. ${r.skippedCards} cards that aren't in this app's catalog were skipped." else "Backup restored."
                            },
                            onFailure = { it.message ?: "Couldn't restore the backup." },
                        )
                    }
                }) { Text("Replace", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Cancel") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete your whole collection, all decks and logged games from this device?") },
            text = if (syncNote.isEmpty()) null else ({ Text(syncNote.trim()) }),
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { graph.backups.deleteAll(); message = "All data deleted." }
                }) { Text("Delete all data", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

private fun write(context: Context, uri: Uri, text: String) {
    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
}

private fun read(context: Context, uri: Uri): String =
    context.contentResolver.openInputStream(uri)!!.use { it.reader().readText() }
