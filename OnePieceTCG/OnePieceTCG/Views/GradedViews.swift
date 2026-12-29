import SwiftUI
import SwiftData

// Graded copies (slabs): the badge, the card page's graded section and its
// editor, and Collection → Graded. Port of web/src/pages/GradedCopies.tsx,
// `GradeBadge` in web/src/components/ui.tsx and `GradedListView` in
// web/src/pages/CollectionPage.tsx — change them together.

/// A small slab-style badge: "PSA 10".
struct SlabBadge: View {
    let grading: Grading
    var small = false

    var body: some View {
        Text(grading.badge)
            .font(small ? .system(size: 8, weight: .heavy) : .caption.weight(.heavy))
            .lineLimit(1)
            .padding(.horizontal, small ? 2 : 6)
            .padding(.vertical, small ? 0 : 1)
            .foregroundStyle(grading.blackLabel ? Color(red: 0.91, green: 0.78, blue: 0.4) : Color(red: 0.61, green: 0.11, blue: 0.11))
            .background(
                RoundedRectangle(cornerRadius: 3)
                    .fill(grading.blackLabel ? AnyShapeStyle(Color.black) : AnyShapeStyle(LinearGradient(colors: [.white, Color(white: 0.88)], startPoint: .top, endPoint: .bottom)))
            )
            .overlay(RoundedRectangle(cornerRadius: 3).stroke(Color.gray.opacity(0.6), lineWidth: 0.5))
            .shadow(color: .black.opacity(0.3), radius: 1, y: 1)
            .accessibilityLabel(grading.label.map { "\(grading.badge), \($0)" } ?? grading.badge)
    }
}

/// A card image with the slab badge of a graded copy on top.
struct GradedThumbnail: View {
    let urlString: String?
    var width: CGFloat = 44
    let grading: Grading?

    var body: some View {
        CardThumbnail(urlString: urlString, width: width)
            .overlay(alignment: .top) {
                if let grading { SlabBadge(grading: grading, small: width < 80).padding(.top, width < 80 ? 2 : 8) }
            }
    }
}

/// Adds or edits a slab: company, grade, certification number.
struct GradingEditor: View {
    let title: String
    var initial: Grading? = nil
    /// Raw copies of the printing; when above 0, offers to grade one of them instead of adding a copy.
    var rawCopies = 0
    let onSave: (Grading, Bool) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var company: GradingCompany = .psa
    @State private var companyName = ""
    @State private var gradeText = "10"
    @State private var certNumber = ""
    @State private var blackLabel = false
    @State private var fromRaw = false

    private var grading: Grading? {
        Grading.parseGrade(gradeText).map {
            Grading(company: company, companyName: companyName, grade: $0, certNumber: certNumber, blackLabel: blackLabel)
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                Picker("Company", selection: $company) {
                    ForEach(GradingCompany.allCases) { Text($0.pickerTitle).tag($0) }
                }
                if company == .other {
                    TextField("Company name", text: $companyName)
                }
                HStack {
                    TextField("Grade", text: $gradeText).keyboardType(.decimalPad)
                    if let label = grading?.label { Text(label).foregroundStyle(.secondary) }
                }
                if grading == nil {
                    Text("Enter a grade from 1 to 10 (halves allowed, e.g. 9.5).").font(.footnote).foregroundStyle(.secondary)
                }
                TextField("Cert number (optional)", text: $certNumber)
                if company == .bgs && Grading.parseGrade(gradeText) == 10 {
                    Toggle("Black Label", isOn: $blackLabel)
                }
                if rawCopies > 0 {
                    Toggle("One of my raw copies", isOn: $fromRaw)
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        if let grading { onSave(grading, fromRaw) }
                        dismiss()
                    }
                    .disabled(grading == nil)
                }
            }
            .onAppear {
                guard let initial else { return }
                company = initial.company
                companyName = initial.companyName ?? ""
                gradeText = Grading.formatGradeNumber(initial.grade)
                certNumber = initial.certNumber ?? ""
                blackLabel = initial.blackLabel
            }
        }
    }
}

/// The card page's graded copies of one card; new slabs go to the printing shown.
struct GradedCopiesSection: View {
    let card: Card
    let printing: String
    let entries: [OwnedCard]
    let rawCopies: Int
    let repository: CardRepository
    let onChange: () -> Void
    /// A sheet of this section covers the page (its keyboard keys are off then).
    @Binding var isEditing: Bool

    @State private var adding = false
    @State private var editing: OwnedCard?

