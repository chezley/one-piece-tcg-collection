import SwiftUI
import UIKit

/// My games (ticket #129): log games by hand and compare your matchups with the meta.
/// Friends (ticket #191): log a game against a friend and see your head-to-head score.
/// Same screen as web/src/pages/MyGamesPage.tsx and Android's MyGamesScreen.kt.
struct MyGamesView: View {
    let repository: DeckRepository
    var playRates: PlayRateStore = .shared
    var store: GameLogStore = .shared
    @ObservedObject var friendsStore: FriendsStore = .shared
    @State private var isAddingFriend = false
    @State private var openFriend: Friend?

    @State private var decks: [Deck] = []
    @State private var isLogging = false
    @State private var deckFilter = ""
    @State private var range: DateRange = .all

    private var dataset: PlayRateDataset { playRates.dataset }
    private var filtered: [LoggedGame] {
        GameLog.filter(store.games, deckId: deckFilter.isEmpty ? nil : deckFilter,
                       from: GameLog.rangeStart(range, today: GameLog.day(of: Date()), setStart: dataset.from))
    }

    private func name(_ id: String) -> String { (try? repository.card(withID: id))?.name ?? id }

    var body: some View {
        let games = filtered
        let record = GameLog.record(games)
        let rows = GameLog.myMatchups(games, dataset: dataset)
        let severalLeaders = Set(games.map(\.leaderId)).count > 1
        let deckNames = Dictionary(decks.map { ($0.id.uuidString.lowercased(), $0.name) }, uniquingKeysWith: { a, _ in a })
        let friendNames = Dictionary(friendsStore.friends.map { ($0.id, Friends.name($0)) }, uniquingKeysWith: { a, _ in a })
        List {
            friendsSection
            if store.games.isEmpty {
                ContentUnavailableView(
                    "No games logged yet",
                    systemImage: "list.bullet.clipboard",
                    description: Text("Log your games from locals, Regionals or OPTCGSim to see your win rate per matchup next to the meta's.")
                )
            } else {
                Section {
                    Picker("Deck", selection: $deckFilter) {
                        Text("All decks").tag("")
                        ForEach(decks.filter { d in store.games.contains { $0.deckId == d.id.uuidString.lowercased() } }) { d in
                            Text(d.name).tag(d.id.uuidString.lowercased())
                        }
                    }
                    Picker("Dates", selection: $range) {
                        ForEach(DateRange.allCases.filter { $0 != .thisSet || !dataset.from.isEmpty }) { r in
                            Text(r == .thisSet && dataset.set != nil ? "This set (\(dataset.set!))" : r.name).tag(r)
                        }
                    }
                }
                Section {
                    LabeledContent("Games", value: "\(record.overall.games) (\(record.overall.wins)–\(record.overall.games - record.overall.wins))")
                    LabeledContent("Win rate", value: record.overall.winRate.map(percent) ?? "–")
                    LabeledContent("Going first", value: record.first.winRate.map { "\(percent($0)) of \(record.first.games)" } ?? "–")
                    LabeledContent("Going second", value: record.second.winRate.map { "\(percent($0)) of \(record.second.games)" } ?? "–")
                }
                if !rows.isEmpty {
                    Section {
                        Grid(alignment: .leading, horizontalSpacing: 8, verticalSpacing: 6) {
                            GridRow {
                                Text("vs")
                                Text("You").gridColumnAlignment(.center)
                                Text("Meta").gridColumnAlignment(.center)
                                Text("You vs meta").gridColumnAlignment(.center)
                            }
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.secondary)
                            Divider()
                            ForEach(rows) { row in
                                let opponent = try? repository.card(withID: row.opponentId)
                                GridRow {
                                    HStack(spacing: 6) {
                                        CardThumbnail(urlString: opponent?.imageURL, width: 22)
                                        VStack(alignment: .leading, spacing: 0) {
                                            if severalLeaders {
                                                Text("\(name(row.leaderId)) vs").font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                                            }
                                            Text(opponent?.name ?? row.opponentId).font(.caption).lineLimit(1)
                                        }
                                    }
                                    RateCell(split: row.record.overall, lowBelow: GameLog.minMyGames)
                                    RateCell(split: row.meta, lowBelow: GameLog.minMetaGames)
                                    Text(row.verdict?.label ?? "–")
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(row.verdict == .better ? Color.green : row.verdict == .worse ? Color.red : Color.secondary)
                                }
                            }
                        }
                    } header: {
                        Text("My matchups")
                    } footer: {
                        Text("Meta: the same Leaders' games in this set's tournaments and OPTCGSim events (Matchups). Better or worse: at least \(Int(GameLog.verdictMargin * 100)) points apart, once you have \(GameLog.minMyGames) games and the meta \(GameLog.minMetaGames).")
                    }
                }
                Section("Games") {
                    if games.isEmpty {
                        Text("No games for these filters.").foregroundStyle(.secondary)
                    }
                    ForEach(games) { game in
                        HStack(alignment: .top, spacing: 10) {
                            Text(game.won ? "W" : "L")
                                .font(.caption.bold()).foregroundStyle(.white)
                                .frame(width: 26, height: 26)
                                .background(game.won ? Color.green : Color.red, in: Circle())
                            VStack(alignment: .leading, spacing: 2) {
                                Text("\(name(game.leaderId)) vs \(name(game.opponentId))").font(.subheadline.weight(.semibold))
                                Text([game.date, game.wentFirst ? "First" : "Second", GameLog.venue(of: game).name,
                                      game.deckId.flatMap { deckNames[$0] },
                                      game.friendId.map { "vs \(friendNames[$0] ?? "a former friend")" }].compactMap { $0 }.joined(separator: " · "))
                                    .font(.caption).foregroundStyle(.secondary)
                                if let note = game.note { Text(note).font(.caption) }
                            }
                        }
                    }
                    .onDelete { offsets in
                        for index in offsets { store.delete(id: games[index].id) }
                    }
                }
            }
            Section {
                Text("Games are saved on this device and in your backup file (and synced while you're signed in). OPTCGSim has no way to export your games, so log them here by hand.")
                    .font(.footnote).foregroundStyle(.secondary)
            }
            .listRowBackground(Color.clear)
        }
        .navigationTitle("My games")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button { isLogging = true } label: { Label("Log a game", systemImage: "plus") }
            }
        }
        .sheet(isPresented: $isLogging) {
            NavigationStack {
                // Only complete decks (a Leader and 50 cards) can be picked.
                LogGameView(repository: repository,
                            decks: decks.filter { GameLog.isLoggable(leaderID: $0.leaderID, mainDeckCount: $0.mainDeckCount) },
                            hiddenDecks: decks.contains { !GameLog.isLoggable(leaderID: $0.leaderID, mainDeckCount: $0.mainDeckCount) },
                            friends: friendsStore.friends, playRates: playRates, store: store)
            }
        }
        .sheet(isPresented: $isAddingFriend) {
            NavigationStack { AddFriendView(friendsStore: friendsStore) }
        }
        .sheet(item: $openFriend) { friend in
            NavigationStack { FriendView(friend: friend, repository: repository, store: store, friendsStore: friendsStore) }
        }
        .onAppear { decks = (try? repository.fetchDecks()) ?? [] }
        .task { await friendsStore.reload() }
    }

    /// Friends: who they are, and a way to add more. Needs an account.
    @ViewBuilder private var friendsSection: some View {
        switch friendsStore.status {
        case .loading:
            EmptyView()
        case .signedOut:
            Section("Friends") {
                Text("Sign in (Settings → Account) to add friends, log games against them and keep head-to-head scores.")
                    .font(.footnote).foregroundStyle(.secondary)
            }
        case .ready, .failed:
            Section {
                if friendsStore.friends.isEmpty {
                    if case .failed(let code) = friendsStore.status {
                        Text("Couldn't reach your friends list. \(Friends.errorMessage(code))").font(.footnote).foregroundStyle(.secondary)
                    } else {
                        Text("Add a friend with their friend code, or send them your invite link.").font(.footnote).foregroundStyle(.secondary)
                    }
                }
                ForEach(friendsStore.friends) { friend in
                    let n = Friends.gamesAgainst(store.games, friendId: friend.id).count
                    Button { openFriend = friend } label: {
                        LabeledContent(Friends.name(friend), value: n == 1 ? "1 game logged by you" : "\(n) games logged by you")
                    }
                    .foregroundStyle(.primary)
                }
                if friendsStore.overview != nil {
                    Button { isAddingFriend = true } label: { Label("Add friend", systemImage: "person.badge.plus") }
                }
            } header: {
                Text("Friends")
            }
        }
    }
}

