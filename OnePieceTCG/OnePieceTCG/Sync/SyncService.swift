import Combine
import Foundation
import SwiftData

/// The app's side of sync across devices (ticket #133): talks to /api/sync/* (`web/worker/sync.ts`)
/// with the signed-in session (`AccountStore`) and runs the merge logic in `Sync`.
/// Port of the website's `web/src/state/sync.ts`; Android: `data/sync/SyncManager.kt`.
///
/// - Syncs while signed in: after signing in, when the app comes to the front, a few seconds after
///   every change to the collection, decks, logged games, binder art or marketplace settings.
/// - Offline first: the data on this device is always the one shown; what differs from the last
///   sync uploads next time (`Sync` keeps the last-synced copy of each document, in `stateURL`).
/// - The first sync with an account asks first when both the device and the account have data
///   (they are merged, never overwritten) and keeps a backup of the device's data (`backupURL`).
@MainActor
final class SyncService: ObservableObject {
    static let shared = SyncService()

    enum Status: Equatable {
        /// Signed out, or accounts are off.
        case off
        case syncing
        case idle
        /// No connection: changes upload when it's back.
        case offline
        case failed(String)
        /// First sync: waiting for the user to agree to merge.
        case confirm(Sync.FirstSyncPreview)
    }

    @Published private(set) var status: Status = .off
    @Published private(set) var syncedAt: Date?
    /// The device's data from just before its first sync with an account, if one was kept.
    @Published private(set) var backupURL: URL?

    private var container: ModelContainer?
    private let base: URL
    private let session: URLSession
    private var running = false
    private var again = false
    private var declined = false
    private var lastApplied: Sync.SyncData?
    private var pendingChange: Task<Void, Never>?
    private var observers: [AnyCancellable] = []

    private static let changeDelay: UInt64 = 2_000_000_000
    private static let maxRounds = 4

    init(base: URL = Account.apiOrigin, session: URLSession = .shared) {
        self.base = base
        self.session = session
        let backup = Self.directory.appendingPathComponent("sync-backup.json")
        backupURL = FileManager.default.fileExists(atPath: backup.path) ? backup : nil
        syncedAt = Self.loadState().syncedAt
    }

    /// Starts watching for sign-ins and changes. Called once by the app with its store.
    func configure(container: ModelContainer) {
        guard self.container == nil else { return }
        self.container = container
        AccountStore.shared.$status
            .removeDuplicates()
            .sink { [weak self] status in
                guard let self else { return }
                if case .signedIn = status {
                    Task { await self.sync() }
                } else if status == .signedOut {
                    self.status = .off
                }
            }
            .store(in: &observers)
        NotificationCenter.default.publisher(for: ModelContext.didSave)
            .merge(with: NotificationCenter.default.publisher(for: UserDefaults.didChangeNotification))
            .receive(on: RunLoop.main)
            .sink { [weak self] _ in self?.scheduleAfterChange() }
            .store(in: &observers)
    }

    private var isSignedIn: Bool { AccountStore.shared.account != nil }

    /// A few seconds after a change made on this device (not after applying what a sync brought).
    func scheduleAfterChange() {
        guard isSignedIn else { return }
        pendingChange?.cancel()
        pendingChange = Task { [weak self] in
            try? await Task.sleep(nanoseconds: Self.changeDelay)
            guard !Task.isCancelled, let self else { return }
            if let applied = self.lastApplied, let context = self.context,
               let now = try? Self.snapshot(context), Sync.sameData(applied, now) { return }
            await self.sync()
        }
    }

    func syncNow() async {
        declined = false
        await sync()
    }

    func confirmFirstSync() async {
        declined = false
        await sync(confirmed: true)
    }

    /// Leaves the first sync for later (sync stays off until confirmed).
    func declineFirstSync() {
        declined = true
        status = .failed("Sync is off on this device until you merge.")
    }

    private var context: ModelContext? { container?.mainContext }

    // MARK: - Syncing

