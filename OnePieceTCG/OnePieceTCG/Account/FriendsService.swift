import Foundation
import SwiftUI

/// The app's side of Friends (ticket #191): talks to /api/friends/* (`web/worker/friends.ts`) with
/// the signed-in session token. Port of the website's `web/src/state/friends.ts`; the logic is
/// `Friends.swift`. The friends list is also kept in UserDefaults (`friends.v1`) so My games can
/// name friends while offline.
@MainActor
final class FriendsStore: ObservableObject {
    static let shared = FriendsStore()
    static let cacheKey = "friends.v1"

    enum Status: Equatable {
        case loading
        /// Signed out, or accounts are off: Friends needs an account.
        case signedOut
        case ready(FriendsOverview)
        case failed(String)
    }

    @Published private(set) var status: Status = .loading
    /// The server's list, else the last one seen (offline).
    @Published private(set) var friends: [Friend]

    private let base: URL
    private let session: URLSession
    private let defaults: UserDefaults

    init(base: URL = Account.apiOrigin, session: URLSession = .shared, defaults: UserDefaults = .standard) {
        self.base = base
        self.session = session
        self.defaults = defaults
        friends = defaults.data(forKey: Self.cacheKey).flatMap { try? JSONDecoder().decode([Friend].self, from: $0) } ?? []
    }

    var overview: FriendsOverview? {
        if case .ready(let overview) = status { return overview }
        return nil
    }

    func reload() async {
        guard SessionKeychain.load() != nil else {
            setSignedOut()
            return
        }
        do {
            let overview: FriendsOverview = try await request("/api/friends")
            status = .ready(overview)
            cache(overview.friends)
        } catch let error as AccountStore.APIError where error.status == 401 || error.code == "unavailable" {
            setSignedOut()
        } catch let error as AccountStore.APIError {
            status = .failed(error.code)
        } catch {
            status = .failed("offline")
        }
    }

    /// Adds the player whose code this is. Returns a message to show.
    func add(code: String) async -> String {
        await run {
            struct Added: Decodable { let friend: Friend }
            let added: Added = try await self.request("/api/friends", method: "POST", body: ["code": code])
            return "\(Friends.name(added.friend)) is now your friend."
        }
    }

    func remove(_ friend: Friend) async -> String? {
        do {
            _ = try await requestData("/api/friends/\(friend.id)", method: "DELETE")
            await reload()
            return nil
        } catch {
            return Self.message(error)
        }
    }

    func setName(_ name: String) async -> String {
        await run {
            let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
            _ = try await self.requestData("/api/friends/name", method: "PUT", body: ["name": trimmed.isEmpty ? NSNull() : trimmed])
            return "Name saved."
        }
    }

    func newCode() async -> String {
        await run {
            _ = try await self.requestData("/api/friends/code", method: "POST")
            return "You have a new friend code."
        }
    }

    /// The friend's synced games against you.
    func games(of friend: Friend) async throws -> [FriendGame] {
        struct Games: Decodable { let games: [FriendGame] }
        let response: Games = try await request("/api/friends/\(friend.id)/games")
        return response.games
    }

    static func message(_ error: Error) -> String {
        Friends.errorMessage((error as? AccountStore.APIError)?.code ?? "failed")
    }

    private func run(_ action: @MainActor () async throws -> String) async -> String {
        do {
            let message = try await action()
            await reload()
            return message
        } catch {
            return Self.message(error)
        }
    }

    private func setSignedOut() {
        status = .signedOut
        cache([])
    }

    private func cache(_ list: [Friend]) {
        friends = list
        if let data = try? JSONEncoder().encode(list) { defaults.set(data, forKey: Self.cacheKey) }
    }

    private func requestData(_ path: String, method: String = "GET", body: [String: Any]? = nil) async throws -> Data {
        var req = URLRequest(url: URL(string: path, relativeTo: base)!.absoluteURL)
        req.httpMethod = method
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        if let token = SessionKeychain.load() { req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let body {
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let (data, response) = try await session.data(for: req)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else {
            let code = (try? JSONDecoder().decode([String: String].self, from: data))?["error"] ?? "failed"
            throw AccountStore.APIError(code: code, status: status)
        }
        return data
    }

    private func request<T: Decodable>(_ path: String, method: String = "GET", body: [String: Any]? = nil) async throws -> T {
        try JSONDecoder().decode(T.self, from: try await requestData(path, method: method, body: body))
    }
}
