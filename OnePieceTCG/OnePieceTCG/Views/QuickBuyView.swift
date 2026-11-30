import SwiftUI
import UIKit

/// Sends a deck to Cardmarket or TCGplayer as a wants list, asking for the
/// art the player chose for each card. Same as the website's `QuickBuy`.
struct QuickBuyView: View {
    let model: DeckBuilderViewModel
    /// Marketplace last used; empty until the user picks one.
    @AppStorage("quickBuyMarketplace") private var marketRaw = ""
    @State private var onlyMissing = false
    @State private var status: String?
    @Environment(\.openURL) private var openURL
    @Environment(\.dismiss) private var dismiss

    private var market: Marketplace? { Marketplace(rawValue: marketRaw) }

    var body: some View {
        let lines = model.buyLines(onlyMissing: onlyMissing)
        let copies = lines.reduce(0) { $0 + $1.quantity }
        List {
            Section {
                Picker("Marketplace", selection: $marketRaw) {
                    ForEach(Marketplace.allCases) { m in
                        Text(m.name).tag(m.rawValue)
                    }
                }
                .pickerStyle(.segmented)
                .onChange(of: marketRaw) { status = nil }
                Toggle("Only cards I don't own yet", isOn: $onlyMissing)
            } footer: {
                Text(market.map { "\($0.name) · \($0.region)" } ?? "Pick where to buy. We build a wants list with the art you chose for each card.")
            }

            if lines.isEmpty {
                Section {
                    Text(onlyMissing ? "You already own every card in this deck." : "This deck has no cards yet.")
                        .foregroundStyle(.secondary)
                }
            } else {
                Section("\(copies) cards · \(lines.count) lines · \(lines.filter { $0.artNote != nil }.count) alternate arts") {
                    ForEach(lines) { line in
                        HStack(spacing: 6) {
                            Text("\(line.quantity)×").monospacedDigit()
                            Text(line.name).lineLimit(1)
                            Text(line.cardID).font(.caption).foregroundStyle(.secondary)
                            Spacer(minLength: 4)
                            if let note = line.artNote {
                                Text(note)
                                    .font(.caption.weight(.semibold))
                                    .padding(.horizontal, 6).padding(.vertical, 1)
                                    .background(Color.orange.opacity(0.2), in: Capsule())
                                    .foregroundStyle(.orange)
                            }
                        }
                        .font(.subheadline)
                    }
                }
            }

            if let market, !lines.isEmpty {
                let text = QuickBuy.wantsListText(market, lines)
                Section {
                    Button(market == .cardmarket ? "Copy list & open Cardmarket Wants" : "Open in TCGplayer Mass Entry") {
                        go(market, lines: lines, text: text)
                    }
                    .bold()
                    Button("Copy list") {
                        UIPasteboard.general.string = text
                        status = "List copied."
                    }
                    if let status {
                        Text(status).font(.footnote).foregroundStyle(.green)
                    }
                } footer: {
                    Text(market == .cardmarket
                         ? "Versions: V.1 is the standard art, V.2 onwards the parallels in release order. Reprints are requested as any version."
                         : "Alternate arts are requested as \"(Parallel)\". Mass Entry shows any line it couldn't match so you can fix it there.")
                }
                Section("\(market.name) list text") {
                    Text(text)
                        .font(.caption.monospaced())
                        .textSelection(.enabled)
                }
            }
        }
        .navigationTitle("Quick buy")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } }
        }
    }

    private func go(_ market: Marketplace, lines: [BuyLine], text: String) {
        switch market {
        case .tcgplayer:
            guard let url = QuickBuy.tcgplayerMassEntryURL(lines) else { return }
            openURL(url)
            status = "TCGplayer Mass Entry opened with your list. Check the matches, then add them to your cart or save them to a list."
        case .cardmarket:
            UIPasteboard.general.string = text
            openURL(QuickBuy.cardmarketWantsURL)
            status = "List copied. On Cardmarket: create a wants list → \"Add deck list\" → paste."
        }
    }
}
