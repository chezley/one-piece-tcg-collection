import Foundation
import Observation

// Personal matchup tracker (ticket #129): games the user logs by hand, their record per opposing
// Leader, and how it compares with the meta's matchup win rates (Matchups.swift).
// Port of web/src/lib/gameLog.ts ↔ android/.../domain/GameLog.kt. Change them together;
// GameLogTests.swift mirrors web/src/lib/gameLog.test.ts and GameLogTest.kt.
//
// Games are saved in UserDefaults (`GameLogStore`, like the website's `optcg.games.v1`) and
// travel in the backup file (`games`, optional: older app versions ignore it). There's no
// importer: OPTCGSim publishes no player data and Limitless has no per-player API (see #129).
// Foundation and Observation only.

/// Where a game was played.
enum Venue: String, CaseIterable, Codable, Identifiable {
    case optcgsim, locals, regional, other

    var id: String { rawValue }

    var name: String {
        switch self {
        case .optcgsim: "OPTCGSim"
        case .locals: "Locals"
        case .regional: "Regional"
        case .other: "Other"
        }
    }
}

/// One logged game, in the backup file's shape (`Backup.games`).
struct LoggedGame: Codable, Equatable, Identifiable {
    var id: String
    /// Day the game was played, YYYY-MM-DD.
    var date: String
    /// The user's Leader (kept even when the deck is deleted).
    var leaderId: String
    /// The saved deck the user played, when there was one.
    var deckId: String?
    /// The opponent's Leader.
    var opponentId: String
    /// The opponent, when it was a friend (their account ID; ticket #191, Friends.swift).
    var friendId: String? = nil
    var won: Bool
    var wentFirst: Bool
    /// Any text: an unknown venue reads as `.other` (see `GameLog.venue(of:)`).
    var venue: String
    var note: String?
    /// When it was logged (ISO): orders games of the same day.
    var loggedAt: String
}

enum DateRange: String, CaseIterable, Identifiable {
    case all, last30 = "30d", last90 = "90d", thisSet = "set"

    var id: String { rawValue }

    var name: String {
        switch self {
        case .all: "All time"
        case .last30: "Last 30 days"
        case .last90: "Last 90 days"
        case .thisSet: "This set"
        }
    }
}

enum Verdict: String {
    case better, worse, even

    var label: String { rawValue.capitalized }
}

struct GameRecord: Equatable {
    let overall: MatchupSplit
    let first: MatchupSplit
    let second: MatchupSplit
}

struct MyMatchupRow: Equatable, Identifiable {
    let leaderId: String
    let opponentId: String
    let record: GameRecord
    /// The meta's record of `leaderId` against `opponentId` (nil: no meta games).
    let meta: MatchupSplit?
    let verdict: Verdict?

    var id: String { "\(leaderId)|\(opponentId)" }
}

enum GameLog {
    /// Longest note kept; longer ones are cut.
    static let maxNoteLength = 500
    /// The user needs this many games against a Leader before it's compared with the meta…
    static let minMyGames = 3
    /// …the meta needs at least this many…
    static let minMetaGames = Matchups.lowSampleGames
    /// …and the win rates must differ by at least this much to count as better or worse.
    static let verdictMargin = 0.1

