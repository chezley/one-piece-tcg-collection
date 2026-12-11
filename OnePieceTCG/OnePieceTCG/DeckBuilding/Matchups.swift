import Foundation

// Meta Leaders and head-to-head matchups from the play-rate dataset.
// Port of web/src/lib/matchups.ts; tests mirror web/src/lib/matchups.test.ts.
// Foundation-only.

struct MetaLeader: Equatable, Identifiable {
    let id: String
    /// Times played, including leader-only events.
    let entries: Int
    /// Share (0...1) of all Leader appearances in the dataset.
    let playShare: Double
    let games: Int
    /// Raw win rate (ties count as games).
    let winRate: Double
    /// Win rate adjusted for sample size: the ranking key.
    let score: Double
}

struct MatchupSplit: Equatable {
    let games: Int
    let wins: Int
    /// `nil` without games.
    var winRate: Double? { games > 0 ? Double(wins) / Double(games) : nil }
}

struct MatchupRow: Equatable, Identifiable {
    let opponent: String
    let overall: MatchupSplit
    /// `nil` when no source recorded who went first.
    let first: MatchupSplit?
    let second: MatchupSplit?

    var id: String { opponent }
}

enum Matchups {
    /// How many Leaders the matchup chart shows.
    static let metaSize = 20
    /// A Leader needs at least this share of all appearances to be ranked.
    static let minPlayShare = 0.01
    /// ...and at least this many games on record.
    static let minGames = 20
    /// Win rates are pulled towards 50% as if every Leader had also played
    /// this many extra games at exactly 50%, so a Leader that went 3-0
    /// doesn't outrank one that went 300-200.
    static let priorGames = 100
    /// Matchups with fewer games than this are shown as unreliable.
    static let lowSampleGames = 10

    static func gamesPlayed(_ stats: LeaderPlayRates) -> Int {
        (stats.wins ?? 0) + (stats.losses ?? 0) + (stats.ties ?? 0)
    }

    static func adjustedWinRate(wins: Int, games: Int, prior: Int = priorGames) -> Double {
        (Double(wins) + Double(prior) / 2) / Double(games + prior)
    }

    /// The `count` best Leaders of the meta: among Leaders with at least
    /// `minPlayShare` of appearances and `minGames` games, highest adjusted
    /// win rate first (ties: more played, then card ID).
    static func metaLeaders(_ dataset: PlayRateDataset, count: Int = metaSize) -> [MetaLeader] {
        let total = dataset.leaders.values.reduce(0) { $0 + $1.appearances }
        guard total > 0 else { return [] }
        let ranked = dataset.leaders.map { id, stats -> MetaLeader in
            let games = gamesPlayed(stats)
            let wins = stats.wins ?? 0
            return MetaLeader(
                id: id,
                entries: stats.appearances,
                playShare: Double(stats.appearances) / Double(total),
                games: games,
                winRate: games > 0 ? Double(wins) / Double(games) : 0,
                score: adjustedWinRate(wins: wins, games: games)
            )
        }
        .filter { $0.playShare >= minPlayShare && $0.games >= minGames }
        .sorted { l, r in
            if l.score != r.score { return l.score > r.score }
            if l.entries != r.entries { return l.entries > r.entries }
            return l.id < r.id
        }
        return Array(ranked.prefix(count))
    }

    /// `leaderID`'s record against each of `opponents` (itself skipped), in the given order.
    static func rows(_ dataset: PlayRateDataset, leaderID: String, opponents: [String]) -> [MatchupRow] {
        let versus = dataset.matchups?[leaderID] ?? [:]
        return opponents.filter { $0 != leaderID }.map { opponent in
            let record = versus[opponent]
            return MatchupRow(
                opponent: opponent,
                overall: MatchupSplit(games: record?.games ?? 0, wins: record?.wins ?? 0),
                first: record?.firstGames.map { MatchupSplit(games: $0, wins: record?.firstWins ?? 0) },
                second: record?.secondGames.map { MatchupSplit(games: $0, wins: record?.secondWins ?? 0) }
            )
        }
    }

    /// Whether any matchup in the dataset records who went first.
    static func hasTurnOrderData(_ dataset: PlayRateDataset) -> Bool {
        (dataset.matchups ?? [:]).values.contains { $0.values.contains { $0.firstGames != nil } }
    }
}
