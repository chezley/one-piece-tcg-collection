import SwiftUI
import SwiftData
import UniformTypeIdentifiers

/// App appearance. Same choices as the website's theme setting.
enum AppTheme: String, CaseIterable, Identifiable {
    case system, light, dark

    var id: String { rawValue }

    var title: String {
        switch self {
        case .system: "Match system"
        case .light: "Light"
        case .dark: "Dark"
        }
    }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }

    static let storageKey = "theme"
}

/// "Settings" tab: theme, Quick buy marketplace, backup export / import (same file as the website,
/// so data moves between them), delete all data, catalog info and version.
/// Port of the website's `web/src/pages/SettingsPage.tsx`.
struct SettingsView: View {
    @Environment(\.modelContext) private var modelContext
    @AppStorage(AppTheme.storageKey) private var theme: AppTheme = .system
    @AppStorage(Marketplace.storageKey) private var marketRaw = Marketplace.default.rawValue
    @AppStorage(Marketplace.onlyMissingKey) private var quickBuyOnlyMissing = false
    @AppStorage(Shortcuts.enabledKey) private var shortcutsOn = true
    @State private var showingShortcuts = false
    @State private var counts = (owned: 0, decks: 0, cards: 0, sets: 0)
    @State private var exportDocument: BackupDocument?
    @State private var isExporting = false
    @State private var isImporting = false
    @State private var pendingImport: Backup?
    @State private var isConfirmingDelete = false
    @State private var message: String?