    var body: some View {
        Section {
            ForEach(entries) { entry in
                if let g = entry.grading {
                    HStack(spacing: 8) {
                        SlabBadge(grading: g)
                        Text([g.label, entry.printingID.map { card.printingLabel($0) }, g.certNumber.map { "Cert \($0)" },
                              entry.quantity > 1 ? "×\(entry.quantity)" : nil].compactMap { $0 }.joined(separator: " · "))
                            .font(.caption).foregroundStyle(.secondary)
                        Spacer()
                        Button("Edit") { editing = entry }.buttonStyle(.borderless)
                    }
                    .swipeActions {
                        Button("Remove", role: .destructive) {
                            try? repository.updateOwnedCard(entry, quantity: entry.quantity - 1)
                            onChange()
                        }
                    }
                }
            }
            Button {
                adding = true
            } label: {
                Label("Add graded copy", systemImage: "plus.rectangle.on.rectangle")
            }
        } header: {
            let count = entries.reduce(0) { $0 + $1.quantity }
            Text(count > 0 ? "Graded copies · \(count)" : "Graded copies")
        }
        .onChange(of: adding || editing != nil) { _, open in isEditing = open }
        .sheet(isPresented: $adding) {
            GradingEditor(title: "Add graded copy", rawCopies: rawCopies) { grading, fromRaw in
                if fromRaw { _ = try? repository.gradeRawCopy(card, grading: grading, printingID: printing) }
                else { _ = try? repository.addGradedCopy(card, grading: grading, printingID: printing) }
                onChange()
            }
        }
        .sheet(item: $editing) { entry in
            GradingEditor(title: "Edit graded copy", initial: entry.grading) { grading, _ in
                try? repository.editGrading(entry, to: grading)
                onChange()
            }
        }
    }
}

/// Collection → Graded: only the graded copies, with sorting and a company filter.
struct GradedCollectionView: View {
    let owned: [OwnedCard]
    let repository: CardRepository
    /// Opens a card's page on a printing, with the IDs of the cards listed (the page's ← / →).
    let onOpen: (Card, String, [String]) -> Void
    let onChange: () -> Void

    @State private var isSearching = false
    /// The row the arrow keys are on.
    @State private var markedRow: GradedCollection.Row.ID?
    @AppStorage("gradedSort") private var sort: GradedCollection.Sort = .grade
    @State private var company: GradingCompany?
    @State private var query = ""

    var body: some View {
        let slabs = owned.filter(\.isGraded).reduce(0) { $0 + $1.quantity }
        let rows = GradedCollection.rows(owned, query: query, sort: sort, company: company)
        let companies = GradingCompany.allCases.filter { c in owned.contains { $0.grading?.company == c } }
        let open = { (row: GradedCollection.Row) in
            onOpen(row.card, row.printing, CollectionList.cardIDs(rows.map(\.card.id)))
        }
        ScrollViewReader { proxy in
        List {
            if slabs == 0 {
                ContentUnavailableView(
                    "No graded cards yet",
                    systemImage: "rectangle.badge.checkmark",
                    description: Text("Open a card you own and choose Add graded copy to add a slab (PSA, BGS, CGC…).")
                )
            } else {
                Section {
                    Picker("Sort", selection: $sort) {
                        ForEach(GradedCollection.Sort.allCases) { Text($0.title).tag($0) }
                    }
                    if companies.count > 1 {
                        Picker("Company", selection: $company) {
                            Text("All").tag(GradingCompany?.none)
                            ForEach(companies) { Text($0.rawValue).tag(GradingCompany?.some($0)) }
                        }
                    }
                }
                Section {
                    ForEach(rows) { row in
                        HStack(spacing: 10) {
                            Button {
                                open(row)
                            } label: {
                                HStack(spacing: 10) {
                                    GradedThumbnail(urlString: row.card.printingImageURL(row.printing), width: 40, grading: row.grading)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(row.card.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                                        HStack(spacing: 4) {
                                            SlabBadge(grading: row.grading)
                                            Text(([row.grading.label, row.printing] + [row.grading.certNumber.map { "Cert \($0)" }])
                                                .compactMap { $0 }.joined(separator: " · "))
                                                .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                                        }
                                    }
                                    Spacer(minLength: 4)
                                }
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            if row.quantity > 1 {
                                Text("×\(row.quantity)").font(.body.monospacedDigit()).foregroundStyle(.secondary)
                            }
                        }
                        .keyCursor(markedRow == row.id)
                    }
                    .onDelete { offsets in
                        for index in offsets { try? repository.updateOwnedCard(rows[index].entry, quantity: rows[index].quantity - 1) }
                        onChange()
                    }
                } header: {
                    Text("\(slabs) graded \(slabs == 1 ? "card" : "cards")")
                }
                if rows.isEmpty {
                    Text("No graded cards match").foregroundStyle(.secondary)
                }
            }
        }
        // Keyboard: arrows mark a row, Return opens it, − removes a copy, ⌘F searches.
        .pageKeys([.up, .down, .left, .right, .open, .remove]) { key in
            let current = rows.firstIndex { $0.id == markedRow }
            switch key {
            case .open:
                if let current { open(rows[current]) }
            case .remove:
                guard let current else { return }
                try? repository.updateOwnedCard(rows[current].entry, quantity: rows[current].quantity - 1)
                onChange()
            default:
                guard let next = Shortcuts.nextItemIndex(count: rows.count, columns: 1, current: current, direction: key) else { return }
                markedRow = rows[next].id
                proxy.scrollTo(rows[next].id)
            }
        }
        }
        .searchShortcut { isSearching = true }
        .searchable(text: $query, isPresented: $isSearching, prompt: "Search graded cards")
    }
}
