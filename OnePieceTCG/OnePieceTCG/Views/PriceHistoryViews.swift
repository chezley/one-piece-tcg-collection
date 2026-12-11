import SwiftUI
import Charts
import UIKit

/// One day on a price chart; nil: no value that day (a gap in the line).
struct ChartPoint: Identifiable, Equatable {
    let index: Int
    let date: String
    let value: Double?
    var id: Int { index }
}

private func shortDate(_ iso: String) -> String {
    let day = PriceHistory.dayNumber(iso)
    let date = Date(timeIntervalSince1970: TimeInterval(day) * 86_400)
    var style = Date.FormatStyle().month(.abbreviated).day()
    style.timeZone = TimeZone(identifier: "UTC") ?? .current
    return date.formatted(style)
}

/// A single-series line chart of daily values (collection value, one art's
/// price), with a crosshair and value on touch. Same as the website's
/// `components/PriceChart.tsx`.
struct PriceChartView: View {
    let points: [ChartPoint]
    let currency: String
    let label: String
    var height: CGFloat = 160

    @State private var selected: Int?

    private struct Plotted: Identifiable {
        let segment: Int
        let point: ChartPoint
        let value: Double
        var id: Int { point.index }
    }

    /// Each run of days with a value is its own line, so days without one leave a gap.
    private var segments: [Plotted] {
        var out: [Plotted] = []
        var segment = 0
        var inRun = false
        for p in points {
            if p.value == nil {
                if inRun { segment += 1 }
                inRun = false
            } else {
                inRun = true
                out.append(Plotted(segment: segment, point: p, value: p.value ?? 0))
            }
        }
        return out
    }

    var body: some View {
        let values = points.compactMap(\.value)
        if let lo = values.min(), let hi = values.max(), let first = points.first, let last = points.last {
            let pad = hi == lo ? max(hi * 0.05, 1) : (hi - lo) * 0.08
            VStack(spacing: 2) {
                Chart {
                    ForEach(segments) { item in
                        LineMark(x: .value("Day", item.point.index), y: .value(label, item.value),
                                 series: .value("Run", item.segment))
                            .lineStyle(StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
                            .foregroundStyle(Color.accentColor)
                    }
                    if let selected, let point = points.first(where: { $0.index == selected }) {
                        RuleMark(x: .value("Day", selected))
                            .lineStyle(StrokeStyle(lineWidth: 1, dash: [3, 3]))
                            .foregroundStyle(.secondary)
                            .annotation(position: .top, overflowResolution: .init(x: .fit(to: .chart), y: .disabled)) {
                                HStack(spacing: 4) {
                                    Text(shortDate(point.date)).foregroundStyle(.secondary)
                                    Text(point.value.map { Prices.format($0, currency: currency) } ?? "No price").bold()
                                }
                                .font(.caption.monospacedDigit())
                                .padding(.horizontal, 8).padding(.vertical, 2)
                                .background(Color(.systemBackground), in: RoundedRectangle(cornerRadius: 6))
                                .overlay(RoundedRectangle(cornerRadius: 6).stroke(Color(.separator)))
                            }
                    }
                }
                .chartXScale(domain: (points.first?.index ?? 0)...max((points.last?.index ?? 0), (points.first?.index ?? 0) + 1))
                .chartYScale(domain: max(0, lo - pad)...(hi + pad))
                .chartXAxis(.hidden)
                .chartYAxis {
                    AxisMarks(position: .leading, values: [max(0, lo - pad), hi + pad]) { value in
                        AxisValueLabel {
                            if let v = value.as(Double.self) { Text(Prices.format(v, currency: currency)).font(.caption2) }
                        }
                    }
                }
                .chartXSelection(value: $selected)
                .frame(height: height)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(label)
                .accessibilityValue("\(first.date) to \(last.date)\(values.last.map { ", now \(Prices.format($0, currency: currency))" } ?? "")")
                HStack {
                    Text(shortDate(first.date))
                    Spacer()
                    Text(shortDate(last.date))
                }
                .font(.caption2)
                .foregroundStyle(.secondary)
            }
        }
    }
}

private func signed(_ value: Double, currency: String) -> String {
    "\(value > 0 ? "+" : "")\(Prices.format(value, currency: currency))"
}

/// Collection value over time on the marketplace picked in Settings, and the
/// week's biggest movers among owned cards. Same as the website's
/// `CollectionValue` on the Stats page.
struct CollectionValueSection: View {
    let ownedByPrinting: [String: Int]
    let cardsByID: [String: Card]
    var history: PriceHistoryStore = .shared

    @AppStorage(Marketplace.storageKey) private var marketRaw = Marketplace.default.rawValue
    @State private var range = "30d"

    private var market: Marketplace { Marketplace(rawValue: marketRaw) ?? .default }

