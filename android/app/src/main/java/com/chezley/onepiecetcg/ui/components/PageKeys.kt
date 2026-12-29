package com.chezley.onepiecetcg.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.domain.Shortcuts
import com.chezley.onepiecetcg.navigation.KeyboardShortcuts
import com.chezley.onepiecetcg.navigation.PageKeyHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A screen's own hardware-keyboard keys (domain/Shortcuts.kt PageKey), while it
 * is shown. [onKey] returns whether it used the key. Like the website's
 * usePageKeys (web/src/components/Shortcuts.tsx) and the iOS pageKeys modifier.
 */
@Composable
fun PageKeys(onKey: PageKeyHandler) {
    val current by rememberUpdatedState(onKey)
    DisposableEffect(Unit) {
        val handler: PageKeyHandler = { current(it) }
        KeyboardShortcuts.addPageHandler(handler)
        onDispose { KeyboardShortcuts.removePageHandler(handler) }
    }
}

/** Ctrl+F while this screen is shown: [onSearch] puts the cursor in its search field. */
@Composable
fun SearchShortcut(onSearch: () -> Unit) {
    val current by rememberUpdatedState(onSearch)
    DisposableEffect(Unit) {
        val handler = { current() }
        KeyboardShortcuts.addSearchHandler(handler)
        onDispose { KeyboardShortcuts.removeSearchHandler(handler) }
    }
}

/**
 * A search field's keys: [requester] focuses it (Ctrl+F), ↓ leaves it for the
 * first card ([onDown]) and Esc just leaves it.
 */
@Composable
fun Modifier.searchFieldKeys(requester: FocusRequester, onDown: () -> Unit): Modifier {
    val focusManager = LocalFocusManager.current
    val enabled by AppGraph.get(LocalContext.current).settings.shortcutsEnabled.collectAsState()
    return focusRequester(requester).onPreviewKeyEvent { event ->
        if (!enabled || event.type != KeyEventType.KeyDown || (event.key != Key.DirectionDown && event.key != Key.Escape)) {
            return@onPreviewKeyEvent false
        }
        focusManager.clearFocus()
        if (event.key == Key.DirectionDown) onDown()
        true
    }
}

/**
 * The card the arrow keys are on in a list or grid. Kept as state instead of
 * the system's focus, so it survives its cell scrolling away and the −4 / +4
 * buttons between the cards aren't stops on the way.
 */
class ListCursor internal constructor(
    private val marked: androidx.compose.runtime.MutableState<String?>,
    private val scope: CoroutineScope,
) {
    internal lateinit var ids: () -> List<String>
    internal lateinit var columns: () -> Int
    internal lateinit var reveal: suspend (Int) -> Unit
    internal lateinit var onOpen: (Int) -> Unit
    internal lateinit var onStep: (Int, Int) -> Unit
    private var scrolling: Job? = null

    /** The marked item's ID, or null. */
    val id: String? get() = marked.value

    /** Marks the first card. */
    fun start() {
        marked.value = null
        move(Shortcuts.PageKey.DOWN)
    }

    private fun move(direction: Shortcuts.PageKey): Boolean {
        val all = ids()
        val next = Shortcuts.nextItemIndex(all.size, columns(), all.indexOf(id), direction)
        if (next < 0) return false
        marked.value = all[next]
        scrolling?.cancel()
        scrolling = scope.launch { reveal(next) }
        return true
    }

    /** Arrows move, Enter opens and + / − step the marked card. Returns whether the key was used. */
    fun onKey(key: Shortcuts.PageKey): Boolean {
        when (key) {
            Shortcuts.PageKey.UP, Shortcuts.PageKey.DOWN, Shortcuts.PageKey.LEFT, Shortcuts.PageKey.RIGHT -> return move(key)
            Shortcuts.PageKey.LEAVE -> { marked.value = null; return false }
            Shortcuts.PageKey.OPEN, Shortcuts.PageKey.ADD, Shortcuts.PageKey.REMOVE -> {
                val index = ids().indexOf(id)
                if (index < 0) return false
                when (key) {
                    Shortcuts.PageKey.OPEN -> onOpen(index)
                    Shortcuts.PageKey.ADD -> onStep(index, 1)
                    else -> onStep(index, -1)
                }
                return true
            }
            else -> return false
        }
    }
}

/** A [ListCursor] over the items [ids] (in order), kept when coming back from a card. The functions get an index into [ids]. */
@Composable
fun rememberListCursor(
    ids: () -> List<String>,
    columns: () -> Int = { 1 },
    reveal: suspend (Int) -> Unit,
    onOpen: (Int) -> Unit,
    onStep: (index: Int, delta: Int) -> Unit,
): ListCursor {
    val marked = rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    return remember { ListCursor(marked, scope) }.also {
        it.ids = ids
        it.columns = columns
        it.reveal = reveal
        it.onOpen = onOpen
        it.onStep = onStep
    }
}

/** The ring around the card the arrow keys are on. */
@Composable
fun Modifier.keyCursor(on: Boolean): Modifier =
    if (on) border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else this

/** Columns of a grid, from its rows on screen. */
val LazyGridState.columnCount: Int get() = (layoutInfo.visibleItemsInfo.maxOfOrNull { it.column } ?: 0) + 1

/** Scrolls just enough to show the whole item. */
suspend fun LazyGridState.reveal(index: Int) {
    val info = layoutInfo
    val end = info.viewportEndOffset - info.afterContentPadding
    val item = info.visibleItemsInfo.find { it.index == index }
    if (item != null) {
        scrollBy(overshoot(item.offset.y, item.size.height, end))
    } else {
        // Above: to the top. Below: to the bottom, assuming it is as tall as the others.
        val height = info.visibleItemsInfo.firstOrNull()?.size?.height ?: end
        scrollToItem(index, if (index < firstVisibleItemIndex) 0 else -(end - height).coerceAtLeast(0))
    }
}

/** Scrolls just enough to show the whole item. */
suspend fun LazyListState.reveal(index: Int) {
    val info = layoutInfo
    val end = info.viewportEndOffset - info.afterContentPadding
    val item = info.visibleItemsInfo.find { it.index == index }
    if (item != null) {
        scrollBy(overshoot(item.offset, item.size, end))
    } else {
        val height = info.visibleItemsInfo.lastOrNull()?.size ?: end
        scrollToItem(index, if (index < firstVisibleItemIndex) 0 else -(end - height).coerceAtLeast(0))
    }
}

/** How far to scroll so an item at [top] fits between 0 and [end]. */
private fun overshoot(top: Int, size: Int, end: Int): Float = when {
    top < 0 -> top
    top + size > end -> minOf(top + size - end, top)
    else -> 0
}.toFloat()