    static func isDay(_ text: String) -> Bool {
        text.range(of: #"^\d{4}-\d{2}-\d{2}$"#, options: .regularExpression) != nil
    }

    static func venue(of game: LoggedGame) -> Venue { Venue(rawValue: game.venue) ?? .other }

    /// Only known values: an unknown venue is "other", an empty note, deck or friend is left out, a long note is cut.
    static func normalize(_ game: LoggedGame) -> LoggedGame {
        var out = game
        out.venue = venue(of: game).rawValue
        if out.deckId?.isEmpty == true { out.deckId = nil }
        if out.friendId?.isEmpty == true { out.friendId = nil }
        let note = String((game.note ?? "").trimmingCharacters(in: .whitespacesAndNewlines).prefix(maxNoteLength))
        out.note = note.isEmpty ? nil : note
        return out
    }

    /// Newest first: by date, then by when it was logged, then by ID.
    static func sorted(_ games: [LoggedGame]) -> [LoggedGame] {
        games.sorted { a, b in
            if a.date != b.date { return a.date > b.date }
            if a.loggedAt != b.loggedAt { return a.loggedAt > b.loggedAt }
            return a.id < b.id
        }
    }

    /// Validates decoded games: nil if any has the wrong shape (empty IDs or Leaders, a date
    /// that isn't YYYY-MM-DD). Same IDs: the first one is kept. Normalized, newest first.
    static func validated(_ games: [LoggedGame]) -> [LoggedGame]? {
        guard games.allSatisfy({ !$0.id.isEmpty && isDay($0.date) && !$0.leaderId.isEmpty && !$0.opponentId.isEmpty }) else {
            return nil
        }
        var seen = Set<String>()
        return sorted(games.filter { seen.insert($0.id).inserted }.map(normalize))
    }

    /// Decodes saved or imported games (JSON). Nil when the text isn't a valid list.
    static func parse(_ data: Data) -> [LoggedGame]? {
        guard let games = try? JSONDecoder().decode([LoggedGame].self, from: data) else { return nil }
        return validated(games)
    }

    /// Games of one saved deck (nil: all) between `from` and `to` (YYYY-MM-DD, both included; nil: no limit).
    static func filter(_ games: [LoggedGame], deckId: String? = nil, from: String? = nil, to: String? = nil) -> [LoggedGame] {
        games.filter { g in
            (deckId.map { g.deckId == $0 } ?? true) && (from.map { g.date >= $0 } ?? true) && (to.map { g.date <= $0 } ?? true)
        }
    }

    private static let utc: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        return calendar
    }()

    private static func dayFormatter(_ timeZone: TimeZone) -> DateFormatter {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = timeZone
        f.dateFormat = "yyyy-MM-dd"
        return f
    }

    /// A date as YYYY-MM-DD on the user's clock (default) or in another time zone.
    static func day(of date: Date, in timeZone: TimeZone = .current) -> String {
        dayFormatter(timeZone).string(from: date)
    }

    /// Adds `days` to a YYYY-MM-DD day.
    static func addDays(_ day: String, _ days: Int) -> String {
        let formatter = dayFormatter(TimeZone(identifier: "UTC")!)
        guard let date = formatter.date(from: day), let moved = utc.date(byAdding: .day, value: days, to: date) else { return day }
        return formatter.string(from: moved)
    }

    /// First day of a range ending `today` (nil: no limit). `.thisSet` starts on the meta data's first day (`setStart`), else no limit.
    static func rangeStart(_ range: DateRange, today: String, setStart: String? = nil) -> String? {
        switch range {
        case .all: return nil
        case .last30: return addDays(today, -29)
        case .last90: return addDays(today, -89)
        case .thisSet: return setStart.flatMap { isDay($0) ? $0 : nil }
        }
    }

    /// Wins and games, overall and by who went first.
    static func record(_ games: [LoggedGame]) -> GameRecord {
        let firsts = games.filter(\.wentFirst)
        let seconds = games.filter { !$0.wentFirst }
        func split(_ gs: [LoggedGame]) -> MatchupSplit { MatchupSplit(games: gs.count, wins: gs.filter(\.won).count) }
        return GameRecord(overall: split(games), first: split(firsts), second: split(seconds))
    }

    /// How the user's record compares with the meta's: nil when either sample is too small
    /// (under `minMyGames` or `minMetaGames` games), else better / worse by at least `verdictMargin`, or even.
    static func verdict(mine: MatchupSplit, meta: MatchupSplit?) -> Verdict? {
        guard let meta, let metaRate = meta.winRate, let myRate = mine.winRate,
              mine.games >= minMyGames, meta.games >= minMetaGames else { return nil }
        let diff = myRate - metaRate
        // A little slack so 0.1 exactly (e.g. 0.6 vs 0.5) counts despite rounding.
        if diff >= verdictMargin - 1e-9 { return .better }
        if diff <= -verdictMargin + 1e-9 { return .worse }
        return .even
    }

