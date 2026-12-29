import SwiftUI

struct RootTabView: View {
    /// Settings → Appearance; `.system` follows the device.
    @AppStorage(AppTheme.storageKey) private var theme: AppTheme = .system
    @State private var tab: Tab = .browse
    @ObservedObject private var links = AppLinks.shared
    /// Settings → Keyboard: ⌘1–⌘7 switch tabs, ⌘F searches, ⌘/ shows every shortcut (`Shortcuts`, same tabs as the website).
    @AppStorage(Shortcuts.enabledKey) private var shortcutsOn = true
    @State private var showingShortcuts = false

    /// In tab-bar order: ⌘1 is the first. Same order as the website and Android.
    enum Tab: Hashable, CaseIterable { case browse, decks, practice, tournaments, collection, stats, settings }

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
        .background {
            if shortcutsOn {
                ShortcutKeys(onTab: { tab = Tab.allCases[$0] }, onSearch: search, onShowShortcuts: { showingShortcuts = true })
            }
        }
        .sheet(isPresented: $showingShortcuts) { ShortcutsSheet() }
        .onChange(of: showingShortcuts) { _, showing in KeyboardState.shared.isCovered = showing }
        .preferredColorScheme(theme.colorScheme)
        // https://logposedeck.com/scan (the website's QR code) opens Collection → Scan, also from a cold start.
        .onOpenURL { links.handle($0) }
        .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { activity in
            if let url = activity.webpageURL { links.handle(url) }
        }
        .onChange(of: links.scannerOpen) { _, open in
            if open { tab = .collection }
        }
        // https://logposedeck.com/friend/<CODE> (an invite link or friend QR code) opens Add friend.
        .sheet(item: Binding(get: { links.friendCode.map(FriendLink.init) }, set: { links.friendCode = $0?.code })) { link in
            NavigationStack { AddFriendView(initialCode: link.code) }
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

    /// ⌘F: the screen's search field, or Browse's on a screen without one.
    private func search() {
        guard !showingShortcuts, !KeyboardState.shared.search() else { return }
        KeyboardState.shared.searchOnBrowse = true
        tab = .browse
    }
}

/// A friend link's code, for `.sheet(item:)`.
private struct FriendLink: Identifiable {
    let code: String
    var id: String { code }
}

#Preview {
    RootTabView()
}
