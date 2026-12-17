import Foundation

// Friends and head-to-head scores (ticket #191): friend codes and invite links, how friends are
// named, and the head-to-head score with a friend, from your games against them and theirs
// against you (a game both of you logged counts once).
// Port of web/src/lib/friends.ts ↔ android/.../domain/Friends.kt. Change them together;
// FriendsTests.swift mirrors friends.test.ts and FriendsTest.kt.
// Server: web/worker/friends.ts (/api/friends/*); network side: Account/FriendsService.swift.
// Foundation only.

/// A friend. `name` nil: they haven't chosen a name for Friends yet.
struct Friend: Codable, Equatable, Identifiable, Hashable {
    let id: String
    let name: String?
    /// When you became friends (ISO).
    let since: String
}

/// GET /api/friends
struct FriendsOverview: Codable, Equatable {
    /// Your code, for friends to add you with.
    let code: String
    /// Your name as friends see it.
    let name: String?
    let friends: [Friend]
}

/// One of a friend's games against you, as they logged it: their Leader, their result.
struct FriendGame: Codable, Equatable {
    let id: String
    let date: String
    let leaderId: String
    let opponentId: String
    let won: Bool
    let wentFirst: Bool
    let loggedAt: String
}

/// Who logged a head-to-head game.
enum H2HSource: String, Equatable {
    case both, mine, theirs
}

/// A game between you and a friend, from your side: your Leader, your result.
struct H2HGame: Equatable {
    let date: String
    let leaderId: String
    let opponentId: String
    let won: Bool
    let wentFirst: Bool
    /// When it was logged (yours when you both did): orders games of the same day.
    let loggedAt: String
    let source: H2HSource
    /// You both logged it and both said you won (or both lost): it counts for neither.
    let disputed: Bool
}

struct H2HMatchup: Equatable, Identifiable {
    /// Your Leader.
    let leaderId: String
    /// Your friend's Leader.
    let opponentId: String
    let record: MatchupSplit

    var id: String { "\(leaderId)|\(opponentId)" }
}

struct HeadToHead: Equatable {
    /// Your wins and games against the friend (disputed games left out).
    let overall: MatchupSplit
    /// Games you both logged with the same result for both of you.
    let disputed: Int
    /// Per Leader matchup, most games first (then your Leader and theirs).
    let matchups: [H2HMatchup]
}

enum Friends {
    /// Friend codes: 8 characters without look-alikes (no 0/O, 1/I/L). Same as web/worker/friends.ts.
    static let codeAlphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    static let codeLength = 8
    /// Longest name shown to friends (the server cuts longer ones).
    static let maxFriendName = 30

    static let errors: [String: String] = [
        "not_found": "No player has that friend code. Check it and try again.",
        "self": "That’s your own friend code.",
        "already_friends": "You’re already friends.",
        "too_many_friends": "You (or they) have reached the limit of 200 friends.",
        "rate_limited": "Too many attempts. Please wait a few minutes and try again.",
        "unauthorized": "You’ve been signed out. Please sign in again.",
        "unavailable": "Friends aren’t available right now. Please try again later.",
        "not_a_friend_code": "That QR code isn’t a friend code. Scan the code in your friend’s Add friend screen.",
    ]
    static let errorFallback = "That didn’t work. Please try again."

    static func errorMessage(_ code: String) -> String { errors[code] ?? errorFallback }

    private static func isCode(_ code: String) -> Bool {
        code.count == codeLength && code.allSatisfy { codeAlphabet.contains($0) }
    }

    /// The friend code in what the user typed, pasted or scanned (a friend QR code holds the invite
    /// link): the code itself in any case, with spaces or dashes ("k7qm-2xpa"), or an invite link
    /// (…/friend/K7QM2XPA, or the older …?friend=K7QM2XPA). Nil when there's none.
    static func parseCode(_ input: String) -> String? {
        let text = input.trimmingCharacters(in: .whitespacesAndNewlines)
        var raw = text
        if let range = text.range(of: #"([?&]friend=|/friend/)[A-Za-z0-9-]+"#, options: .regularExpression) {
            let match = text[range]
            let prefix = match.hasPrefix("/") ? "/friend/".count : "?friend=".count
            raw = String(match.dropFirst(prefix))
        }
        let code = raw.uppercased().filter { !$0.isWhitespace && $0 != "-" }
        return isCode(code) ? code : nil
    }

