package com.chezley.onepiecetcg.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as web/src/lib/matchups.test.ts and iOS MatchupsTests.swift. */
class MatchupsTest {
    private fun leader(entries: Int, wins: Int, losses: Int, ties: Int = 0) =
        LeaderPlayRates(decks = 0, tournamentDecks = 0, simDecks = 0, entries = entries, wins = wins, losses = losses, ties = ties)

    private val dataset = PlayRateDataset(
        leaders = mapOf(
            "BIG" to leader(500, 520, 480), // popular, 52%
            "HOT" to leader(60, 70, 30), // 70% over 100 games
            "LUCKY" to leader(3, 9, 0), // undefeated, but played 3 times: under 1% play share
            "FEW" to leader(30, 10, 0), // enough share, but only 10 games
            "MID" to leader(200, 200, 200), // 50%
            "MID2" to leader(100, 50, 50), // 50%, less played than MID
        ),
        matchups = mapOf(
            "HOT" to mapOf(
                "BIG" to MatchupRecord(10, 7),
                "MID" to MatchupRecord(4, 1, firstGames = 2, firstWins = 1, secondGames = 2, secondWins = 0),
            ),
        ),
    )

    @Test fun adjustedWinRatePullsSmallSamplesTowardsHalf() {
        assertEquals(0.5145631, Matchups.adjustedWinRate(3, 3), 1e-6)
        assertEquals(0.5833333, Matchups.adjustedWinRate(300, 500), 1e-6)
        assertEquals(0.5, Matchups.adjustedWinRate(0, 0), 0.0)
    }

    @Test fun metaLeadersRankByAdjustedWinRateAndDropRarelyPlayed() {
        assertEquals(listOf("HOT", "BIG", "MID", "MID2"), Matchups.metaLeaders(dataset).map { it.id })
    }

    @Test fun metaLeadersLimitToCount() {
        assertEquals(listOf("HOT", "BIG"), Matchups.metaLeaders(dataset, 2).map { it.id })
    }

    @Test fun metaLeadersReportPlayShareAndRawWinRate() {
        val big = Matchups.metaLeaders(dataset).first { it.id == "BIG" }
        assertEquals(500, big.entries)
        assertEquals(1000, big.games)
        assertEquals(500.0 / 893.0, big.playShare, 1e-6)
        assertEquals(0.52, big.winRate, 1e-6)
        assertEquals(570.0 / 1100.0, big.score, 1e-6)
    }

    @Test fun metaLeadersEmptyWithoutData() {
        assertEquals(emptyList<MetaLeader>(), Matchups.metaLeaders(PlayRateDataset.EMPTY))
    }

    private val rows get() = Matchups.rows(dataset, "HOT", listOf("HOT", "BIG", "MID", "MID2"))

    @Test fun rowsSkipTheLeaderItselfAndKeepOrder() {
        assertEquals(listOf("BIG", "MID", "MID2"), rows.map { it.opponent })
    }

    @Test fun rowsGiveOverallAndTurnOrderRecords() {
        assertEquals(MatchupRow("BIG", MatchupSplit(10, 7), null, null), rows[0])
        assertEquals(0.7, rows[0].overall.winRate!!, 0.0)
        assertEquals(MatchupSplit(2, 1), rows[1].first)
        assertEquals(0.5, rows[1].first?.winRate!!, 0.0)
        assertEquals(MatchupSplit(2, 0), rows[1].second)
        assertEquals(0.0, rows[1].second?.winRate!!, 0.0)
    }

    @Test fun unplayedMatchupHasNoWinRate() {
        assertEquals(MatchupSplit(0, 0), rows[2].overall)
        assertNull(rows[2].overall.winRate)
    }

    @Test fun hasTurnOrderDataOnlyWhenSomeMatchupRecordsWhoWentFirst() {
        assertTrue(Matchups.hasTurnOrderData(dataset))
        assertFalse(Matchups.hasTurnOrderData(dataset.copy(matchups = mapOf("HOT" to mapOf("BIG" to MatchupRecord(1, 1))))))
        assertFalse(Matchups.hasTurnOrderData(PlayRateDataset.EMPTY))
    }

    @Test fun decodesMatchupsAndSetFromGeneratedFormat() {
        val json = """
        {"generatedAt":"2026-11-30T00:00:00Z","set":"OP18","windowDays":15,"from":"2026-11-16","to":"2026-11-30",
         "sources":{},"leaders":{},"matchups":{"A":{"B":{"games":3,"wins":2}}}}
        """
        val dataset = PlayRateStore.decode(json)!!
        assertEquals("OP18", dataset.set)
        assertEquals(MatchupRecord(3, 2), dataset.matchups?.get("A")?.get("B"))
    }

    @Test fun downloadedDataIsUsedOnlyWhenNewerThanBundled() {
        val bundled = PlayRateDataset(generatedAt = "2026-11-30T05:00:00Z")
        val newer = PlayRateDataset(generatedAt = "2026-12-01T05:00:00Z")
        val older = PlayRateDataset(generatedAt = "2026-11-29T05:00:00Z")
        assertEquals(newer, PlayRateStore.preferred(newer, bundled))
        assertEquals(bundled, PlayRateStore.preferred(older, bundled))
        assertEquals(bundled, PlayRateStore.preferred(null, bundled))
    }
}
