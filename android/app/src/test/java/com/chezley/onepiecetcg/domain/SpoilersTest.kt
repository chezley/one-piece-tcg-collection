package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** Same cases as web/src/lib/spoilers.test.ts and iOS SpoilersTests.swift. */
class SpoilersTest {
    private fun card(id: String, name: String? = null, category: String = "Character", colors: List<String> = listOf("Red"),
                     traits: List<String> = emptyList(), effect: String? = null, source: String? = null) =
        SpoilerCard(id = id, name = name ?: id, rarity = "C", category = category, colors = colors,
            cost = 1, power = 2000, counter = 1000, traits = traits, effect = effect, source = source)

    private fun set(code: String, releaseDate: String, kind: String = "Booster Pack", contents: String? = null, url: String = "https://example.com",
                    revealURL: String? = null, cardListURL: String? = null, communityURL: String? = null,
                    kaizokuURL: String? = null, cards: List<SpoilerCard> = emptyList(), reveals: List<SpoilerReveal>? = null) =
        SpoilerSet(id = code.replace("-", ""), code = code, name = code, kind = kind, releaseDate = releaseDate, contents = contents,
            url = url, revealURL = revealURL, cardListURL = cardListURL, communityURL = communityURL, kaizokuURL = kaizokuURL, cards = cards, reveals = reveals)

    private fun reveal(id: String, name: String, caption: String? = null) =
        SpoilerReveal(id, name, caption, SpoilerImage("reveal-$id", "https://x/$id.webp"))

    private fun ids(list: List<SpoilerEntry>) = list.map { it.id }

    @Test fun daysUntilCountsCalendarDays() {
        assertEquals(16, Spoilers.daysUntil("2026-12-18", "2026-12-02"))
        assertEquals(93, Spoilers.daysUntil("2027-03-05", "2026-12-02"))
        assertEquals(-1, Spoilers.daysUntil("2026-12-01", "2026-12-02"))
    }

    @Test fun daysUntilCrossesMonthAndYearEnds() {
        assertEquals(1, Spoilers.daysUntil("2027-01-01", "2026-12-31"))
        assertEquals(2, Spoilers.daysUntil("2028-03-01", "2028-02-28")) // leap year
    }

    @Test fun countdownLabel() {
        assertEquals("Out today", Spoilers.countdownLabel("2026-12-02", "2026-12-02"))
        assertEquals("Tomorrow", Spoilers.countdownLabel("2026-12-03", "2026-12-02"))
        assertEquals("In 16 days", Spoilers.countdownLabel("2026-12-18", "2026-12-02"))
        assertEquals("Out now", Spoilers.countdownLabel("2026-12-01", "2026-12-02"))
    }

    @Test fun todayISOFormatsTheLocalDate() {
        val zone = ZoneId.of("Europe/Amsterdam")
        val instant = LocalDateTime.of(2026, 1, 5, 23, 30).atZone(zone).toInstant()
        assertEquals("2026-01-05", Spoilers.todayISO(zone, instant))
    }

    @Test fun upcomingSetsDropsReleasedAndSortsSoonestFirstThenByCode() {
        val sets = listOf(set("OP-19", "2027-03-05"), set("ST-38", "2026-12-18"), set("OP-18", "2026-11-20"), set("ST-37", "2026-12-18"))
        assertEquals(listOf("ST-37", "ST-38", "OP-19"), Spoilers.upcomingSets(sets, "2026-12-02").map { it.code })
    }

    @Test fun upcomingSetsKeepsASetOnItsReleaseDay() {
        assertEquals(1, Spoilers.upcomingSets(listOf(set("ST-37", "2026-12-18")), "2026-12-18").size)
        assertEquals(0, Spoilers.upcomingSets(listOf(set("ST-37", "2026-12-18")), "2026-12-19").size)
    }

    @Test fun totalTypesAddsUpTheCardTypes() {
        assertEquals(127, Spoilers.totalTypes("126+1 types in total"))
        assertEquals(118, Spoilers.totalTypes("16-Cards Booster Pack 88+30 types in total"))
        assertEquals(67, Spoilers.totalTypes("67 types in total"))
    }

    @Test fun totalTypesIsNullWhenNotStated() {
        assertNull(Spoilers.totalTypes("Constructed Deck x 1 (51 cards), DON!! Cards x 10"))
        assertNull(Spoilers.totalTypes(null))
    }

    @Test fun revealLabel() {
        assertEquals("No cards revealed yet", Spoilers.revealLabel(set("OP-19", "2027-03-05", contents = "126+1 types in total")))
        assertEquals("2 of 127 cards revealed", Spoilers.revealLabel(set("OP-19", "2027-03-05", contents = "126+1 types in total",
            cards = listOf(card("OP19-001"), card("OP19-002")))))
        assertEquals("1 card revealed", Spoilers.revealLabel(set("ST-37", "2026-12-18", cards = listOf(card("ST37-001")))))
    }

