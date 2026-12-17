@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import com.chezley.onepiecetcg.R
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.account.AccountStore
import com.chezley.onepiecetcg.data.sync.SyncManager
import com.chezley.onepiecetcg.domain.Sync
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import com.chezley.onepiecetcg.domain.Account
import com.chezley.onepiecetcg.domain.AuthProvider
import com.chezley.onepiecetcg.domain.Legal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private val SUCCESS = Color(0xFF2E7D32)

/**
 * Settings → Account: sign in, or who is signed in, Manage account and Sign out.
 * Port of iOS `AccountSection` (OnePieceTCG/Views/AccountView.swift) and the website's
 * `AccountPanel` (web/src/pages/AccountPage.tsx). Nothing shows while accounts are unavailable.
 */
@Composable
fun AccountSection(onOpenAccount: () -> Unit) {
    val store = AppGraph.get(LocalContext.current).account
    val state by store.state.collectAsState()
    when (state.status) {
        AccountStore.Status.LOADING, AccountStore.Status.UNAVAILABLE ->
            state.errorMessage?.let { Section("Account") { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) } }
        AccountStore.Status.SIGNED_OUT -> Section("Account") {
            SignInButtons(store, state, state.providers, linking = false)
            AccountMessages(state)
            Text(
                "Signing in is optional: everything works without an account, and your collection and decks stay on this device. Sign in to sync your collection, decks, logged games, binder art and marketplace settings with the website and your other devices.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AccountStore.Status.SIGNED_IN -> {
            val account = state.account ?: return
            val scope = rememberCoroutineScope()
            Section("Account") {
                LabeledRow("Signed in as ${Account.accountTitle(account)}", account.identities.joinToString(", ") { it.provider.title })
                OutlinedButton(onClick = onOpenAccount) { Text("Manage account") }
                TextButton(onClick = { scope.launch { store.signOut() } }, enabled = !state.isWorking) { Text("Sign out") }
                AccountMessages(state)
            }
            Spacer(Modifier.height(12.dp))
            SyncSection()
        }
    }
}

/**
 * Settings → Sync (signed in): status, Sync now, the first-sync question and the backup kept
 * before it. Port of `SyncRows` in the website's `web/src/pages/AccountPage.tsx` and iOS `SyncSection`.
 */
