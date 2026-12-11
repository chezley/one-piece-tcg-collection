package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Same cases as web/src/lib/tournaments.test.ts and iOS TournamentsTests.swift. */
class TournamentsTest {
    private val catalog = mapOf(
        "L" to card("L", type = "Leader"),
        "A" to card("A"),
        "B" to card("B", type = "Event", colors = listOf("Red", "Green")),
        "BLUE" to card("BLUE", colors = listOf("Blue")),
        "NOTLEADER" to card("NOTLEADER"),
        "ANY" to card("ANY", effect = "You may have any number of this card in your deck."),
    )
    private val names = mapOf("L" to "Monkey.D.Luffy")

    private val sofia = TournamentEvent(
        id = "lo-447", name = "Treasure Cup Sofia", date = "2026-07-26", kind = "treasure",
        country = "BG", format = "OP16", players = 253, url = "https://example.com/447",
        standings = listOf(
            TournamentStanding(place = 2, player = "Klimczur", leader = "L"),
            TournamentStanding(place = 1, player = "Gabi313", leader = "L", cards = mapOf("A" to 4, "B" to 2)),
        ),
    )
    private val chinoize = TournamentEvent(
        id = "lp-1", name = "ChinoizeCup #142 MONDAY", date = "2026-07-26", kind = "chinoize",
        country = null, format = "OP18", players = 253, url = "https://example.com/447",
        standings = listOf(TournamentStanding(place = 1, player = "mirkosp95", leader = "OTHER", record = TournamentRecord(7, 0, 0))),
    )
    private val online = TournamentEvent(
        id = "lp-2", name = "Big Online Open", date = "2026-07-26", kind = "online",
        country = null, format = "OP18", players = 253, url = "https://example.com/447", standings = emptyList(),
    )
    private val events = listOf(sofia, chinoize, online)

    private fun ids(list: List<TournamentEvent>) = list.map { it.id }