/// Add a friend by code, invite link or QR code; your own code, invite link, QR code and name.
/// Also opened by a friend link or QR code scanned with the phone's camera (AppLinks, RootTabView).
struct AddFriendView: View {
    @ObservedObject var friendsStore: FriendsStore
    @Environment(\.dismiss) private var dismiss
    @State private var input: String
    @State private var scanning = false
    @State private var showingQR = false

    init(friendsStore: FriendsStore = .shared, initialCode: String? = nil) {
        self.friendsStore = friendsStore
        _input = State(initialValue: initialCode.map(Friends.formatCode) ?? "")
    }
    @State private var name = ""
    @State private var message: String?
    @State private var busy = false
    @State private var confirmingNewCode = false

    var body: some View {
        Form {
            Section {
                TextField("Friend code or invite link", text: $input)
                    .textInputAutocapitalization(.characters)
                    .autocorrectionDisabled()
                Button("Add friend") {
                    guard let code = Friends.parseCode(input) else { return }
                    add(code)
                }
                .disabled(Friends.parseCode(input) == nil || busy)
                Button {
                    message = nil
                    scanning.toggle()
                } label: {
                    Label(scanning ? "Stop scanning" : "Scan QR code", systemImage: "qrcode.viewfinder")
                }
                .disabled(busy)
                if scanning {
                    FriendQRScannerView(onCode: { code in
                        scanning = false
                        input = Friends.formatCode(code)
                        add(code)
                    }, onOther: { message = Friends.errorMessage("not_a_friend_code") })
                }
            } header: {
                Text("Add a friend")
            } footer: {
                if friendsStore.status == .signedOut {
                    Text("Sign in (Settings → Account) to add friends.")
                }
            }
            if let overview = friendsStore.overview {
                Section("Your friend code") {
                    Text(Friends.formatCode(overview.code)).font(.title3.monospaced().weight(.semibold)).textSelection(.enabled)
                    ShareLink(item: Friends.inviteLink(overview.code)) { Label("Share invite link", systemImage: "square.and.arrow.up") }
                    Button { showingQR.toggle() } label: {
                        Label(showingQR ? "Hide QR code" : "Show QR code", systemImage: "qrcode")
                    }
                    if showingQR { FriendQRCodeView(code: overview.code) }
                    Button("Copy code") {
                        UIPasteboard.general.string = overview.code
                        message = "Code copied."
                    }
                    Button("New code", role: .destructive) { confirmingNewCode = true }.disabled(busy)
                }
                Section {
                    TextField("e.g. Nami", text: $name)
                        .onChange(of: name) { _, new in if new.count > Friends.maxFriendName { name = String(new.prefix(Friends.maxFriendName)) } }
                    Button("Save name") { act { await friendsStore.setName(name) } }
                        .disabled(busy || name.trimmingCharacters(in: .whitespaces) == (overview.name ?? ""))
                } header: {
                    Text("Your name for friends")
                } footer: {
                    Text("Friends see this name and the games you log against them (day, Leaders, result and who went first), never your notes, decks or other games. See the privacy policy in Settings.")
                }
            }
            if let message {
                Section { Text(message).font(.footnote) }
            }
        }
        .navigationTitle("Friends")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        .onAppear { name = friendsStore.overview?.name ?? "" }
        .task { if friendsStore.overview == nil { await friendsStore.reload() } }
        .confirmationDialog("Make a new code? Your old code and invite links stop working. Your friends stay.",
                            isPresented: $confirmingNewCode, titleVisibility: .visible) {
            Button("New code", role: .destructive) { act { await friendsStore.newCode() } }
        }
    }

