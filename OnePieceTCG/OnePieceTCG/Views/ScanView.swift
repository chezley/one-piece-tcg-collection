import SwiftUI
import SwiftData
import VisionKit

/// Collection → Scan: add cards by pointing the camera at them. Same screen as
/// web/src/pages/ScanPage.tsx and android/.../ui/screens/ScanScreen.kt. VisionKit's
/// `DataScannerViewController` reads the text in view; `CardScan` (Catalog/CardScan.swift)
/// finds the card number and a slab's label. Opens from Collection and from the
/// website's QR code (https://logposedeck.com/scan, a Universal Link: see `AppLinks`).
struct ScanView: View {
    enum Mode: String, CaseIterable, Identifiable {
        case single, continuous
        var id: String { rawValue }
        var title: String { self == .single ? "One at a time" : "Continuous" }
    }

    /// A card added by this scanning session, for the tally and its undo.
    struct TallyEntry: Identifiable {
        let id: Int
        let card: Card
        let printing: String
        let grading: Grading?
    }

    /// A read waiting for the user to confirm (single mode).
    struct Pending: Identifiable {
        let card: Card
        let grading: Grading?
        var id: String { card.id }
    }

    @Environment(\.modelContext) private var modelContext
    @Environment(\.dismiss) private var dismiss
    @State private var mode: Mode = .single
    @State private var cards: [String: Card] = [:]
    @State private var stabilizer = ScanStabilizer(requiredReads: 2, clearFrames: 3)
    @State private var pending: Pending?
    @State private var tally: [TallyEntry] = []
    @State private var counter = 0
    @State private var notice: String?

    private var repository: CardRepository { SwiftDataCardRepository(modelContext: modelContext) }
    private var scannerAvailable: Bool { DataScannerViewController.isSupported && DataScannerViewController.isAvailable }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Picker("Mode", selection: $mode) {
                        ForEach(Mode.allCases) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    Text((mode == .single
                          ? "Hold a card so its number (bottom right, e.g. OP05-119) is sharp. You pick the art before it's added."
                          : "Show the cards one after another: each is added as the standard art. Take a card out of view before showing another copy of it.")
                         + " Graded slabs are read from the label.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                Section {
                    camera
                        .aspectRatio(3 / 4, contentMode: .fit)
                        .listRowInsets(EdgeInsets())
                    if let notice {
                        Text(notice).font(.footnote).foregroundStyle(.red)
                    }
                }
                if !tally.isEmpty {
                    Section("Added this session · \(tally.count) \(tally.count == 1 ? "card" : "cards")") {
                        ForEach(tally) { entry in
                            HStack {
                                GradedThumbnail(urlString: entry.card.printingImageURL(entry.printing), width: 40, grading: entry.grading)
                                VStack(alignment: .leading) {
                                    Text(entry.card.name).font(.subheadline.weight(.semibold))
                                    Text(CardScan.tallyLabel(entry.printing, grading: entry.grading)
                                         + (entry.printing != entry.card.id ? " · \(entry.card.printingLabel(entry.printing))" : ""))
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer()
                                Button("Undo") { undo(entry) }.buttonStyle(.bordered)
                            }
                        }
                    }
                }
            }
            .navigationTitle("Scan cards")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } }
            }
            .sheet(item: $pending, onDismiss: { stabilizer.reset() }) { scan in
                ConfirmScanSheet(scan: scan) { printing, grading in add(scan.card, printing: printing, grading: grading) }
            }
            .task {
                let all = (try? repository.fetchAllCards()) ?? []
                cards = Dictionary(all.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
            }
        }
    }

    @ViewBuilder private var camera: some View {
        if scannerAvailable {
            TextScanner(paused: pending != nil) { text in handle(text) }
        } else {
            ContentUnavailableView(
                "Camera unavailable",
                systemImage: "camera",
                description: Text("Scanning needs a device with a camera and camera access for LogPoseDeck. Allow it in Settings → LogPoseDeck → Camera.")
            )
        }
    }

    private func handle(_ text: String) {
        guard let id = stabilizer.push(CardScan.matchCardIDs(text, catalogIDs: Set(cards.keys))),
              let card = cards[id], pending == nil else { return }
        let grading = CardScan.parseSlabLabel(text)?.grading
        if mode == .continuous {
            add(card, printing: card.id, grading: grading)
        } else {
            pending = Pending(card: card, grading: grading)
        }
    }

    /// Adds a scan; notes it when that slab (same cert number) is already in the collection.
    private func add(_ card: Card, printing: String, grading: Grading?) {
        let printingID = printing == card.id ? nil : printing
        do {
            if let grading {
                guard try repository.addGradedCopy(card, grading: grading, printingID: printingID) else {
                    notice = "\(CardScan.tallyLabel(printing, grading: grading)) is already in your collection."
                    return
                }
            } else {
                try repository.addOwnedCopies(1, of: card, printingID: printingID)
            }
            counter += 1
            tally.insert(TallyEntry(id: counter, card: card, printing: printing, grading: grading?.normalized()), at: 0)
            notice = nil
        } catch {
            notice = error.localizedDescription
        }
    }

    private func undo(_ entry: TallyEntry) {
        let printingID = entry.printing == entry.card.id ? nil : entry.printing
        do {
            if let grading = entry.grading {
                let owned = try repository.fetchOwnedCards()
                if let slab = owned.first(where: { $0.card?.id == entry.card.id && $0.printingID == printingID && $0.grading == grading }) {
                    try repository.updateOwnedCard(slab, quantity: slab.quantity - 1)
                }
            } else {
                try repository.addOwnedCopies(-1, of: entry.card, printingID: printingID)
            }
            tally.removeAll { $0.id == entry.id }
        } catch {
            notice = error.localizedDescription
        }
    }
}

