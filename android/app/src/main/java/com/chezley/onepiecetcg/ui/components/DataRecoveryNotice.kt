package com.chezley.onepiecetcg.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.chezley.onepiecetcg.data.db.StoreRecovery

/**
 * Tells the user when their saved data couldn't be opened at launch and was moved
 * aside, and lets them save a copy of the old database. Mirrors iOS
 * `DataRecoveryNotice` (OnePieceTCG/Views/DataRecoveryNotice.swift) and the
 * website's `RecoveryNotice` (web/src/App.tsx).
 */
@Composable
fun DataRecoveryNotice(recovery: StoreRecovery?) {
    if (recovery == null) return
    var showing by rememberSaveable { mutableStateOf(true) }
    val context = LocalContext.current
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val source = recovery.movedFiles.firstOrNull() ?: return@rememberLauncherForActivityResult
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out) } }
        }
    }
    if (!showing) return
    AlertDialog(
        onDismissRequest = { showing = false },
        title = { Text("We couldn't read your saved data") },
        text = { Text(recovery.message) },
        confirmButton = { TextButton(onClick = { showing = false }) { Text("OK") } },
        dismissButton = {
            recovery.movedFiles.firstOrNull()?.let { file ->
                TextButton(onClick = { showing = false; saver.launch(file.name) }) { Text("Save a copy") }
            }
        },
    )
}
