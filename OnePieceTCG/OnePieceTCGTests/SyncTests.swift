import XCTest
@testable import OnePieceTCG

/// Same cases as the website's `web/src/lib/sync.test.ts` and Android's `SyncTest.kt`.
final class SyncTests: XCTestCase {
    private let d1 = "2026-12-01T10:00:00.000Z"
    private let d2 = "2026-12-02T10:00:00.000Z"
    private let d3 = "2026-12-03T10:00:00.000Z"
    private let settings = Sync.Settings(marketplace: "cardmarket", quickBuyOnlyMissing: false)

    private func own(_ cardId: String, _ quantity: Int, _ date: String? = nil, _ printing: String? = nil) -> Sync.OwnedEntry {
        Sync.OwnedEntry(cardId: cardId, condition: "Near Mint", quantity: quantity, dateAdded: date ?? d1, printing: printing)
    }

    private func deck(_ id: String, _ updatedAt: String? = nil, _ cards: [String: Int] = ["OP01-016": 4], _ name: String = "Luffy") -> Sync.DeckDoc {
        Sync.DeckDoc(id: id, name: name, leaderId: "OP01-001", cards: cards, createdAt: d1, updatedAt: updatedAt ?? d1)
    }

    private func game(_ id: String, _ date: String = "2026-12-01", _ loggedAt: String? = nil) -> LoggedGame {
        LoggedGame(id: id, date: date, leaderId: "OP01-001", opponentId: "OP02-001", won: true, wentFirst: false,
                   venue: "locals", loggedAt: loggedAt ?? d1)
    }

    private func data(_ collection: [Sync.OwnedEntry], _ decks: [Sync.DeckDoc] = [], _ s: Sync.Settings? = nil,
                      _ games: [LoggedGame] = [], _ binderArt: [String: String] = [:]) -> Sync.SyncData {
        Sync.SyncData(collection: collection, decks: decks, games: games, settings: s ?? settings, binderArt: binderArt)
    }

    /// The bases a device has after syncing `d` at version 1.
    private func synced(_ d: Sync.SyncData) -> [String: Sync.BaseDoc] {
        Sync.toDocs(d).mapValues { Sync.BaseDoc(version: 1, body: $0) }
    }

    private func json<T: Encodable>(_ value: T) -> Data { try! JSONEncoder().encode(value) }
    private func raw(_ text: String) -> Data { Data(text.utf8) }

    private func remote(_ id: String, _ version: Int, _ body: Data?, deleted: Bool = false) -> Sync.RemoteDoc {
        Sync.RemoteDoc(id: id, version: version, body: body, deleted: deleted)
    }

    // MARK: Normal form

    func testMergesEntriesOfTheSameCardConditionAndPrintingDropsEmptyOnesAndSorts() {
        XCTAssertEqual(
            Sync.normalizeCollection([own("OP02-001", 1), own("OP01-001", 2, d2), own("OP01-001", 1, "2026-12-01T10:00:00Z"),
                                      own("OP01-002", 0), own("OP01-001", 1, d1, "OP01-001_p1")]),
            [own("OP01-001", 3, d1), own("OP01-001", 1, d1, "OP01-001_p1"), own("OP02-001", 1)])
    }

    func testWritesDecksTheSameWayOnEveryPlatform() {
        var messy = deck("a")
        messy.cards = ["OP01-017": 0, "OP01-016": 4]
        messy.art = [:]
        messy.artCopies = ["OP01-016_p1": 0]
        messy.format = "tournament"
        messy.updatedAt = "2026-12-01T10:00:00Z"
        XCTAssertEqual(Sync.normalizeDeck(messy), deck("a"))
        var casual = deck("a")
        casual.format = "casual"
        XCTAssertEqual(Sync.normalizeDeck(casual).format, "casual")
        XCTAssertEqual(Sync.isoString(Date(timeIntervalSince1970: 1_796_900_000.844)), "2026-12-10T10:53:20.844Z")
    }

