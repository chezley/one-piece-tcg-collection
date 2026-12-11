import Foundation

// Standard rotation: Bandai's Block Number System. From April 1, 2026, Standard
// (Championships and official events) allows about three years of cards, picked
// by the block number printed in a card's lower right corner. Port of
// web/src/lib/rotation.ts, also ported to
// android/app/src/main/java/com/chezley/onepiecetcg/domain/Rotation.kt. Change
// the three together: rotation.test.ts checks every card number here matches the web.
//
// Sources (Bandai):
//  - https://en.onepiece-cardgame.com/topics/013.php: the system. Boosters 1–4
//    are block 1, 5–8 block 2 and so on. April 2026 – March 2027 allows blocks 2
//    to 5, April 2027 – March 2028 blocks 3 to 6: the oldest legal block moves up
//    by one every April 1.
//  - https://en.onepiece-cardgame.com/news/blockicon-card.html: card numbers
//    whose block Bandai changed. Super Parallel Rares (block "X") stay legal; a
//    short list is treated as block 4 whatever its printings say; a reprint with
//    a newer block number makes every printing of that card number legal (the
//    catalog already keeps a card's highest block, see tools/fetch_catalog.py).
//
// Each card's printed block comes from Rotation/blocks.json (written by
// tools/build_blocks.py from the catalog), registered with `setCardBlocks` when
// the app starts. A card without a known block number is legal.

enum Rotation {
    /// How Bandai's Block Number System works.
    static let url = "https://en.onepiece-cardgame.com/topics/013.php"
    /// Bandai's list of card numbers whose block changed.
    static let listURL = "https://en.onepiece-cardgame.com/news/blockicon-card.html"
    /// When Bandai last updated that list (YYYY-MM-DD).
    static let updated = "2026-11-20"

    /// The first rotation (YYYY-MM-DD): block 1 left Standard. Before it every block was legal.
    static let firstRotation = "2026-04-01"
    private static let firstRotationYear = 2026

    /// Super Parallel Rare card numbers (block "X"): legal in Standard whatever block their other printings carry.
    static let alwaysLegal: Set<String> = [
        "EB01-006", "EB02-061", "EB03-061", "EB04-044", "EB05-014", "OP01-016",
        "OP01-120", "OP02-013", "OP03-122", "OP04-083", "OP05-069", "OP05-074",
        "OP05-119", "OP06-118", "OP06-119", "OP07-051", "OP08-118", "OP09-004",
        "OP09-051", "OP09-093", "OP09-118", "OP09-119", "OP10-119", "OP11-118",
        "OP12-118", "OP13-118", "OP13-119", "OP13-120", "OP14-119", "OP15-118",
        "OP16-063", "OP16-065", "OP16-073", "OP17-005", "OP17-022", "OP17-062",
        "OP17-112", "OP17-118", "OP18-031", "OP18-065",
    ]

    /// Card numbers Bandai treats as a given block whatever their printings say (legal until March 31, 2029).
    static let fixedBlocks: [String: Int] = [
        "OP01-039": 4,
        "OP01-055": 4,
        "OP02-005": 4,
        "OP02-068": 4,
        "OP03-008": 4,
        "OP03-044": 4,
        "OP03-048": 4,
        "OP03-072": 4,
        "OP03-097": 4,
        "OP04-016": 4,
        "OP04-077": 4,
        "OP04-096": 4,
        "ST01-011": 4,
        "ST02-007": 4,
        "ST06-008": 4,
    ]

    /// The bundled block table (Rotation/blocks.json); not a catalog set file.
    static let resourceName = "blocks"

    private static let lock = NSLock()
    private static var printedBlocks: [String: Int] = [:]

    /// Registers each card's printed block (card number → block). Replaces what was there.
    static func setCardBlocks(_ blocks: [String: Int]) {
        lock.lock()
        defer { lock.unlock() }
        printedBlocks = blocks
    }

    private static func printedBlock(_ id: String) -> Int? {
        lock.lock()
        defer { lock.unlock() }
        return printedBlocks[id]
    }

    /// The block table bundled with the app; empty if it is missing or unreadable.
    static func bundledBlocks(bundle: Bundle = .main) -> [String: Int] {
        guard let url = bundle.url(forResource: resourceName, withExtension: "json", subdirectory: "Rotation")
            ?? bundle.url(forResource: resourceName, withExtension: "json"),
            let data = try? Data(contentsOf: url),
            let blocks = try? JSONDecoder().decode([String: Int].self, from: data)
        else { return [:] }
        return blocks
    }

    /// The oldest block legal in Standard on `today` (1 before the first
    /// rotation, 2 from April 1, 2026, 3 from April 1, 2027…).
    static func firstLegalBlock(on today: Date = Date(), calendar: Calendar = .current) -> Int {
        let parts = calendar.dateComponents([.year, .month], from: today)
        let year = parts.year ?? firstRotationYear
        let season = year - ((parts.month ?? 1) >= 4 ? 0 : 1) // The year the current Standard season began.
        return max(1, season - firstRotationYear + 2)
    }

    /// The date `block` left (or leaves) Standard, as "April 1, 2026".
    static func rotationDate(block: Int) -> String {
        "April 1, \(firstRotationYear + block - 1)"
    }

    /// The block Standard counts `id` as: Bandai's fixed block, else the printed one; `nil` for "X" and unknown cards.
    static func standardBlock(_ id: String) -> Int? {
        if alwaysLegal.contains(id) { return nil }
        return fixedBlocks[id] ?? printedBlock(id)
    }

    /// Whether `id` has rotated out of Standard on `today`.
    static func isRotatedOut(_ id: String, on today: Date = Date()) -> Bool {
        guard let block = standardBlock(id) else { return false }
        return block < firstLegalBlock(on: today)
    }
}
