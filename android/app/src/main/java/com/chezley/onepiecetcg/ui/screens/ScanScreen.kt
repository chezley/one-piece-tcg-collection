@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.chezley.onepiecetcg.domain.ArtMatch
import com.chezley.onepiecetcg.domain.CardScan
import com.chezley.onepiecetcg.domain.CertInfo
import com.chezley.onepiecetcg.domain.CertLookup
import com.chezley.onepiecetcg.domain.Grading
import com.chezley.onepiecetcg.domain.ScanStabilizer
import com.chezley.onepiecetcg.ui.components.ChipRow
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

// Collection → Scan: add cards by pointing the camera at them. Same screen as
// web/src/pages/ScanPage.tsx and OnePieceTCG/Views/ScanView.swift. CameraX shows
// the camera; ML Kit reads the text on-device; domain/CardScan.kt finds the card
// number and a slab's label, and domain/ArtMatch.kt picks the art by comparing
// the card in the guide with each printing's art. Opens from Collection and from the website's QR
// code (https://logposedeck.com/scan, an App Link: see MainActivity).
// A PSA slab's cert number is looked up online (domain/CertLookup.kt, through the
// website's /api/cert/psa/<cert>): PSA's answer sets the grade, the card and narrows the art.

/** Scan modes, like the website's. */
enum class ScanMode(val title: String) { SINGLE("One at a time"), CONTINUOUS("Continuous") }

/** A card added by this scanning session, for the tally and its undo. */
private data class TallyEntry(val n: Int, val card: Card, val printing: String, val grading: Grading?)

/** A read waiting for the user to confirm (single mode, when the art isn't clear); [printing] is the best guess. */
private data class PendingScan(val card: Card, val grading: Grading?, val printing: String, val cert: CertInfo? = null)

/** A camera frame the text was read from, upright, and the size of the view showing it. */
private class ScanFrame(val pixels: ArtMatch.Pixels, val viewW: Int, val viewH: Int)

/** Art descriptors of printings, kept while the app runs (null: the art couldn't be loaded). */
private val artCache = mutableMapOf<String, DoubleArray?>()