    func testReadsDocumentsFromTheServerAndRefusesBrokenOnes() {
        XCTAssertEqual(Sync.parseRemoteBody(id: "deck:a", body: json(deck("a")), deleted: false), .value(.deck(deck("a"))))
        XCTAssertEqual(Sync.parseRemoteBody(id: "deck:a", body: json(deck("b")), deleted: false), .unreadable)
        XCTAssertEqual(Sync.parseRemoteBody(id: "deck:a", body: raw(#"{"id":"a"}"#), deleted: false), .unreadable)
        XCTAssertEqual(Sync.parseRemoteBody(id: "deck:a", body: nil, deleted: true), .deleted)
        XCTAssertEqual(Sync.parseRemoteBody(id: "collection", body: json([own("OP01-001", 1)]), deleted: false), .value(.collection([own("OP01-001", 1)])))
        XCTAssertEqual(Sync.parseRemoteBody(id: "collection", body: raw(#"[{"cardId":"OP01-001"}]"#), deleted: false), .unreadable)
        XCTAssertEqual(Sync.parseRemoteBody(id: "settings", body: raw(#"{"marketplace":"tcgplayer"}"#), deleted: false),
                       .value(.settings(Sync.Settings(marketplace: "tcgplayer", quickBuyOnlyMissing: false))))
        XCTAssertEqual(Sync.parseRemoteBody(id: "settings", body: raw(#"{"marketplace":3}"#), deleted: false), .unreadable)
        var noted = game("g")
        noted.note = "  gg  "
        var trimmed = game("g")
        trimmed.note = "gg"
        XCTAssertEqual(Sync.parseRemoteBody(id: "game:g", body: json(noted), deleted: false), .value(.game(trimmed)))
        XCTAssertEqual(Sync.parseRemoteBody(id: "game:g", body: json(game("h")), deleted: false), .unreadable)
        XCTAssertEqual(Sync.parseRemoteBody(id: "game:g", body: raw(#"{"id":"g"}"#), deleted: false), .unreadable)
        XCTAssertEqual(Sync.parseRemoteBody(id: "game:g", body: nil, deleted: true), .deleted)
        XCTAssertEqual(Sync.parseRemoteBody(id: "binder", body: raw(#"{"OP01-002":"OP01-002_p1","OP01-001":"OP01-001_p2","OP01-003":"OP01-004_p1","OP01-005":"OP01-005"}"#), deleted: false),
                       .value(.binder(["OP01-001": "OP01-001_p2", "OP01-002": "OP01-002_p1"])))
        XCTAssertEqual(Sync.parseRemoteBody(id: "binder", body: raw(#"{"OP01-001":3}"#), deleted: false), .unreadable)
        XCTAssertEqual(Sync.parseRemoteBody(id: "binder", body: nil, deleted: true), .unreadable)
    }

    // MARK: Merging

    func testAddsUpBothDevicesChangesPerCard() {
        XCTAssertEqual(Sync.mergeCollection(base: [own("A", 2)], local: [own("A", 3), own("B", 1)], remote: [own("A", 4)]),
                       [own("A", 5), own("B", 1)])
    }

    func testKeepsRemovalsFromBothDevices() {
        XCTAssertEqual(Sync.mergeCollection(base: [own("A", 2), own("B", 1)], local: [own("A", 1), own("B", 1)], remote: [own("A", 2)]),
                       [own("A", 1)])
        XCTAssertEqual(Sync.mergeCollection(base: [own("A", 1)], local: [], remote: []), [])
    }

    func testKeepsTheLargerCountWithoutABaseAndTheEarliestDate() {
        XCTAssertEqual(Sync.mergeCollection(base: nil, local: [own("A", 2, d2)], remote: [own("A", 3, d3), own("B", 1)]),
                       [own("A", 3, d2), own("B", 1)])
    }

    func testLetsTheLaterDeckWinTheOtherDeviceOnATieAndAnEditBeatADeletion() {
        XCTAssertEqual(Sync.mergeDeck(local: deck("a", d2, [:], "Mine"), remote: deck("a", d1, [:], "Theirs"))?.name, "Mine")
        XCTAssertEqual(Sync.mergeDeck(local: deck("a", d1, [:], "Mine"), remote: deck("a", d2, [:], "Theirs"))?.name, "Theirs")
        XCTAssertEqual(Sync.mergeDeck(local: deck("a", d1, [:], "Mine"), remote: deck("a", d1, [:], "Theirs"))?.name, "Theirs")
        XCTAssertEqual(Sync.mergeDeck(local: nil, remote: deck("a")), deck("a"))
        XCTAssertEqual(Sync.mergeDeck(local: deck("a"), remote: nil), deck("a"))
        XCTAssertNil(Sync.mergeDeck(local: nil, remote: nil))
    }

    func testMergesBinderArtPerCardThisDevicesChangeElseTheOtherDevices() {
        let base = ["OP01-001": "OP01-001_p1", "OP01-002": "OP01-002_p1"]
        // Here: OP01-001 changed. There: OP01-002 cleared, OP01-003 picked.
        XCTAssertEqual(Sync.mergeBinderArt(base: base, local: ["OP01-001": "OP01-001_p2", "OP01-002": "OP01-002_p1"],
                                           remote: ["OP01-001": "OP01-001_p1", "OP01-003": "OP01-003_p1"]),
                       ["OP01-001": "OP01-001_p2", "OP01-003": "OP01-003_p1"])
        // A pick cleared here stays cleared, even if the other device changed it.
        XCTAssertEqual(Sync.mergeBinderArt(base: ["OP01-001": "OP01-001_p1"], local: [:], remote: ["OP01-001": "OP01-001_p2"]), [:])
        // First sync: both devices' picks, the account's for a card both picked.
        XCTAssertEqual(Sync.mergeBinderArt(base: nil, local: ["OP01-001": "OP01-001_p1", "OP01-002": "OP01-002_p1"], remote: ["OP01-001": "OP01-001_p2"]),
                       ["OP01-001": "OP01-001_p2", "OP01-002": "OP01-002_p1"])
    }

    // MARK: Reconcile

    func testLetsADeletedGameStayDeleted() {
        XCTAssertEqual(Sync.mergeGame(local: game("g"), remote: game("g")), game("g"))
        XCTAssertNil(Sync.mergeGame(local: nil, remote: game("g")))
        XCTAssertNil(Sync.mergeGame(local: game("g"), remote: nil))
        XCTAssertNil(Sync.mergeGame(local: nil, remote: nil))
    }

    func testUploadsWhatChangedOfflineAndNothingElse() {
        let before = data([own("A", 1)], [deck("a")])
        let after = data([own("A", 2)], [deck("a")])
        let r = Sync.reconcile(after, base: synced(before), remote: [])
        XCTAssertEqual(r.pushes, [Sync.PushChange(id: "collection", baseVersion: 1, body: .collection([own("A", 2)]))])
        XCTAssertEqual(r.data, after)
        XCTAssertEqual(Sync.reconcile(before, base: synced(before), remote: []).pushes, [])
    }

    func testUploadsEverythingOnADeviceThatNeverSynced() {
        let r = Sync.reconcile(data([own("A", 1)], [deck("a")]), base: [:], remote: [])
        XCTAssertEqual(r.pushes.map(\.id), ["binder", "collection", "deck:a", "settings"])
        XCTAssertEqual(r.pushes.map(\.baseVersion), [0, 0, 0, 0])
    }

    func testTakesTheOtherDevicesChangesWhenThisOneHasNone() {
        let before = data([own("A", 1)], [deck("a")])
        let r = Sync.reconcile(before, base: synced(before), remote: [
            remote("collection", 2, json([own("A", 1), own("B", 2)])),
            remote("deck:a", 2, json(deck("a", d2, ["OP01-016": 2]))),
        ])
        XCTAssertEqual(r.pushes, [])
        XCTAssertEqual(r.data.collection, [own("A", 1), own("B", 2)])
        XCTAssertEqual(r.data.decks, [deck("a", d2, ["OP01-016": 2])])
        XCTAssertEqual(r.docs["collection"], Sync.BaseDoc(version: 2, body: .collection([own("A", 1), own("B", 2)])))
        XCTAssertEqual(Sync.knownVersions(r.docs), ["binder": 1, "collection": 2, "deck:a": 2, "settings": 1])
    }

    func testMergesWhenBothDevicesChangedTheCollectionAndUploadsTheMerge() {
        let r = Sync.reconcile(data([own("A", 2)]), base: synced(data([own("A", 1)])),
                               remote: [remote("collection", 2, json([own("A", 1), own("B", 1)]))])
        XCTAssertEqual(r.data.collection, [own("A", 2), own("B", 1)])
        XCTAssertEqual(r.pushes, [Sync.PushChange(id: "collection", baseVersion: 2, body: .collection([own("A", 2), own("B", 1)]))])
    }

    func testDeletesDecksBothWays() {
        let before = data([], [deck("a"), deck("b")])
        let r = Sync.reconcile(data([], [deck("b")]), base: synced(before), remote: [remote("deck:b", 2, nil, deleted: true)])
        XCTAssertEqual(r.pushes, [Sync.PushChange(id: "deck:a", baseVersion: 1, body: nil)])
        XCTAssertEqual(r.data.decks, [])
        XCTAssertEqual(r.docs["deck:b"], Sync.BaseDoc(version: 2, body: nil))
    }

    func testKeepsADeckEditedHereThatAnotherDeviceDeleted() {
        let edited = deck("a", d2, ["OP01-016": 1])
        let r = Sync.reconcile(data([], [edited]), base: synced(data([], [deck("a")])), remote: [remote("deck:a", 2, nil, deleted: true)])
        XCTAssertEqual(r.data.decks, [edited])
        XCTAssertEqual(r.pushes, [Sync.PushChange(id: "deck:a", baseVersion: 2, body: .deck(edited))])
    }

    func testPutsNewDecksFromOtherDevicesFirstAndKeepsThisDevicesOrder() {
        let before = data([], [deck("b"), deck("a")])
        var newer = deck("c")
        newer.createdAt = d3
        var older = deck("d")
        older.createdAt = d2
        let r = Sync.reconcile(before, base: synced(before), remote: [remote("deck:d", 1, json(older)), remote("deck:c", 1, json(newer))])
        XCTAssertEqual(r.data.decks.map(\.id), ["c", "d", "b", "a"])
    }

    func testReplacesADocumentItCantReadWithThisDevicesCopy() {
        let before = data([own("A", 1)])
        let r = Sync.reconcile(before, base: synced(before), remote: [remote("collection", 2, raw(#""garbage""#))])
        XCTAssertEqual(r.data.collection, [own("A", 1)])
        XCTAssertEqual(r.pushes, [Sync.PushChange(id: "collection", baseVersion: 2, body: .collection([own("A", 1)]))])
    }

    func testKeepsThisDevicesSettingsOnAConflictButTakesTheAccountsOnTheFirstSync() {
        let mine = Sync.Settings(marketplace: "tcgplayer", quickBuyOnlyMissing: true)
        let theirs = Sync.Settings(marketplace: "cardmarket", quickBuyOnlyMissing: false)
        let withBase = Sync.reconcile(data([], [], mine), base: synced(data([], [], Sync.Settings(marketplace: "x", quickBuyOnlyMissing: false))),
                                      remote: [remote("settings", 2, json(theirs))])
        XCTAssertEqual(withBase.data.settings, mine)
        XCTAssertEqual(Sync.reconcile(data([], [], mine), base: [:], remote: [remote("settings", 1, json(theirs))]).data.settings, theirs)
    }

    func testMergesAFirstSyncWithoutLosingAnything() {
        let r = Sync.reconcile(data([own("A", 2)], [deck("a", d2)]), base: [:], remote: [
            remote("collection", 3, json([own("A", 1), own("B", 1)])),
            remote("deck:a", 1, json(deck("a", d1, [:], "Old"))),
            remote("deck:b", 1, json(deck("b"))),
        ])
        XCTAssertEqual(r.data.collection, [own("A", 2), own("B", 1)])
        XCTAssertEqual(r.data.decks.map(\.id), ["b", "a"])
        XCTAssertEqual(r.data.decks.map(\.name), ["Luffy", "Luffy"])
        XCTAssertEqual(r.pushes.map(\.id), ["binder", "collection", "deck:a", "settings"])
        XCTAssertEqual(r.pushes.map(\.baseVersion), [0, 3, 1, 0])
    }

    func testUploadsLoggedGamesAndTakesOtherDevicesGamesNewestFirst() {
        let before = data([], [], nil, [game("a")])
        let r = Sync.reconcile(data([], [], nil, [game("b", "2026-12-02"), game("a")]), base: synced(before),
                               remote: [remote("game:c", 1, json(game("c", "2026-12-03")))])
        XCTAssertEqual(r.pushes, [Sync.PushChange(id: "game:b", baseVersion: 0, body: .game(game("b", "2026-12-02")))])
        XCTAssertEqual(r.data.games.map(\.id), ["c", "b", "a"])
    }

    func testDeletesGamesBothWaysAndADeletionWins() {
        let before = data([], [], nil, [game("a"), game("b")])
        let r = Sync.reconcile(data([], [], nil, [game("b")]), base: synced(before), remote: [remote("game:b", 2, nil, deleted: true)])
        XCTAssertEqual(r.pushes, [Sync.PushChange(id: "game:a", baseVersion: 1, body: nil)])
        XCTAssertEqual(r.data.games, [])
        // A device that still has the game (even on its first sync) drops it.
        let first = Sync.reconcile(data([], [], nil, [game("a")]), base: [:], remote: [remote("game:a", 2, nil, deleted: true)])
        XCTAssertEqual(first.data.games, [])
        XCTAssertEqual(first.pushes.map(\.id), ["binder", "collection", "settings"])
    }

    func testKeepsGamesWhoseIDTheServerCantStoreOnThisDeviceOnly() {
        let odd = game("not a uuid")
        let r = Sync.reconcile(data([], [], nil, [odd]), base: [:], remote: [])
        XCTAssertEqual(r.pushes.map(\.id), ["binder", "collection", "settings"])
        XCTAssertEqual(r.data.games, [odd])
    }

    func testUploadsBinderArtPickedHereTakesTheOtherDevicesAndMergesWhenBothChanged() {
        let before = data([], [], nil, [], ["OP01-001": "OP01-001_p1"])
        let picked = Sync.reconcile(data([], [], nil, [], ["OP01-001": "OP01-001_p1", "OP01-002": "OP01-002_p1"]), base: synced(before), remote: [])
        XCTAssertEqual(picked.pushes, [Sync.PushChange(id: "binder", baseVersion: 1, body: .binder(["OP01-001": "OP01-001_p1", "OP01-002": "OP01-002_p1"]))])

        let taken = Sync.reconcile(before, base: synced(before), remote: [remote("binder", 2, raw(#"{"OP01-001":"OP01-001_p2"}"#))])
        XCTAssertEqual(taken.pushes, [])
        XCTAssertEqual(taken.data.binderArt, ["OP01-001": "OP01-001_p2"])

        let both = Sync.reconcile(data([], [], nil, [], ["OP01-001": "OP01-001_p1", "OP01-002": "OP01-002_p1"]), base: synced(before),
                                  remote: [remote("binder", 2, raw("{}"))])
        XCTAssertEqual(both.data.binderArt, ["OP01-002": "OP01-002_p1"])
        XCTAssertEqual(both.pushes, [Sync.PushChange(id: "binder", baseVersion: 2, body: .binder(["OP01-002": "OP01-002_p1"]))])
    }

    func testIgnoresServerDocumentsItAlreadyHas() {
        let before = data([own("A", 1)])
        let r = Sync.reconcile(before, base: synced(before), remote: [remote("collection", 1, json([own("Z", 9)]))])
        XCTAssertEqual(r.data.collection, [own("A", 1)])
        XCTAssertEqual(r.pushes, [])
    }

    // MARK: After an upload

    func testRecordsWrittenDocumentsAndHandsBackConflicts() {
        let pushes = [
            Sync.PushChange(id: "collection", baseVersion: 1, body: .collection([own("A", 2)])),
            Sync.PushChange(id: "deck:a", baseVersion: 1, body: .deck(deck("a"))),
            Sync.PushChange(id: "deck:b", baseVersion: 4, body: .deck(deck("b"))),
        ]
        let docs: [String: Sync.BaseDoc] = [
            "collection": Sync.BaseDoc(version: 1, body: .collection([])),
            "deck:a": Sync.BaseDoc(version: 1, body: .deck(deck("a", d1, [:]))),
            "deck:b": Sync.BaseDoc(version: 4, body: .deck(deck("b"))),
        ]
        let conflict = remote("deck:a", 3, json(deck("a", d3)))
        let r = Sync.applyPushResults(docs, pushes: pushes, results: [
            Sync.PushResult(id: "collection", ok: true, version: 2),
            Sync.PushResult(id: "deck:a", ok: false, current: conflict),
            Sync.PushResult(id: "deck:b", ok: false, current: nil),
        ])
        XCTAssertEqual(r.docs["collection"], Sync.BaseDoc(version: 2, body: .collection([own("A", 2)])))
        XCTAssertEqual(r.docs["deck:a"], Sync.BaseDoc(version: 1, body: .deck(deck("a", d1, [:]))))
        XCTAssertNil(r.docs["deck:b"])
        XCTAssertEqual(r.conflicts, [conflict])
        XCTAssertTrue(r.retry)
        XCTAssertFalse(Sync.applyPushResults(docs, pushes: Array(pushes.prefix(1)),
                                             results: [Sync.PushResult(id: "collection", ok: true, version: 2)]).retry)
    }

    func testReadsTheServersResponses() {
        let pull = raw(#"{"docs":[{"id":"deck:a","version":2,"body":null,"deleted":true,"updatedAt":1},{"id":"settings","version":1,"body":{"marketplace":"tcgplayer","quickBuyOnlyMissing":true},"deleted":false}]}"#)
        let docs = Sync.parsePull(pull)!
        XCTAssertEqual(docs.map(\.id), ["deck:a", "settings"])
        XCTAssertEqual(docs[0].body, nil)
        XCTAssertTrue(docs[0].deleted)
        XCTAssertEqual(Sync.parseRemoteBody(id: "settings", body: docs[1].body, deleted: false),
                       .value(.settings(Sync.Settings(marketplace: "tcgplayer", quickBuyOnlyMissing: true))))
        let push = raw(#"{"results":[{"id":"collection","ok":true,"version":3},{"id":"deck:a","ok":false,"current":null}]}"#)
        XCTAssertEqual(Sync.parsePush(push), [Sync.PushResult(id: "collection", ok: true, version: 3),
                                              Sync.PushResult(id: "deck:a", ok: false, current: nil)])
        let change = Sync.PushChange(id: "deck:a", baseVersion: 2, body: nil)
        let encoded = try! JSONSerialization.jsonObject(with: json(change)) as! [String: Any]
        XCTAssertEqual(encoded["deleted"] as? Bool, true)
        XCTAssertNil(encoded["body"])
    }

    // MARK: Cards this app doesn't know

    func testKeepsUnknownCardsInsteadOfDeletingThem() {
        let known: (String) -> Bool = { !$0.hasPrefix("OP99") }
        var baseDeck = deck("a", d1, ["OP01-016": 4, "OP99-002": 2])
        baseDeck.art = ["OP99-002": "OP99-002_p1"]
        baseDeck.artCopies = ["OP99-002_p2": 1]
        let base = synced(data([own("A", 1), own("OP99-001", 2)], [baseDeck]))
        let local = Sync.toDocs(data([own("A", 3)], [deck("a", d2, ["OP01-016": 3])]))
        let kept = Sync.keepUnknownCards(local, base: base, isKnownCard: known)
        XCTAssertEqual(kept["collection"], .collection([own("A", 3), own("OP99-001", 2)]))
        var expected = deck("a", d2, ["OP01-016": 3, "OP99-002": 2])
        expected.art = ["OP99-002": "OP99-002_p1"]
        expected.artCopies = ["OP99-002_p2": 1]
        XCTAssertEqual(kept["deck:a"], .deck(expected))
        // Nothing to upload when the only difference is the unknown cards.
        var plain = deck("a", d1, ["OP01-016": 4])
        plain.art = [:]
        plain.artCopies = [:]
        XCTAssertEqual(Sync.reconcile(data([own("A", 1)], [plain]), base: base, remote: [], isKnownCard: known).pushes, [])
    }

    // MARK: First sync

    func testAsksOnlyWhenBothSidesHaveData() {
        let account = [remote("collection", 1, json([own("A", 1), own("B", 2)])), remote("deck:b", 1, json(deck("b"))),
                       remote("deck:c", 2, nil, deleted: true)]
        XCTAssertNil(Sync.firstSyncPreview(data([]), remote: account))
        XCTAssertNil(Sync.firstSyncPreview(data([own("A", 1)]), remote: []))
        let preview = Sync.firstSyncPreview(data([own("A", 3)], [deck("a")]), remote: account)!
        XCTAssertEqual(preview, Sync.FirstSyncPreview(device: Sync.Summary(cards: 3, decks: 1, games: 0),
                                                      account: Sync.Summary(cards: 3, decks: 1, games: 0),
                                                      merged: Sync.Summary(cards: 5, decks: 2, games: 0)))
        XCTAssertEqual(Sync.firstSyncMessage(preview),
                       "This device has 3 cards and 1 deck; your account has 3 cards and 1 deck. They will be merged into 5 cards and 2 decks: "
                       + "nothing is deleted, and for cards in both the larger count is kept. A backup of this device’s data is saved first.")
    }

    func testCountsLoggedGamesAsDataAndNamesThemWhenThereAreSome() {
        let preview = Sync.firstSyncPreview(data([], [], nil, [game("a")]), remote: [remote("game:b", 1, json(game("b")))])!
        XCTAssertEqual(preview, Sync.FirstSyncPreview(device: Sync.Summary(cards: 0, decks: 0, games: 1),
                                                      account: Sync.Summary(cards: 0, decks: 0, games: 1),
                                                      merged: Sync.Summary(cards: 0, decks: 0, games: 2)))
        XCTAssertEqual(Sync.describe(preview.merged), "0 cards, 0 decks and 2 logged games")
        XCTAssertEqual(Sync.describe(Sync.Summary(cards: 1, decks: 1, games: 1)), "1 card, 1 deck and 1 logged game")
    }

    func testSaysWhenTheLastSyncWas() {
        let now = Date(timeIntervalSince1970: 1_796_990_400)
        XCTAssertEqual(Sync.lastSyncedText(nil, now: now), "Not synced yet")
        XCTAssertEqual(Sync.lastSyncedText(now.addingTimeInterval(-30), now: now), "Synced just now")
        XCTAssertEqual(Sync.lastSyncedText(now.addingTimeInterval(-5 * 60), now: now), "Synced 5 min ago")
        XCTAssertEqual(Sync.lastSyncedText(now.addingTimeInterval(-3 * 3600), now: now), "Synced 3 h ago")
        XCTAssertEqual(Sync.lastSyncedText(now.addingTimeInterval(-2 * 86400), now: now), "Synced 2 d ago")
    }
}