    @Test fun cardListMergesCardListCardsAndRevealsByNumberSorted() {
        val s = set("OP-19", "2027-03-05",
            cards = listOf(card("OP19-010", name = "Lilith"), card("OP19-002", name = "Vegapunk")),
            reveals = listOf(reveal("OP19-002", "Vegapunk", "New Leader!"), reveal("OP19-001", "Monkey.D.Luffy")))
        val list = Spoilers.cardList(s)
        assertEquals(listOf("OP19-001", "OP19-002", "OP19-010"), ids(list))
        assertNull(list[0].card)
        assertEquals("Monkey.D.Luffy", list[0].reveal?.name)
        assertEquals("Vegapunk", list[1].card?.name)
        assertEquals("New Leader!", list[1].reveal?.caption)
        assertNull(list[2].reveal)
    }

    @Test fun cardListWorksWithoutReveals() {
        assertEquals(listOf("OP19-001"), ids(Spoilers.cardList(set("OP-19", "2027-03-05", cards = listOf(card("OP19-001"))))))
        assertEquals(emptyList<SpoilerEntry>(), Spoilers.cardList(set("OP-19", "2027-03-05")))
    }

    @Test fun revealLabelCountsRevealSiteCardsOnceEach() {
        val s = set("OP-19", "2027-03-05", contents = "126+1 types in total",
            cards = listOf(card("OP19-002")), reveals = listOf(reveal("OP19-002", "Vegapunk"), reveal("OP19-001", "Luffy")))
        assertEquals("2 of 127 cards revealed", Spoilers.revealLabel(s))
    }

    @Test fun setLinksAddTheCommunitySpoilerPageLastWhenItsCardsAreUsed() {
        val s = set("ST-37", "2026-12-18", url = "https://p", communityURL = "https://www.optcg.gg/spoilers")
        assertEquals(listOf(SpoilerLink("Official product page", "https://p"), SpoilerLink("Spoilers on OPTCG.GG", "https://www.optcg.gg/spoilers")),
            Spoilers.setLinks(s))
    }

    @Test fun setLinksListCardKaizokuBeforeOPTCGGGWhenBothAreUsed() {
        val s = set("EB-06", "2027-01-29", url = "https://p", communityURL = "https://www.optcg.gg/spoilers",
            kaizokuURL = "https://www.cardkaizoku.com/spoilers/eb06")
        assertEquals(listOf(SpoilerLink("Official product page", "https://p"),
            SpoilerLink("Spoilers on Card Kaizoku", "https://www.cardkaizoku.com/spoilers/eb06"),
            SpoilerLink("Spoilers on OPTCG.GG", "https://www.optcg.gg/spoilers")), Spoilers.setLinks(s))
    }

    @Test fun setLinksListRevealSiteAndCardListThenProductPage() {
        val s = set("OP-19", "2027-03-05", url = "https://p", revealURL = "https://r", cardListURL = "https://c")
        assertEquals(listOf(SpoilerLink("Bandai's reveal site", "https://r"), SpoilerLink("Bandai's card list", "https://c"),
            SpoilerLink("Official product page", "https://p")), Spoilers.setLinks(s))
    }

    @Test fun setLinksAlwaysHaveTheProductPage() {
        assertEquals(listOf(SpoilerLink("Official product page", "https://p")), Spoilers.setLinks(set("OP-19", "2027-03-05", url = "https://p")))
    }

    @Test fun sourceNameNamesUnofficialSourcesAndIsNullForBandaiData() {
        assertEquals("OPTCG.GG", Spoilers.sourceName(card("ST37-001", source = "optcg.gg")))
        assertEquals("Card Kaizoku", Spoilers.sourceName(card("EB06-002", source = "cardkaizoku.com")))
        assertEquals("other.site", Spoilers.sourceName(card("ST37-001", source = "other.site")))
        assertNull(Spoilers.sourceName(card("ST37-001")))
        assertNull(Spoilers.sourceName(null))
    }

    private val entries = Spoilers.cardList(set("OP-19", "2027-03-05", cards = listOf(
        card("OP19-002", name = "Vegapunk", colors = listOf("Blue"), traits = listOf("Egghead", "Scientist")),
        card("OP19-001", name = "Monkey.D.Luffy", category = "Leader", colors = listOf("Red", "Green"), effect = "Give up to 1 rested DON!! card."),
        card("OP19-010", name = "Lilith", colors = listOf("Red"), traits = listOf("Egghead")),
    ), reveals = listOf(reveal("OP19-020", "Sentomaru", "Super Alt-Art Card!"))))

    @Test fun filterCardListKeepsTheListOrder() {
        assertEquals(listOf("OP19-001", "OP19-002", "OP19-010", "OP19-020"), ids(Spoilers.filterCardList(entries, "")))
    }

    @Test fun filterCardListMatchesEveryWord() {
        assertEquals(listOf("OP19-002", "OP19-010"), ids(Spoilers.filterCardList(entries, "egghead")))
        assertEquals(listOf("OP19-010"), ids(Spoilers.filterCardList(entries, "EGGHEAD lilith")))
        assertEquals(listOf("OP19-001"), ids(Spoilers.filterCardList(entries, "leader don!!")))
        assertEquals(listOf("OP19-002"), ids(Spoilers.filterCardList(entries, "op19-002")))
        assertEquals(listOf("OP19-020"), ids(Spoilers.filterCardList(entries, "alt-art")))
    }

