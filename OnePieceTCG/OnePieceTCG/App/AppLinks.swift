import Foundation
import Combine

/// Links from the website that open a screen of the app (Universal Links: the
/// Associated Domains entitlement in OnePieceTCG.entitlements, and the site's
/// /.well-known/apple-app-site-association from web/worker/appLinks.ts). Today:
/// https://logposedeck.com/scan, the QR code on the website's Collection → Scan,
/// opens the scanner. Same as android/.../navigation/AppLinks.kt.
@MainActor
final class AppLinks: ObservableObject {
    static let shared = AppLinks()

    /// Hosts the app handles links for.
    nonisolated static let hosts: Set<String> = ["logposedeck.com", "www.logposedeck.com"]

    /// Whether a link opens the scanner: https://logposedeck.com/scan (trailing slash and query allowed).
    nonisolated static func isScanLink(_ url: URL) -> Bool {
        guard url.scheme == "https", let host = url.host?.lowercased(), hosts.contains(host) else { return false }
        var path = url.path
        while path.count > 1 && path.hasSuffix("/") { path.removeLast() }
        return path == "/scan"
    }

    /// True while the scanner should be shown (Collection presents it).
    @Published var scannerOpen = false

    /// Handles a link the app was opened with; returns whether it was one of ours.
    @discardableResult
    func handle(_ url: URL) -> Bool {
        guard Self.isScanLink(url) else { return false }
        scannerOpen = true
        return true
    }
}
