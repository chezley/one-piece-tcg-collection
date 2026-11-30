package com.chezley.onepiecetcg.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.chezley.onepiecetcg.data.model.Card

/** Card swatch colors, same as the website's COLOR_SWATCH. */
fun swatch(color: String): Color = when (color) {
    "Red" -> Color(0xFFD64545)
    "Green" -> Color(0xFF2F9E5B)
    "Blue" -> Color(0xFF2F6FD6)
    "Purple" -> Color(0xFF8A4FD1)
    "Black" -> Color(0xFF3B3B44)
    "Yellow" -> Color(0xFFE0B100)
    else -> Color(0xFF888888)
}

/**
 * Card art from the official card list (a specific alternate-art [printing] if
 * given). While loading, or if the image fails, a tile in the card's colors.
 */
@Composable
fun CardImage(
    card: Card,
    width: Dp,
    modifier: Modifier = Modifier,
    printing: String? = null,
    /** Null where the card's name is already shown as text next to the image. */
    contentDescription: String? = card.name,
) {
    val shape = RoundedCornerShape(if (width < 60.dp) 4.dp else 8.dp)
    val colors = card.colors.map(::swatch).ifEmpty { listOf(Color.Gray) }
    val background = if (colors.size > 1) Brush.linearGradient(colors) else Brush.linearGradient(listOf(colors[0], colors[0]))
    Box(
        modifier
            .width(width)
            .aspectRatio(5f / 7f)
            .clip(shape)
            .background(background),
    ) {
        SubcomposeAsyncImage(
            model = card.printingImageUrl(printing ?: card.id),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            loading = { Tile(card, width) },
            error = { Tile(card, width) },
        )
    }
}

@Composable
private fun Tile(card: Card, width: Dp) {
    // Cost / life in the corner, the name centered: same as the website's colored tiles.
    Box(Modifier.fillMaxSize().padding(if (width < 60.dp) 3.dp else 6.dp)) {
        Text(
            (card.cost ?: card.life)?.toString() ?: "",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = if (width < 60.dp) 11.sp else 14.sp,
            modifier = Modifier.align(Alignment.TopStart),
        )
        if (width >= 80.dp) {
            Text(
                card.name,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

/** One dot per card color. */
@Composable
fun ColorDots(colors: List<String>, modifier: Modifier = Modifier) {
    Row(modifier.semantics { contentDescription = colors.joinToString(" and ") }) {
        colors.forEach {
            Box(Modifier.size(9.dp).clip(CircleShape).background(swatch(it)))
            Spacer(Modifier.width(2.dp))
        }
    }
}

@Composable
fun Badge(text: String, color: Color = MaterialTheme.colorScheme.primary, modifier: Modifier = Modifier) {
    Text(
        text,
        color = color,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.18f))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}
