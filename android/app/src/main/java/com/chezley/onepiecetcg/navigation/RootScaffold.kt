package com.chezley.onepiecetcg.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.chezley.onepiecetcg.domain.Shortcuts
import com.chezley.onepiecetcg.ui.components.ShortcutsSheet
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.chezley.onepiecetcg.ui.decks.DeckBuilderScreen
import com.chezley.onepiecetcg.ui.decks.DecksScreen
import com.chezley.onepiecetcg.ui.decks.MatchupsScreen
import com.chezley.onepiecetcg.ui.decks.MyGamesScreen
import com.chezley.onepiecetcg.ui.screens.AccountScreen
import com.chezley.onepiecetcg.ui.screens.BrowseScreen
import com.chezley.onepiecetcg.ui.screens.CardDetailScreen
import com.chezley.onepiecetcg.ui.screens.CollectionScreen
import com.chezley.onepiecetcg.ui.screens.DataSourcesScreen
import com.chezley.onepiecetcg.ui.screens.PracticeScreen
import com.chezley.onepiecetcg.ui.screens.PrivacyPolicyScreen
import com.chezley.onepiecetcg.ui.screens.DecklistScreen
import com.chezley.onepiecetcg.ui.screens.ScanScreen
import com.chezley.onepiecetcg.ui.screens.SettingsScreen
import com.chezley.onepiecetcg.ui.screens.SpoilerCardScreen
import com.chezley.onepiecetcg.ui.screens.SpoilerSetScreen
import com.chezley.onepiecetcg.ui.screens.SpoilersScreen
import com.chezley.onepiecetcg.ui.screens.TournamentDetailScreen
import com.chezley.onepiecetcg.ui.screens.TournamentsScreen
import com.chezley.onepiecetcg.ui.screens.StatsScreen

/** Decks → Matchups. */
private const val MATCHUPS_ROUTE = "matchups"
/** Decks → My games. */
private const val MY_GAMES_ROUTE = "my-games"

/** Collection → Scan, also opened by https://logposedeck.com/scan (AppLinks). */
const val SCAN_ROUTE = "scan"

/** Settings → Account. */
private const val ACCOUNT_ROUTE = "account"

