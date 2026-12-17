package com.chezley.onepiecetcg.domain

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as the website's `web/src/lib/sync.test.ts` and iOS `SyncTests`. */
class SyncTest {
    private val d1 = "2026-12-01T10:00:00.000Z"
    private val d2 = "2026-12-02T10:00:00.000Z"
    private val d3 = "2026-12-03T10:00:00.000Z"
    private val settings = Sync.Settings("cardmarket", false)

    private fun own(cardId: String, quantity: Int, date: String = d1, printing: String? = null) =
        Backup.OwnedEntry(cardId, "Near Mint", quantity, date, printing)

    private fun deck(id: String, updatedAt: String = d1, cards: Map<String, Int> = mapOf("OP01-016" to 4), name: String = "Luffy") =
        Backup.DeckEntry(id = id, name = name, leaderId = "OP01-001", cards = cards, createdAt = d1, updatedAt = updatedAt)

    private fun game(id: String, date: String = "2026-12-01", loggedAt: String = d1) =
        LoggedGame(id = id, date = date, leaderId = "OP01-001", opponentId = "OP02-001", won = true, wentFirst = false, venue = "locals", loggedAt = loggedAt)

    private fun data(
        collection: List<Backup.OwnedEntry>, decks: List<Backup.DeckEntry> = emptyList(), s: Sync.Settings = settings,
        games: List<LoggedGame> = emptyList(), binderArt: Map<String, String> = emptyMap(),
    ) = Sync.SyncData(collection, decks, s, games, binderArt)

    /** The bases a device has after syncing [d] at version 1. */
    private fun synced(d: Sync.SyncData) = Sync.toDocs(d).mapValues { Sync.BaseDoc(1, it.value) }

