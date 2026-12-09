package com.chezley.onepiecetcg.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.Mover
import com.chezley.onepiecetcg.domain.PriceHistory
import com.chezley.onepiecetcg.domain.Prices
import com.chezley.onepiecetcg.domain.Printings
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One day on a price chart; null value: no value that day (a gap in the line). */
data class ChartPoint(val date: String, val value: Double?)

private val SHORT_DATE = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

fun shortDate(iso: String): String = runCatching { LocalDate.parse(iso).format(SHORT_DATE) }.getOrDefault(iso)

private fun signed(value: Double, currency: String) = (if (value > 0) "+" else "") + Prices.format(value, currency)

/**
 * A single-series line chart of daily values (collection value, one art's
 * price), with a crosshair and value on touch. Same as the website's
 * `components/PriceChart.tsx` and iOS `PriceChartView`.
 */
@Composable
fun PriceChart(points: List<ChartPoint>, currency: String, label: String, height: Dp = 160.dp) {
    val values = points.mapNotNull { it.value }
    val lo = values.minOrNull() ?: return
    val hi = values.maxOrNull() ?: return
    val pad = if (hi == lo) maxOf(hi * 0.05, 1.0) else (hi - lo) * 0.08
    val yMin = maxOf(0.0, lo - pad)
    val yMax = hi + pad
    var selected by remember(points) { mutableStateOf<Int?>(null) }
    val line = MaterialTheme.colorScheme.primary
    val guide = MaterialTheme.colorScheme.outline
    Column(
        Modifier.fillMaxWidth().semantics {
            contentDescription = "$label, ${points.first().date} to ${points.last().date}" +
                (values.lastOrNull()?.let { ", now ${Prices.format(it, currency)}" } ?: "")
        },
    ) {
        Row {
            Text(Prices.format(yMax, currency), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            selected?.let { i ->
                val p = points[i]
                Text("${shortDate(p.date)}  ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(p.value?.let { Prices.format(it, currency) } ?: "No price", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }
        Box(Modifier.fillMaxWidth().height(height)) {
            Canvas(
                Modifier.fillMaxWidth().height(height)
                    .pointerInput(points) {
                        fun pick(x: Float) {
                            val n = points.size
                            selected = if (n <= 1) 0 else ((x / size.width) * (n - 1)).toInt().coerceIn(0, n - 1).let { i ->
                                val frac = x / size.width * (n - 1) - i
                                if (frac > 0.5f && i + 1 < n) i + 1 else i
                            }
                        }
                        detectTapGestures { pick(it.x) }
                    }
                    .pointerInput(points) {
                        detectDragGestures(onDragEnd = { }, onDrag = { change, _ ->
                            val n = points.size
                            selected = if (n <= 1) 0 else ((change.position.x / size.width) * (n - 1) + 0.5f).toInt().coerceIn(0, n - 1)
                        })
                    },
            ) {
                val n = points.size
                fun x(i: Int) = if (n <= 1) size.width / 2 else i * size.width / (n - 1)
                fun y(v: Double) = (size.height - (v - yMin) / (yMax - yMin) * size.height).toFloat()
                // Each run of days with a value is its own line, so days without one leave a gap.
                var path: Path? = null
                points.forEachIndexed { i, p ->
                    val v = p.value
                    if (v == null) {
                        path?.let { drawPath(it, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) }
                        path = null
                    } else {
                        val current = path
                        if (current == null) {
                            path = Path().apply { moveTo(x(i), y(v)) }
                            drawCircle(line, 1.5.dp.toPx(), Offset(x(i), y(v)))
                        } else {
                            current.lineTo(x(i), y(v))
                        }
                    }
                }
                path?.let { drawPath(it, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) }
                selected?.let { i ->
                    drawLine(guide, Offset(x(i), 0f), Offset(x(i), size.height), 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                }
            }
        }
        Row {
            Text(Prices.format(yMin, currency), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row {
            Text(shortDate(points.first().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(shortDate(points.last().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Days the card page's price chart covers. */
private const val CARD_CHART_DAYS = 90

/**
 * The shown art's lowest price over the last 90 days on the marketplace picked
 * in Settings (TCGplayer when Cardmarket has none). Same as the website's and
 * iOS `CardPriceHistory`.
 */
@Composable
fun CardPriceHistory(printingId: String) {
    val graph = AppGraph.get(LocalContext.current)
    val market by graph.settings.marketplace.collectAsState()
    val h = PriceHistory.printingHistory(graph.priceHistory.file, printingId, market, CARD_CHART_DAYS) ?: return
    val priced = h.points.filter { it.value != null }
    if (priced.size < 2) return
    val from = priced.first().value!!
    val to = priced.last().value!!
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Since ${priced.first().date}: ${Prices.format(from, h.currency)} → ${Prices.format(to, h.currency)}" +
                (if (to != from) " (${PriceHistory.formatPercent((to - from) / from * 100)})" else "") +
                (if (h.market != market) " · TCGplayer" else ""),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PriceChart(h.points.map { ChartPoint(it.date, it.value) }, h.currency, "Lowest price", height = 100.dp)
    }
}

/**
 * Collection value over time on the marketplace picked in Settings, and the
 * week's biggest movers among owned cards. Same as the website's
 * `CollectionValue` and iOS `CollectionValueSection` on the Stats page.
 */
@Composable
fun CollectionValueSection(ownedByPrinting: Map<String, Int>, cardsById: Map<String, Card>, onOpenCard: (String, String) -> Unit) {
    val graph = AppGraph.get(LocalContext.current)
    val market by graph.settings.marketplace.collectAsState()
    var range by rememberSaveable { mutableStateOf("30d") }
    val file = graph.priceHistory.file
    val days = PriceHistory.RANGES.firstOrNull { it.id == range }?.days ?: 30
    val value = PriceHistory.collectionValue(file, ownedByPrinting, market, days)
    val moved = PriceHistory.movers(file, ownedByPrinting, market)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Collection value · ${market.title}", style = MaterialTheme.typography.titleMedium)
        val first = value?.points?.firstOrNull()
        val last = value?.points?.lastOrNull()
        when {
            ownedByPrinting.isEmpty() ->
                Text("Add cards to your collection to see what it is worth over time.", style = MaterialTheme.typography.bodySmall, color = muted)
            value != null && first != null && last != null -> {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    PriceHistory.RANGES.forEachIndexed { i, r ->
                        SegmentedButton(selected = range == r.id, onClick = { range = r.id },
                            shape = SegmentedButtonDefaults.itemShape(i, PriceHistory.RANGES.size)) { Text(r.label) }
                    }
                }
                Text(Prices.format(last.value, value.currency), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                if (value.points.size > 1) {
                    val change = last.value - first.value
                    Row {
                        Text((if (change > 0) "▲ " else if (change < 0) "▼ " else "") + signed(change, value.currency) +
                            (if (first.value > 0) " (${PriceHistory.formatPercent(change / first.value * 100)})" else ""),
                            style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.width(4.dp))
                        Text("since ${first.date}", style = MaterialTheme.typography.bodyMedium, color = muted)
                    }
                }
                PriceChart(value.points.map { ChartPoint(it.date, it.value) }, value.currency, "Collection value")
                val u = value.unpriced
                Text(
                    "Each day's lowest listing × your copies (cards tracked later count at their first price). Price history starts on ${file.start}, when recording began." +
                        if (u > 0) " $u ${if (u == 1) "copy has" else "copies have"} no ${market.title} price and ${if (u == 1) "isn't" else "aren't"} counted." else "",
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
            else -> Text("No ${market.title} price history yet.", style = MaterialTheme.typography.bodySmall, color = muted)
        }
        if (ownedByPrinting.isNotEmpty() && moved != null && (moved.risers.isNotEmpty() || moved.fallers.isNotEmpty())) {
            Text("Risers this week", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            if (moved.risers.isEmpty()) Text("None of your cards went up.", style = MaterialTheme.typography.bodySmall, color = muted)
            moved.risers.forEach { MoverRow(it, moved.currency, cardsById[Printings.baseId(it.printing)], onOpenCard) }
            Text("Fallers this week", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            if (moved.fallers.isEmpty()) Text("None of your cards went down.", style = MaterialTheme.typography.bodySmall, color = muted)
            moved.fallers.forEach { MoverRow(it, moved.currency, cardsById[Printings.baseId(it.printing)], onOpenCard) }
        }
    }
}

@Composable
private fun MoverRow(mover: Mover, currency: String, card: Card?, onOpenCard: (String, String) -> Unit) {
    val cardId = Printings.baseId(mover.printing)
    val detail = listOf(if (mover.printing != cardId) card?.printingLabel(mover.printing) ?: mover.printing else cardId) +
        if (mover.copies > 1) listOf("${mover.copies}×") else emptyList()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().then(if (card != null) Modifier.clickable { onOpenCard(cardId, mover.printing) } else Modifier)
            .padding(vertical = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(card?.name ?: cardId, maxLines = 1)
            Text(detail.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
            Text("${if (mover.change > 0) "▲" else "▼"} ${signed(mover.change, currency)} (${PriceHistory.formatPercent(mover.percent)})")
            Text("${Prices.format(mover.from, currency)} → ${Prices.format(mover.to, currency)}", style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}
