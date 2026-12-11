import SwiftUI

struct RootTabView: View {
    /// Settings → Appearance; `.system` follows the device.
    @AppStorage(AppTheme.storageKey) private var theme: AppTheme = .system

    var body: some View {
        TabView {
            BrowseView()
                .tabItem { Label("Browse", systemImage: "square.grid.2x2") }

            DecksView()
                .tabItem { Label("Decks", systemImage: "rectangle.stack.badge.plus") }

            PracticeView()
                .tabItem { Label("Practice", systemImage: "target") }

            TournamentsView()
                .tabItem { Label("Tournaments", systemImage: "trophy") }

            CollectionView()
                .tabItem { Label("Collection", systemImage: "rectangle.stack") }

            StatsView()
                .tabItem { Label("Stats", systemImage: "chart.bar") }

            SettingsView()
                .tabItem { Label("Settings", systemImage: "gearshape") }
        }
        .preferredColorScheme(theme.colorScheme)
        // Fetch the daily play-rate / matchup, price, tournament and spoiler refresh for the next launch.
        .task {
            await PlayRateStore.refreshCache()
            await PriceStore.refreshCache()
            await PriceHistoryStore.refreshCache()
            await TournamentStore.refreshCache()
            await SpoilerStore.refreshCache()
        }
    }
}

#Preview {
    RootTabView()
}
