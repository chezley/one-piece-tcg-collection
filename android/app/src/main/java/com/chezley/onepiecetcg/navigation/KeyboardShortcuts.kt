package com.chezley.onepiecetcg.navigation

import com.chezley.onepiecetcg.domain.Shortcuts
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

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
}
