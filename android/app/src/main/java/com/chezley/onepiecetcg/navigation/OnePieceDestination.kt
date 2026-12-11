package com.chezley.onepiecetcg.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.ui.graphics.vector.ImageVector

/** Bottom-navigation tabs, in the same order as the website and the iOS app. */
enum class OnePieceDestination(val route: String, val label: String, val icon: ImageVector) {
    Browse(route = "browse", label = "Browse", icon = Icons.Filled.GridView),
    Decks(route = "decks", label = "Decks", icon = Icons.Filled.Layers),
    Practice(route = "practice", label = "Practice", icon = Icons.Filled.TrackChanges),
    Tournaments(route = "tournaments", label = "Events", icon = Icons.Filled.EmojiEvents),
    Collection(route = "collection", label = "Collection", icon = Icons.Filled.Bookmarks),
    Stats(route = "stats", label = "Stats", icon = Icons.Filled.ShowChart),
    Settings(route = "settings", label = "Settings", icon = Icons.Filled.Settings)
}