    /// "K7QM-2XPA": easier to read out.
    static func formatCode(_ code: String) -> String {
        code.count == codeLength ? "\(code.prefix(4))-\(code.suffix(4))" : code
    }

    /// The invite link, also what a friend QR code holds (ticket #214). It opens the add-friend
    /// screen in the app when installed (App/AppLinks.swift), else My games on the website.
    static func inviteLink(_ code: String, origin: String = Account.apiOrigin.absoluteString) -> String {
        "\(origin)/friend/\(code)"
    }

    /// How a friend is named in the apps.
    static func name(_ friend: Friend?) -> String { name(friend?.name) }

    static func name(_ name: String?) -> String {
        let trimmed = (name ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "Unnamed friend" : trimmed
    }

    /// Your logged games against this friend.
    static func gamesAgainst(_ games: [LoggedGame], friendId: String) -> [LoggedGame] {
        games.filter { $0.friendId == friendId }
    }

    /// Puts your games against a friend and theirs against you together. Two logs are the same game
    /// when they're on the same day with the same two Leaders the other way round; several such games
    /// on one day pair up in the order they were logged. A game in both logs counts once (your copy);
    /// a game only they logged is turned round to your side. Newest first.
    static func matchGames(mine: [LoggedGame], theirs: [FriendGame]) -> [H2HGame] {
        func key(_ date: String, _ leaderId: String, _ opponentId: String) -> String { "\(date)|\(leaderId)|\(opponentId)" }
        var order: [String] = []
        var waiting: [String: [FriendGame]] = [:]
        let sortedTheirs = theirs.sorted { $0.loggedAt != $1.loggedAt ? $0.loggedAt < $1.loggedAt : $0.id < $1.id }
        for t in sortedTheirs {
            let k = key(t.date, t.opponentId, t.leaderId)
            if waiting[k] == nil { order.append(k) }
            waiting[k, default: []].append(t)
        }
        var out: [H2HGame] = []
        let sortedMine = mine.sorted { $0.loggedAt != $1.loggedAt ? $0.loggedAt < $1.loggedAt : $0.id < $1.id }
        for m in sortedMine {
            let k = key(m.date, m.leaderId, m.opponentId)
            var match: FriendGame?
            if var list = waiting[k], !list.isEmpty {
                match = list.removeFirst()
                waiting[k] = list
            }
            out.append(H2HGame(date: m.date, leaderId: m.leaderId, opponentId: m.opponentId, won: m.won, wentFirst: m.wentFirst,
                               loggedAt: m.loggedAt, source: match == nil ? .mine : .both,
                               disputed: match.map { $0.won == m.won } ?? false))
        }
        for k in order {
            for t in waiting[k] ?? [] {
                out.append(H2HGame(date: t.date, leaderId: t.opponentId, opponentId: t.leaderId, won: !t.won, wentFirst: !t.wentFirst,
                                   loggedAt: t.loggedAt, source: .theirs, disputed: false))
            }
        }
        return out.sorted { a, b in
            if a.date != b.date { return a.date > b.date }
            if a.loggedAt != b.loggedAt { return a.loggedAt > b.loggedAt }
            if a.leaderId != b.leaderId { return a.leaderId < b.leaderId }
            return a.opponentId < b.opponentId
        }
    }

    static func headToHead(_ games: [H2HGame]) -> HeadToHead {
        let counted = games.filter { !$0.disputed }
        var order: [String] = []
        var groups: [String: [H2HGame]] = [:]
        for g in counted {
            let k = "\(g.leaderId)|\(g.opponentId)"
            if groups[k] == nil { order.append(k) }
            groups[k, default: []].append(g)
        }
        let matchups = order.map { k -> H2HMatchup in
            let gs = groups[k]!
            return H2HMatchup(leaderId: gs[0].leaderId, opponentId: gs[0].opponentId,
                              record: MatchupSplit(games: gs.count, wins: gs.filter(\.won).count))
        }.sorted { a, b in
            if a.record.games != b.record.games { return a.record.games > b.record.games }
            if a.leaderId != b.leaderId { return a.leaderId < b.leaderId }
            return a.opponentId < b.opponentId
        }
        return HeadToHead(overall: MatchupSplit(games: counted.count, wins: counted.filter(\.won).count),
                          disputed: games.count - counted.count, matchups: matchups)
    }

    /// "3–1": your wins, then theirs.
    static func scoreLine(_ record: MatchupSplit) -> String { "\(record.wins)–\(record.games - record.wins)" }
}
