import Foundation

// Per-leader card play rates computed by `tools/fetch_playrates.py` from
// tournament decklists on Limitless TCG, split into OPTCGSim-hosted events
// ("optcgsim") and all other events ("tournament"). Foundation-only.

struct CardPlayRate: Codable, Equatable {
    /// Share (0...1) of this leader's decklists running at least one copy.
    let rate: Double
    /// Average copies in the decklists that run it.
    let avgCopies: Double
    /// Rate among non-OPTCGSim tournament lists (`nil` if none for this leader).
    let tournamentRate: Double?
    /// Rate among OPTCGSim tournament lists (`nil` if none for this leader).
    let simRate: Double?
}

struct LeaderPlayRates: Codable, Equatable {
    let decks: Int
    let tournamentDecks: Int
    let simDecks: Int
    let cards: [String: CardPlayRate]
}

struct PlayRateSourceStats: Codable, Equatable {
    let events: Int
    let decks: Int
}

struct PlayRateDataset: Codable, Equatable {
    let generatedAt: String
    let windowDays: Int
    let from: String
    let to: String
    let sources: [String: PlayRateSourceStats]
    let leaders: [String: LeaderPlayRates]

    static let empty = PlayRateDataset(generatedAt: "", windowDays: 0, from: "", to: "", sources: [:], leaders: [:])
}

/// Read-only lookup over a `PlayRateDataset`.
struct PlayRateStore {
    static let resourceName = "playrates"

    let dataset: PlayRateDataset

    init(dataset: PlayRateDataset) {
        self.dataset = dataset
    }

    init(data: Data) throws {
        self.dataset = try JSONDecoder().decode(PlayRateDataset.self, from: data)
    }

    /// Loads the bundled `playrates.json`; an empty store if it's missing
    /// or unreadable, so the deck builder still works without stats.
    static func bundled(_ bundle: Bundle = .main) -> PlayRateStore {
        guard let url = bundle.url(forResource: resourceName, withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let store = try? PlayRateStore(data: data) else {
            return PlayRateStore(dataset: .empty)
        }
        return store
    }

    func leader(_ leaderID: String) -> LeaderPlayRates? {
        dataset.leaders[leaderID]
    }

    func playRate(of cardID: String, with leaderID: String) -> CardPlayRate? {
        dataset.leaders[leaderID]?.cards[cardID]
    }

    /// Number of sampled decklists for a leader (0 if none).
    func sampleSize(for leaderID: String) -> Int {
        dataset.leaders[leaderID]?.decks ?? 0
    }

    /// Sorts card IDs by play rate with `leaderID`, highest first. Cards
    /// without data sort last; ties break on average copies, then card ID,
    /// so the order is deterministic.
    func sortedByPlayRate(_ cardIDs: [String], leaderID: String) -> [String] {
        let cards = dataset.leaders[leaderID]?.cards ?? [:]
        return cardIDs.sorted { lhs, rhs in
            let l = cards[lhs], r = cards[rhs]
            let lr = l?.rate ?? -1, rr = r?.rate ?? -1
            if lr != rr { return lr > rr }
            let lc = l?.avgCopies ?? 0, rc = r?.avgCopies ?? 0
            if lc != rc { return lc > rc }
            return lhs < rhs
        }
    }
}
