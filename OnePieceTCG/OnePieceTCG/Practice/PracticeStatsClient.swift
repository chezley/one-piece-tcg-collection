import Foundation

/// Sends a finished Practice round to the anonymous practice statistics (web/worker/practice.ts)
/// and returns the updated totals for its kind of hand. Ports: web/src/lib/practiceStats.ts and
/// android/app/src/main/java/com/chezley/onepiecetcg/data/remote/PracticeStatsClient.kt.
enum PracticeStatsClient {
    /// Nil when offline, rate limited or unavailable: the results screen then says so.
    static func send(bucket: String, kept: Bool, total: Int, session: URLSession = .shared) async -> Practice.Stats? {
        guard let url = URL(string: "/api/practice/result", relativeTo: Account.apiOrigin)?.absoluteURL else { return nil }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.timeoutInterval = 15
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        let body: [String: Any] = ["bucket": bucket, "choice": kept ? "keep" : "mulligan", "total": total]
        req.httpBody = try? JSONSerialization.data(withJSONObject: body)
        guard let (data, response) = try? await session.data(for: req),
              let status = (response as? HTTPURLResponse)?.statusCode, (200..<300).contains(status) else { return nil }
        return Practice.parseStats(data)
    }
}