    /// The user's record per (own Leader, opposing Leader), most games first (then Leader and
    /// opponent IDs), each next to the meta's record for the same matchup.
    static func myMatchups(_ games: [LoggedGame], dataset: PlayRateDataset) -> [MyMatchupRow] {
        var order: [String] = []
        var groups: [String: [LoggedGame]] = [:]
        for g in games {
            let key = "\(g.leaderId)|\(g.opponentId)"
            if groups[key] == nil { order.append(key) }
            groups[key, default: []].append(g)
        }
        let rows = order.map { key -> MyMatchupRow in
            let list = groups[key]!
            let leaderId = list[0].leaderId, opponentId = list[0].opponentId
            let meta = dataset.matchups?[leaderId]?[opponentId].flatMap { $0.games > 0 ? MatchupSplit(games: $0.games, wins: $0.wins) : nil }
            let record = record(list)
            return MyMatchupRow(leaderId: leaderId, opponentId: opponentId, record: record, meta: meta,
                                verdict: verdict(mine: record.overall, meta: meta))
        }
        return rows.sorted { a, b in
            if a.record.overall.games != b.record.overall.games { return a.record.overall.games > b.record.overall.games }
            if a.leaderId != b.leaderId { return a.leaderId < b.leaderId }
            return a.opponentId < b.opponentId
        }
    }

    /// Whether a game can be logged with a deck: complete ones only (a Leader and a full 50-card main deck).
    static func isLoggable(leaderID: String?, mainDeckCount: Int) -> Bool {
        !(leaderID ?? "").isEmpty && mainDeckCount == DeckRules.mainDeckSize
    }

    /// How a deck is offered in Log a game: its name and whether it's Competitive or Casual.
    static func deckChoiceLabel(name: String, format: DeckFormat) -> String {
        "\(name) (\(format.name))"
    }

    /// The game logged last (by when it was logged): the form starts from its deck and venue.
    static func lastLogged(_ games: [LoggedGame]) -> LoggedGame? {
        var last: LoggedGame?
        for g in games where last == nil || g.loggedAt > last!.loggedAt { last = g }
        return last
    }
}

/// The logged games, kept in UserDefaults (JSON) rather than the SwiftData store, so adding them
/// needs no store migration, like `BinderArtStore`. Text that can't be read is copied to
/// `gameLog.unreadable` before anything overwrites it, so nothing is lost.
@Observable
final class GameLogStore {
    static let key = "gameLog"
    static let unreadableKey = "gameLog.unreadable"
    static let shared = GameLogStore()

    private let defaults: UserDefaults
    private(set) var games: [LoggedGame]

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        if let data = defaults.data(forKey: Self.key) {
            if let games = GameLog.parse(data) {
                self.games = games
            } else {
                if defaults.data(forKey: Self.unreadableKey) == nil { defaults.set(data, forKey: Self.unreadableKey) }
                self.games = []
            }
        } else {
            self.games = []
        }
    }

    /// Logs a game: the ID and logged time are filled in.
    func log(date: String, leaderId: String, deckId: String?, opponentId: String, friendId: String? = nil, won: Bool, wentFirst: Bool,
             venue: Venue, note: String?, now: Date = Date()) {
        let game = GameLog.normalize(LoggedGame(id: UUID().uuidString.lowercased(), date: date, leaderId: leaderId, deckId: deckId,
                                                opponentId: opponentId, friendId: friendId, won: won, wentFirst: wentFirst, venue: venue.rawValue,
                                                note: note, loggedAt: BackupService.string(from: now)))
        replace([game] + games)
    }

    func delete(id: String) { replace(games.filter { $0.id != id }) }

    /// Replaces every game (restoring a backup, deleting all data).
    func replace(_ games: [LoggedGame]) {
        let valid = GameLog.validated(games) ?? []
        self.games = valid
        if valid.isEmpty {
            defaults.removeObject(forKey: Self.key)
        } else if let data = try? JSONEncoder().encode(valid) {
            defaults.set(data, forKey: Self.key)
        }
    }
}