    func sync(confirmed: Bool = false) async {
        guard let context, let userID = AccountStore.shared.account?.user.id, SessionKeychain.load() != nil else { return }
        if declined && !confirmed { return }
        // Wait for the catalog: cards can only be stored once it is there.
        guard ((try? context.fetchCount(FetchDescriptor<Card>())) ?? 0) > 0 else { return }
        if running {
            again = true
            return
        }
        running = true
        status = .syncing
        defer {
            running = false
            if again {
                again = false
                Task { await self.sync() }
            }
        }
        do {
            var state = Self.loadState()
            let first = state.userId != userID
            if first { state = Sync.State(userId: userID) }
            var docs = state.docs
            var remote = try await pull(Sync.knownVersions(docs))
            let catalog = Set(try context.fetch(FetchDescriptor<Card>()).map(\.id))

            var local = try Self.snapshot(context)
            if first {
                if let preview = Sync.firstSyncPreview(local, remote: remote), !confirmed {
                    status = .confirm(preview)
                    return
                }
                if Sync.hasData(local) { try saveBackup(context) }
            }

            for _ in 0..<Self.maxRounds {
                let skipped = Set(state.skippedCards)
                let r = Sync.reconcile(Self.withKeptDecks(local, base: docs), base: docs, remote: remote,
                                       isKnownCard: { catalog.contains($0) && !skipped.contains($0) })
                let storable = Self.storable(r.data, catalog: catalog)
                if !Sync.sameData(storable, local) {
                    try Self.apply(storable, over: local, context: context, catalog: catalog)
                    local = try Self.snapshot(context)
                    lastApplied = local
                }
                state.skippedCards = Self.unknownCards(in: r.data, catalog: catalog).sorted()
                docs = r.docs
                state.docs = docs
                Self.saveState(state)
                if r.pushes.isEmpty { break }
                let results = try await push(r.pushes)
                let after = Sync.applyPushResults(docs, pushes: r.pushes, results: results)
                docs = after.docs
                remote = after.conflicts
                state.docs = docs
                Self.saveState(state)
                if !after.retry { break }
            }
            state.syncedAt = Date()
            Self.saveState(state)
            syncedAt = state.syncedAt
            status = .idle
        } catch let error as AccountStore.APIError {
            if error.status == 401 {
                status = .off
                await AccountStore.shared.reload()
            } else {
                status = .failed(error.code == "too_large" || error.code == "too_many_docs"
                                 ? "Your data is too large to sync." : "Sync didn’t work. It will try again.")
            }
        } catch is URLError {
            status = .offline
        } catch {
            status = .failed("Sync didn’t work. It will try again.")
        }
    }

    // MARK: - Network

    private func post(_ path: String, _ body: Data) async throws -> Data {
        guard let token = SessionKeychain.load() else { throw AccountStore.APIError(code: "unauthorized", status: 401) }
        var req = URLRequest(url: URL(string: path, relativeTo: base)!.absoluteURL)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.httpBody = body
        let (data, response) = try await session.data(for: req)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else {
            let code = (try? JSONDecoder().decode([String: String].self, from: data))?["error"] ?? "failed"
            throw AccountStore.APIError(code: code, status: status)
        }
        return data
    }

    private func pull(_ known: [String: Int]) async throws -> [Sync.RemoteDoc] {
        let data = try await post("/api/sync/pull", try JSONEncoder().encode(["known": known]))
        guard let docs = Sync.parsePull(data) else { throw AccountStore.APIError(code: "failed", status: 0) }
        return docs
    }

    private struct PushBody: Encodable { let changes: [Sync.PushChange] }

    private func push(_ changes: [Sync.PushChange]) async throws -> [Sync.PushResult] {
        let data = try await post("/api/sync/push", try JSONEncoder().encode(PushBody(changes: changes)))
        guard let results = Sync.parsePush(data) else { throw AccountStore.APIError(code: "failed", status: 0) }
        return results
    }

    // MARK: - The device's data

    /// The collection, decks, logged games, synced settings and binder art on this device.
    static func snapshot(_ context: ModelContext, defaults: UserDefaults = .standard,
                         gameLog: GameLogStore = .shared) throws -> Sync.SyncData {
        let owned = try context.fetch(FetchDescriptor<OwnedCard>(sortBy: [SortDescriptor(\.dateAdded)]))
        let decks = try context.fetch(FetchDescriptor<Deck>(sortBy: [SortDescriptor(\.createdAt, order: .reverse)]))
        return Sync.SyncData(
            collection: owned.compactMap { entry in
                guard let card = entry.card else { return nil }
                return Sync.OwnedEntry(cardId: card.id, condition: entry.condition.rawValue, quantity: entry.quantity,
                                       dateAdded: Sync.isoString(entry.dateAdded), printing: entry.printingID,
                                       grading: entry.grading)
            },
            decks: decks.map { deck in
                Sync.DeckDoc(id: deck.id.uuidString.lowercased(), name: deck.name, leaderId: deck.leaderID, cards: deck.counts,
                             art: deck.art, artCopies: deck.artCopies,
                             format: deck.format == .casual ? DeckFormat.casual.rawValue : nil,
                             createdAt: Sync.isoString(deck.createdAt), updatedAt: Sync.isoString(deck.updatedAt))
            },
            games: gameLog.games,
            settings: Sync.Settings(marketplace: defaults.string(forKey: Marketplace.storageKey) ?? Marketplace.default.rawValue,
                                    quickBuyOnlyMissing: defaults.bool(forKey: Marketplace.onlyMissingKey)),
            binderArt: Binder.validArt(defaults.dictionary(forKey: BinderArtStore.key) as? [String: String] ?? [:])
        )
    }

    /// Decks whose ID isn't a UUID (made by very old browsers) can't be stored here; they stay in
    /// the device's documents as they were synced, so they aren't deleted from the account.
    static func withKeptDecks(_ data: Sync.SyncData, base: [String: Sync.BaseDoc]) -> Sync.SyncData {
        var out = data
        for (id, doc) in base.sorted(by: { $0.key < $1.key }) {
            guard case .deck(let deck)? = doc.body, UUID(uuidString: deck.id) == nil, id == Sync.deckDocID(deck.id) else { continue }
            out.decks.append(deck)
        }
        return out
    }

