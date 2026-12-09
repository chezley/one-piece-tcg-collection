package com.chezley.onepiecetcg

import android.os.Bundle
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
import com.chezley.onepiecetcg.navigation.RootScaffold
import com.chezley.onepiecetcg.ui.theme.OnePieceTCGTheme
import kotlinx.coroutines.launch

private const val LOG_TAG = "MainActivity"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val graph = AppGraph.get(applicationContext)
        val database = graph.database
        lifecycleScope.launch {
            val insertedCount = CatalogLoader.seedCatalog(applicationContext, database)
            Log.i(LOG_TAG, "Catalog seed complete: $insertedCount new card(s) inserted")
        }
        // New prices, play rates, tournaments and spoilers arrive without an app update (used from the next launch).
        lifecycleScope.launch { graph.refreshRemoteData() }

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
}
