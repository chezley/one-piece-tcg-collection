import SwiftUI

struct RootTabView: View {
    /// Settings → Appearance; `.system` follows the device.
    @AppStorage(AppTheme.storageKey) private var theme: AppTheme = .system
    @State private var tab: Tab = .browse
    @ObservedObject private var links = AppLinks.shared

    enum Tab: Hashable { case browse, decks, practice, tournaments, collection, stats, settings }

    var body: some View {
        TabView(selection: $tab) {
            BrowseView()
                .tabItem { Label("Browse", systemImage: "square.grid.2x2") }
                .tag(Tab.browse)

            DecksView()
                .tabItem { Label("Decks", systemImage: "rectangle.stack.badge.plus") }
                .tag(Tab.decks)

            PracticeView()
                .tabItem { Label("Practice", systemImage: "target") }
                .tag(Tab.practice)

            TournamentsView()
                .tabItem { Label("Tournaments", systemImage: "trophy") }
                .tag(Tab.tournaments)

            CollectionView()
                .tabItem { Label("Collection", systemImage: "rectangle.stack") }
                .tag(Tab.collection)

            StatsView()
                .tabItem { Label("Stats", systemImage: "chart.bar") }
                .tag(Tab.stats)

            SettingsView()
                .tabItem { Label("Settings", systemImage: "gearshape") }
                .tag(Tab.settings)
        }
        .preferredColorScheme(theme.colorScheme)
        // https://logposedeck.com/scan (the website's QR code) opens Collection → Scan, also from a cold start.
        .onOpenURL { links.handle($0) }
        .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { activity in
            if let url = activity.webpageURL { links.handle(url) }
        }
        .onChange(of: links.scannerOpen) { _, open in
            if open { tab = .collection }
        }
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
