@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.CardScan
import com.chezley.onepiecetcg.domain.Grading
import com.chezley.onepiecetcg.domain.ScanStabilizer
import com.chezley.onepiecetcg.ui.components.ChipRow
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

// Collection → Scan: add cards by pointing the camera at them. Same screen as
// web/src/pages/ScanPage.tsx and OnePieceTCG/Views/ScanView.swift. CameraX shows
// the camera; ML Kit reads the text on-device; domain/CardScan.kt finds the card
// number and a slab's label. Opens from Collection and from the website's QR
// code (https://logposedeck.com/scan, an App Link: see MainActivity).

/** Scan modes, like the website's. */
enum class ScanMode(val title: String) { SINGLE("One at a time"), CONTINUOUS("Continuous") }

/** A card added by this scanning session, for the tally and its undo. */
private data class TallyEntry(val n: Int, val card: Card, val printing: String, val grading: Grading?)

/** A read waiting for the user to confirm (single mode). */
private data class PendingScan(val card: Card, val grading: Grading?)

/** Frames are read at most this often, so the stabiliser's counts mean the same time as on the website. */
private const val FRAME_INTERVAL_MS = 300L

@Composable
fun ScanScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = remember { AppGraph.get(context) }
    val scope = rememberCoroutineScope()
    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasCamera = it
        asked = true
    }
    LaunchedEffect(Unit) { if (!hasCamera) permission.launch(Manifest.permission.CAMERA) }

    var cards by remember { mutableStateOf<Map<String, Card>>(emptyMap()) }
    LaunchedEffect(Unit) { cards = graph.cards.fetchAllCards().associateBy { it.id } }

    var mode by remember { mutableStateOf(ScanMode.SINGLE) }
    var pending by remember { mutableStateOf<PendingScan?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val tally = remember { mutableStateListOf<TallyEntry>() }
    var counter by remember { mutableStateOf(0) }
    val stabilizer = remember { ScanStabilizer(2, 3) }

    /** Adds a scan; notes it when that slab (same cert number) is already in the collection. */
    fun add(card: Card, printing: String, grading: Grading?) {
        scope.launch {
            val p = printing.takeIf { it != card.id }
            val added = if (grading != null) graph.cards.addGradedCopy(card, grading, p) else {
                graph.cards.adjustOwnedQuantity(card, 1, p)
                true
            }
            if (added) {
                tally.add(0, TallyEntry(++counter, card, printing, grading?.normalized()))
                notice = null
            } else {
                notice = "${CardScan.tallyLabel(printing, grading)} is already in your collection."
            }
        }
    }

    fun undo(entry: TallyEntry) {
        scope.launch {
            val p = entry.printing.takeIf { it != entry.card.id }
            if (entry.grading == null) graph.cards.adjustOwnedQuantity(entry.card, -1, p)
            else graph.cards.fetchOwnedCards()
                .firstOrNull { it.card.id == entry.card.id && it.printing == p && it.grading == entry.grading }
                ?.let { graph.cards.updateOwnedCard(it, it.quantity - 1) }
            tally.remove(entry)
        }
    }

    val onText by rememberUpdatedState { text: String ->
        val id = stabilizer.push(CardScan.matchCardIds(text, cards.keys))
        val card = id?.let { cards[it] }
        if (card != null && pending == null) {
            val grading = CardScan.parseSlabLabel(text)?.toGrading()
            if (mode == ScanMode.CONTINUOUS) add(card, card.id, grading) else pending = PendingScan(card, grading)
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Scan cards") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        })
    }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                ChipRow(options = ScanMode.entries, selected = mode, label = { it.title }, onSelect = { mode = it ?: mode })
            }
            item {
                Text(
                    (if (mode == ScanMode.SINGLE) "Hold a card so its number (bottom right, e.g. OP05-119) is sharp. You pick the art before it's added."
                    else "Show the cards one after another: each is added as the standard art. Take a card out of view before showing another copy of it.") +
                        " Graded slabs are read from the label.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item {
                Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f), contentAlignment = Alignment.Center) {
                    when {
                        hasCamera -> CameraTextReader(paused = pending != null, onText = { onText(it) })
                        asked -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("The scanner needs the camera. Allow it in the app's settings, or tap below.")
                            Button(onClick = { permission.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
                        }
                        else -> Text("Waiting for camera permission…")
                    }
                }
            }
            notice?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }
            if (tally.isNotEmpty()) {
                item {
                    Text("Added this session · ${tally.size} ${if (tally.size == 1) "card" else "cards"}", style = MaterialTheme.typography.titleSmall)
                }
                items(tally, key = { it.n }) { entry ->
                    ListItem(
                        leadingContent = { GradedCardImage(entry.card, 44.dp, entry.printing, entry.grading) },
                        headlineContent = { Text(entry.card.name) },
                        supportingContent = {
                            Text(CardScan.tallyLabel(entry.printing, entry.grading) +
                                (if (entry.printing != entry.card.id) " · ${entry.card.printingLabel(entry.printing)}" else ""))
                        },
                        trailingContent = { TextButton(onClick = { undo(entry) }) { Text("Undo") } },
                    )
                }
            }
        }
    }

    pending?.let { scan ->
        val close = {
            pending = null
            stabilizer.reset()
        }
        ConfirmScanDialog(scan, onAdd = { printing, grading -> add(scan.card, printing, grading); close() }, onCancel = close)
    }
}

