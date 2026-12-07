import Foundation
import SwiftData

/// Builds the app's `ModelContainer`. UI code should never construct a
/// `ModelContainer`/`ModelConfiguration` directly — go through here so the
/// schema stays in one place. The schema is versioned and migrated through
/// `AppMigrationPlan` (Migration.swift).
enum PersistenceController {
    static var schema: Schema {
        Schema(versionedSchema: CurrentSchema.self)
    }

    /// - Parameters:
    ///   - inMemory: use a transient in-memory store (tests, previews).
    ///   - url: use a file-backed store at this location. Takes precedence
    ///     over `inMemory`; used by tests to reopen the same store across
    ///     two containers to simulate an app relaunch.
    static func makeContainer(inMemory: Bool = false, url: URL? = nil) -> ModelContainer {
        open(inMemory: inMemory, url: url).container
    }

    /// Opens the store. If the saved store can't be opened, it is moved aside
    /// (never deleted) and a fresh one is opened in its place, and `recovery`
    /// says what happened so the app can tell the user. If even that fails, a
    /// temporary in-memory store keeps the app usable.
    static func open(inMemory: Bool = false, url: URL? = nil, now: Date = Date()) -> (container: ModelContainer, recovery: StoreRecovery?) {
        let configuration = makeConfiguration(inMemory: inMemory, url: url)
        let firstError: Error
        do {
            return (try Self.container(for: configuration), nil)
        } catch {
            firstError = error
        }

        // An in-memory store holds nothing to recover.
        guard !configuration.isStoredInMemoryOnly else {
            fatalError("Failed to create in-memory ModelContainer: \(firstError)")
        }

        let moved = moveStoreAside(at: configuration.url, now: now)
        if let fresh = try? Self.container(for: makeConfiguration(inMemory: false, url: url)) {
            return (fresh, StoreRecovery(movedFiles: moved, isTemporary: false, reason: "\(firstError)"))
        }
        do {
            let temporary = try Self.container(for: makeConfiguration(inMemory: true, url: nil))
            return (temporary, StoreRecovery(movedFiles: moved, isTemporary: true, reason: "\(firstError)"))
        } catch {
            fatalError("Failed to create any ModelContainer: \(firstError); in memory: \(error)")
        }
    }

    private static func makeConfiguration(inMemory: Bool, url: URL?) -> ModelConfiguration {
        if let url {
            return ModelConfiguration(schema: schema, url: url)
        }
        return ModelConfiguration(schema: schema, isStoredInMemoryOnly: inMemory)
    }

    private static func container(for configuration: ModelConfiguration) throws -> ModelContainer {
        try ModelContainer(for: schema, migrationPlan: AppMigrationPlan.self, configurations: [configuration])
    }
}