@Composable
fun RootScaffold() {
    val navController = rememberNavController()
    // A scan link (the website's QR code) opens Collection → Scan.
    val openScanner by AppLinks.openScanner.collectAsState()
    LaunchedEffect(openScanner) {
        if (!openScanner) return@LaunchedEffect
        AppLinks.consumeScanner()
        navController.navigate(OnePieceDestination.Collection.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
        }
        navController.navigate(SCAN_ROUTE) { launchSingleTop = true }
    }
    // A friend link or QR code opens Decks → My games, which shows Add friend (MyGamesScreen).
    val pendingFriend by AppLinks.pendingFriendCode.collectAsState()
    LaunchedEffect(pendingFriend) {
        if (pendingFriend == null) return@LaunchedEffect
        navController.navigate(OnePieceDestination.Decks.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
        }
        navController.navigate(MY_GAMES_ROUTE) { launchSingleTop = true }
    }

    // The card page's ← / →: the list each open card page was opened from, by back stack entry.
    val cardTrails = remember { mutableMapOf<String, List<String>>() }
    val openCardFrom: (String, String?, List<String>) -> Unit = { cardId, printing, trail ->
        navController.navigate(CardDetailRoute.path(cardId, printing))
        navController.currentBackStackEntry?.let { cardTrails[it.id] = trail }
    }

    // Hardware keyboard: Ctrl+1 to Ctrl+7 switch tabs, Ctrl+/ shows the cheat sheet (MainActivity → KeyboardShortcuts).
    var showingShortcuts by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        KeyboardShortcuts.actions.collect { action ->
            when (action) {
                Shortcuts.Action.ShowShortcuts -> showingShortcuts = !showingShortcuts
                // A screen without a search field: Browse (always at the bottom of the back stack) has one.
                Shortcuts.Action.Search -> {
                    KeyboardShortcuts.searchOnBrowse = true
                    navController.popBackStack(OnePieceDestination.Browse.route, inclusive = false)
                }
                is Shortcuts.Action.Tab -> navController.navigate(OnePieceDestination.entries[action.index].route) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    }
    if (showingShortcuts) ShortcutsSheet(OnePieceDestination.entries.map { it.label }) { showingShortcuts = false }

    Scaffold(
        bottomBar = {
            NavigationBar {
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentDestination = navBackStackEntry?.destination

                OnePieceDestination.entries.forEach { destination ->
                    val selected = currentDestination?.hierarchy?.any {
                        it.route == destination.route
                    } == true

                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(destination.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        // The label below names the tab; describing the icon too makes TalkBack say it twice.
                        icon = { Icon(destination.icon, contentDescription = null) },
                        label = { Text(destination.label, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = OnePieceDestination.Browse.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            val openCard: (String) -> Unit = { navController.navigate(CardDetailRoute.path(it)) }
            composable(OnePieceDestination.Browse.route) {
                BrowseScreen(onOpenCard = { cardId, trail -> openCardFrom(cardId, null, trail) }, onOpenSpoilers = { navController.navigate(SpoilerRoute.LIST) })
            }
            composable(SpoilerRoute.LIST) {
                SpoilersScreen(onBack = { navController.popBackStack() }, onOpenSet = { navController.navigate(SpoilerRoute.set(it)) })
            }
            composable(SpoilerRoute.SET, arguments = listOf(navArgument(SpoilerRoute.ARG_SET) { type = NavType.StringType })) { entry ->
                val setId = entry.arguments?.getString(SpoilerRoute.ARG_SET) ?: return@composable
                SpoilerSetScreen(setId, onBack = { navController.popBackStack() }, onOpenCard = { navController.navigate(SpoilerRoute.card(setId, it)) })
            }
            composable(
                SpoilerRoute.CARD,
                arguments = listOf(navArgument(SpoilerRoute.ARG_SET) { type = NavType.StringType }, navArgument(SpoilerRoute.ARG_CARD) { type = NavType.StringType }),
            ) { entry ->
                SpoilerCardScreen(
                    entry.arguments?.getString(SpoilerRoute.ARG_SET) ?: return@composable,
                    entry.arguments?.getString(SpoilerRoute.ARG_CARD) ?: return@composable,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(OnePieceDestination.Tournaments.route) {
                TournamentsScreen(onOpenEvent = { navController.navigate(TournamentRoute.event(it)) })
            }
            composable(TournamentRoute.EVENT, arguments = listOf(navArgument(TournamentRoute.ARG_EVENT) { type = NavType.StringType })) { entry ->
                val eventId = entry.arguments?.getString(TournamentRoute.ARG_EVENT) ?: return@composable
                TournamentDetailScreen(eventId, onBack = { navController.popBackStack() },
                    onOpenList = { navController.navigate(TournamentRoute.list(eventId, it)) })
            }
            composable(
                TournamentRoute.LIST,
                arguments = listOf(navArgument(TournamentRoute.ARG_EVENT) { type = NavType.StringType }, navArgument(TournamentRoute.ARG_STANDING) { type = NavType.IntType }),
            ) { entry ->
                DecklistScreen(
                    entry.arguments?.getString(TournamentRoute.ARG_EVENT) ?: return@composable,
                    entry.arguments?.getInt(TournamentRoute.ARG_STANDING) ?: return@composable,
                    onBack = { navController.popBackStack() },
                    onOpenDeck = { navController.navigate(DeckRoute.path(it)) },
                    onOpenCard = openCard,
                )
            }
            composable(OnePieceDestination.Decks.route) {
                DecksScreen(onOpenDeck = { navController.navigate(DeckRoute.path(it)) }, onOpenMatchups = { navController.navigate(MATCHUPS_ROUTE) },
                    onOpenMyGames = { navController.navigate(MY_GAMES_ROUTE) })
            }
            composable(OnePieceDestination.Practice.route) { PracticeScreen() }
            composable(MATCHUPS_ROUTE) { MatchupsScreen(onBack = { navController.popBackStack() }) }
            composable(MY_GAMES_ROUTE) { MyGamesScreen(onBack = { navController.popBackStack() }) }
            composable(OnePieceDestination.Collection.route) {
                CollectionScreen(
                    onOpenCard = openCardFrom,
                    onScan = { navController.navigate(SCAN_ROUTE) },
                )
            }
            composable(SCAN_ROUTE) { ScanScreen(onBack = { navController.popBackStack() }) }
            composable(OnePieceDestination.Stats.route) {
                StatsScreen(onOpenCard = { cardId, printing -> navController.navigate(CardDetailRoute.path(cardId, printing)) })
            }
            composable(OnePieceDestination.Settings.route) {
                SettingsScreen(
                    onOpenDataSources = { navController.navigate(LegalRoute.SOURCES) },
                    onOpenPrivacy = { navController.navigate(LegalRoute.PRIVACY) },
                    onOpenAccount = { navController.navigate(ACCOUNT_ROUTE) },
                )
            }
            composable(ACCOUNT_ROUTE) { AccountScreen(onBack = { navController.popBackStack() }) }
            composable(LegalRoute.SOURCES) { DataSourcesScreen(onBack = { navController.popBackStack() }) }
            composable(LegalRoute.PRIVACY) { PrivacyPolicyScreen(onBack = { navController.popBackStack() }) }
            composable(
                route = CardDetailRoute.ROUTE,
                arguments = listOf(
                    navArgument(CardDetailRoute.ARG_CARD_ID) { type = NavType.StringType },
                    navArgument(CardDetailRoute.ARG_PRINTING) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { backStackEntry ->
                val cardId = backStackEntry.arguments?.getString(CardDetailRoute.ARG_CARD_ID) ?: return@composable
                CardDetailScreen(
                    cardId = cardId,
                    onBack = { navController.popBackStack() },
                    onOpenCard = openCard,
                    initialPrinting = backStackEntry.arguments?.getString(CardDetailRoute.ARG_PRINTING),
                    onStepCard = step@{ delta ->
                        val trail = cardTrails[backStackEntry.id].orEmpty()
                        val next = Shortcuts.adjacentCard(trail, cardId, delta) ?: return@step false
                        // Replaces this page, so Back still returns to the list. Ignored while this page is already being replaced.
                        if (navController.currentBackStackEntry?.id == backStackEntry.id) {
                            navController.navigate(CardDetailRoute.path(next)) { popUpTo(CardDetailRoute.ROUTE) { inclusive = true } }
                            navController.currentBackStackEntry?.let { cardTrails[it.id] = trail }
                        }
                        true
                    },
                )
            }
            composable(
                route = DeckRoute.ROUTE,
                arguments = listOf(navArgument(DeckRoute.ARG_DECK_ID) { type = NavType.StringType }),
            ) { backStackEntry ->
                val deckId = backStackEntry.arguments?.getString(DeckRoute.ARG_DECK_ID) ?: return@composable
                DeckBuilderScreen(
                    deckId = deckId, onBack = { navController.popBackStack() },
                    onOpenCard = { cardId, trail -> openCardFrom(cardId, null, trail) },
                    onOpenDecklist = { eventId, index -> navController.navigate(TournamentRoute.list(eventId, index)) },
                )
            }
        }
    }
}
