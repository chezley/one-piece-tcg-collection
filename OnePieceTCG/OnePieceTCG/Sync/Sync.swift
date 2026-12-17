import Foundation

/// Sync across devices (ticket #133): what a device uploads, how it merges what another device
/// changed, and what it shows before the first sync. Pure logic; the network and SwiftData side is
/// `SyncService`. The server (`web/worker/sync.ts`) stores documents and refuses stale writes.
/// Port of the website's `web/src/lib/sync.ts` and Android's `domain/Sync.kt`: change them
/// together; `SyncTests`, `sync.test.ts` and `SyncTest.kt` have the same cases.
///
/// Documents: "collection" (every owned printing), "settings" (marketplace and Quick buy's "only
/// missing"), "deck:<id>" per deck, "game:<id>" per logged game (ticket #190) and "binder" (the art picked for each
/// binder pocket, ticket #186), in the backup file's shapes (`Backup`). Each device keeps,
/// per document, the version and body it last synced (the base). Whatever differs from the base is
/// waiting to upload, so changes made offline simply upload on the next sync.
///
/// Conflicts (another device changed the same document since the base):
/// - collection: merged per card (base + this device's change + the other device's change), so no
///   copies are lost when two devices edit at once; without a base (first sync) the larger count
///   of each card wins;
/// - decks: last writer wins by `updatedAt`; an edit beats a deletion (no lost decks);
/// - settings: this device wins (it wrote last); on the first sync the account's settings win;
/// - games: never edited once logged, only added or deleted, so a deletion wins (tombstone);
/// - binder art: merged per card (the pick this device changed since the base, else the other
///   device's); without a base (first sync) the account's pick wins for cards both have.
///
/// Older apps don't know the "binder" document: they leave it alone on the server (unreadable
/// documents they don't hold are never uploaded), so it keeps working next to them.
enum Sync {
    typealias OwnedEntry = Backup.OwnedEntry
    typealias DeckDoc = Backup.DeckEntryDTO

    struct Settings: Codable, Equatable {
        var marketplace: String
        var quickBuyOnlyMissing: Bool
    }

    /// What syncs: the device's collection, decks, logged games (newest first), settings and
    /// binder art (card ID -> printing ID, `BinderArtStore`).
    struct SyncData: Equatable {
        var collection: [OwnedEntry]
        var decks: [DeckDoc]
        var games: [LoggedGame] = []
        var settings: Settings
        var binderArt: [String: String] = [:]
    }

    enum DocBody: Codable, Equatable {
        case collection([OwnedEntry])
        case deck(DeckDoc)
        case settings(Settings)
        case game(LoggedGame)
        case binder([String: String])
    }

    /// A document as the device last synced it. `body` nil: a deleted deck or game.
    struct BaseDoc: Codable, Equatable {
        var version: Int
        var body: DocBody?
    }

    /// What a device remembers between syncs. `userId` is the account it last synced with;
    /// `skippedCards` the cards it was sent but couldn't store (not in its catalog yet).
    struct State: Codable, Equatable {
        var userId: String?
        var docs: [String: BaseDoc] = [:]
        var skippedCards: [String] = []
        var syncedAt: Date?
    }

    /// A document from the server. `body` is its raw JSON (nil when deleted).
    struct RemoteDoc: Equatable {
        var id: String
        var version: Int
        var body: Data?
        var deleted: Bool
    }

    /// One write for POST /api/sync/push.
    struct PushChange: Equatable, Encodable {
        var id: String
        var baseVersion: Int
        var body: DocBody?
        var deleted: Bool { body == nil }

        private enum CodingKeys: String, CodingKey { case id, baseVersion, body, deleted }

        func encode(to encoder: Encoder) throws {
            var c = encoder.container(keyedBy: CodingKeys.self)
            try c.encode(id, forKey: .id)
            try c.encode(baseVersion, forKey: .baseVersion)
            try c.encode(deleted, forKey: .deleted)
            switch body {
            case .collection(let entries)?: try c.encode(entries, forKey: .body)
            case .deck(let deck)?: try c.encode(deck, forKey: .body)
            case .settings(let settings)?: try c.encode(settings, forKey: .body)
            case .game(let game)?: try c.encode(game, forKey: .body)
            case .binder(let art)?: try c.encode(art, forKey: .body)
            case nil: break
            }
        }
    }

    struct PushResult: Equatable {
        var id: String
        var ok: Bool
        var version: Int?
        /// For a refused write: the server's copy (nil when it has none).
        var current: RemoteDoc?
    }

