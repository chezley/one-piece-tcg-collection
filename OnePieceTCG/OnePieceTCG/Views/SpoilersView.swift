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
                    Text("From Bandai's official product pages. Cards show up here as soon as Bandai's card list carries the set, usually shortly before release.")
                }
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
                Text(Spoilers.revealLabel(set)).font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            Text(Spoilers.countdownLabel(set.releaseDate, today: today))
                .font(.caption.bold()).foregroundStyle(Color.accentColor)
        }
    }
}

/// One upcoming set: dates, contents, Bandai's highlights and art, and its revealed cards.
struct SpoilerSetView: View {
    let set: SpoilerSet

    @State private var query = ""
    @State private var color: String? = nil

    private let columns = [GridItem(.adaptive(minimum: 104), spacing: 12)]
    private static let colors = ["Red", "Green", "Blue", "Purple", "Black", "Yellow"]

    var body: some View {
        let today = Spoilers.todayISO()
        let cards = Spoilers.filterCards(set.cards, query: query, color: color)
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
                    if let url = URL(string: set.url) {
                        Link("Official product page", destination: url).font(.footnote)
                    }
                }
                .padding()
                .background(RoundedRectangle(cornerRadius: 12).fill(Color(.secondarySystemBackground)))

                ForEach(set.images, id: \.id) { image in
                    SpoilerPicture(image: image).clipShape(RoundedRectangle(cornerRadius: 12))
                }

                Text("Revealed cards").font(.title3.bold())
                if set.cards.isEmpty {
                    ContentUnavailableView(
                        "No cards revealed yet",
                        systemImage: "eye.slash",
                        description: Text("Cards appear here as soon as Bandai's card list carries \(set.code).")
                    )
                } else {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack {
                            ForEach(Self.colors, id: \.self) { c in
                                Button(c) { color = color == c ? nil : c }
                                    .buttonStyle(.bordered)
                                    .tint(color == c ? Color.accentColor : Color.secondary)
                            }
                        }
                    }
                    Text(Spoilers.revealLabel(set)).font(.footnote).foregroundStyle(.secondary)
                    if cards.isEmpty {
                        ContentUnavailableView.search(text: query)
                    } else {
                        LazyVGrid(columns: columns, spacing: 16) {
                            ForEach(cards) { card in
                                NavigationLink {
                                    SpoilerCardView(card: card)
                                } label: {
                                    VStack(spacing: 4) {
                                        CardThumbnail(urlString: card.imageURL, width: 104)
                                        Text(card.name).font(.caption.bold()).lineLimit(1)
                                        Text("\(card.id) · \(card.rarity)").font(.caption2).foregroundStyle(.secondary)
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

    private func fact(_ label: String, _ value: String) -> some View {
        HStack(alignment: .firstTextBaseline) {
            Text(label).font(.caption).foregroundStyle(.secondary).frame(width: 90, alignment: .leading)
            Text(value).font(.subheadline.weight(.semibold))
        }
    }
}

private struct CardStat: Identifiable {
    let label: String
    let value: String?
    var id: String { label }
}

/// A revealed card's art and full text.
struct SpoilerCardView: View {
    let card: SpoilerCard

    var body: some View {
        let stats = [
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
        List {
            Section {
                CardThumbnail(urlString: card.imageURL, width: 240)
                    .frame(maxWidth: .infinity)
                    .listRowBackground(Color.clear)
            }
            Section {
                ForEach(stats) { stat in
                    LabeledContent(stat.label, value: stat.value ?? "")
                }
            }
            if let effect = card.effect {
                Section("Effect") { Text(effect) }
            }
            if let trigger = card.trigger {
                Section("Trigger") { Text(trigger) }
            }
        }
        .navigationTitle(card.name)
        .navigationBarTitleDisplayMode(.inline)
    }
}
