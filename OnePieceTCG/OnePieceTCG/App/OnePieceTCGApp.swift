import SwiftUI
import SwiftData

@main
struct OnePieceTCGApp: App {
    private let modelContainer: ModelContainer
    /// Set when the saved store couldn't be opened and was moved aside (see `PersistenceController.open`).
    private let storeRecovery: StoreRecovery?
    @Environment(\.scenePhase) private var scenePhase

    init() {
        let opened = PersistenceController.open()
        modelContainer = opened.container
        storeRecovery = opened.recovery

        // Standard rotation needs every card's block (see Rotation.swift); a small
        // bundled table, read here so deck legality is right from the first frame.
        // Unit tests register their own blocks.
        if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil {
            Rotation.setCardBlocks(Rotation.bundledBlocks())
        }

        // Catalog seeding fetches from the store and can touch every
        // discovered set file (see CatalogLoader.seedCatalog); running it
        // synchronously here would block init() — and therefore the first
        // frame — on that work. Deferring it to an async Task lets the UI
        // appear immediately while seeding completes shortly after (#36).
        let container = modelContainer
        Task { @MainActor in
            do {
                try CatalogLoader.seedCatalog(into: ModelContext(container))
            } catch {
                assertionFailure("Failed to seed catalog: \(error)")
            }
            // Sync across devices while signed in (needs the catalog to store synced cards).
            SyncService.shared.configure(container: container)
        }
    }

    var body: some Scene {
        WindowGroup {
            RootTabView()
                .dataRecoveryNotice(storeRecovery)
                .onChange(of: scenePhase) { _, phase in
                    if phase == .active { Task { await SyncService.shared.sync() } }
                }
        }
        .modelContainer(modelContainer)
    }
}
