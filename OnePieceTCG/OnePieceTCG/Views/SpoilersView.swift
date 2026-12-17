import SwiftUI

/// Spoilers: the next sets Bandai has announced, soonest first, and each
/// set's revealed cards. Reached from the banner at the top of Browse.
/// Same screens as web/src/pages/SpoilersPage.tsx.
struct SpoilersView: View {
    var store: SpoilerStore = .shared

    var body: some View {
        let today = Spoilers.todayISO()
        let sets = Spoilers.upcomingSets(store.dataset.sets, today: today)
        List {
            if sets.isEmpty {
                ContentUnavailableView(
                    "No upcoming sets announced",
                    systemImage: "sparkles",
                    description: Text("The daily refresh adds new sets as soon as Bandai announces them.")
                )
            } else {
                Section {
                    ForEach(sets) { set in
                        NavigationLink {
                            SpoilerSetView(set: set)
                        } label: {
                            SpoilerSetRow(set: set, today: today)
                        }
                    }
                } footer: {
                    Text("From Bandai's official site, plus unofficial spoilers tracked by Card Kaizoku and OPTCG.GG (marked \"via Card Kaizoku\" or \"via OPTCG.GG\"). Each set links to Bandai's reveal site and card list as soon as they open.")
                }
                Section {
                    CreditText(Legal.Credits.spoilers)
                }
                .listRowBackground(Color.clear)
            }
        }
        .navigationTitle("Spoilers")
    }
}

/// Browse's link to Spoilers, naming the next release. Empty when nothing is announced.
struct SpoilersBanner: View {
    var store: SpoilerStore = .shared

    var body: some View {
        let today = Spoilers.todayISO()
        let sets = Spoilers.upcomingSets(store.dataset.sets, today: today)
        if let next = sets.first {
            NavigationLink {
                SpoilersView(store: store)
            } label: {
                HStack(spacing: 12) {
                    Text("Spoilers")
                        .font(.caption.bold())
                        .padding(.horizontal, 8).padding(.vertical, 2)
                        .background(Capsule().fill(Color.accentColor))
                        .foregroundStyle(.white)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Next: \(next.code) \(next.name)").font(.subheadline.bold()).lineLimit(1)
                        Text("\(Spoilers.countdownLabel(next.releaseDate, today: today)) · \(sets.count) upcoming \(sets.count == 1 ? "set" : "sets")")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                    Spacer()
                    Image(systemName: "chevron.right").font(.caption).foregroundStyle(.secondary)
                }
                .padding(12)
                .background(RoundedRectangle(cornerRadius: 12).fill(Color(.secondarySystemBackground)))
            }
            .buttonStyle(.plain)
        }
    }
}

private func formatDate(_ day: String) -> String {
    let parser = DateFormatter()
    parser.locale = Locale(identifier: "en_US_POSIX")
    parser.timeZone = TimeZone(identifier: "UTC")
    parser.dateFormat = "yyyy-MM-dd"
    guard let date = parser.date(from: day) else { return day }
    return date.formatted(Date.FormatStyle(date: .abbreviated, time: .omitted, timeZone: TimeZone(identifier: "UTC")!))
}

/// Product art loaded straight from Bandai's site.
private struct SpoilerPicture: View {
    let image: SpoilerImage?

    var body: some View {
        AsyncImage(url: image.flatMap { URL(string: $0.url) }) { picture in
            picture.resizable().scaledToFit()
        } placeholder: {
            RoundedRectangle(cornerRadius: 8).fill(.quaternary)
        }
    }
}

private struct SpoilerSetRow: View {
    let set: SpoilerSet
    let today: String

    var body: some View {
        HStack(spacing: 12) {
            SpoilerPicture(image: set.images.first)
                .frame(width: 56, height: 56)
                .clipShape(RoundedRectangle(cornerRadius: 8))
            VStack(alignment: .leading, spacing: 2) {
                Text("\(set.code) · \(set.name)").font(.headline).lineLimit(1)
                Text("\(set.kind) · \(formatDate(set.releaseDate))").font(.caption).foregroundStyle(.secondary)
                Text(Spoilers.revealLabel(set) + (set.revealURL != nil ? " · Bandai's reveal site is open" : ""))
                    .font(.caption).foregroundStyle(.secondary).lineLimit(2)
            }
            Spacer()
            Text(Spoilers.countdownLabel(set.releaseDate, today: today))
                .font(.caption.bold()).foregroundStyle(Color.accentColor)
        }
    }
}