    @Test fun placeLabelUsesEnglishOrdinals() {
        assertEquals(listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "23rd", "101st", "111th"),
            listOf(1, 2, 3, 4, 11, 12, 13, 21, 22, 23, 101, 111).map(Tournaments::placeLabel))
    }

    @Test fun flagEmoji() {
        assertEquals("🇧🇬", Tournaments.flagEmoji("BG"))
        assertEquals("🇺🇸", Tournaments.flagEmoji("us"))
        assertEquals("", Tournaments.flagEmoji(null))
        assertEquals("", Tournaments.flagEmoji("EUR"))
    }

    @Test fun recordLabelShowsTiesOnlyWhenThereAreSome() {
        assertEquals("5-1", Tournaments.recordLabel(TournamentRecord(5, 1, 0)))
        assertEquals("4-2-1", Tournaments.recordLabel(TournamentRecord(4, 2, 1)))
    }

    @Test fun groupOf() {
        assertEquals(List(4) { TournamentGroup.OFFICIAL }, listOf("worlds", "championship", "regional", "treasure").map(Tournaments::group))
        assertEquals(TournamentGroup.CHINOIZE, Tournaments.group("qualifier"))
        assertEquals(TournamentGroup.CHINOIZE, Tournaments.group("chinoize"))
        assertEquals(TournamentGroup.ONLINE, Tournaments.group("online"))
        assertEquals(TournamentGroup.ONLINE, Tournaments.group("community"))
    }

    @Test fun sourceName() {
        assertEquals("Limitless TCG", Tournaments.sourceName("https://onepiece.limitlesstcg.com/tournaments/447"))
        assertEquals("Limitless TCG", Tournaments.sourceName("https://play.limitlesstcg.com/tournament/abc/standings"))
        assertEquals("OPTCG.GG", Tournaments.sourceName("https://www.optcg.gg/deck-lists/tournaments/X3%20Invitational"))
        assertEquals("Bandai TCG+", Tournaments.sourceName("https://d.bandai-tcg-plus.com/opja/tournament/single/01M8"))
        assertEquals("example.com", Tournaments.sourceName("https://www.example.com/results"))
        assertEquals("", Tournaments.sourceName("not a url"))
    }

    @Test fun winnerAndListCount() {
        assertEquals("Gabi313", Tournaments.winner(sofia)?.player)
        assertNull(Tournaments.winner(online))
        assertEquals(1, Tournaments.listCount(sofia))
        assertEquals(0, Tournaments.listCount(chinoize))
    }

    @Test fun filterByGroup() {
        assertEquals(listOf("lo-447", "lp-1", "lp-2"), ids(Tournaments.filter(events, TournamentGroup.ALL, "")))
        assertEquals(listOf("lo-447"), ids(Tournaments.filter(events, TournamentGroup.OFFICIAL, "")))
        assertEquals(listOf("lp-1"), ids(Tournaments.filter(events, TournamentGroup.CHINOIZE, "")))
        assertEquals(listOf("lp-2"), ids(Tournaments.filter(events, TournamentGroup.ONLINE, "")))
    }

    @Test fun filterMatchesEveryWord() {
        val name: (String) -> String? = { names[it] }
        assertEquals(listOf("lo-447"), ids(Tournaments.filter(events, TournamentGroup.ALL, "sofia", name)))
        assertEquals(listOf("lo-447"), ids(Tournaments.filter(events, TournamentGroup.ALL, "BG", name)))
        assertEquals(listOf("lp-1", "lp-2"), ids(Tournaments.filter(events, TournamentGroup.ALL, "op18", name)))
        assertEquals(listOf("lp-1"), ids(Tournaments.filter(events, TournamentGroup.ALL, "MIRKO", name)))
        assertEquals(listOf("lo-447"), ids(Tournaments.filter(events, TournamentGroup.ALL, "luffy treasure", name)))
        assertEquals(emptyList<String>(), ids(Tournaments.filter(events, TournamentGroup.ALL, "luffy chinoize", name)))
    }

    private fun ev(id: String, format: String?) = TournamentEvent(
        id = id, name = "Treasure Cup Sofia", date = "2026-07-26", kind = "treasure",
        country = "BG", format = format, players = 253, url = "https://example.com/447", standings = emptyList(),
    )

    @Test fun currentFormatPicksTheNewestOPSet() {
        assertEquals("OP18", Tournaments.currentFormat(events))
        assertEquals("OP17.5", Tournaments.currentFormat(listOf(ev("a", "OP17"), ev("b", "op17.5"), ev("c", null), ev("d", "EB99"))))
        assertEquals("OP10", Tournaments.currentFormat(listOf(ev("a", "OP9"), ev("b", "OP10"))))
        assertNull(Tournaments.currentFormat(listOf(ev("a", null))))
        assertNull(Tournaments.currentFormat(emptyList()))
    }

    @Test fun eventsInFormatKeepsOnlyThatFormat() {
        assertEquals(listOf("lp-1", "lp-2"), ids(Tournaments.eventsInFormat(events, "OP18")))
        assertEquals(listOf("a"), ids(Tournaments.eventsInFormat(listOf(ev("a", "op18"), ev("b", null)), "OP18")))
        assertEquals(listOf("lo-447", "lp-1", "lp-2"), ids(Tournaments.eventsInFormat(events, null)))
    }

    @Test fun importCopiesALegalList() {
        assertEquals(DeckImport("L", mapOf("A" to 4, "B" to 2), emptyMap()), Tournaments.deckImport(sofia.standings[1], catalog::get))
    }

    @Test fun importNeedsAListAndAKnownLeader() {
        assertNull(Tournaments.deckImport(sofia.standings[0], catalog::get))
        assertNull(Tournaments.deckImport(TournamentStanding(1, "x", "MISSING", cards = mapOf("A" to 1)), catalog::get))
        assertNull(Tournaments.deckImport(TournamentStanding(1, "x", "NOTLEADER", cards = mapOf("A" to 1)), catalog::get))
    }

    @Test fun importSkipsUnknownOffColorAndExtraCopies() {
        val result = Tournaments.deckImport(TournamentStanding(1, "x", "L", cards = mapOf("A" to 6, "BLUE" to 2, "GONE" to 3, "L" to 1)), catalog::get)
        assertEquals(DeckImport("L", mapOf("A" to 4), mapOf("A" to 2, "BLUE" to 2, "GONE" to 3, "L" to 1)), result)
    }

    @Test fun importKeepsMoreThanFourCopiesOfAnyNumberCards() {
        assertEquals(DeckImport("L", mapOf("A" to 4, "ANY" to 9), emptyMap()),
            Tournaments.deckImport(TournamentStanding(1, "x", "L", cards = mapOf("ANY" to 9, "A" to 4)), catalog::get))
    }

    @Test fun importStopsAtFiftyCards() {
        val many = mutableMapOf("L" to catalog.getValue("L"))
        val cards = mutableMapOf<String, Int>()
        for (i in 0 until 14) {
            val id = "C%02d".format(i)
            many[id] = card(id)
            cards[id] = 4 // 56 copies
        }
        val result = Tournaments.deckImport(TournamentStanding(1, "x", "L", cards = cards), many::get)!!
        assertEquals(50, DeckRules.totalCards(result.cards))
        assertEquals(2, result.cards["C12"])
        assertEquals(mapOf("C12" to 2, "C13" to 4), result.skipped)
    }

    @Test fun importedDeckName() {
        assertEquals("Monkey.D.Luffy · 1st Treasure Cup Sofia", Tournaments.importedDeckName(sofia, sofia.standings[1], "Monkey.D.Luffy"))
    }

    @Test fun decodesTheBundledFormat() {
        val json = """
        {"generatedAt":"2026-12-01T00:00:00Z","events":[{"id":"lo-1","name":"Regional X","date":"2026-07-25","kind":"regional",
        "country":"US","format":"OP16","players":512,"url":"https://x",
        "standings":[{"place":1,"player":"P","leader":"OP16-022","cards":{"OP16-034":4}},
                     {"place":2,"player":"Q","leader":"OP09-042","record":{"wins":7,"losses":0,"ties":0}}]},
        {"id":"lp-2","name":"ChinoizeCup","date":"2026-11-30","kind":"chinoize","country":null,"format":null,"players":null,
         "url":"https://y","standings":[]}]}
        """
        val dataset = TournamentStore.decode(json)!!
        assertEquals(2, dataset.events.size)
        assertEquals(mapOf("OP16-034" to 4), dataset.events[0].standings[0].cards)
        assertEquals(TournamentRecord(7, 0, 0), dataset.events[0].standings[1].record)
        assertNull(dataset.events[1].country)
    }

    @Test fun bundledResultsLoad() {
        val text = File("../../OnePieceTCG/OnePieceTCG/Tournaments/tournaments.json").readText()
        assertFalse("tournaments.json should be bundled with the app", TournamentStore.from(null, text).dataset.events.isEmpty())
    }

    @Test fun newerDownloadWins() {
        val old = TournamentDataset("2026-12-01", emptyList())
        val new = TournamentDataset("2026-12-02", listOf(online))
        assertEquals(new, TournamentStore.preferred(new, old))
        assertEquals(new, TournamentStore.preferred(old, new))
        assertEquals(old, TournamentStore.preferred(null, old))
    }
}