    var body: some View {
        let days = PriceHistory.ranges.first { $0.id == range }?.days ?? 30
        let value = PriceHistory.collectionValue(history.file, ownedByPrinting: ownedByPrinting, market: market, days: days)
        let moved = PriceHistory.movers(history.file, ownedByPrinting: ownedByPrinting, market: market)
        Section {
            if ownedByPrinting.isEmpty {
                Text("Add cards to your collection to see what it is worth over time.")
                    .font(.footnote).foregroundStyle(.secondary)
            } else if let value, let first = value.points.first, let last = value.points.last {
                Picker("Time range", selection: $range) {
                    ForEach(PriceHistory.ranges) { Text($0.label).tag($0.id) }
                }
                .pickerStyle(.segmented)
                VStack(alignment: .leading, spacing: 4) {
                    Text(Prices.format(last.value, currency: value.currency))
                        .font(.title.weight(.bold).monospacedDigit())
                    if value.points.count > 1 {
                        let change = last.value - first.value
                        HStack(spacing: 4) {
                            if change != 0 { Image(systemName: change > 0 ? "arrowtriangle.up.fill" : "arrowtriangle.down.fill").font(.caption2) }
                            Text(signed(change, currency: value.currency)
                                 + (first.value > 0 ? " (\(PriceHistory.formatPercent(change / first.value * 100)))" : ""))
                            Text("since \(first.date)").foregroundStyle(.secondary)
                        }
                        .font(.subheadline.monospacedDigit())
                    }
                    PriceChartView(points: value.points.enumerated().map { ChartPoint(index: $0.offset, date: $0.element.date, value: $0.element.value) },
                                   currency: value.currency, label: "Collection value")
                }
                Text("Each day's lowest listing × your copies (cards tracked later count at their first price). Price history starts on \(history.file.start), when recording began."
                     + (value.unpriced > 0 ? " \(value.unpriced) \(value.unpriced == 1 ? "copy has" : "copies have") no \(market.name) price and \(value.unpriced == 1 ? "isn't" : "aren't") counted." : ""))
                    .font(.footnote).foregroundStyle(.secondary)
            } else {
                Text("No \(market.name) price history yet.").font(.footnote).foregroundStyle(.secondary)
            }
        } header: {
            Text("Collection value · \(market.name)")
        }
        if !ownedByPrinting.isEmpty, let moved, !moved.risers.isEmpty || !moved.fallers.isEmpty {
            Section("Risers this week") {
                if moved.risers.isEmpty {
                    Text("None of your cards went up.").font(.footnote).foregroundStyle(.secondary)
                }
                ForEach(moved.risers, id: \.printing) { MoverRow(mover: $0, currency: moved.currency, card: cardsByID[Printings.baseID(of: $0.printing)]) }
            }
            Section("Fallers this week") {
                if moved.fallers.isEmpty {
                    Text("None of your cards went down.").font(.footnote).foregroundStyle(.secondary)
                }
                ForEach(moved.fallers, id: \.printing) { MoverRow(mover: $0, currency: moved.currency, card: cardsByID[Printings.baseID(of: $0.printing)]) }
            }
        }
    }
}

private struct MoverRow: View {
    let mover: Mover
    let currency: String
    let card: Card?

    var body: some View {
        let cardID = Printings.baseID(of: mover.printing)
        let detail = [mover.printing != cardID ? (card?.printingLabel(mover.printing) ?? mover.printing) : cardID]
            + (mover.copies > 1 ? ["\(mover.copies)×"] : [])
        let row = HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(card?.name ?? cardID).lineLimit(1)
                Text(detail.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            VStack(alignment: .trailing, spacing: 2) {
                HStack(spacing: 4) {
                    Image(systemName: mover.change > 0 ? "arrowtriangle.up.fill" : "arrowtriangle.down.fill").font(.caption2)
                    Text("\(signed(mover.change, currency: currency)) (\(PriceHistory.formatPercent(mover.percent)))")
                }
                Text("\(Prices.format(mover.from, currency: currency)) → \(Prices.format(mover.to, currency: currency))")
                    .font(.caption).foregroundStyle(.secondary)
            }
            .monospacedDigit()
        }
        .accessibilityElement(children: .combine)
        if let card {
            NavigationLink { CardDetailView(card: card, initialPrinting: mover.printing) } label: { row }
        } else {
            row
        }
    }
}

/// Days the card page's price chart covers.
private let cardChartDays = 90

/// The shown art's lowest price over the last 90 days on the marketplace
/// picked in Settings (TCGplayer when Cardmarket has none). Same as the
/// website's `CardPriceHistory`.
struct CardPriceHistoryView: View {
    let printingID: String
    var history: PriceHistoryStore = .shared
    @AppStorage(Marketplace.storageKey) private var marketRaw = Marketplace.default.rawValue

    var body: some View {
        let market = Marketplace(rawValue: marketRaw) ?? .default
        if let h = PriceHistory.printingHistory(history.file, printingID, market: market, days: cardChartDays) {
            let priced = h.points.filter { $0.value != nil }
            if priced.count >= 2, let from = priced.first?.value, let to = priced.last?.value, let since = priced.first?.date {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Since \(since): \(Prices.format(from, currency: h.currency)) → \(Prices.format(to, currency: h.currency))"
                         + (to != from ? " (\(PriceHistory.formatPercent((to - from) / from * 100)))" : "")
                         + (h.market != market ? " · TCGplayer" : ""))
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                    PriceChartView(points: h.points.enumerated().map { ChartPoint(index: $0.offset, date: $0.element.date, value: $0.element.value) },
                                   currency: h.currency, label: "Lowest price", height: 100)
                }
                .padding(.horizontal)
            }
        }
    }
}
