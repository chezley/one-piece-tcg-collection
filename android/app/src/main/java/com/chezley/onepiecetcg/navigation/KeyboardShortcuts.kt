package com.chezley.onepiecetcg.navigation

import com.chezley.onepiecetcg.domain.DeckUndo
import com.chezley.onepiecetcg.domain.Shortcuts
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** What the visible screen does with its keys: returns whether it used the key. */
typealias PageKeyHandler = (Shortcuts.PageKey) -> Boolean

/**
 * Hardware-keyboard shortcuts from MainActivity (which sees every key press,
 * whatever has focus) to RootScaffold, which switches tabs and shows the
 * cheat sheet. The keys themselves are in [Shortcuts].
 */
object KeyboardShortcuts {
    private val requests = MutableSharedFlow<Shortcuts.Action>(extraBufferCapacity = 8)

    val actions: SharedFlow<Shortcuts.Action> = requests.asSharedFlow()

    /** Returns false when nothing could take it (the key then goes on as usual). */
    fun send(action: Shortcuts.Action): Boolean = requests.subscriptionCount.value > 0 && requests.tryEmit(action)

    private val undoRequests = MutableSharedFlow<DeckUndo.KeyAction>(extraBufferCapacity = 8)

    /** Ctrl+Z / Ctrl+Shift+Z / Ctrl+Y for the deck builder, which listens only while open and no text field has focus. */
    val undoActions: SharedFlow<DeckUndo.KeyAction> = undoRequests.asSharedFlow()

    /** Returns false when no deck builder takes it (the key then goes on as usual, e.g. to a text field). */
    fun sendUndo(action: DeckUndo.KeyAction): Boolean = undoRequests.subscriptionCount.value > 0 && undoRequests.tryEmit(action)

    // The visible screen's own keys and search field (ui/components/PageKeys.kt). Main thread only. While one screen
    // replaces another both are registered: the newest one is the one being opened.
    private val pageHandlers = mutableListOf<PageKeyHandler>()
    private val searchHandlers = mutableListOf<() -> Unit>()

    fun addPageHandler(handler: PageKeyHandler) { pageHandlers += handler }
    fun removePageHandler(handler: PageKeyHandler) { pageHandlers -= handler }

    /** Returns false when the screen doesn't use the key (it then goes on as usual). */
    fun sendPageKey(key: Shortcuts.PageKey): Boolean = pageHandlers.lastOrNull()?.invoke(key) ?: false

    fun addSearchHandler(handler: () -> Unit) { searchHandlers += handler }
    fun removeSearchHandler(handler: () -> Unit) { searchHandlers -= handler }

    /** Ctrl+F: puts the cursor in the screen's search field. False on a screen without one (RootScaffold then opens Browse's). */
    fun sendSearch(): Boolean {
        val handler = searchHandlers.lastOrNull() ?: return false
        handler()
        return true
    }

    /** Set when Ctrl+F opens Browse, which focuses its search field once it shows. */
    var searchOnBrowse = false
}
