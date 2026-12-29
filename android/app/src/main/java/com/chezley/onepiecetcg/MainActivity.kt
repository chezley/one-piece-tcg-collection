package com.chezley.onepiecetcg

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import com.chezley.onepiecetcg.domain.Legal
import com.chezley.onepiecetcg.domain.DeckUndo
import com.chezley.onepiecetcg.domain.Shortcuts
import com.chezley.onepiecetcg.navigation.KeyboardShortcuts
import com.chezley.onepiecetcg.navigation.OnePieceDestination
import com.chezley.onepiecetcg.domain.Account
import com.chezley.onepiecetcg.data.db.AppDatabase
import com.chezley.onepiecetcg.ui.components.DataRecoveryNotice
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.chezley.onepiecetcg.data.catalog.CatalogLoader
import com.chezley.onepiecetcg.navigation.AppLinks
import com.chezley.onepiecetcg.navigation.RootScaffold
import com.chezley.onepiecetcg.ui.theme.OnePieceTCGTheme
import com.chezley.onepiecetcg.domain.Rotation
import kotlinx.coroutines.launch

private const val LOG_TAG = "MainActivity"

class MainActivity : ComponentActivity() {
    /** The key whose press a screen used: its release is swallowed too, or Enter would also click what has focus. */
    private var usedKeyCode: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val graph = AppGraph.get(applicationContext)
        val database = graph.database
        // Standard rotation needs every card's block (see Rotation.kt): a small bundled
        // table, read before the first frame so deck legality is right from the start.
        Rotation.setCardBlocks(CatalogLoader.loadRotationBlocks(assets))
        lifecycleScope.launch {
            val insertedCount = CatalogLoader.seedCatalog(applicationContext, database)
            Log.i(LOG_TAG, "Catalog seed complete: $insertedCount new card(s) inserted")
        }
        // New prices, play rates, tournaments and spoilers arrive without an app update (used from the next launch).
        lifecycleScope.launch { graph.refreshRemoteData() }
        lifecycleScope.launch { graph.account.reload() }
        // Sync across devices while signed in (after sign-in and changes; onResume covers coming back).
        lifecycleScope.launch { graph.sync.watch() }
        handleSignInCallback(intent)
        handleAppLink(intent)

        setContent {
            val theme by graph.settings.theme.collectAsState()
            val darkTheme = when (theme) {
                ThemeSetting.SYSTEM -> isSystemInDarkTheme()
                ThemeSetting.LIGHT -> false
                ThemeSetting.DARK -> true
            }
            OnePieceTCGTheme(darkTheme = darkTheme) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    RootScaffold()
                    DataRecoveryNotice(AppDatabase.recovery)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val graph = AppGraph.get(applicationContext)
        lifecycleScope.launch { graph.sync.sync() }
    }

    /** The website's name of a key (KeyboardEvent.key), for [Shortcuts.pageKey]. */
    private fun keyName(event: KeyEvent): String = when (event.keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> "ArrowUp"
        KeyEvent.KEYCODE_DPAD_DOWN -> "ArrowDown"
        KeyEvent.KEYCODE_DPAD_LEFT -> "ArrowLeft"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "ArrowRight"
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "Enter"
        KeyEvent.KEYCODE_MOVE_HOME -> "Home"
        KeyEvent.KEYCODE_MOVE_END -> "End"
        KeyEvent.KEYCODE_TAB -> "Tab"
        else -> event.unicodeChar.takeIf { it > 0 }?.toChar()?.toString().orEmpty()
    }

    /** Ctrl+1 to Ctrl+7, Ctrl+F, Ctrl+/ and the screen's own keys from a hardware keyboard, whatever has focus (domain/Shortcuts.kt). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == usedKeyCode) {
            usedKeyCode = null
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN || !AppGraph.get(applicationContext).settings.shortcutsEnabled.value) {
            return super.dispatchKeyEvent(event)
        }
        if (event.repeatCount == 0) {
            val char = event.getUnicodeChar(0).takeIf { it > 0 }?.toChar()
            val action = Shortcuts.match(char, event.isCtrlPressed, event.isAltPressed, event.isMetaPressed)
            if (action == Shortcuts.Action.Search && KeyboardShortcuts.sendSearch()) return true
            if (action != null && KeyboardShortcuts.send(action)) return true
            // Ctrl+Z / Ctrl+Shift+Z / Ctrl+Y: undo / redo in the deck builder (domain/DeckUndo.kt).
            val undo = DeckUndo.keyAction(char?.toString().orEmpty(), event.isCtrlPressed && !event.isMetaPressed, event.isShiftPressed, event.isAltPressed)
            if (undo != null && KeyboardShortcuts.sendUndo(undo)) return true
        }
        // The screen's own keys, repeated while held (except those that open something), never while typing.
        // Dialogs and sheets have their own window, so nothing gets here while one is open.
        val pageKey = Shortcuts.pageKey(keyName(event), event.isCtrlPressed, event.isAltPressed, event.isMetaPressed)
        val opens = pageKey == Shortcuts.PageKey.OPEN || pageKey == Shortcuts.PageKey.TEST_HAND
        val typing = window.decorView.findFocus()?.onCheckIsTextEditor() == true
        if (pageKey != null && !typing && !(opens && event.repeatCount > 0) && KeyboardShortcuts.sendPageKey(pageKey)) {
            usedKeyCode = event.keyCode
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Lists the app's shortcuts in Android's keyboard shortcuts helper (Meta+/). */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        if (!AppGraph.get(applicationContext).settings.shortcutsEnabled.value) return
        val items = listOf(
            KeyboardShortcutInfo("Show shortcuts", KeyEvent.KEYCODE_SLASH, KeyEvent.META_CTRL_ON),
            KeyboardShortcutInfo("Search", KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON),
        ) +
            OnePieceDestination.entries.mapIndexed { index, tab -> KeyboardShortcutInfo(tab.label, KeyEvent.KEYCODE_1 + index, KeyEvent.META_CTRL_ON) } +
            listOf(
                KeyboardShortcutInfo("Test hand (deck builder)", KeyEvent.KEYCODE_H, 0),
                KeyboardShortcutInfo("Undo (deck builder)", KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo("Redo (deck builder)", KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON),
            )
        data.add(KeyboardShortcutGroup(Legal.APP_NAME, items))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleSignInCallback(intent)
        handleAppLink(intent)
    }

    /**
     * https://logposedeck.com/scan (the website's QR code) opens the scanner, and
     * https://logposedeck.com/friend/<CODE> (an invite link or friend QR code) Add friend, also from a cold start.
     */
    private fun handleAppLink(intent: Intent?) {
        val uri = intent?.data ?: return
        val friendCode = AppLinks.friendCode(uri.scheme, uri.host, uri.path)
        if (friendCode == null && !AppLinks.isScanLink(uri.scheme, uri.host, uri.path)) return
        setIntent(Intent(intent).setData(null))
        if (friendCode != null) AppLinks.requestFriend(friendCode) else AppLinks.requestScanner()
    }

    /** Finishes a sign-in when the browser returns to logposedeck://auth?…. */
    private fun handleSignInCallback(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != Account.CALLBACK_SCHEME || uri.host != "auth") return
        setIntent(Intent(intent).setData(null))
        val graph = AppGraph.get(applicationContext)
        lifecycleScope.launch { graph.account.handleCallback(uri.encodedQuery.orEmpty()) }
    }
}
