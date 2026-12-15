package com.chezley.onepiecetcg

import android.content.Intent
import android.os.Bundle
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleSignInCallback(intent)
        handleAppLink(intent)
    }

    /** https://logposedeck.com/scan (the website's QR code) opens the scanner, also from a cold start. */
    private fun handleAppLink(intent: Intent?) {
        val uri = intent?.data ?: return
        if (!AppLinks.isScanLink(uri.scheme, uri.host, uri.path)) return
        setIntent(Intent(intent).setData(null))
        AppLinks.requestScanner()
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
