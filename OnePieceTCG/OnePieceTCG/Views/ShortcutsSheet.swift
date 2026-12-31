import SwiftUI

/// The keyboard shortcuts cheat sheet (⌘/ or Settings → Keyboard). Frosted
/// "liquid glass" cards on a material sheet, like the website's cheat sheet
/// (`web/src/components/Shortcuts.tsx`); the catalog is `Shortcuts`.
struct ShortcutsSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""

    private var groups: [ShortcutGroup] { Shortcuts.filter(Shortcuts.groups(), query: query) }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    Text("With a keyboard, press ⌘/ anywhere to bring this back. Hold ⌘ to see them all.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                    ForEach(groups) { group in
                        ShortcutGroupCard(group: group)
                    }
                    if groups.isEmpty {
                        Text("No shortcuts match “\(query.trimmingCharacters(in: .whitespaces))”.")
                            .foregroundStyle(.secondary)
                    }
                }
                .padding()
            }
            .searchable(text: $query, prompt: "Filter shortcuts")
            .navigationTitle("Keyboard shortcuts")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") { dismiss() }
                        .keyboardShortcut(.cancelAction)
                }
            }
        }
        .presentationBackground(.ultraThinMaterial)
    }
}

private struct ShortcutGroupCard: View {
    let group: ShortcutGroup

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                Circle()
                    .fill(group.current ? Color.pink : Color.secondary)
                    .frame(width: 6, height: 6)
                Text(group.title.uppercased())
                    .font(.caption.monospaced().weight(.semibold))
                    .tracking(1.2)
                    .foregroundStyle(group.current ? Color.pink : Color.secondary)
            }
            .padding(.bottom, 6)
            .accessibilityAddTraits(.isHeader)
            ForEach(Array(group.shortcuts.enumerated()), id: \.offset) { index, shortcut in
                if index > 0 { Divider().opacity(0.5) }
                HStack(spacing: 12) {
                    Text(shortcut.label)
                    Spacer(minLength: 8)
                    HStack(spacing: 4) {
                        ForEach(Array(shortcut.keys.enumerated()), id: \.offset) { _, key in
                            if Shortcuts.keyWords.contains(key) {
                                Text(key).font(.caption).foregroundStyle(.secondary)
                            } else {
                                KeyCap(key: key)
                            }
                        }
                    }
                }
                .frame(minHeight: 36)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(shortcut.label): \(shortcut.keys.joined(separator: " "))")
            }
        }
        .padding(14)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(group.current ? Color.pink.opacity(0.45) : Color.white.opacity(0.18), lineWidth: 1)
        )
    }
}

private struct KeyCap: View {
    let key: String

    var body: some View {
        Text(key)
            .font(.caption.monospaced().weight(.semibold))
            .padding(.horizontal, 7)
            .frame(minWidth: 26, minHeight: 26)
            .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 9, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 9, style: .continuous)
                    .strokeBorder(Color.white.opacity(0.25), lineWidth: 1)
            )
            .shadow(color: .black.opacity(0.15), radius: 3, y: 2)
    }
}

/// Invisible buttons that give the tab bar its ⌘1–⌘7, ⌘F and ⌘/ shortcuts (iPadOS
/// lists them, by title, while ⌘ is held).
struct ShortcutKeys: View {
    let onTab: (Int) -> Void
    let onSearch: () -> Void
    let onShowShortcuts: () -> Void

    var body: some View {
        ZStack {
            ForEach(Array(Shortcuts.tabs.enumerated()), id: \.offset) { index, title in
                Button(title) { onTab(index) }
                    .keyboardShortcut(KeyEquivalent(Character("\(index + 1)")), modifiers: .command)
            }
            Button("Search", action: onSearch)
                .keyboardShortcut("f", modifiers: .command)
            Button("Keyboard shortcuts", action: onShowShortcuts)
                .keyboardShortcut("/", modifiers: .command)
        }
        .opacity(0)
        .frame(width: 0, height: 0)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

#Preview {
    Text("Preview").sheet(isPresented: .constant(true)) { ShortcutsSheet() }
}