/** The descriptor of a printing's art, downloaded once. */
private suspend fun artReference(context: Context, card: Card, printing: String): DoubleArray? {
    synchronized(artCache) { if (artCache.containsKey(printing)) return artCache[printing] }
    val url = card.printingImageUrl(printing) ?: return null
    val request = ImageRequest.Builder(context).data(url).allowHardware(false).build()
    val result = context.imageLoader.execute(request)
    val bitmap = ((result as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap ?: return null
    val descriptor = withContext(Dispatchers.Default) { ArtMatch.artDescriptor(pixelsOf(bitmap, 240)) }
    synchronized(artCache) { artCache[printing] = descriptor }
    return descriptor
}

/** The bitmap's pixels, scaled down to at most [maxWidth] wide (the comparison is coarse). */
private fun pixelsOf(bitmap: Bitmap, maxWidth: Int): ArtMatch.Pixels {
    val small = if (bitmap.width > maxWidth) {
        Bitmap.createScaledBitmap(bitmap, maxWidth, maxOf(1, bitmap.height * maxWidth / bitmap.width), true)
    } else bitmap
    val argb = IntArray(small.width * small.height)
    small.getPixels(argb, 0, small.width, 0, 0, small.width, small.height)
    return ArtMatch.Pixels(argb, small.width, small.height)
}

/** Text is read at most this often. */
private const val FRAME_INTERVAL_MS = 150L

/** The picture is looked at more often, so a quickly added copy isn't missed. */
private const val VIEW_INTERVAL_MS = 50L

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
    val stabilizer = remember { ScanStabilizer(2, 6) } // 6 frames without the card: about a second
    // True while the art of a read card is being compared: the camera waits.
    var resolving by remember { mutableStateOf(false) }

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

    val onText by rememberUpdatedState { text: String, frame: ScanFrame? ->
        val lastName = stabilizer.locked?.let { cards[it]?.name }
        val read = CardScan.confirmIds(CardScan.matchCardIds(text, cards.keys), text) { cards[it]?.name }
        val id = stabilizer.push(read.ids, CardScan.showsName(text, lastName), read.sure)
        val readCard = id?.let { cards[it] }
        if (readCard != null && pending == null && !resolving) {
            val slab = CardScan.parseSlabLabel(text)
            // Continuous mode goes on reading while the art is worked out.
            resolving = mode == ScanMode.SINGLE
            scope.launch {
                var card: Card = readCard
                var grading = slab?.toGrading()
                // A PSA slab: PSA's records give the grade, the card and the art's variety (domain/CertLookup.kt);
                // without them, the variety printed on the label narrows the art.
                val cert = if (CertLookup.canLookUp(slab)) CertLookup.lookUpCached(slab!!.certNumber!!) else null
                if (cert != null) {
                    grading = CertLookup.grading(cert, slab)
                    CertLookup.cardId(cert, cards.keys)?.let { cards[it] }?.let { card = it }
                }
                val choice = CertLookup.printingChoice(card.id, card.variants, card.variantRarities, cert, slab)
                // Which art: compare the card in the guide with each printing's art (domain/ArtMatch.kt).
                // One printing left (PSA's variety settled it): pickArt is sure of it.
                val only = choice.printings.firstOrNull()
                val pick = coroutineScope {
                    // One printing needs no comparison.
                    val compare = choice.printings.size > 1
                    val refs = choice.printings.map { p -> async { ArtMatch.Reference(p, if (compare) artReference(context, card, p) else null) } }.awaitAll()
                    withContext(Dispatchers.Default) {
                        val scans = frame?.let {
                            val rect = ArtMatch.guideRect(
                                it.pixels.width.toDouble(), it.pixels.height.toDouble(),
                                it.viewW.toDouble(), it.viewH.toDouble(),
                            )
                            ArtMatch.scanDescriptors(it.pixels, rect, slab != null)
                        }.orEmpty()
                        ArtMatch.pickArt(refs, scans)
                    }
                }
                // Sure of the art (or continuous mode, which never stops to ask): add it straight away.
                if (pick.confident || mode == ScanMode.CONTINUOUS) add(card, pick.printing ?: only ?: card.id, grading)
                else pending = PendingScan(card, grading, pick.printing ?: only ?: card.id, cert)
                resolving = false
            }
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
                    (if (mode == ScanMode.SINGLE) "Fit the card in the frame so its number (bottom right, e.g. OP05-119) is sharp. It's added in the art it shows; when the art isn't clear, you're asked."
                    else "Show the cards one after another, or put each on top of the last: each is added in the closest art, without asking, also when it's the same card again.") +
                        " Graded slabs are read from the label; PSA cert numbers are checked online.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item {
                Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f), contentAlignment = Alignment.Center) {
                    when {
                        hasCamera -> CameraTextReader(paused = pending != null || resolving, onText = { text, frame -> onText(text, frame) },
                            onView = { if (pending == null) stabilizer.see(it) })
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
    var printing by remember { mutableStateOf(scan.printing) }
    var editGrading by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("${card.id} · ${card.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                scan.grading?.let {
                    Text((if (scan.cert != null) "PSA cert checked: " else "Slab label read: ") + it.badge + (it.certNumber?.let { c -> " · Cert $c" } ?: ""))
                }
                scan.cert?.let { CertLookup.summary(it) }?.takeIf { it.isNotEmpty() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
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

/**
 * Camera preview with the card guide, that reads the text in view (ML Kit,
 * on-device) and passes it to [onText] — with the frame when it may hold a card
 * number, for the art comparison. [onView] gets the picture about every 0.05 s,
 * also while [paused] (text only).
 */
@Composable
private fun CameraTextReader(paused: Boolean, onText: (String, ScanFrame?) -> Unit, onView: (ArtMatch.WatchView) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnText by rememberUpdatedState(onText)
    val currentOnView by rememberUpdatedState(onView)
    val currentPaused by rememberUpdatedState(paused)
    val previewView = remember { PreviewView(context) }
    DisposableEffect(lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val reading = AtomicBoolean(false)
        var lastFrame = 0L
        var lastView = 0L
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastView < VIEW_INTERVAL_MS) {
                    proxy.close()
                    return@setAnalyzer
                }
                lastView = now
                // Copied, so the camera goes on while the text is read.
                val upright = proxy.use { runCatching { uprightFrame(it.toBitmap(), it.imageInfo.rotationDegrees) }.getOrNull() }
                val viewW = previewView.width
                val viewH = previewView.height
                if (upright == null || viewW == 0 || viewH == 0) return@setAnalyzer
                val small = pixelsOf(upright, 240)
                val view = ArtMatch.watchView(
                    small, ArtMatch.guideRect(small.width.toDouble(), small.height.toDouble(), viewW.toDouble(), viewH.toDouble()),
                )
                mainExecutor.execute { currentOnView(view) }
                if (currentPaused || now - lastFrame < FRAME_INTERVAL_MS || !reading.compareAndSet(false, true)) return@setAnalyzer
                lastFrame = now
                recognizer.process(InputImage.fromBitmap(upright, 0))
                    .addOnSuccessListener { result ->
                        if (currentPaused) return@addOnSuccessListener
                        // The picture is only needed when there's a card number to go with it.
                        val frame = if (result.text.any { it.isDigit() }) ScanFrame(pixelsOf(upright, 480), viewW, viewH) else null
                        currentOnText(result.text, frame)
                    }
                    .addOnCompleteListener { reading.set(false) }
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
    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        // The card guide (ArtMatch.GUIDE_INSET_X / _Y from the edges): the art is compared inside it.
        Canvas(Modifier.fillMaxSize()) {
            val x = size.width * ArtMatch.GUIDE_INSET_X.toFloat()
            val y = size.height * ArtMatch.GUIDE_INSET_Y.toFloat()
            drawRoundRect(
                color = Color.White.copy(alpha = 0.8f),
                topLeft = Offset(x, y),
                size = Size(size.width - 2 * x, size.height - 2 * y),
                cornerRadius = CornerRadius(12.dp.toPx()),
                style = Stroke(width = 2.dp.toPx()),
            )
        }
    }
}

/** The camera frame turned upright, as the preview shows it. */
private fun uprightFrame(bitmap: Bitmap, rotation: Int): Bitmap =
    if (rotation == 0) bitmap
    else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