    private func add(_ code: String) {
        act {
            let result = await friendsStore.add(code: code)
            if result.hasSuffix("is now your friend.") { input = "" }
            return result
        }
    }

    private func act(_ action: @escaping () async -> String) {
        busy = true
        Task {
            message = await action()
            busy = false
        }
    }
}

/// Head-to-head score with one friend, from both players' logs.
private struct FriendView: View {
    let friend: Friend
    let repository: DeckRepository
    let store: GameLogStore
    @ObservedObject var friendsStore: FriendsStore
    @Environment(\.dismiss) private var dismiss
    @State private var theirs: [FriendGame]?
    @State private var problem: String?
    @State private var confirmingRemove = false

    private func name(_ id: String) -> String { (try? repository.card(withID: id))?.name ?? id }

    var body: some View {
        let matched = Friends.matchGames(mine: Friends.gamesAgainst(store.games, friendId: friend.id), theirs: theirs ?? [])
        let h2h = Friends.headToHead(matched)
        List {
            if theirs == nil {
                ProgressView()
            } else {
                if let problem { Text(problem).font(.footnote) }
                Section {
                    LabeledContent("Score (you–them)", value: Friends.scoreLine(h2h.overall))
                    LabeledContent("Win rate", value: h2h.overall.winRate.map(percent) ?? "–")
                } footer: {
                    if h2h.disputed > 0 {
                        Text("\(h2h.disputed) \(h2h.disputed == 1 ? "game doesn’t" : "games don’t") count: you both logged the same result.")
                    }
                }
                Section("Matchups") {
                    if h2h.matchups.isEmpty {
                        Text("No games against \(Friends.name(friend)) yet. Pick them as the opponent when you log a game.")
                            .foregroundStyle(.secondary)
                    }
                    ForEach(h2h.matchups) { m in
                        LabeledContent("\(name(m.leaderId)) vs \(name(m.opponentId))", value: Friends.scoreLine(m.record))
                    }
                }
                if !matched.isEmpty {
                    Section("Games") {
                        ForEach(Array(matched.prefix(50).enumerated()), id: \.offset) { _, g in
                            HStack(alignment: .top, spacing: 10) {
                                Text(g.disputed ? "?" : g.won ? "W" : "L")
                                    .font(.caption.bold()).foregroundStyle(.white)
                                    .frame(width: 26, height: 26)
                                    .background(g.disputed ? Color.gray : g.won ? Color.green : Color.red, in: Circle())
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("\(name(g.leaderId)) vs \(name(g.opponentId))").font(.subheadline.weight(.semibold))
                                    Text([g.date, g.wentFirst ? "First" : "Second",
                                          g.source == .both ? "Logged by both" : g.source == .mine ? "Logged by you" : "Logged by \(Friends.name(friend))"]
                                        .joined(separator: " · "))
                                        .font(.caption).foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                }
                Section {
                    Text("A game you both logged (same day, same Leaders) counts once. Their games count once their app has synced.")
                        .font(.footnote).foregroundStyle(.secondary)
                    Button("Remove friend", role: .destructive) { confirmingRemove = true }
                }
            }
        }
        .navigationTitle(Friends.name(friend))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        .task {
            do {
                theirs = try await friendsStore.games(of: friend)
            } catch {
                theirs = []
                problem = "Couldn't load \(Friends.name(friend))'s games, so only yours count for now. \(FriendsStore.message(error))"
            }
        }
        .confirmationDialog("Remove \(Friends.name(friend)) from your friends? Your logged games stay.",
                            isPresented: $confirmingRemove, titleVisibility: .visible) {
            Button("Remove friend", role: .destructive) {
                Task {
                    if let error = await friendsStore.remove(friend) { problem = error } else { dismiss() }
                }
            }
        }
    }
}

private func percent(_ value: Double) -> String { "\(Int((value * 100).rounded()))%" }

/// A win rate and its games; faded under `lowBelow` games.
private struct RateCell: View {
    let split: MatchupSplit?
    let lowBelow: Int

    var body: some View {
        if let split, let rate = split.winRate {
            VStack(spacing: 0) {
                Text(percent(rate))
                    .font(.caption.monospacedDigit().weight(.semibold))
                    .foregroundStyle(rate >= 0.55 ? Color.green : rate <= 0.45 ? Color.red : Color.primary)
                Text("\(split.games)").font(.caption2.monospacedDigit()).foregroundStyle(.secondary)
            }
            .opacity(split.games < lowBelow ? 0.5 : 1)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(percent(rate)) in \(split.games) games")
        } else {
            Text("–").font(.caption).foregroundStyle(.secondary).accessibilityLabel("No data")
        }
    }
}

/// The form: deck (remembered), opponent's Leader, won/lost, first/second, where, date, note.
private struct LogGameView: View {
    let repository: DeckRepository
    /// Complete decks only.
    let decks: [Deck]
    /// Whether some decks were left out for not being complete.
    let hiddenDecks: Bool
    let friends: [Friend]
    let playRates: PlayRateStore
    let store: GameLogStore

    @Environment(\.dismiss) private var dismiss
    @State private var deckId = ""
    @State private var ownLeader: String?
    @State private var opponent: String?
    @State private var won: Bool?
    @State private var wentFirst: Bool?
    @State private var venue: Venue = .locals
    @State private var date = Date()
    @State private var note = ""
    @State private var picking: PickTarget?
    @State private var friendId = ""

    private enum PickTarget: String, Identifiable {
        case own, opponent
        var id: String { rawValue }
    }

    private var deck: Deck? { decks.first { $0.id.uuidString.lowercased() == deckId } }
    private var leaderId: String? { deck?.leaderID ?? ownLeader }
    private func card(_ id: String) -> Card? { try? repository.card(withID: id) }

    var body: some View {
        Form {
            Section {
                Picker("Deck", selection: $deckId) {
                    ForEach(decks) { d in Text(GameLog.deckChoiceLabel(name: d.name, format: d.format)).tag(d.id.uuidString.lowercased()) }
                    Text(ownLeader.map { "\(card($0)?.name ?? $0) (no saved deck)" } ?? "No saved deck").tag("")
                }
                Button("Another Leader…") { picking = .own }
            } header: {
                Text("Your deck")
            } footer: {
                if hiddenDecks { Text("Only complete decks (a Leader and 50 cards) are listed.") }
            }
            if !friends.isEmpty {
                Section("Opponent (optional)") {
                    Picker("Opponent", selection: $friendId) {
                        Text("Not a friend").tag("")
                        ForEach(friends) { f in Text(Friends.name(f)).tag(f.id) }
                    }
                }
            }
            Section("Opponent's Leader") {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        ForEach(Matchups.metaLeaders(playRates.dataset)) { leader in
                            Button { opponent = leader.id } label: {
                                CardThumbnail(urlString: card(leader.id)?.imageURL, width: 40)
                                    .overlay(RoundedRectangle(cornerRadius: 4)
                                        .stroke(opponent == leader.id ? Color.accentColor : .clear, lineWidth: 3))
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(card(leader.id)?.name ?? leader.id)
                            .accessibilityAddTraits(opponent == leader.id ? .isSelected : [])
                        }
                    }
                    .padding(.vertical, 4)
                }
                Button("Other Leader…") { picking = .opponent }
                if let opponent {
                    Text("vs \(card(opponent)?.name ?? opponent) (\(opponent))").font(.caption).foregroundStyle(.secondary)
                }
            }
            Section {
                Picker("Result", selection: $won) {
                    Text("Won").tag(Bool?.some(true))
                    Text("Lost").tag(Bool?.some(false))
                }
                .pickerStyle(.segmented)
                Picker("Turn order", selection: $wentFirst) {
                    Text("Went first").tag(Bool?.some(true))
                    Text("Went second").tag(Bool?.some(false))
                }
                .pickerStyle(.segmented)
                Picker("Where", selection: $venue) {
                    ForEach(Venue.allCases) { Text($0.name).tag($0) }
                }
                .pickerStyle(.segmented)
                DatePicker("Date", selection: $date, in: ...Date(), displayedComponents: .date)
                TextField("Note (optional)", text: $note, axis: .vertical)
                    .onChange(of: note) { _, new in if new.count > GameLog.maxNoteLength { note = String(new.prefix(GameLog.maxNoteLength)) } }
            }
        }
        .navigationTitle("Log a game")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            ToolbarItem(placement: .confirmationAction) {
                Button("Save") {
                    guard let leaderId, let opponent, let won, let wentFirst else { return }
                    store.log(date: GameLog.day(of: date), leaderId: leaderId, deckId: deck.map { $0.id.uuidString.lowercased() },
                              opponentId: opponent, friendId: friendId.isEmpty ? nil : friendId, won: won, wentFirst: wentFirst, venue: venue, note: note)
                    dismiss()
                }
                .disabled(leaderId == nil || opponent == nil || won == nil || wentFirst == nil)
            }
        }
        .sheet(item: $picking) { target in
            NavigationStack {
                LeaderPickerView(repository: repository) { leader in
                    if target == .own {
                        ownLeader = leader.id
                        deckId = ""
                    } else {
                        opponent = leader.id
                    }
                    picking = nil
                }
            }
        }
        .onAppear {
            // Start from the deck and venue of the last game logged.
            let last = GameLog.lastLogged(store.games)
            if let last { venue = GameLog.venue(of: last) }
            if let id = last?.deckId, decks.contains(where: { $0.id.uuidString.lowercased() == id }) {
                deckId = id
            } else if let last, last.deckId == nil {
                ownLeader = last.leaderId
            } else {
                deckId = decks.first?.id.uuidString.lowercased() ?? ""
            }
        }
    }
}
