import Foundation
import Combine

/// Links from the website that open a screen of the app (Universal Links: the
/// Associated Domains entitlement in OnePieceTCG.entitlements, and the site's
/// /.well-known/apple-app-site-association from web/worker/appLinks.ts). Today:
/// https://logposedeck.com/scan, the QR code on the website's Collection → Scan,
/// opens the scanner; https://logposedeck.com/friend/<CODE>, an invite link or friend QR code
/// (ticket #214), opens Add friend with the code filled in. Same as android/.../navigation/AppLinks.kt.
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

    /// The friend code of a friend link (https://logposedeck.com/friend/<CODE>), else nil.
    nonisolated static func friendCode(_ url: URL) -> String? {
        guard url.scheme == "https", let host = url.host?.lowercased(), hosts.contains(host) else { return nil }
        let parts = url.path.split(separator: "/")
        guard parts.count == 2, parts[0] == "friend" else { return nil }
        return Friends.parseCode(String(parts[1]))
    }

    /// True while the scanner should be shown (Collection presents it).
    @Published var scannerOpen = false
    /// The code of a friend link the app was opened with, until Add friend shows it (My games).
    @Published var friendCode: String?

    /// Handles a link the app was opened with; returns whether it was one of ours.
    @discardableResult
    func handle(_ url: URL) -> Bool {
        if let code = Self.friendCode(url) {
            friendCode = code
            return true
        }
        guard Self.isScanLink(url) else { return false }
        scannerOpen = true
        return true
    }
}
