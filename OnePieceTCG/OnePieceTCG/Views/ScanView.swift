import AVFoundation
import SwiftUI
import SwiftData
import UIKit

/// Collection → Scan: add cards by pointing the camera at them. Same screen as
/// web/src/pages/ScanPage.tsx and android/.../ui/screens/ScanScreen.kt. `CameraTextReader`
/// (Views/ScanCamera.swift) reads the text in view; `CardScan` (Catalog/CardScan.swift)
/// finds the card number and a slab's label, and `ArtMatch` (Catalog/ArtMatch.swift)
/// picks the art by comparing the card in the guide with each printing's art. Opens from Collection and from the
/// website's QR code (https://logposedeck.com/scan, a Universal Link: see `AppLinks`).
/// A PSA slab's cert number is looked up online (`CertLookup`, through the website's
/// /api/cert/psa/<cert>): PSA's answer sets the grade, the card and narrows the art.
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

    /// A read waiting for the user to confirm (single mode, when the art isn't clear); `printing` is the best guess.
    struct Pending: Identifiable {
        let card: Card
        let grading: Grading?
        let printing: String
        /// What PSA says about the slab's cert, when it was looked up.
        var cert: CertInfo?
        var id: String { card.id }
    }

    @Environment(\.modelContext) private var modelContext
    @Environment(\.dismiss) private var dismiss
    @State private var mode: Mode = .single
    @State private var cards: [String: Card] = [:]
    @State private var stabilizer = ScanStabilizer(requiredReads: 2, clearFrames: 4)
    @State private var pending: Pending?
    @State private var tally: [TallyEntry] = []
    @State private var counter = 0
    @State private var notice: String?
    /// True while the art of a read card is being compared: the camera waits.
    @State private var resolving = false
    /// Camera access; nil until the user has answered.
    @State private var cameraAllowed: Bool?

    private var repository: CardRepository { SwiftDataCardRepository(modelContext: modelContext) }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Picker("Mode", selection: $mode) {
                        ForEach(Mode.allCases) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    Text((mode == .single
                          ? "Fit the card in the frame so its number (bottom right, e.g. OP05-119) is sharp. It's added in the art it shows; when the art isn't clear, you're asked."
                          : "Show the cards one after another, or put each on top of the last: each is added in the closest art, without asking, also when it's the same card again.")
                         + " Graded slabs are read from the label; PSA cert numbers are checked online.")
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
                cameraAllowed = await AVCaptureDevice.requestAccess(for: .video)
            }
            .task {
                let all = (try? repository.fetchAllCards()) ?? []
                cards = Dictionary(all.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
            }
        }
    }

    @ViewBuilder private var camera: some View {
        if cameraAllowed == nil {
            ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if cameraAllowed == true, ScanCamera.device != nil {
            CameraTextReader(paused: pending != nil || resolving, catalogIDs: Set(cards.keys)) { text, frame in
                handle(text, frame: frame)
            } onView: { view in
                if pending == nil { stabilizer.see(view) }
            }
                .overlay {
                    // The card guide (ArtMatch.guideInsetX / Y from the edges): the art is compared inside it.
                    GeometryReader { geo in
                        RoundedRectangle(cornerRadius: 12)
                            .stroke(.white.opacity(0.8), lineWidth: 2)
                            .frame(width: geo.size.width * (1 - 2 * ArtMatch.guideInsetX),
                                   height: geo.size.height * (1 - 2 * ArtMatch.guideInsetY))
                            .position(x: geo.size.width / 2, y: geo.size.height / 2)
                    }
                    .allowsHitTesting(false)
                }
        } else {
            ContentUnavailableView(
                "Camera unavailable",
                systemImage: "camera",
                description: Text("Scanning needs a device with a camera and camera access for LogPoseDeck. Allow it in Settings → LogPoseDeck → Camera.")
            )
        }
    }

    private func handle(_ text: String, frame: ScanFrame?) {
        guard pending == nil, !resolving else { return }
        let read = CardScan.confirmIDs(CardScan.matchCardIDs(text, catalogIDs: Set(cards.keys)), text: text) { cards[$0]?.name }
        let lastName = stabilizer.locked.flatMap { cards[$0]?.name }
        guard let id = stabilizer.push(read.ids, stillShown: CardScan.showsName(text, name: lastName), sure: read.sure),
              let readCard = cards[id] else { return }
        let slab = CardScan.parseSlabLabel(text)
        // Continuous mode goes on reading while the art is worked out.
        resolving = mode == .single
        Task {
            var card = readCard
            var grading = slab?.grading
            // A PSA slab: PSA's records give the grade, the card and the art's variety (CertLookup);
            // without them, the variety printed on the label narrows the art.
            var cert: CertInfo?
            if CertLookup.canLookUp(slab), let number = slab?.certNumber {
                cert = await CertLookupCache.lookUp(number)
            }
            if let cert {
                grading = CertLookup.grading(cert, reading: slab)
                if let certID = CertLookup.cardID(cert, catalogIDs: Set(cards.keys)), let certCard = cards[certID] { card = certCard }
            }
            let choice = CertLookup.printingChoice(id: card.id, variants: card.variants, rarities: card.variantRarities, info: cert, reading: slab)
            // Which art: compare the card in the guide with each printing's art (ArtMatch).
            // One printing needs no comparison; otherwise all arts are loaded at once.
            let artCard = card
            let downloads = choice.printings.count > 1
                ? choice.printings.map { p in Task { @MainActor in await ArtReferences.descriptor(artCard, printing: p) } }
                : []
            var refs: [ArtMatch.Reference] = []
            for (i, p) in choice.printings.enumerated() {
                refs.append(ArtMatch.Reference(printing: p, descriptor: downloads.isEmpty ? nil : await downloads[i].value))
            }
            let references = refs
            let isSlab = slab != nil
            // One printing left (PSA's variety settled it): pickArt is sure of it.
            let only = choice.printings.first
            let pick = await Task.detached {
                let scans = frame.map { f in
                    ArtMatch.scanDescriptors(
                        f.pixels,
                        rect: ArtMatch.guideRect(frameW: Double(f.pixels.width), frameH: Double(f.pixels.height), viewW: f.viewW, viewH: f.viewH),
                        slab: isSlab
                    )
                } ?? []
                return ArtMatch.pickArt(references, scans: scans)
            }.value
            // Sure of the art (or continuous mode, which never stops to ask): add it straight away.
            if pick.confident || mode == .continuous {
                add(card, printing: pick.printing ?? only ?? card.id, grading: grading)
            } else {
                pending = Pending(card: card, grading: grading, printing: pick.printing ?? only ?? card.id, cert: cert)
            }
            resolving = false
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
                    Section(scan.cert == nil ? "Slab label read" : "PSA cert checked") {
                        Text(grading.badge + (grading.certNumber.map { " · Cert \($0)" } ?? ""))
                        if let cert = scan.cert, !CertLookup.summary(cert).isEmpty {
                            Text(CertLookup.summary(cert)).font(.footnote).foregroundStyle(.secondary)
                        }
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
            .onAppear { if printing.isEmpty { printing = scan.printing } }
        }
    }

    private func add(_ grading: Grading?) {
        onAdd(printing.isEmpty ? scan.card.id : printing, grading)
        dismiss()
    }
}

/// Art descriptors of printings, downloaded once while the app runs.
@MainActor
private enum ArtReferences {
    private static var cache: [String: [Double]] = [:]

    /// The descriptor of a printing's art; nil when it can't be loaded.
    static func descriptor(_ card: Card, printing: String) async -> [Double]? {
        if let cached = cache[printing] { return cached }
        guard let string = card.printingImageURL(printing), let url = URL(string: string),
              // Scanning waits for the art: don't let a bad connection hold it up for long.
              let data = try? await URLSession.shared.data(for: URLRequest(url: url, timeoutInterval: 8)).0,
              let image = UIImage(data: data)?.cgImage,
              let pixels = ArtMatch.pixels(of: image, maxWidth: 240) else { return nil }
        let descriptor = ArtMatch.artDescriptor(pixels)
        cache[printing] = descriptor
        return descriptor
    }
}