@Composable
private fun SyncSection() {
    val context = LocalContext.current
    val sync = AppGraph.get(context).sync
    val ui by sync.ui.collectAsState()
    val scope = rememberCoroutineScope()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(sync.backupFile.readBytes()) } }
            }
        }
    }
    Section("Sync") {
        when (val status = ui.status) {
            is SyncManager.Status.Confirm -> {
                Text("Merge this device with your account?", fontWeight = FontWeight.SemiBold)
                Text(Sync.firstSyncMessage(status.preview), style = MaterialTheme.typography.bodySmall)
                Button(onClick = { scope.launch { sync.confirmFirstSync() } }) { Text("Merge and sync") }
                TextButton(onClick = { sync.declineFirstSync() }) { Text("Not now") }
            }
            else -> {
                val line = when (status) {
                    SyncManager.Status.Syncing -> "Syncing…"
                    SyncManager.Status.Offline -> "Offline: changes will upload later"
                    is SyncManager.Status.Failed -> status.message
                    else -> Sync.lastSyncedText(ui.syncedAt, now)
                }
                LabeledRow("Sync", line)
                OutlinedButton(onClick = { scope.launch { sync.syncNow() } }, enabled = status != SyncManager.Status.Syncing) { Text("Sync now") }
            }
        }
        if (ui.hasBackup) {
            TextButton(onClick = { exporter.launch("logposedeck-before-sync.json") }) { Text("Export backup from before the first sync") }
        }
        Text(
            "Your collection, decks, logged games, binder art and marketplace settings sync with the website and your other devices while you’re signed in. Changes made offline upload when you’re back online.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * One button per sign-in method the server offers, each in its provider's branding (as the
 * website's `SignInButtons` and iOS `ProviderButtonStyle`). With [linking], they add a method.
 */
@Composable
private fun SignInButtons(store: AccountStore, state: AccountStore.State, providers: List<AuthProvider>, linking: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    providers.forEach { provider ->
        ProviderButton(provider, Account.signInLabel(provider, linking), enabled = !state.isWorking) {
            scope.launch { store.startSignIn(provider)?.let { openInBrowser(context, it) } }
        }
    }
}

/**
 * Google's white (dark: #131314) button with the four-colour G and an outline, Discord's
 * blurple #5865F2 with the white logo, Apple black (dark: white). Same colours as
 * `.signin-btn` in the website's styles.css and iOS `ProviderButtonStyle`.
 */
@Composable
private fun ProviderButton(provider: AuthProvider, label: String, enabled: Boolean, onClick: () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f // follows the theme chosen in Settings
    val (background, foreground) = when (provider) {
        AuthProvider.APPLE -> if (dark) Color.White to Color.Black else Color.Black to Color.White
        AuthProvider.GOOGLE -> if (dark) Color(0xFF131314) to Color(0xFFE3E3E3) else Color.White to Color(0xFF1F1F1F)
        AuthProvider.DISCORD -> Color(0xFF5865F2) to Color.White
    }
    val outline = if (provider == AuthProvider.GOOGLE) BorderStroke(1.dp, if (dark) Color(0xFF8E918F) else Color(0xFF747775)) else null
    val logo = when (provider) {
        AuthProvider.APPLE -> R.drawable.ic_logo_apple
        AuthProvider.GOOGLE -> R.drawable.ic_logo_google
        AuthProvider.DISCORD -> R.drawable.ic_logo_discord
    }
    Button(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(8.dp), border = outline,
        colors = ButtonDefaults.buttonColors(containerColor = background, contentColor = foreground),
        modifier = Modifier.fillMaxWidth().height(44.dp),
    ) {
        Icon(
            painterResource(logo), contentDescription = null, modifier = Modifier.size(18.dp),
            tint = if (provider == AuthProvider.GOOGLE) Color.Unspecified else foreground,
        )
        Spacer(Modifier.width(8.dp))
        Text(label, fontWeight = FontWeight.Medium)
    }
}

private fun openInBrowser(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun AccountMessages(state: AccountStore.State) {
    state.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        ?: state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = SUCCESS) }
}

/**
 * Account screen: linked sign-in methods, export, sign out, delete.
 * Port of iOS `AccountDetailView` and the website's `AccountPage`.
 */
@Composable
fun AccountScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = AppGraph.get(context).account
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var pendingRemoval by remember { mutableStateOf<AuthProvider?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var exported by remember { mutableStateOf<String?>(null) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = exported ?: return@rememberLauncherForActivityResult
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } } }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Account") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        })
    }) { padding ->
        val account = state.account
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (account == null) {
                item { Text("You’re signed out.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                return@LazyColumn
            }
            item {
                Section(Account.accountTitle(account)) {
                    account.user.email?.let { LabeledRow("Email", it) }
                    LabeledRow("Member since", account.user.createdAt.take(10))
                }
            }
            item {
                Section("Linked sign-in methods") {
                    account.identities.forEach { identity ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(identity.provider.title)
                                identity.email?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                            TextButton(
                                onClick = { pendingRemoval = identity.provider },
                                enabled = Account.canRemoveIdentity(account.identities, identity.provider) && !state.isWorking,
                            ) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                    SignInButtons(store, state, Account.linkableProviders(state.providers, account.identities), linking = true)
                    Text("Sign in with any of these. Methods that share a verified email are linked automatically.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Section("Your account data") {
                    OutlinedButton(onClick = {
                        scope.launch {
                            store.exportData()?.let { exported = it; exporter.launch("logposedeck-account-${LocalDate.now()}.json") }
                        }
                    }, enabled = !state.isWorking) { Text("Export account data") }
                    TextButton(onClick = { scope.launch { store.signOut(); onBack() } }, enabled = !state.isWorking) { Text("Sign out") }
                    TextButton(onClick = { scope.launch { store.signOut(everywhere = true); onBack() } }, enabled = !state.isWorking) { Text("Sign out everywhere") }
                    TextButton(onClick = { confirmDelete = true }, enabled = !state.isWorking) { Text("Delete account", color = MaterialTheme.colorScheme.error) }
                    AccountMessages(state)
                    Text("Download everything we store about your account (a JSON file), sign out, or delete the account and all its data.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    pendingRemoval?.let { provider ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("Stop signing in with ${provider.title}?") },
            confirmButton = {
                TextButton(onClick = { pendingRemoval = null; scope.launch { store.removeIdentity(provider) } }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete your ${Legal.APP_NAME} account?") },
        text = { Text("This deletes everything stored with your account and can’t be undone. Your collection and decks on this device are kept.") },
        confirmButton = {
            TextButton(onClick = { confirmDelete = false; scope.launch { store.deleteAccount(); onBack() } }) {
                Text("Delete account", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}
