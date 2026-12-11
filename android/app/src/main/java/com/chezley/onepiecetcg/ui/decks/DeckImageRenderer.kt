@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.decks

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.Deck
import com.chezley.onepiecetcg.domain.DeckImage
import com.chezley.onepiecetcg.domain.Printings
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Share as image: draws the deck on a Bitmap (layout in domain/DeckImage.kt)
 * and shares the PNG with the system share sheet. Same picture as the
 * website's DeckImage.tsx and the iOS app's DeckImageView.
 */
@Composable
fun DeckImageSheet(deck: Deck, leader: Card?, lines: List<Pair<Card, Int>>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var layout by remember { mutableStateOf(DeckImage.Layout.LANDSCAPE) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    // Art is downloaded once and reused when switching layouts.
    var art by remember { mutableStateOf<Map<String, Bitmap>?>(null) }
    val tiles = remember(deck, lines) {
        DeckImage.tiles(deck.art, deck.artCopies, lines.map { (c, n) -> DeckImage.Line(c.id, c.type.orEmpty(), c.cost, c.variants, n) })
    }

    LaunchedEffect(layout) {
        bitmap = null
        val images = art ?: loadArt(context, deck, leader, lines, tiles).also { art = it }
        bitmap = withContext(Dispatchers.Default) { renderDeckImage(layout, deck, leader, lines, tiles, images) }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(topBar = {
            TopAppBar(title = { Text("Share as image") }, actions = { TextButton(onClick = onDismiss) { Text("Done") } })
        }) { padding ->
            Column(Modifier.padding(padding).padding(16.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    DeckImage.Layout.entries.forEachIndexed { i, l ->
                        SegmentedButton(layout == l, { layout = l }, SegmentedButtonDefaults.itemShape(i, DeckImage.Layout.entries.size)) { Text(l.title) }
                    }
                }
                Text(layout.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    val b = bitmap
                    if (b == null) CircularProgressIndicator()
                    else Image(b.asImageBitmap(), contentDescription = "${deck.name} as an image", contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize())
                }
                Button(onClick = { bitmap?.let { shareDeckImage(context, it, DeckImage.fileName(deck.name, layout), deck.name) } },
                    enabled = bitmap != null, modifier = Modifier.fillMaxWidth()) { Text("Share") }
            }
        }
    }
}

/** Downloads the art of the Leader and every tile at once; missing art is drawn as a coloured tile. */
private suspend fun loadArt(
    context: Context,
    deck: Deck,
    leader: Card?,
    lines: List<Pair<Card, Int>>,
    tiles: List<DeckImage.Tile>,
): Map<String, Bitmap> = coroutineScope {
    val byId = lines.associate { it.first.id to it.first }
    val wanted = buildMap {
        leader?.let { l -> val p = leaderPrinting(deck, l); l.printingImageUrl(p)?.let { put(p, it) } }
        tiles.forEach { t -> byId[t.cardId]?.printingImageUrl(t.printing)?.let { put(t.printing, it) } }
    }
    wanted.map { (printing, url) ->
        async {
            val request = ImageRequest.Builder(context).data(url).allowHardware(false).build()
            val bitmap = ((context.imageLoader.execute(request) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
            bitmap?.let { printing to it }
        }
    }.awaitAll().filterNotNull().toMap()
}

private fun leaderPrinting(deck: Deck, leader: Card): String =
    Printings.chosen(deck.art, leader.id, leader.variants)

private const val BACKGROUND = 0xFF12151C.toInt()
private const val MUTED = 0xFFA9B0BF.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

/** Card colours as the website draws them (`COLOR_SWATCH` in web/src/components/ui.tsx). */
private fun swatch(name: String): Int = when (name) {
    "Red" -> 0xFFD64545
    "Green" -> 0xFF2F9E5B
    "Blue" -> 0xFF2F6FD6
    "Purple" -> 0xFF8A4FD1
    "Black" -> 0xFF3B3B44
    "Yellow" -> 0xFFE0B100
    else -> 0xFF888888
}.toInt()

/** Draws the picture. Pure drawing, no I/O: art comes in [images] by printing ID. */
fun renderDeckImage(
    layout: DeckImage.Layout,
    deck: Deck,
    leader: Card?,
    lines: List<Pair<Card, Int>>,
    tiles: List<DeckImage.Tile>,
    images: Map<String, Bitmap>,
): Bitmap {
    val frame = DeckImage.frame(layout, tiles.size)
    val byId = lines.associate { it.first.id to it.first }
    val caption = DeckImage.caption(deck.name, leader?.name, leader?.colors.orEmpty(), deck.mainDeckCount)
    val bitmap = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(BACKGROUND)

    if (leader != null) {
        val p = leaderPrinting(deck, leader)
        drawCard(canvas, leader, images[p] ?: images[leader.id], frame.leader, frame.leaderRadius)
    } else {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF262B36.toInt() }
        val r = frame.leader
        canvas.drawRoundRect(r.toRectF(), frame.leaderRadius.toFloat(), frame.leaderRadius.toFloat(), paint)
        drawCentred(canvas, "No Leader", r, 32f)
    }

    tiles.forEachIndexed { i, tile ->
        val placed = frame.tiles[i]
        val card = byId[tile.cardId] ?: return@forEachIndexed
        drawCard(canvas, card, images[tile.printing] ?: images[card.id], placed.rect, frame.tileRadius)
        val b = placed.badge
        canvas.drawCircle(b.cx.toFloat(), b.cy.toFloat(), b.r.toFloat(),
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xD1000000.toInt() })
        canvas.drawCircle(b.cx.toFloat(), b.cy.toFloat(), b.r.toFloat(),
            Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = maxOf(2, b.r / 8).toFloat(); color = WHITE })
        val text = textPaint(b.fontSize.toFloat(), bold = true, WHITE).apply { textAlign = Paint.Align.CENTER }
        canvas.drawText(DeckImage.badgeText(tile.copies), b.cx.toFloat(), b.cy - (text.ascent() + text.descent()) / 2, text)
    }

    val colors = leader?.colors?.takeIf { it.isNotEmpty() } ?: listOf("Black")
    DeckImage.stripeSegments(frame.stripe, colors.size).forEachIndexed { i, seg ->
        canvas.drawRect(seg.toRectF(), Paint().apply { color = swatch(colors[i]) })
    }

    drawText(canvas, caption.title, frame.title, bold = true, WHITE)
    drawText(canvas, caption.subtitle, frame.subtitle, bold = false, MUTED)
    drawText(canvas, caption.credit, frame.credit, bold = false, MUTED)
    return bitmap
}