    @Test fun filterCardListByColorLeavesOutRevealOnlyCards() {
        assertEquals(listOf("OP19-001", "OP19-010"), ids(Spoilers.filterCardList(entries, "", "Red")))
        assertEquals(listOf("OP19-010"), ids(Spoilers.filterCardList(entries, "egghead", "Red")))
    }

    private val allColors = listOf("Red", "Green", "Blue", "Purple", "Black", "Yellow")

    @Test fun filterColorsOffersOnlyAStarterDecksLeaderColorsInTheUsualOrder() {
        val deck = set("ST-38", "2027-01-16", kind = "Starter Deck", cards = listOf(
            card("ST38-002", colors = listOf("Blue")), card("ST38-001", category = "Leader", colors = listOf("Black", "Blue"))))
        assertEquals(listOf("Blue", "Black"), Spoilers.filterColors(deck))
    }

    @Test fun filterColorsOffersEveryColorBeforeAStarterDecksLeaderIsRevealed() {
        assertEquals(allColors, Spoilers.filterColors(set("ST-38", "2027-01-16", kind = "Starter Deck", cards = listOf(card("ST38-002")))))
    }

    @Test fun filterColorsOffersEveryColorForOtherSets() {
        assertEquals(allColors, Spoilers.filterColors(set("EB-06", "2027-02-20", kind = "Extra Booster",
            cards = listOf(card("EB06-001", category = "Leader", colors = listOf("Red", "Black"))))))
    }

    @Test fun decodesTheBundledFormat() {
        val json = """
        {"generatedAt":"2026-12-02T00:00:00Z","sets":[{"id":"OP19","code":"OP-19","name":"Come In, World","kind":"Booster Pack",
        "releaseDate":"2027-03-05","preReleaseDate":"2027-02-26","price":"USD $4.99 per pack","contents":"126+1 types in total",
        "description":"Egghead!","highlights":["New Leaders"],"images":[{"id":"spoiler-OP19-1","url":"https://x/1.webp"}],
        "url":"https://x","revealURL":"https://r","cardListURL":null,
        "reveals":[{"id":"OP19-002","name":"Lilith","caption":null,"image":{"id":"reveal-OP19-002","url":"https://x/2.webp"}}],
        "cards":[{"id":"OP19-001","name":"Vegapunk","rarity":"L","category":"Leader","colors":["Blue"],
        "cost":null,"life":5,"power":5000,"counter":null,"attribute":"Special","traits":["Egghead"],"effect":"Draw 1.",
        "trigger":null,"imageURL":"https://x/OP19-001.png"}]},
        {"id":"ST37","code":"ST-37","name":"Deck","kind":"Starter Deck","releaseDate":"2026-12-18","preReleaseDate":null,
         "price":null,"contents":null,"description":null,"highlights":[],"images":[],"url":"https://y",
         "communityURL":"https://www.optcg.gg/spoilers","kaizokuURL":"https://www.cardkaizoku.com/spoilers/st37",
         "cards":[{"id":"ST37-001","name":"Nami","rarity":"L","category":"Leader","colors":["Blue"],"cost":null,"life":4,
         "power":5000,"counter":null,"attribute":null,"traits":[],"effect":null,"trigger":null,"imageURL":null,
         "source":"optcg.gg","sourceURL":"https://www.optcg.gg/products/cards/ST37-001"}]}]}
        """
        val sets = SpoilerStore.decode(json)!!.sets
        assertEquals(2, sets.size)
        assertEquals(5, sets[0].cards.first().life)
        assertNull(sets[0].cards.first().cost)
        assertEquals("spoiler-OP19-1", sets[0].images.first().id)
        assertNull(sets[1].preReleaseDate)
        assertEquals("https://r", sets[0].revealURL)
        assertEquals("reveal-OP19-002", sets[0].reveals?.first()?.image?.id)
        // Data from before reveal sites were tracked has no revealURL / cardListURL / reveals.
        assertNull(sets[1].revealURL)
        assertNull(sets[1].reveals)
        // Unofficial spoilers carry their source; Bandai's cards and older data have none.
        assertNull(sets[0].communityURL)
        assertNull(sets[0].cards.first().source)
        assertEquals("https://www.optcg.gg/spoilers", sets[1].communityURL)
        assertNull(sets[0].kaizokuURL)
        assertEquals("https://www.cardkaizoku.com/spoilers/st37", sets[1].kaizokuURL)
        assertEquals("optcg.gg", sets[1].cards.first().source)
        assertEquals("https://www.optcg.gg/products/cards/ST37-001", sets[1].cards.first().sourceURL)
    }

    @Test fun bundledSpoilersLoad() {
        val text = File("../../OnePieceTCG/OnePieceTCG/Spoilers/spoilers.json").readText()
        assertNotEquals("spoilers.json should be bundled with the app", "", SpoilerStore.from(null, text).dataset.generatedAt)
    }
}
