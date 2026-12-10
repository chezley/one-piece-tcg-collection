import SwiftUI
import UIKit

/// Tells the user when their saved store couldn't be opened at launch and was
/// moved aside (`PersistenceController.open`), and lets them share the old
/// files. The website shows the same notice with a download button
/// (web/src/App.tsx `RecoveryNotice`).
struct DataRecoveryNotice: ViewModifier {
    let recovery: StoreRecovery?
    @State private var showAlert: Bool
    @State private var sharing = false

    init(recovery: StoreRecovery?) {
        self.recovery = recovery
        _showAlert = State(initialValue: recovery != nil)
    }

    func body(content: Content) -> some View {
        content
            .alert("We couldn't read your saved data", isPresented: $showAlert) {
                if let recovery, !recovery.movedFiles.isEmpty {
                    Button("Share saved data") { sharing = true }
                }
                Button("OK", role: .cancel) {}
            } message: {
                Text(recovery?.message ?? "")
            }
            .sheet(isPresented: $sharing) {
                ActivityView(items: recovery?.movedFiles ?? [])
            }
    }
}

extension View {
    func dataRecoveryNotice(_ recovery: StoreRecovery?) -> some View {
        modifier(DataRecoveryNotice(recovery: recovery))
    }
}

/// The system share sheet, for sharing the moved-aside store files.
private struct ActivityView: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