private fun DeckImage.Rect.toRectF() = RectF(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())

private fun textPaint(size: Float, bold: Boolean, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = size
    typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
    this.color = color
}

private fun drawText(canvas: Canvas, text: String, spot: DeckImage.TextSpot, bold: Boolean, color: Int) {
    val paint = textPaint(spot.fontSize.toFloat(), bold, color)
    paint.textAlign = if (spot.alignRight) Paint.Align.RIGHT else Paint.Align.LEFT
    val fitted = TextUtils.ellipsize(text, paint, spot.maxWidth.toFloat(), TextUtils.TruncateAt.END).toString()
    canvas.drawText(fitted, spot.x.toFloat(), spot.baseline.toFloat(), paint)
}

private fun drawCentred(canvas: Canvas, text: String, r: DeckImage.Rect, size: Float) {
    val paint = textPaint(size, bold = true, WHITE).apply { textAlign = Paint.Align.CENTER }
    val fitted = TextUtils.ellipsize(text, paint, (r.w - 8).toFloat(), TextUtils.TruncateAt.END).toString()
    canvas.drawText(fitted, r.x + r.w / 2f, r.y + r.h / 2f - (paint.ascent() + paint.descent()) / 2, paint)
}

/** The card's art, cropped to fill [r] with rounded corners, or a tile in its colours with its name. */
private fun drawCard(canvas: Canvas, card: Card, art: Bitmap?, r: DeckImage.Rect, radius: Int) {
    val rect = r.toRectF()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    if (art != null) {
        val scale = maxOf(r.w.toFloat() / art.width, r.h.toFloat() / art.height)
        val dx = r.x + (r.w - art.width * scale) / 2
        val dy = r.y + (r.h - art.height * scale) / 2
        paint.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate(dx, dy) })
        }
        canvas.drawRoundRect(rect, radius.toFloat(), radius.toFloat(), paint)
    } else {
        val colors = card.colors.map(::swatch).ifEmpty { listOf(0xFF888888.toInt()) }
        paint.shader = if (colors.size > 1) LinearGradient(rect.left, rect.top, rect.right, rect.bottom, colors.toIntArray(), null, Shader.TileMode.CLAMP)
        else null
        if (colors.size == 1) paint.color = colors[0]
        canvas.drawRoundRect(rect, radius.toFloat(), radius.toFloat(), paint)
        drawCentred(canvas, card.name, r, maxOf(10, r.w / 9).toFloat())
    }
}

/** Saves the PNG in the cache and opens the share sheet with it. */
private fun shareDeckImage(context: Context, bitmap: Bitmap, fileName: String, title: String) {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(dir, fileName)
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TITLE, title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Share $title").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