/** The card that was read: pick the art and add it raw, or as a graded copy (prefilled from the slab's label). */
@Composable
private fun ConfirmScanDialog(scan: PendingScan, onAdd: (String, Grading?) -> Unit, onCancel: () -> Unit) {
    val card = scan.card
    var printing by remember { mutableStateOf(card.id) }
    var editGrading by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("${card.id} · ${card.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                scan.grading?.let { Text("Slab label read: ${it.badge}" + (it.certNumber?.let { c -> " · Cert $c" } ?: "")) }
                GradedCardImage(card, 140.dp, printing, scan.grading)
                if (card.printings.size > 1) {
                    Text("Which art is it?", style = MaterialTheme.typography.bodySmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(card.printings) { p ->
                            FilterChip(selected = p == printing, onClick = { printing = p }, label = { Text(card.printingLabel(p)) })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { editGrading = true }) { Text(if (scan.grading != null) "Edit grading…" else "Add as graded…") }
                }
            }
        },
        confirmButton = {
            if (scan.grading != null) TextButton(onClick = { onAdd(printing, scan.grading) }) { Text("Add ${scan.grading.badge}") }
            else TextButton(onClick = { onAdd(printing, null) }) { Text("Add 1") }
        },
        dismissButton = {
            Row {
                if (scan.grading != null) TextButton(onClick = { onAdd(printing, null) }) { Text("Add as raw") }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        },
    )
    if (editGrading) {
        GradingDialog(
            title = "Graded copy",
            initial = scan.grading,
            onDismiss = { editGrading = false },
            onSave = { grading, _ -> onAdd(printing, grading) },
        )
    }
}

/** Camera preview that reads the text in view (ML Kit, on-device) and passes it to [onText]. */
@Composable
private fun CameraTextReader(paused: Boolean, onText: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnText by rememberUpdatedState(onText)
    val currentPaused by rememberUpdatedState(paused)
    val previewView = remember { PreviewView(context) }
    DisposableEffect(lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var lastFrame = 0L
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                val now = SystemClock.elapsedRealtime()
                if (media == null || currentPaused || now - lastFrame < FRAME_INTERVAL_MS) {
                    proxy.close()
                    return@setAnalyzer
                }
                lastFrame = now
                recognizer.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { if (!currentPaused) currentOnText(it.text) }
                    .addOnCompleteListener { proxy.close() }
            }
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            runCatching { providerFuture.get().unbindAll() }
            recognizer.close()
            executor.shutdown()
        }
    }
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}