    private fun json(text: String): JsonElement = Sync.json.parseToJsonElement(text)
    private fun json(entries: List<Backup.OwnedEntry>): JsonElement =
        Sync.json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(Backup.OwnedEntry.serializer()), entries)
    private fun json(deck: Backup.DeckEntry): JsonElement = Sync.json.encodeToJsonElement(Backup.DeckEntry.serializer(), deck)
    private fun json(s: Sync.Settings): JsonElement = Sync.json.encodeToJsonElement(Sync.Settings.serializer(), s)
    private fun json(g: LoggedGame): JsonElement = Sync.json.encodeToJsonElement(LoggedGame.serializer(), g)

    private fun remote(id: String, version: Int, body: JsonElement?, deleted: Boolean = false) = Sync.RemoteDoc(id, version, body, deleted)

    private fun collectionBody(vararg entries: Backup.OwnedEntry) = Sync.DocBody.Collection(entries.toList())

    // Normal form

    @Test
    fun mergesEntriesOfTheSameCardConditionAndPrintingDropsEmptyOnesAndSorts() {
        assertEquals(
            listOf(own("OP01-001", 3, d1), own("OP01-001", 1, d1, "OP01-001_p1"), own("OP02-001", 1)),
            Sync.normalizeCollection(listOf(own("OP02-001", 1), own("OP01-001", 2, d2), own("OP01-001", 1, "2026-12-01T10:00:00Z"),
                                            own("OP01-002", 0), own("OP01-001", 1, d1, "OP01-001_p1"))),
        )
    }

    @Test
    fun writesDecksTheSameWayOnEveryPlatform() {
        val messy = deck("a").copy(
            cards = mapOf("OP01-017" to 0, "OP01-016" to 4), art = emptyMap(), artCopies = mapOf("OP01-016_p1" to 0),
            format = "tournament", updatedAt = "2026-12-01T10:00:00Z",
        )
        assertEquals(deck("a"), Sync.normalizeDeck(messy))
        assertEquals("casual", Sync.normalizeDeck(deck("a").copy(format = "casual")).format)
        assertEquals("2026-12-10T10:53:20.844Z", Sync.isoString(1_796_900_000_844L))
    }

    @Test
    fun readsDocumentsFromTheServerAndRefusesBrokenOnes() {
        assertEquals(Sync.RemoteBody.Value(Sync.DocBody.Deck(deck("a"))), Sync.parseRemoteBody("deck:a", json(deck("a")), false))
        assertEquals(Sync.RemoteBody.Unreadable, Sync.parseRemoteBody("deck:a", json(deck("b")), false))
        assertEquals(Sync.RemoteBody.Unreadable, Sync.parseRemoteBody("deck:a", json("""{"id":"a"}"""), false))
        assertEquals(Sync.RemoteBody.Deleted, Sync.parseRemoteBody("deck:a", null, true))
        assertEquals(Sync.RemoteBody.Value(collectionBody(own("OP01-001", 1))), Sync.parseRemoteBody("collection", json(listOf(own("OP01-001", 1))), false))
        assertEquals(Sync.RemoteBody.Unreadable, Sync.parseRemoteBody("collection", json("""[{"cardId":"OP01-001"}]"""), false))
        assertEquals(Sync.RemoteBody.Value(Sync.DocBody.Prefs(Sync.Settings("tcgplayer", false))), Sync.parseRemoteBody("settings", json("""{"marketplace":"tcgplayer"}"""), false))
        assertEquals(Sync.RemoteBody.Unreadable, Sync.parseRemoteBody("settings", json("""{"marketplace":3}"""), false))
        assertEquals(Sync.RemoteBody.Value(Sync.DocBody.Game(game("g").copy(note = "gg"))), Sync.parseRemoteBody("game:g", json(game("g").copy(note = "  gg  ")), false))
        assertEquals(Sync.RemoteBody.Unreadable, Sync.parseRemoteBody("game:g", json(game("h")), false))
        assertEquals(Sync.RemoteBody.Unreadable, Sync.parseRemoteBody("game:g", json("""{"id":"g"}"""), false))
        assertEquals(Sync.RemoteBody.Deleted, Sync.parseRemoteBody("game:g", null, true))
        assertEquals(
            Sync.RemoteBody.Value(Sync.DocBody.BinderArt(mapOf("OP01-001" to "OP01-001_p2", "OP01-002" to "OP01-002_p1"))),
            Sync.parseRemoteBody("binder", json("""{"OP01-002":"OP01-002_p1","OP01-001":"OP01-001_p2","OP01-003":"OP01-004_p1","OP01-005":"OP01-005"}"""), false),
        )
        assertEquals(Sync.RemoteBody.Unreadable, Sync.parseRemoteBody("binder", json("""{"OP01-001":3}"""), false))
        assertEquals(Sync.RemoteBody.Unreadable, Sync.parseRemoteBody("binder", null, true))
    }

    // Merging

    @Test
    fun addsUpBothDevicesChangesPerCard() {
        assertEquals(listOf(own("A", 5), own("B", 1)), Sync.mergeCollection(listOf(own("A", 2)), listOf(own("A", 3), own("B", 1)), listOf(own("A", 4))))
    }

    @Test
    fun keepsRemovalsFromBothDevices() {
        assertEquals(listOf(own("A", 1)), Sync.mergeCollection(listOf(own("A", 2), own("B", 1)), listOf(own("A", 1), own("B", 1)), listOf(own("A", 2))))
        assertEquals(emptyList<Backup.OwnedEntry>(), Sync.mergeCollection(listOf(own("A", 1)), emptyList(), emptyList()))
    }

    @Test
    fun keepsTheLargerCountWithoutABaseAndTheEarliestDate() {
        assertEquals(listOf(own("A", 3, d2), own("B", 1)), Sync.mergeCollection(null, listOf(own("A", 2, d2)), listOf(own("A", 3, d3), own("B", 1))))
    }

    @Test
    fun letsTheLaterDeckWinTheOtherDeviceOnATieAndAnEditBeatADeletion() {
        assertEquals("Mine", Sync.mergeDeck(deck("a", d2, emptyMap(), "Mine"), deck("a", d1, emptyMap(), "Theirs"))?.name)
        assertEquals("Theirs", Sync.mergeDeck(deck("a", d1, emptyMap(), "Mine"), deck("a", d2, emptyMap(), "Theirs"))?.name)
        assertEquals("Theirs", Sync.mergeDeck(deck("a", d1, emptyMap(), "Mine"), deck("a", d1, emptyMap(), "Theirs"))?.name)
        assertEquals(deck("a"), Sync.mergeDeck(null, deck("a")))
        assertEquals(deck("a"), Sync.mergeDeck(deck("a"), null))
        assertNull(Sync.mergeDeck(null, null))
    }

    @Test
    fun letsADeletedGameStayDeleted() {
        assertEquals(game("g"), Sync.mergeGame(game("g"), game("g")))
        assertNull(Sync.mergeGame(null, game("g")))
        assertNull(Sync.mergeGame(game("g"), null))
        assertNull(Sync.mergeGame(null, null))
    }

    @Test
    fun mergesBinderArtPerCardThisDevicesChangeElseTheOtherDevices() {
        val base = mapOf("OP01-001" to "OP01-001_p1", "OP01-002" to "OP01-002_p1")
        // Here: OP01-001 changed. There: OP01-002 cleared, OP01-003 picked.
        assertEquals(
            mapOf("OP01-001" to "OP01-001_p2", "OP01-003" to "OP01-003_p1"),
            Sync.mergeBinderArt(base, mapOf("OP01-001" to "OP01-001_p2", "OP01-002" to "OP01-002_p1"), mapOf("OP01-001" to "OP01-001_p1", "OP01-003" to "OP01-003_p1")),
        )
        // A pick cleared here stays cleared, even if the other device changed it.
        assertEquals(emptyMap<String, String>(), Sync.mergeBinderArt(mapOf("OP01-001" to "OP01-001_p1"), emptyMap(), mapOf("OP01-001" to "OP01-001_p2")))
        // First sync: both devices' picks, the account's for a card both picked.
        assertEquals(
            mapOf("OP01-001" to "OP01-001_p2", "OP01-002" to "OP01-002_p1"),
            Sync.mergeBinderArt(null, mapOf("OP01-001" to "OP01-001_p1", "OP01-002" to "OP01-002_p1"), mapOf("OP01-001" to "OP01-001_p2")),
        )
    }

    // Reconcile

    @Test
    fun uploadsWhatChangedOfflineAndNothingElse() {
        val before = data(listOf(own("A", 1)), listOf(deck("a")))
        val after = data(listOf(own("A", 2)), listOf(deck("a")))
        val r = Sync.reconcile(after, synced(before), emptyList())
        assertEquals(listOf(Sync.PushChange("collection", 1, collectionBody(own("A", 2)))), r.pushes)
        assertEquals(after, r.data)
        assertEquals(emptyList<Sync.PushChange>(), Sync.reconcile(before, synced(before), emptyList()).pushes)
    }

    @Test
    fun uploadsEverythingOnADeviceThatNeverSynced() {
        val r = Sync.reconcile(data(listOf(own("A", 1)), listOf(deck("a"))), emptyMap(), emptyList())
        assertEquals(listOf("binder" to 0, "collection" to 0, "deck:a" to 0, "settings" to 0), r.pushes.map { it.id to it.baseVersion })
    }

    @Test
    fun takesTheOtherDevicesChangesWhenThisOneHasNone() {
        val before = data(listOf(own("A", 1)), listOf(deck("a")))
        val r = Sync.reconcile(before, synced(before), listOf(
            remote("collection", 2, json(listOf(own("A", 1), own("B", 2)))),
            remote("deck:a", 2, json(deck("a", d2, mapOf("OP01-016" to 2)))),
        ))
        assertEquals(emptyList<Sync.PushChange>(), r.pushes)
        assertEquals(listOf(own("A", 1), own("B", 2)), r.data.collection)
        assertEquals(listOf(deck("a", d2, mapOf("OP01-016" to 2))), r.data.decks)
        assertEquals(Sync.BaseDoc(2, collectionBody(own("A", 1), own("B", 2))), r.docs["collection"])
        assertEquals(mapOf("binder" to 1, "collection" to 2, "deck:a" to 2, "settings" to 1), Sync.knownVersions(r.docs))
    }

    @Test
    fun mergesWhenBothDevicesChangedTheCollectionAndUploadsTheMerge() {
        val r = Sync.reconcile(data(listOf(own("A", 2))), synced(data(listOf(own("A", 1)))),
                               listOf(remote("collection", 2, json(listOf(own("A", 1), own("B", 1))))))
        assertEquals(listOf(own("A", 2), own("B", 1)), r.data.collection)
        assertEquals(listOf(Sync.PushChange("collection", 2, collectionBody(own("A", 2), own("B", 1)))), r.pushes)
    }

    @Test
    fun deletesDecksBothWays() {
        val before = data(emptyList(), listOf(deck("a"), deck("b")))
        val r = Sync.reconcile(data(emptyList(), listOf(deck("b"))), synced(before), listOf(remote("deck:b", 2, null, deleted = true)))
        assertEquals(listOf(Sync.PushChange("deck:a", 1, null)), r.pushes)
        assertEquals(emptyList<Backup.DeckEntry>(), r.data.decks)
        assertEquals(Sync.BaseDoc(2, null), r.docs["deck:b"])
    }

    @Test
    fun keepsADeckEditedHereThatAnotherDeviceDeleted() {
        val edited = deck("a", d2, mapOf("OP01-016" to 1))
        val r = Sync.reconcile(data(emptyList(), listOf(edited)), synced(data(emptyList(), listOf(deck("a")))), listOf(remote("deck:a", 2, null, deleted = true)))
        assertEquals(listOf(edited), r.data.decks)
        assertEquals(listOf(Sync.PushChange("deck:a", 2, Sync.DocBody.Deck(edited))), r.pushes)
    }

    @Test
    fun putsNewDecksFromOtherDevicesFirstAndKeepsThisDevicesOrder() {
        val before = data(emptyList(), listOf(deck("b"), deck("a")))
        val newer = deck("c").copy(createdAt = d3)
        val older = deck("d").copy(createdAt = d2)
        val r = Sync.reconcile(before, synced(before), listOf(remote("deck:d", 1, json(older)), remote("deck:c", 1, json(newer))))
        assertEquals(listOf("c", "d", "b", "a"), r.data.decks.map { it.id })
    }

    @Test
    fun replacesADocumentItCantReadWithThisDevicesCopy() {
        val before = data(listOf(own("A", 1)))
        val r = Sync.reconcile(before, synced(before), listOf(remote("collection", 2, JsonPrimitive("garbage"))))
        assertEquals(listOf(own("A", 1)), r.data.collection)
        assertEquals(listOf(Sync.PushChange("collection", 2, collectionBody(own("A", 1)))), r.pushes)
    }

    @Test
    fun keepsThisDevicesSettingsOnAConflictButTakesTheAccountsOnTheFirstSync() {
        val mine = Sync.Settings("tcgplayer", true)
        val theirs = Sync.Settings("cardmarket", false)
        val withBase = Sync.reconcile(data(emptyList(), emptyList(), mine), synced(data(emptyList(), emptyList(), Sync.Settings("x", false))),
                                      listOf(remote("settings", 2, json(theirs))))
        assertEquals(mine, withBase.data.settings)
        assertEquals(theirs, Sync.reconcile(data(emptyList(), emptyList(), mine), emptyMap(), listOf(remote("settings", 1, json(theirs)))).data.settings)
    }

    @Test
    fun mergesAFirstSyncWithoutLosingAnything() {
        val r = Sync.reconcile(data(listOf(own("A", 2)), listOf(deck("a", d2))), emptyMap(), listOf(
            remote("collection", 3, json(listOf(own("A", 1), own("B", 1)))),
            remote("deck:a", 1, json(deck("a", d1, emptyMap(), "Old"))),
            remote("deck:b", 1, json(deck("b"))),
        ))
        assertEquals(listOf(own("A", 2), own("B", 1)), r.data.collection)
        assertEquals(listOf("b" to "Luffy", "a" to "Luffy"), r.data.decks.map { it.id to it.name })
        assertEquals(listOf("binder" to 0, "collection" to 3, "deck:a" to 1, "settings" to 0), r.pushes.map { it.id to it.baseVersion })
    }

    @Test
    fun uploadsLoggedGamesAndTakesOtherDevicesGamesNewestFirst() {
        val before = data(emptyList(), games = listOf(game("a")))
        val r = Sync.reconcile(data(emptyList(), games = listOf(game("b", "2026-12-02"), game("a"))), synced(before),
                               listOf(remote("game:c", 1, json(game("c", "2026-12-03")))))
        assertEquals(listOf(Sync.PushChange("game:b", 0, Sync.DocBody.Game(game("b", "2026-12-02")))), r.pushes)
        assertEquals(listOf("c", "b", "a"), r.data.games.map { it.id })
    }

    @Test
    fun deletesGamesBothWaysAndADeletionWins() {
        val before = data(emptyList(), games = listOf(game("a"), game("b")))
        val r = Sync.reconcile(data(emptyList(), games = listOf(game("b"))), synced(before), listOf(remote("game:b", 2, null, deleted = true)))
        assertEquals(listOf(Sync.PushChange("game:a", 1, null)), r.pushes)
        assertEquals(emptyList<LoggedGame>(), r.data.games)
        // A device that still has the game (even on its first sync) drops it.
        val first = Sync.reconcile(data(emptyList(), games = listOf(game("a"))), emptyMap(), listOf(remote("game:a", 2, null, deleted = true)))
        assertEquals(emptyList<LoggedGame>(), first.data.games)
        assertEquals(listOf("binder", "collection", "settings"), first.pushes.map { it.id })
    }

    @Test
    fun keepsGamesWhoseIdTheServerCantStoreOnThisDeviceOnly() {
        val odd = game("not a uuid")
        val r = Sync.reconcile(data(emptyList(), games = listOf(odd)), emptyMap(), emptyList())
        assertEquals(listOf("binder", "collection", "settings"), r.pushes.map { it.id })
        assertEquals(listOf(odd), r.data.games)
    }

    @Test
    fun uploadsBinderArtPickedHereTakesTheOtherDevicesAndMergesWhenBothChanged() {
        val before = data(emptyList(), binderArt = mapOf("OP01-001" to "OP01-001_p1"))
        val picked = Sync.reconcile(data(emptyList(), binderArt = mapOf("OP01-001" to "OP01-001_p1", "OP01-002" to "OP01-002_p1")), synced(before), emptyList())
        assertEquals(listOf(Sync.PushChange("binder", 1, Sync.DocBody.BinderArt(mapOf("OP01-001" to "OP01-001_p1", "OP01-002" to "OP01-002_p1")))), picked.pushes)

        val taken = Sync.reconcile(before, synced(before), listOf(remote("binder", 2, json("""{"OP01-001":"OP01-001_p2"}"""))))
        assertEquals(emptyList<Sync.PushChange>(), taken.pushes)
        assertEquals(mapOf("OP01-001" to "OP01-001_p2"), taken.data.binderArt)

        val both = Sync.reconcile(data(emptyList(), binderArt = mapOf("OP01-001" to "OP01-001_p1", "OP01-002" to "OP01-002_p1")), synced(before),
                                  listOf(remote("binder", 2, json("{}"))))
        assertEquals(mapOf("OP01-002" to "OP01-002_p1"), both.data.binderArt)
        assertEquals(listOf(Sync.PushChange("binder", 2, Sync.DocBody.BinderArt(mapOf("OP01-002" to "OP01-002_p1")))), both.pushes)
    }

    @Test
    fun ignoresServerDocumentsItAlreadyHas() {
        val before = data(listOf(own("A", 1)))
        val r = Sync.reconcile(before, synced(before), listOf(remote("collection", 1, json(listOf(own("Z", 9))))))
        assertEquals(listOf(own("A", 1)), r.data.collection)
        assertEquals(emptyList<Sync.PushChange>(), r.pushes)
    }

    // After an upload

    @Test
    fun recordsWrittenDocumentsAndHandsBackConflicts() {
        val pushes = listOf(
            Sync.PushChange("collection", 1, collectionBody(own("A", 2))),
            Sync.PushChange("deck:a", 1, Sync.DocBody.Deck(deck("a"))),
            Sync.PushChange("deck:b", 4, Sync.DocBody.Deck(deck("b"))),
        )
        val docs = mapOf(
            "collection" to Sync.BaseDoc(1, collectionBody()),
            "deck:a" to Sync.BaseDoc(1, Sync.DocBody.Deck(deck("a", d1, emptyMap()))),
            "deck:b" to Sync.BaseDoc(4, Sync.DocBody.Deck(deck("b"))),
        )
        val conflict = remote("deck:a", 3, json(deck("a", d3)))
        val r = Sync.applyPushResults(docs, pushes, listOf(
            Sync.PushResult("collection", true, 2),
            Sync.PushResult("deck:a", false, current = conflict),
            Sync.PushResult("deck:b", false, current = null),
        ))
        assertEquals(Sync.BaseDoc(2, collectionBody(own("A", 2))), r.docs["collection"])
        assertEquals(Sync.BaseDoc(1, Sync.DocBody.Deck(deck("a", d1, emptyMap()))), r.docs["deck:a"])
        assertNull(r.docs["deck:b"])
        assertEquals(listOf(conflict), r.conflicts)
        assertTrue(r.retry)
        assertFalse(Sync.applyPushResults(docs, pushes.take(1), listOf(Sync.PushResult("collection", true, 2))).retry)
    }

    @Test
    fun readsTheServersResponses() {
        val docs = Sync.parsePull("""{"docs":[{"id":"deck:a","version":2,"body":null,"deleted":true,"updatedAt":1},{"id":"settings","version":1,"body":{"marketplace":"tcgplayer","quickBuyOnlyMissing":true},"deleted":false}]}""")!!
        assertEquals(listOf("deck:a", "settings"), docs.map { it.id })
        assertNull(docs[0].body)
        assertTrue(docs[0].deleted)
        assertEquals(Sync.RemoteBody.Value(Sync.DocBody.Prefs(Sync.Settings("tcgplayer", true))), Sync.parseRemoteBody("settings", docs[1].body, false))
        assertEquals(
            listOf(Sync.PushResult("collection", true, 3), Sync.PushResult("deck:a", false, null, null)),
            Sync.parsePush("""{"results":[{"id":"collection","ok":true,"version":3},{"id":"deck:a","ok":false,"current":null}]}"""),
        )
        val encoded = json(Sync.pushRequest(listOf(Sync.PushChange("deck:a", 2, null)))) as JsonObject
        val change = (encoded["changes"] as kotlinx.serialization.json.JsonArray)[0] as JsonObject
        assertEquals(JsonPrimitive(true), change["deleted"])
        assertNull(change["body"])
    }

    // Cards this app doesn't know

    @Test
    fun keepsUnknownCardsInsteadOfDeletingThem() {
        val known = { id: String -> !id.startsWith("OP99") }
        val baseDeck = deck("a", d1, mapOf("OP01-016" to 4, "OP99-002" to 2)).copy(art = mapOf("OP99-002" to "OP99-002_p1"), artCopies = mapOf("OP99-002_p2" to 1))
        val base = synced(data(listOf(own("A", 1), own("OP99-001", 2)), listOf(baseDeck)))
        val local = Sync.toDocs(data(listOf(own("A", 3)), listOf(deck("a", d2, mapOf("OP01-016" to 3)))))
        val kept = Sync.keepUnknownCards(local, base, known)
        assertEquals(collectionBody(own("A", 3), own("OP99-001", 2)), kept["collection"])
        assertEquals(
            Sync.DocBody.Deck(deck("a", d2, mapOf("OP01-016" to 3, "OP99-002" to 2)).copy(art = mapOf("OP99-002" to "OP99-002_p1"), artCopies = mapOf("OP99-002_p2" to 1))),
            kept["deck:a"],
        )
        // Nothing to upload when the only difference is the unknown cards.
        val plain = deck("a", d1, mapOf("OP01-016" to 4)).copy(art = emptyMap(), artCopies = emptyMap())
        assertEquals(emptyList<Sync.PushChange>(), Sync.reconcile(data(listOf(own("A", 1)), listOf(plain)), base, emptyList(), known).pushes)
    }

    // First sync

    @Test
    fun asksOnlyWhenBothSidesHaveData() {
        val account = listOf(remote("collection", 1, json(listOf(own("A", 1), own("B", 2)))), remote("deck:b", 1, json(deck("b"))), remote("deck:c", 2, null, deleted = true))
        assertNull(Sync.firstSyncPreview(data(emptyList()), account))
        assertNull(Sync.firstSyncPreview(data(listOf(own("A", 1))), emptyList()))
        val preview = Sync.firstSyncPreview(data(listOf(own("A", 3)), listOf(deck("a"))), account)!!
        assertEquals(Sync.FirstSyncPreview(Sync.Summary(3, 1, 0), Sync.Summary(3, 1, 0), Sync.Summary(5, 2, 0)), preview)
        assertEquals(
            "This device has 3 cards and 1 deck; your account has 3 cards and 1 deck. They will be merged into 5 cards and 2 decks: " +
                "nothing is deleted, and for cards in both the larger count is kept. A backup of this device’s data is saved first.",
            Sync.firstSyncMessage(preview),
        )
    }

    @Test
    fun countsLoggedGamesAsDataAndNamesThemWhenThereAreSome() {
        val preview = Sync.firstSyncPreview(data(emptyList(), games = listOf(game("a"))), listOf(remote("game:b", 1, json(game("b")))))!!
        assertEquals(Sync.FirstSyncPreview(Sync.Summary(0, 0, 1), Sync.Summary(0, 0, 1), Sync.Summary(0, 0, 2)), preview)
        assertEquals("0 cards, 0 decks and 2 logged games", Sync.describe(preview.merged))
        assertEquals("1 card, 1 deck and 1 logged game", Sync.describe(Sync.Summary(1, 1, 1)))
    }

    @Test
    fun saysWhenTheLastSyncWas() {
        val now = 1_796_990_400_000L
        assertEquals("Not synced yet", Sync.lastSyncedText(null, now))
        assertEquals("Synced just now", Sync.lastSyncedText(now - 30_000, now))
        assertEquals("Synced 5 min ago", Sync.lastSyncedText(now - 5 * 60_000, now))
        assertEquals("Synced 3 h ago", Sync.lastSyncedText(now - 3 * 3_600_000, now))
        assertEquals("Synced 2 d ago", Sync.lastSyncedText(now - 2 * 86_400_000, now))
    }
}