    static let collectionID = "collection"
    static let settingsID = "settings"
    static let binderID = "binder"
    static let deckPrefix = "deck:"
    static func deckDocID(_ deckID: String) -> String { deckPrefix + deckID }
    static let gamePrefix = "game:"
    static func gameDocID(_ gameID: String) -> String { gamePrefix + gameID }

    /// IDs the server accepts in a document ID (`web/worker/sync.ts` DOC_ID). A game with any
    /// other ID (only a hand-made backup has one) stays on the device.
    static func isSyncableGame(_ game: LoggedGame) -> Bool {
        (1...100).contains(game.id.count) && game.id.range(of: "^[A-Za-z0-9_-]+$", options: .regularExpression) != nil
    }

    // MARK: - Normal forms
    // Every platform writes the same data a little differently (key order, `art: {}` vs none,
    // "…31Z" vs "…31.000Z"). Documents are compared and uploaded in one normal form so that such
    // differences never count as changes.

    private static let utc = TimeZone(identifier: "UTC")!

    /// A date as JavaScript's toISOString writes it ("2026-12-01T10:00:00.000Z"), rounded to the millisecond.
    static func isoString(_ date: Date) -> String {
        let ms = Int64((date.timeIntervalSince1970 * 1000).rounded())
        let seconds = Int64((Double(ms) / 1000).rounded(.down))
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime]
        f.timeZone = utc
        let whole = f.string(from: Date(timeIntervalSince1970: TimeInterval(seconds)))
        return String(whole.dropLast()) + String(format: ".%03ldZ", Int(ms - seconds * 1000))
    }

    /// An ISO date in toISOString form; unparsable text as is.
    static func normalizeDate(_ value: String) -> String {
        BackupService.date(from: value).map(isoString) ?? value
    }

    private static func entryKey(_ o: OwnedEntry) -> String {
        "\(o.cardId)|\(o.condition)|\(o.printing ?? "")" + (o.grading.map { "|\($0.key)" } ?? "")
    }

    /// One entry per card, condition, printing and grading (copies added up, earliest date), sorted, no empty ones.
    static func normalizeCollection(_ collection: [OwnedEntry]) -> [OwnedEntry] {
        var byKey: [String: OwnedEntry] = [:]
        for o in collection where o.quantity > 0 {
            let key = entryKey(o)
            let date = normalizeDate(o.dateAdded)
            if var seen = byKey[key] {
                seen.quantity += o.quantity
                if date < seen.dateAdded { seen.dateAdded = date }
                byKey[key] = seen
            } else {
                byKey[key] = OwnedEntry(cardId: o.cardId, condition: o.condition, quantity: o.quantity, dateAdded: date,
                                        printing: o.printing?.isEmpty == false ? o.printing : nil, grading: o.grading)
            }
        }
        return byKey.keys.sorted().map { byKey[$0]! }
    }

    /// The deck with no empty maps or zero counts, `format` only when casual, normal dates.
    static func normalizeDeck(_ deck: DeckDoc) -> DeckDoc {
        let art = deck.art ?? [:]
        let artCopies = (deck.artCopies ?? [:]).filter { $0.value > 0 }
        return DeckDoc(id: deck.id, name: deck.name, leaderId: deck.leaderId,
                       cards: deck.cards.filter { $0.value > 0 },
                       art: art.isEmpty ? nil : art,
                       artCopies: artCopies.isEmpty ? nil : artCopies,
                       format: deck.format == DeckFormat.casual.rawValue ? DeckFormat.casual.rawValue : nil,
                       createdAt: normalizeDate(deck.createdAt), updatedAt: normalizeDate(deck.updatedAt))
    }

    /// The device's data as documents, in normal form.
    static func toDocs(_ data: SyncData) -> [String: DocBody] {
        var docs: [String: DocBody] = [
            collectionID: .collection(normalizeCollection(data.collection)),
            settingsID: .settings(data.settings),
            binderID: .binder(Binder.validArt(data.binderArt)),
        ]
        for deck in data.decks { docs[deckDocID(deck.id)] = .deck(normalizeDeck(deck)) }
        for game in data.games where isSyncableGame(game) { docs[gameDocID(game.id)] = .game(GameLog.normalize(game)) }
        return docs
    }

    /// Whether two data sets hold the same documents.
    static func sameData(_ a: SyncData, _ b: SyncData) -> Bool { toDocs(a) == toDocs(b) }

    enum RemoteBody: Equatable {
        case value(DocBody)
        case deleted
        /// Can't be read: this device's copy wins and replaces it.
        case unreadable
    }

    /// Reads a document from the server, which another (maybe newer or older) app wrote.
    static func parseRemoteBody(id: String, body: Data?, deleted: Bool) -> RemoteBody {
        if id.hasPrefix(deckPrefix) {
            guard !deleted, let body else { return .deleted }
            guard let deck = try? JSONDecoder().decode(DeckDoc.self, from: body), deckDocID(deck.id) == id else { return .unreadable }
            return .value(.deck(normalizeDeck(deck)))
        }
        if id.hasPrefix(gamePrefix) {
            guard !deleted, let body else { return .deleted }
            guard let decoded = try? JSONDecoder().decode(LoggedGame.self, from: body),
                  let game = GameLog.validated([decoded])?.first, gameDocID(game.id) == id else { return .unreadable }
            return .value(.game(game))
        }
        guard !deleted, let body else { return .unreadable }
        if id == collectionID {
            guard var entries = try? JSONDecoder().decode([OwnedEntry].self, from: body) else { return .unreadable }
            // Like the website: a grading that isn't valid makes the document unreadable.
            for i in entries.indices where entries[i].grading != nil {
                guard let g = entries[i].grading?.normalized() else { return .unreadable }
                entries[i].grading = g
            }
            let kept = entries
                .filter { $0.quantity > 0 && CardCondition(rawValue: $0.condition) != nil }
                .map { o -> OwnedEntry in
                    var entry = o
                    // Only an alternate printing of this card counts; anything else is the standard art.
                    if let p = o.printing, p == o.cardId || Printings.baseID(of: p) != o.cardId { entry.printing = nil }
                    return entry
                }
            return .value(.collection(normalizeCollection(kept)))
        }
        if id == settingsID {
            guard let object = try? JSONSerialization.jsonObject(with: body) as? [String: Any],
                  let marketplace = object["marketplace"] as? String else { return .unreadable }
            return .value(.settings(Settings(marketplace: marketplace, quickBuyOnlyMissing: object["quickBuyOnlyMissing"] as? Bool == true)))
        }
        if id == binderID {
            guard let art = try? JSONDecoder().decode([String: String].self, from: body) else { return .unreadable }
            return .value(.binder(Binder.validArt(art)))
        }
        return .unreadable
    }

    // MARK: - Merging

    /// The collection after two devices changed it: per card, the base count plus both changes
    /// (never below zero). Without a base (first sync), the larger count of each card.
    /// The earliest date added wins.
    static func mergeCollection(base: [OwnedEntry]?, local: [OwnedEntry], remote: [OwnedEntry]) -> [OwnedEntry] {
        func index(_ list: [OwnedEntry]) -> [String: OwnedEntry] {
            Dictionary(uniqueKeysWithValues: normalizeCollection(list).map { (entryKey($0), $0) })
        }
        let b = base.map(index)
        let l = index(local)
        let r = index(remote)
        var out: [OwnedEntry] = []
        for key in Set(l.keys).union(r.keys) {
            let lo = l[key], ro = r[key]
            let quantity: Int
            if let b {
                quantity = max(0, (lo?.quantity ?? 0) + (ro?.quantity ?? 0) - (b[key]?.quantity ?? 0))
            } else {
                quantity = max(lo?.quantity ?? 0, ro?.quantity ?? 0)
            }
            guard quantity > 0, var entry = lo ?? ro else { continue }
            entry.quantity = quantity
            entry.dateAdded = [lo?.dateAdded, ro?.dateAdded].compactMap { $0 }.min() ?? entry.dateAdded
            out.append(entry)
        }
        return normalizeCollection(out)
    }

    /// A deck both devices changed: the later `updatedAt` wins (the other device's on a tie); an edit beats a deletion.
    static func mergeDeck(local: DeckDoc?, remote: DeckDoc?) -> DeckDoc? {
        guard let local, let remote else { return local ?? remote }
        if let l = BackupService.date(from: local.updatedAt), let r = BackupService.date(from: remote.updatedAt), l > r { return local }
        return remote
    }

    /// Settings both devices changed: this device's, except on the first sync (no base), where the account's win.
    static func mergeSettings(hasBase: Bool, local: Settings, remote: Settings) -> Settings {
        hasBase ? local : remote
    }

    /// Binder art both devices changed, per card: the pick this device changed since the base (a
    /// cleared pick included), else the other device's. Without a base (first sync), both devices'
    /// picks are kept and the account's wins for a card both picked differently.
    static func mergeBinderArt(base: [String: String]?, local: [String: String], remote: [String: String]) -> [String: String] {
        var out: [String: String] = [:]
        for cardID in Set(local.keys).union(remote.keys) {
            let mine = local[cardID], theirs = remote[cardID]
            let pick: String?
            if let base { pick = mine != base[cardID] ? mine : theirs } else { pick = theirs ?? mine }
            if let pick { out[cardID] = pick }
        }
        return Binder.validArt(out)
    }

    /// A game both devices changed: games are never edited, so only a deletion can differ, and it wins.
    static func mergeGame(local: LoggedGame?, remote: LoggedGame?) -> LoggedGame? {
        guard local != nil, let remote else { return nil }
        return remote
    }

    private static func mergeBodies(id: String, base: BaseDoc?, local: DocBody?, remote: DocBody?) -> DocBody? {
        switch (local, remote) {
        case (.collection(let l)?, .collection(let r)?):
            var baseEntries: [OwnedEntry]?
            if case .collection(let b)? = base?.body { baseEntries = b }
            return .collection(mergeCollection(base: baseEntries, local: l, remote: r))
        case (.settings(let l)?, .settings(let r)?):
            return .settings(mergeSettings(hasBase: base != nil, local: l, remote: r))
        case (.binder(let l)?, .binder(let r)?):
            var baseArt: [String: String]?
            if case .binder(let b)? = base?.body { baseArt = b }
            return .binder(mergeBinderArt(base: baseArt, local: l, remote: r))
        case _ where id.hasPrefix(gamePrefix):
            var l: LoggedGame?, r: LoggedGame?
            if case .game(let g)? = local { l = g }
            if case .game(let g)? = remote { r = g }
            return mergeGame(local: l, remote: r).map { .game($0) }
        default:
            var l: DeckDoc?, r: DeckDoc?
            if case .deck(let d)? = local { l = d }
            if case .deck(let d)? = remote { r = d }
            return mergeDeck(local: l, remote: r).map { .deck($0) }
        }
    }

    /// The apps store only cards in their own catalog, so a card added on a device with a newer
    /// catalog would look deleted on one with an older catalog. This puts the base's cards that
    /// this device doesn't know back into its documents, so they are kept rather than deleted.
    static func keepUnknownCards(_ localDocs: [String: DocBody], base: [String: BaseDoc], isKnownCard: (String) -> Bool) -> [String: DocBody] {
        var out = localDocs
        if case .collection(let baseEntries)? = base[collectionID]?.body, case .collection(let local)? = localDocs[collectionID] {
            let unknown = baseEntries.filter { !isKnownCard($0.cardId) }
            if !unknown.isEmpty {
                out[collectionID] = .collection(normalizeCollection(local.filter { isKnownCard($0.cardId) } + unknown))
            }
        }
        for (id, doc) in localDocs where id.hasPrefix(deckPrefix) {
            guard case .deck(let deck) = doc, case .deck(let baseDeck)? = base[id]?.body else { continue }
            var cards = deck.cards
            for (cardID, n) in baseDeck.cards where !isKnownCard(cardID) { cards[cardID] = n }
            var leader = deck.leaderId
            if leader == nil, let baseLeader = baseDeck.leaderId, !isKnownCard(baseLeader) { leader = baseLeader }
            var art = (baseDeck.art ?? [:]).filter { !isKnownCard($0.key) }
            art.merge(deck.art ?? [:]) { _, mine in mine }
            var artCopies = (baseDeck.artCopies ?? [:]).filter { !isKnownCard(Printings.baseID(of: $0.key)) }
            artCopies.merge(deck.artCopies ?? [:]) { _, mine in mine }
            out[id] = .deck(normalizeDeck(DeckDoc(id: deck.id, name: deck.name, leaderId: leader, cards: cards, art: art,
                                                  artCopies: artCopies, format: deck.format,
                                                  createdAt: deck.createdAt, updatedAt: deck.updatedAt)))
        }
        return out
    }

    // MARK: - One sync round

    struct Reconciled: Equatable {
        /// What the device should hold now.
        var data: SyncData
        /// The new bases (documents taken from the server become the base).
        var docs: [String: BaseDoc]
        /// What to upload.
        var pushes: [PushChange]
    }

    /// Brings the device's data and the server's newer documents together. Documents only this
    /// device changed are uploaded; documents only the server changed are taken; documents both
    /// changed are merged, taken, and the merge uploaded.
    static func reconcile(_ local: SyncData, base: [String: BaseDoc], remote: [RemoteDoc],
                          isKnownCard: ((String) -> Bool)? = nil) -> Reconciled {
        let plain = toDocs(local)
        let localDocs = isKnownCard.map { keepUnknownCards(plain, base: base, isKnownCard: $0) } ?? plain
        var docs = base
        var remoteByID: [String: RemoteDoc] = [:]
        for doc in remote where doc.version > (base[doc.id]?.version ?? 0) { remoteByID[doc.id] = doc }
        var result: [String: DocBody?] = [:]
        var pushes: [PushChange] = []
        let ids = Set(localDocs.keys).union(base.keys).union(remoteByID.keys).sorted()

        for id in ids {
            let baseDoc = base[id]
            let mine = localDocs[id]
            let changed = mine != (baseDoc?.body ?? nil)
            var body = mine
            var baseVersion = baseDoc?.version ?? 0
            var upload = changed
            if let theirs = remoteByID[id] {
                baseVersion = theirs.version
                switch parseRemoteBody(id: id, body: theirs.body, deleted: theirs.deleted) {
                case .unreadable:
                    upload = mine != nil || baseDoc != nil
                    docs[id] = BaseDoc(version: theirs.version, body: baseDoc?.body ?? nil)
                case .deleted:
                    docs[id] = BaseDoc(version: theirs.version, body: nil)
                    body = changed ? mergeBodies(id: id, base: baseDoc, local: mine, remote: nil) : nil
                    upload = body != nil
                case .value(let remoteBody):
                    docs[id] = BaseDoc(version: theirs.version, body: remoteBody)
                    body = changed ? mergeBodies(id: id, base: baseDoc, local: mine, remote: remoteBody) : remoteBody
                    upload = body != remoteBody
                }
            }
            result[id] = .some(body)
            if upload && !(body == nil && baseVersion == 0) {
                pushes.append(PushChange(id: id, baseVersion: baseVersion, body: body))
            }
        }

        // Decks keep this device's order; new ones from the other devices go first, newest first.
        let localOrder = local.decks.map(\.id)
        var decks: [DeckDoc] = []
        for (id, body) in result where id.hasPrefix(deckPrefix) {
            if case .deck(let deck)? = body { decks.append(deck) }
        }
        let known = decks.filter { localOrder.contains($0.id) }
            .sorted { localOrder.firstIndex(of: $0.id)! < localOrder.firstIndex(of: $1.id)! }
        let added = decks.filter { !localOrder.contains($0.id) }.sorted { $0.createdAt != $1.createdAt ? $0.createdAt > $1.createdAt : $0.id < $1.id }

        var collection: [OwnedEntry] = []
        if case .collection(let c)?? = result[collectionID] { collection = c }
        var settings = local.settings
        if case .settings(let s)?? = result[settingsID] { settings = s }
        var binderArt = local.binderArt
        if case .binder(let art)?? = result[binderID] { binderArt = art }
        var games = local.games.filter { !isSyncableGame($0) }
        for (id, body) in result where id.hasPrefix(gamePrefix) {
            if case .game(let game)? = body { games.append(game) }
        }
        return Reconciled(data: SyncData(collection: collection, decks: added + known, games: GameLog.sorted(games), settings: settings,
                                          binderArt: binderArt),
                          docs: docs, pushes: pushes)
    }

    /// Records what the server said about an upload: written documents become the base; for
    /// refused ones, `conflicts` holds the server's copy to merge with in the next round. A document
    /// the server no longer has loses its base, so the next round creates it again.
    static func applyPushResults(_ docs: [String: BaseDoc], pushes: [PushChange], results: [PushResult])
        -> (docs: [String: BaseDoc], conflicts: [RemoteDoc], retry: Bool) {
        var next = docs
        var conflicts: [RemoteDoc] = []
        var retry = false
        for r in results {
            guard let push = pushes.first(where: { $0.id == r.id }) else { continue }
            if r.ok, let version = r.version {
                next[r.id] = BaseDoc(version: version, body: push.body)
            } else {
                retry = true
                if let current = r.current { conflicts.append(current) } else { next[r.id] = nil }
            }
        }
        return (next, conflicts, retry)
    }

    /// The `known` versions for POST /api/sync/pull.
    static func knownVersions(_ docs: [String: BaseDoc]) -> [String: Int] { docs.mapValues(\.version) }

    // MARK: - Wire format

    private static func remoteDoc(_ object: Any?) -> RemoteDoc? {
        guard let o = object as? [String: Any], let id = o["id"] as? String, let version = o["version"] as? Int else { return nil }
        var body: Data?
        if let value = o["body"], !(value is NSNull) {
            body = try? JSONSerialization.data(withJSONObject: value, options: [.fragmentsAllowed])
        }
        return RemoteDoc(id: id, version: version, body: body, deleted: o["deleted"] as? Bool == true)
    }

    /// The documents in a pull response (`{ "docs": [...] }`).
    static func parsePull(_ data: Data) -> [RemoteDoc]? {
        guard let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any], let docs = o["docs"] as? [Any] else { return nil }
        return docs.compactMap(remoteDoc)
    }

    /// The results in a push response (`{ "results": [...] }`).
    static func parsePush(_ data: Data) -> [PushResult]? {
        guard let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any], let results = o["results"] as? [Any] else { return nil }
        return results.compactMap { item in
            guard let r = item as? [String: Any], let id = r["id"] as? String else { return nil }
            return PushResult(id: id, ok: r["ok"] as? Bool == true, version: r["version"] as? Int, current: remoteDoc(r["current"]))
        }
    }

    // MARK: - First sync

    /// Whether there's anything to lose: any copies, deck or logged game.
    static func hasData(_ data: SyncData) -> Bool {
        data.collection.contains { $0.quantity > 0 } || !data.decks.isEmpty || !data.games.isEmpty
    }

    struct Summary: Equatable {
        var cards: Int
        var decks: Int
        var games: Int = 0
    }

    static func summarize(_ data: SyncData) -> Summary {
        Summary(cards: data.collection.reduce(0) { $0 + max(0, $1.quantity) }, decks: data.decks.count, games: data.games.count)
    }

    struct FirstSyncPreview: Equatable {
        var device: Summary
        var account: Summary
        var merged: Summary
    }

    /// The data the account holds, from a full pull (deleted decks left out).
    static func remoteData(_ remote: [RemoteDoc], fallbackSettings: Settings) -> SyncData {
        reconcile(SyncData(collection: [], decks: [], settings: fallbackSettings), base: [:], remote: remote).data
    }

    /// What the first sync on this device will do, to show before it happens, or nil when there's
    /// nothing to ask (the device or the account has no data, so nothing can be lost).
    static func firstSyncPreview(_ local: SyncData, remote: [RemoteDoc]) -> FirstSyncPreview? {
        let account = remoteData(remote, fallbackSettings: local.settings)
        guard hasData(local), hasData(account) else { return nil }
        let merged = reconcile(local, base: [:], remote: remote).data
        return FirstSyncPreview(device: summarize(local), account: summarize(account), merged: summarize(merged))
    }

    /// "12 cards and 3 decks", or "12 cards, 3 decks and 5 logged games" when there are games.
    static func describe(_ s: Summary) -> String {
        let f = NumberFormatter()
        f.locale = Locale(identifier: "en_US")
        f.numberStyle = .decimal
        func plural(_ n: Int, _ word: String) -> String { "\(f.string(from: NSNumber(value: n)) ?? "\(n)") \(word)\(n == 1 ? "" : "s")" }
        if s.games > 0 { return "\(plural(s.cards, "card")), \(plural(s.decks, "deck")) and \(plural(s.games, "logged game"))" }
        return "\(plural(s.cards, "card")) and \(plural(s.decks, "deck"))"
    }

    /// The explanation shown before the first sync of a device that has data, when the account has data too.
    static func firstSyncMessage(_ p: FirstSyncPreview, device: String = "This device") -> String {
        "\(device) has \(describe(p.device)); your account has \(describe(p.account)). "
            + "They will be merged into \(describe(p.merged)): nothing is deleted, and for cards in both the larger count is kept. "
            + "A backup of this device’s data is saved first."
    }

    /// "Synced just now", "Synced 5 min ago"… for the status line.
    static func lastSyncedText(_ syncedAt: Date?, now: Date) -> String {
        guard let syncedAt else { return "Not synced yet" }
        let minutes = Int((now.timeIntervalSince(syncedAt) / 60).rounded(.down))
        if minutes < 1 { return "Synced just now" }
        if minutes < 60 { return "Synced \(minutes) min ago" }
        let hours = minutes / 60
        if hours < 24 { return "Synced \(hours) h ago" }
        return "Synced \(hours / 24) d ago"
    }
}
