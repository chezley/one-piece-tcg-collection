import Combine
import SwiftUI
import UIKit

/// What the screens' hardware-keyboard keys need to know about the app: whether
/// a text field is being edited (single keys never fire while typing), whether
/// the cheat sheet covers the screen, and which screen ⌘F searches.
@MainActor
final class KeyboardState: ObservableObject {
    static let shared = KeyboardState()

    @Published private(set) var isTyping = false
    /// The cheat sheet is open (RootTabView): the screen under it doesn't get keys.
    @Published var isCovered = false
    /// Set when ⌘F opens Browse, which focuses its search field once it shows.
    @Published var searchOnBrowse = false

    private var searches: [(id: UUID, run: () -> Void)] = []
    private var observers: Set<AnyCancellable> = []

    init() {
        let center = NotificationCenter.default
        for name in [UITextField.textDidBeginEditingNotification, UITextView.textDidBeginEditingNotification] {
            center.publisher(for: name).receive(on: RunLoop.main)
                .sink { [weak self] _ in self?.isTyping = true }.store(in: &observers)
        }
        for name in [UITextField.textDidEndEditingNotification, UITextView.textDidEndEditingNotification] {
            center.publisher(for: name).receive(on: RunLoop.main)
                .sink { [weak self] _ in self?.isTyping = false }.store(in: &observers)
        }
    }

    func addSearch(_ id: UUID, run: @escaping () -> Void) {
        removeSearch(id)
        searches.append((id, run))
    }

    func removeSearch(_ id: UUID) {
        searches.removeAll { $0.id == id }
    }

    /// ⌘F: puts the cursor in the visible screen's search field. False on a
    /// screen without one (RootTabView then opens Browse's).
    func search() -> Bool {
        guard let last = searches.last else { return false }
        last.run()
        return true
    }
}

extension View {
    /// A screen's own hardware-keyboard keys (`Shortcuts.PageKey`), while it is
    /// on screen and nothing is being typed. Turn them off (`enabled`) while a
    /// sheet covers the screen. Like the website's `usePageKeys`
    /// (`web/src/components/Shortcuts.tsx`) and Android's `PageKeys`.
    func pageKeys(_ keys: [Shortcuts.PageKey], enabled: Bool = true,
                  perform action: @escaping (Shortcuts.PageKey) -> Void) -> some View {
        modifier(PageKeysModifier(keys: keys, enabled: enabled, action: action))
    }

    /// ⌘F while this screen is shown: `action` puts the cursor in its search field.
    func searchShortcut(perform action: @escaping () -> Void) -> some View {
        modifier(SearchShortcutModifier(action: action))
    }

    /// The ring around the card the arrow keys are on.
    func keyCursor(_ on: Bool) -> some View {
        overlay {
            if on {
                RoundedRectangle(cornerRadius: 8, style: .continuous)
                    .strokeBorder(Color.accentColor, lineWidth: 3)
                    .padding(-4)
                    .allowsHitTesting(false)
            }
        }
    }

    /// Reports the view's width, for the number of columns of an adaptive grid.
    func readWidth(_ width: Binding<CGFloat>) -> some View {
        background {
            GeometryReader { geo in
                Color.clear
                    .onAppear { width.wrappedValue = geo.size.width }
                    .onChange(of: geo.size.width) { _, new in width.wrappedValue = new }
            }
        }
    }
}

/// Invisible buttons with the keys as their shortcuts, as `ShortcutKeys` does for the tabs.
private struct PageKeysModifier: ViewModifier {
    let keys: [Shortcuts.PageKey]
    let enabled: Bool
    let action: (Shortcuts.PageKey) -> Void

    @AppStorage(Shortcuts.enabledKey) private var shortcutsOn = true
    @ObservedObject private var keyboard: KeyboardState
    @State private var isVisible = false

    init(keys: [Shortcuts.PageKey], enabled: Bool, action: @escaping (Shortcuts.PageKey) -> Void) {
        self.keys = keys
        self.enabled = enabled
        self.action = action
        _keyboard = ObservedObject(wrappedValue: KeyboardState.shared)
    }

    private var isActive: Bool {
        shortcutsOn && enabled && isVisible && !keyboard.isTyping && !keyboard.isCovered
    }

    func body(content: Content) -> some View {
        content
            .background {
                if isActive {
                    ZStack {
                        ForEach(keys.flatMap(KeyBinding.bindings)) { binding in
                            Button(binding.key.title) { action(binding.key) }
                                .keyboardShortcut(binding.equivalent, modifiers: binding.modifiers)
                        }
                    }
                    .opacity(0)
                    .frame(width: 0, height: 0)
                    .allowsHitTesting(false)
                    .accessibilityHidden(true)
                }
            }
            .onAppear { isVisible = true }
            .onDisappear { isVisible = false }
    }
}

/// One key press for a page key; + has several (with and without Shift, by keyboard layout).
private struct KeyBinding: Identifiable {
    let id: String
    let key: Shortcuts.PageKey
    let equivalent: KeyEquivalent
    var modifiers: EventModifiers = []

    static func bindings(for key: Shortcuts.PageKey) -> [KeyBinding] {
        func one(_ equivalent: KeyEquivalent) -> [KeyBinding] {
            [KeyBinding(id: key.rawValue, key: key, equivalent: equivalent)]
        }
        switch key {
        case .up: return one(.upArrow)
        case .down: return one(.downArrow)
        case .left: return one(.leftArrow)
        case .right: return one(.rightArrow)
        case .open: return one(.return)
        case .remove: return one("-")
        case .home: return one(.home)
        case .end: return one(.end)
        case .testHand: return one("h")
        case .newHand: return one("n")
        case .add:
            return [
                KeyBinding(id: "add", key: key, equivalent: "+"),
                KeyBinding(id: "add-shift", key: key, equivalent: "+", modifiers: .shift),
                KeyBinding(id: "add-equals", key: key, equivalent: "="),
            ]
        }
    }
}

private struct SearchShortcutModifier: ViewModifier {
    let action: () -> Void
    @State private var id = UUID()

    init(action: @escaping () -> Void) {
        self.action = action
    }

    func body(content: Content) -> some View {
        content
            .onAppear { KeyboardState.shared.addSearch(id, run: action) }
            .onDisappear { KeyboardState.shared.removeSearch(id) }
    }
}