    private var playRates: PlayRateStore { .shared }
    private var prices: PriceStore { .shared }
    private var version: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
    }

    var body: some View {
        NavigationStack {
            Form {
                AccountSection()

                Section("Appearance") {
                    Picker("Theme", selection: $theme) {
                        ForEach(AppTheme.allCases) { Text($0.title).tag($0) }
                    }
                }

                Section {
                    Toggle("Keyboard shortcuts", isOn: $shortcutsOn)
                    Button("Show all shortcuts") { showingShortcuts = true }
                        .sheet(isPresented: $showingShortcuts) { ShortcutsSheet() }
                } header: {
                    Text("Keyboard")
                } footer: {
                    Text("With a hardware keyboard, ⌘1 to ⌘7 switch tabs and ⌘/ shows every shortcut. Hold ⌘ to see them all.")
                }

                Section {
                    Picker("Marketplace", selection: $marketRaw) {
                        ForEach(Marketplace.allCases) { Text("\($0.name) (\($0.region))").tag($0.rawValue) }
                    }
                    Toggle("Only cards I don't own yet", isOn: $quickBuyOnlyMissing)
                } header: {
                    Text("Marketplace")
                } footer: {
                    Text(marketRaw == Marketplace.tcgplayer.rawValue
                         ? "Card prices come from TCGplayer. Quick buy in the deck builder opens TCGplayer Mass Entry straight away with your list filled in. Alternate arts are requested as \"(Parallel)\"."
                         : "Prices are the lowest Cardmarket listing; arts Cardmarket can’t be matched to (some alternate arts, reprints, promos) show TCGplayer prices. Quick buy in the deck builder opens Cardmarket straight away and copies your list: create a wants list → \"Add deck list\" → paste. Each line names the art’s version and expansion on Cardmarket, e.g. \"1x Sanji OP12-070 (V.2) (Legacy of the Master)\"; reprints are requested as any version.")
                }

                Section {
                    LabeledContent("Collection entries", value: "\(counts.owned)")
                    LabeledContent("Decks", value: "\(counts.decks)")
                    LabeledContent("Logged games", value: "\(GameLogStore.shared.games.count)")
                    Button("Export backup", action: export)
                    Button("Import backup") { isImporting = true }
                    Button("Delete all data", role: .destructive) { isConfirmingDelete = true }
                    if let message {
                        Text(message).font(.footnote).foregroundStyle(.green)
                    }
                } header: {
                    Text("Your data")
                } footer: {
                    Text("Your collection and decks are saved on this device. A backup is the same file the website uses, so you can move your data between the app and the website.")
                }

                Section("Catalog") {
                    LabeledContent("Cards", value: counts.cards.formatted())
                    LabeledContent("Sets", value: "\(counts.sets)")
                    LabeledContent("Play-rate window",
                                   value: playRates.dataset.from.isEmpty ? "Not available" : "\(playRates.dataset.set.map { "\($0) · " } ?? "")\(playRates.dataset.from) – \(playRates.dataset.to)")
                    LabeledContent("Prices",
                                   value: prices.dataset.updated.isEmpty ? "Not available"
                                       : "\(prices.dataset.updated) · \(marketRaw == Marketplace.cardmarket.rawValue && prices.dataset.cardmarket != nil ? "Cardmarket (EUR)" : "TCGplayer (USD)")")
                }

                Section {
                    LabeledContent("Version", value: version)
                    NavigationLink("Data sources and credits") { DataSourcesView() }
                    NavigationLink("Privacy policy") { PrivacyPolicyView() }
                } header: {
                    Text("About")
                } footer: {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("The website, iOS app and Android app are always released on the same version.")
                        DisclaimerText()
                    }
                }
            }
            .navigationTitle("Settings")
            .onAppear(perform: reload)
            .task { await AccountStore.shared.reload() }
            .onReceive(NotificationCenter.default.publisher(for: ModelContext.didSave)) { _ in reload() }
            .fileExporter(isPresented: $isExporting, document: exportDocument, contentType: .json,
                          defaultFilename: "logposedeck-backup-\(BackupService.string(from: Date()).prefix(10))") { result in
                if case .failure(let error) = result { message = error.localizedDescription }
            }
            .fileImporter(isPresented: $isImporting, allowedContentTypes: [.json]) { result in
                switch result {
                case .success(let url): read(url)
                case .failure(let error): message = error.localizedDescription
                }
            }
            .confirmationDialog(
                "Replace your collection, decks and logged games with this backup?",
                isPresented: Binding(get: { pendingImport != nil }, set: { if !$0 { pendingImport = nil } }),
                titleVisibility: .visible
            ) {
                Button("Replace", role: .destructive) { if let backup = pendingImport { restore(backup) } }
                Button("Cancel", role: .cancel) { pendingImport = nil }
            } message: {
                if let backup = pendingImport {
                    Text("The backup has \(backup.collection.count) collection entries, \(backup.decks.count) decks and \(backup.games?.count ?? 0) logged games.\(syncNote)")
                }
            }
            .confirmationDialog("Delete your whole collection, all decks and logged games from this device?",
                                isPresented: $isConfirmingDelete, titleVisibility: .visible) {
                Button("Delete all data", role: .destructive, action: deleteAll)
            } message: {
                if !syncNote.isEmpty { Text(syncNote.trimmingCharacters(in: .whitespaces)) }
            }
        }
    }

    /// Said before replacing or deleting data: while signed in, sync changes the other devices too.
    @MainActor private var syncNote: String {
        AccountStore.shared.account != nil ? " While you’re signed in, this also changes them on your other devices." : ""
    }

    private func reload() {
        counts = (
            owned: (try? modelContext.fetchCount(FetchDescriptor<OwnedCard>())) ?? 0,
            decks: (try? modelContext.fetchCount(FetchDescriptor<Deck>())) ?? 0,
            cards: (try? modelContext.fetchCount(FetchDescriptor<Card>())) ?? 0,
            sets: (try? modelContext.fetchCount(FetchDescriptor<CardSet>())) ?? 0
        )
    }

    private func export() {
        do {
            let backup = try BackupService.makeBackup(from: modelContext, version: version)
            exportDocument = BackupDocument(data: try BackupService.encode(backup))
            isExporting = true
        } catch {
            message = error.localizedDescription
        }
    }

    private func read(_ url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        do {
            pendingImport = try BackupService.decode(try Data(contentsOf: url))
        } catch {
            message = (error as? LocalizedError)?.errorDescription ?? BackupError.notABackup.localizedDescription
        }
    }

    private func restore(_ backup: Backup) {
        pendingImport = nil
        do {
            let result = try BackupService.restore(backup, into: modelContext)
            message = result.skippedCards > 0
                ? "Backup restored. \(result.skippedCards) cards that aren't in this app's catalog were skipped."
                : "Backup restored."
        } catch {
            message = error.localizedDescription
        }
        reload()
    }

    private func deleteAll() {
        do {
            try BackupService.deleteAll(in: modelContext)
            message = "All data deleted."
        } catch {
            message = error.localizedDescription
        }
        reload()
    }
}

/// A backup JSON file for `.fileExporter`.
struct BackupDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }

    var data: Data

    init(data: Data) {
        self.data = data
    }

    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents else { throw BackupError.notABackup }
        self.data = data
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}

#Preview {
    SettingsView()
        .modelContainer(PersistenceController.makeContainer(inMemory: true))
}