/// One upcoming set: dates, contents, Bandai's highlights, art and links, and its card list.
struct SpoilerSetView: View {
    let set: SpoilerSet

    private enum Layout: String, CaseIterable, Identifiable {
        case list = "List", grid = "Grid"
        var id: String { rawValue }
    }

    @State private var query = ""
    @State private var color: String? = nil
    @State private var layout: Layout = .list

    private let columns = [GridItem(.adaptive(minimum: 104), spacing: 12)]

    var body: some View {
        let today = Spoilers.todayISO()
        let entries = Spoilers.cardList(set)
        let shown = Spoilers.filterCardList(entries, query: query, color: color)
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                VStack(alignment: .leading, spacing: 8) {
                    if let description = set.description { Text(description) }
                    fact("Release", "\(formatDate(set.releaseDate)) (\(Spoilers.countdownLabel(set.releaseDate, today: today).lowercased()))")
                    if let pre = set.preReleaseDate { fact("Pre-release", formatDate(pre)) }
                    fact("Type", set.kind)
                    if let price = set.price { fact("Price", price) }
                    if let contents = set.contents { fact("Contents", contents) }
                    ForEach(set.highlights, id: \.self) { Text("• \($0)").font(.subheadline) }
                    ForEach(Spoilers.setLinks(set), id: \.url) { link in
                        if let url = URL(string: link.url) {
                            Link(destination: url) {
                                Label(link.label, systemImage: "arrow.up.right.square")
                            }
                            .font(.subheadline)
                        }
                    }
                    if set.revealURL == nil {
                        Text("Bandai hasn't opened a reveal site for \(set.code) yet; it's linked here once it does.")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }
                .padding()
                .background(RoundedRectangle(cornerRadius: 12).fill(Color(.secondarySystemBackground)))

                ForEach(set.images, id: \.id) { image in
                    SpoilerPicture(image: image).clipShape(RoundedRectangle(cornerRadius: 12))
                }

                Text("Card list").font(.title3.bold())
                if entries.isEmpty {
                    ContentUnavailableView(
                        "No cards revealed yet",
                        systemImage: "eye.slash",
                        description: Text("Cards appear here as soon as Bandai shows them on its reveal site or card list for \(set.code).")
                    )
                } else {
                    Picker("View", selection: $layout) {
                        ForEach(Layout.allCases) { Text($0.rawValue).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack {
                            ForEach(Spoilers.filterColors(set), id: \.self) { c in
                                Button(c) { color = color == c ? nil : c }
                                    .buttonStyle(.bordered)
                                    .tint(color == c ? Color.accentColor : Color.secondary)
                            }
                        }
                    }
                    Text(Spoilers.revealLabel(set)).font(.footnote).foregroundStyle(.secondary)
                    if shown.isEmpty {
                        ContentUnavailableView.search(text: query)
                    } else if layout == .list {
                        LazyVStack(alignment: .leading, spacing: 0) {
                            ForEach(shown) { entry in
                                NavigationLink {
                                    SpoilerCardView(entry: entry, revealURL: set.revealURL, setCode: set.code)
                                } label: {
                                    HStack(spacing: 12) {
                                        CardThumbnail(urlString: entryImageURL(entry), width: 40)
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(entry.name).font(.subheadline.bold()).lineLimit(1)
                                            Text(Self.summary(entry)).font(.caption).foregroundStyle(.secondary).lineLimit(2)
                                        }
                                        Spacer()
                                        Image(systemName: "chevron.right").font(.caption).foregroundStyle(.tertiary)
                                    }
                                    .padding(.vertical, 6)
                                    .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                Divider()
                            }
                        }
                    } else {
                        LazyVGrid(columns: columns, spacing: 16) {
                            ForEach(shown) { entry in
                                NavigationLink {
                                    SpoilerCardView(entry: entry, revealURL: set.revealURL, setCode: set.code)
                                } label: {
                                    VStack(spacing: 4) {
                                        CardThumbnail(urlString: entryImageURL(entry), width: 104)
                                        Text(entry.name).font(.caption.bold()).lineLimit(1)
                                        Text(entry.card.map { "\(entry.id) · \($0.rarity)" } ?? entry.id)
                                            .font(.caption2).foregroundStyle(.secondary)
                                    }
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
            }
            .padding()
        }
        .navigationTitle("\(set.code) \(set.name)")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $query, prompt: "Name, number, trait or effect")
    }

    /// "OP19-001 · L · Leader · Life 5 · 5000" for full cards, the number and Bandai's caption for reveal-only ones.
    /// Same as the website's `entrySummary`.
    static func summary(_ e: SpoilerEntry) -> String {
        guard let c = e.card else { return [e.id, e.reveal?.caption ?? "On the reveal site"].joined(separator: " · ") }
        let amount = c.life.map { "Life \($0)" } ?? c.cost.map { "Cost \($0)" }
        let source = Spoilers.sourceName(c).map { "via \($0)" }
        return [e.id, c.rarity, c.category, amount, c.power.map { String($0) }, source]
            .compactMap { $0 }
            .filter { !$0.isEmpty }
            .joined(separator: " · ")
    }

    private func fact(_ label: String, _ value: String) -> some View {
        HStack(alignment: .firstTextBaseline) {
            Text(label).font(.caption).foregroundStyle(.secondary).frame(width: 90, alignment: .leading)
            Text(value).font(.subheadline.weight(.semibold))
        }
    }
}

/// Card art: the card list's art for full cards, the reveal site's art otherwise.
private func entryImageURL(_ entry: SpoilerEntry) -> String? {
    entry.card?.imageURL ?? entry.reveal?.image?.url
}

private struct CardStat: Identifiable {
    let label: String
    let value: String?
    var id: String { label }
}

/// A card-list entry's art, Bandai's caption and, once listed, full text.
struct SpoilerCardView: View {
    let entry: SpoilerEntry
    var revealURL: String? = nil
    var setCode: String = ""

    var body: some View {
        let stats: [CardStat]
        if let card = entry.card {
            stats = [
                CardStat(label: "Number", value: card.id),
                CardStat(label: "Rarity", value: card.rarity),
                CardStat(label: "Category", value: card.category),
                CardStat(label: "Colors", value: card.colors.joined(separator: " / ")),
                CardStat(label: card.life != nil ? "Life" : "Cost", value: (card.life ?? card.cost).map { String($0) }),
                CardStat(label: "Power", value: card.power.map { String($0) }),
                CardStat(label: "Counter", value: card.counter.map { String($0) }),
                CardStat(label: "Attribute", value: card.attribute),
                CardStat(label: "Types", value: card.traits.joined(separator: " / ")),
            ].filter { !($0.value ?? "").isEmpty }
        } else {
            stats = [CardStat(label: "Number", value: entry.id)]
        }
        return List {
            Section {
                // As large as the screen allows (up to 500pt, like the website's card popup) so every detail is readable.
                AsyncImage(url: entryImageURL(entry).flatMap(URL.init(string:))) { image in
                    image.resizable().scaledToFit()
                } placeholder: {
                    RoundedRectangle(cornerRadius: 8).fill(.quaternary).aspectRatio(1 / 1.4, contentMode: .fit)
                }
                .clipShape(RoundedRectangle(cornerRadius: 8))
                .frame(maxWidth: 500)
                .frame(maxWidth: .infinity)
                    .listRowBackground(Color.clear)
            }
            if let caption = entry.reveal?.caption {
                Section { Text(caption).font(.headline) }
            }
            Section {
                ForEach(stats) { stat in
                    LabeledContent(stat.label, value: stat.value ?? "")
                }
            } footer: {
                if entry.card == nil {
                    Text("Full card text comes once Bandai adds \(setCode) to its card list.")
                }
            }
            if let effect = entry.card?.effect {
                Section("Effect") { Text(effect) }
            }
            if let trigger = entry.card?.trigger {
                Section("Trigger") { Text(trigger) }
            }
            if entry.reveal != nil, let revealURL, let url = URL(string: revealURL) {
                Section {
                    Link("See it on Bandai's reveal site", destination: url)
                }
            }
            if let name = Spoilers.sourceName(entry.card) {
                Section {
                    if let link = entry.card?.sourceURL, let url = URL(string: link) {
                        Link("See it on \(name)", destination: url)
                    }
                } footer: {
                    Text("Unofficial spoiler from \(name), mostly from Bandai's Japanese reveals; details can change before release.")
                }
            }
        }
        .navigationTitle(entry.name)
        .navigationBarTitleDisplayMode(.inline)
    }
}