/// The card that was read: pick the art and add it raw, or as a graded copy (prefilled from the slab's label).
private struct ConfirmScanSheet: View {
    let scan: ScanView.Pending
    let onAdd: (String, Grading?) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var printing = ""
    @State private var editingGrading = false

    var body: some View {
        let card = scan.card
        NavigationStack {
            Form {
                if let grading = scan.grading {
                    Section("Slab label read") {
                        Text(grading.badge + (grading.certNumber.map { " · Cert \($0)" } ?? ""))
                    }
                }
                Section(card.printings.count > 1 ? "Which art is it?" : "Art") {
                    ScrollView(.horizontal) {
                        HStack(spacing: 12) {
                            ForEach(card.printings, id: \.self) { p in
                                Button {
                                    printing = p
                                } label: {
                                    VStack {
                                        GradedThumbnail(urlString: card.printingImageURL(p), width: 96, grading: scan.grading)
                                        Text(card.printingLabel(p)).font(.caption)
                                    }
                                    .padding(4)
                                    .overlay(RoundedRectangle(cornerRadius: 8).stroke(p == printing ? Color.accentColor : .clear, lineWidth: 2))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
                Section {
                    if let grading = scan.grading {
                        Button("Add \(grading.badge)") { add(grading) }
                        Button("Edit grading…") { editingGrading = true }
                        Button("Add as raw") { add(nil) }
                    } else {
                        Button("Add 1 to collection") { add(nil) }
                        Button("Add as graded…") { editingGrading = true }
                    }
                }
            }
            .navigationTitle("\(card.id) · \(card.name)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            }
            .sheet(isPresented: $editingGrading) {
                GradingEditor(title: "Graded copy", initial: scan.grading) { grading, _ in add(grading) }
            }
            .onAppear { if printing.isEmpty { printing = card.id } }
        }
    }

    private func add(_ grading: Grading?) {
        onAdd(printing.isEmpty ? scan.card.id : printing, grading)
        dismiss()
    }
}

/// VisionKit's live text scanner. Passes the text in view to `onText` every 0.3 s
/// (also when nothing is in view, so the stabiliser sees a card leave), like the
/// website and Android, so `ScanStabilizer`'s frame counts mean the same time.
private struct TextScanner: UIViewControllerRepresentable {
    let paused: Bool
    let onText: (String) -> Void

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(
            recognizedDataTypes: [.text()],
            qualityLevel: .accurate,
            recognizesMultipleItems: true,
            isHighFrameRateTrackingEnabled: false,
            isHighlightingEnabled: true
        )
        scanner.delegate = context.coordinator
        context.coordinator.onText = onText
        context.coordinator.start()
        try? scanner.startScanning()
        return scanner
    }

    func updateUIViewController(_ scanner: DataScannerViewController, context: Context) {
        context.coordinator.onText = onText
        context.coordinator.paused = paused
    }

    static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) {
        scanner.stopScanning()
        coordinator.stop()
    }

    @MainActor
    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        var onText: (String) -> Void = { _ in }
        var paused = false
        private var latest = ""
        private var timer: Timer?

        func start() {
            timer = Timer.scheduledTimer(withTimeInterval: 0.3, repeats: true) { [weak self] _ in
                MainActor.assumeIsolated {
                    guard let self, !self.paused else { return }
                    self.onText(self.latest)
                }
            }
        }

        func stop() {
            timer?.invalidate()
            timer = nil
        }

        private func update(_ items: [RecognizedItem]) {
            latest = items.compactMap { item -> String? in
                if case .text(let text) = item { return text.transcript }
                return nil
            }.joined(separator: "\n")
        }

        func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]) {
            update(allItems)
        }

        func dataScanner(_ dataScanner: DataScannerViewController, didUpdate updatedItems: [RecognizedItem], allItems: [RecognizedItem]) {
            update(allItems)
        }

        func dataScanner(_ dataScanner: DataScannerViewController, didRemove removedItems: [RecognizedItem], allItems: [RecognizedItem]) {
            update(allItems)
        }
    }
}