    /// `data` as this device can store it: only cards in its catalog, only decks with UUIDs, and
    /// art choices only for cards the deck plays (as `BackupService.insertDeck` stores them).
    static func storable(_ data: Sync.SyncData, catalog: Set<String>) -> Sync.SyncData {
        var out = data
        out.collection = data.collection.filter { catalog.contains($0.cardId) && CardCondition(rawValue: $0.condition) != nil }
        out.decks = data.decks.compactMap { deck in
            guard UUID(uuidString: deck.id) != nil else { return nil }
            let leader = deck.leaderId.flatMap { catalog.contains($0) ? $0 : nil }
            let deckCards = deck.cards.filter { catalog.contains($0.key) && $0.value > 0 }
            let plays: (String) -> Bool = { $0 == leader || deckCards[$0] != nil }
            return Sync.DeckDoc(id: deck.id, name: deck.name, leaderId: leader, cards: deckCards,
                                art: (deck.art ?? [:]).filter { plays($0.key) },
                                artCopies: (deck.artCopies ?? [:]).filter { $0.value > 0 && plays(Printings.baseID(of: $0.key)) },
                                format: deck.format, createdAt: deck.createdAt, updatedAt: deck.updatedAt)
        }
        return out
    }

    /// Cards in `data` this device can't store (not in its catalog).
    static func unknownCards(in data: Sync.SyncData, catalog: Set<String>) -> Set<String> {
        var ids = Set(data.collection.map(\.cardId))
        for deck in data.decks {
            ids.formUnion(deck.cards.keys)
            if let leader = deck.leaderId { ids.insert(leader) }
        }
        return ids.subtracting(catalog)
    }

    /// Writes what changed between `current` (the device's data) and `next`.
    static func apply(_ next: Sync.SyncData, over current: Sync.SyncData, context: ModelContext, catalog: Set<String>,
                      defaults: UserDefaults = .standard, gameLog: GameLogStore = .shared) throws {
        let cards = Dictionary(try context.fetch(FetchDescriptor<Card>()).map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })

        if Sync.normalizeCollection(next.collection) != Sync.normalizeCollection(current.collection) {
            for entry in try context.fetch(FetchDescriptor<OwnedCard>()) { context.delete(entry) }
            for item in Sync.normalizeCollection(next.collection) {
                guard let card = cards[item.cardId], let condition = CardCondition(rawValue: item.condition) else { continue }
                context.insert(OwnedCard(card: card, quantity: item.quantity, condition: condition,
                                         dateAdded: BackupService.date(from: item.dateAdded) ?? Date(), printingID: item.printing,
                                         grading: item.grading))
            }
        }

        let before = Dictionary(current.decks.map { ($0.id, Sync.normalizeDeck($0)) }, uniquingKeysWith: { first, _ in first })
        let after = Dictionary(next.decks.map { ($0.id, Sync.normalizeDeck($0)) }, uniquingKeysWith: { first, _ in first })
        let changed = Set(before.keys).union(after.keys).filter { before[$0] != after[$0] }
        if !changed.isEmpty {
            // Delete and save first: a replaced deck keeps its unique ID.
            for deck in try context.fetch(FetchDescriptor<Deck>()) where changed.contains(deck.id.uuidString.lowercased()) {
                context.delete(deck)
            }
            try context.save()
            for id in changed.sorted() {
                guard let dto = after[id], let uuid = UUID(uuidString: id) else { continue }
                BackupService.insertDeck(dto, id: uuid, cards: cards, into: context)
            }
        }
        try context.save()

        if next.games.map(GameLog.normalize) != current.games.map(GameLog.normalize) {
            gameLog.replace(next.games)
        }

        if next.settings != current.settings {
            if Marketplace(rawValue: next.settings.marketplace) != nil {
                defaults.set(next.settings.marketplace, forKey: Marketplace.storageKey)
            }
            defaults.set(next.settings.quickBuyOnlyMissing, forKey: Marketplace.onlyMissingKey)
        }

        if Binder.validArt(next.binderArt) != Binder.validArt(current.binderArt) {
            let art = Binder.validArt(next.binderArt)
            if art.isEmpty { defaults.removeObject(forKey: BinderArtStore.key) } else { defaults.set(art, forKey: BinderArtStore.key) }
        }
    }

    // MARK: - Files

    private static var directory: URL {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    private static var stateURL: URL { directory.appendingPathComponent("sync-state.json") }

    static func loadState() -> Sync.State {
        guard let data = try? Data(contentsOf: stateURL),
              let state = try? JSONDecoder().decode(Sync.State.self, from: data) else { return Sync.State() }
        return state
    }

    static func saveState(_ state: Sync.State) {
        guard let data = try? JSONEncoder().encode(state) else { return }
        try? data.write(to: stateURL, options: .atomic)
    }

    /// Keeps the device's data from before its first sync, as a backup file (Settings can share it).
    private func saveBackup(_ context: ModelContext) throws {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
        let url = Self.directory.appendingPathComponent("sync-backup.json")
        try BackupService.encode(try BackupService.makeBackup(from: context, version: version)).write(to: url, options: .atomic)
        backupURL = url
    }
}
