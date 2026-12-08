import Foundation

/// App name, unofficial-app disclaimer, data sources and credits, and the privacy policy.
/// Port of `web/src/lib/legal.ts`. Change them together: `web/src/lib/legal.test.ts` checks that
/// this file has exactly the same strings, word for word, and `LegalTests` mirrors its cases.
///
/// Keep the strings free of double quotes and backslashes (and keep them out of comments here
/// too), so they read the same in both languages and the web test can find them.
enum Legal {
    static let appName = "LogPoseDeck"

    /// Shown in Settings, About and on the data sources page.
    static let disclaimer = "LogPoseDeck is an unofficial, fan-made app. It is not produced, endorsed or supported by, or affiliated with, Bandai, Bandai Namco, Shueisha, Toei Animation or Eiichiro Oda. One Piece, the One Piece Card Game, and all card images and card text are trademarks and copyright of their respective owners and are used here for informational purposes only."

    /// Bandai's own copyright line, as printed on the official card game site.
    static let copyright = "©Eiichiro Oda/Shueisha, Toei Animation"

    /// Where to reach us: questions, privacy requests and takedown requests.
    static let contactURL = URL(string: "https://github.com/chezley/one-piece-tcg-collection/issues")!

    /// Shown under the disclaimer: how a rights holder gets content removed.
    static let takedown = "If you own rights in something shown here and want it changed or removed, contact us and we will do so promptly."

    /// Every source the app's data comes from, in the order the data sources page lists them.
    static let dataSources: [DataSource] = [
        DataSource(
            id: "bandai",
            name: "One Piece Card Game official site (Bandai)",
            url: URL(string: "https://en.onepiece-cardgame.com/")!,
            provides: "Card list, card images and text, set and product information, and upcoming-set reveals."
        ),
        DataSource(
            id: "bandai-tcg-plus",
            name: "Bandai TCG+",
            url: URL(string: "https://www.bandai-tcg-plus.com/")!,
            provides: "Official event results, including events in Japan."
        ),
        DataSource(
            id: "limitless",
            name: "Limitless TCG",
            url: URL(string: "https://onepiece.limitlesstcg.com/")!,
            provides: "Tournament results, decklists, play rates and matchups (including OPTCGSim events), and which Cardmarket product matches each card art."
        ),
        DataSource(
            id: "optcg-gg",
            name: "OPTCG.GG",
            url: URL(string: "https://www.optcg.gg/")!,
            provides: "Results of Regionals and other big events, and unofficial spoilers (marked via OPTCG.GG)."
        ),
        DataSource(
            id: "optcgapi",
            name: "OPTCG API by DomoSlime",
            url: URL(string: "https://optcgapi.com/")!,
            provides: "Alternate-art printings and TCGplayer prices for each card."
        ),
        DataSource(
            id: "tcgplayer",
            name: "TCGplayer",
            url: URL(string: "https://www.tcgplayer.com/")!,
            provides: "Card prices in US dollars and Quick buy."
        ),
        DataSource(
            id: "cardmarket",
            name: "Cardmarket",
            url: URL(string: "https://www.cardmarket.com/")!,
            provides: "Card prices in euros (from its public price guide) and Quick buy."
        ),
        DataSource(
            id: "x",
            name: "X",
            url: URL(string: "https://x.com/")!,
            provides: "Decklists players post publicly, counted in play rates."
        ),
    ]

    /// Short credit lines shown on the pages that show each kind of data.
    enum Credits {
        static let catalog = "Card data and images from the One Piece Card Game official site. ©Eiichiro Oda/Shueisha, Toei Animation"
        static let tournaments = "Tournament data from Limitless TCG, OPTCG.GG and Bandai TCG+."
        static let playRates = "Play rates and matchups from Limitless TCG (tournaments and OPTCGSim) and decklists posted on X."
        static let spoilers = "Spoilers from the One Piece Card Game official site and OPTCG.GG."
        static let pricesTcgplayer = "Prices from TCGplayer via OPTCG API."
        static let pricesCardmarket = "Prices from Cardmarket and TCGplayer."
    }

    /// Date the privacy policy last changed (YYYY-MM-DD). Update it with every change below.
    static let privacyUpdated = "2026-12-03"

    /// The privacy policy, in plain language. Add a section (and update privacyUpdated and the
    /// App Store privacy answers in OnePieceTCG/README.md) before shipping anything that collects
    /// data: accounts, sync, analytics, ads or payments.
    static let privacyPolicy: [PolicySection] = [
        PolicySection(title: "The short version", paragraphs: [
            "LogPoseDeck has no accounts, no analytics, no ads and no tracking. Your collection, decks and settings stay on your device. We do not collect, sell or share any personal data.",
        ]),
        PolicySection(title: "What is stored, and where", paragraphs: [
            "Your collection, decks and settings are saved only on your device: in your browser storage on the website, and in the app on iOS. They are never sent to us.",
            "Backup files you export are yours. They are saved wherever you choose, and we never see them.",
            "You can delete everything at any time with Settings → Delete all data. On iOS, deleting the app also deletes its data.",
        ]),
        PolicySection(title: "What the app downloads", paragraphs: [
            "The app downloads the card catalog, card images, prices, play rates, tournament results and spoilers from our website. These requests contain no personal data about you.",
        ]),
        PolicySection(title: "Hosting", paragraphs: [
            "The website is hosted on Cloudflare. Like any web host, Cloudflare processes technical data such as your IP address and browser type to deliver the site and protect it from attacks, and may keep it briefly in security logs. We do not use it to identify or profile you. Cloudflare’s privacy policy applies: https://www.cloudflare.com/privacypolicy/",
        ]),
        PolicySection(title: "Links to other sites", paragraphs: [
            "Buy and Quick buy links open Cardmarket or TCGplayer, and other links open sites such as Limitless TCG, OPTCG.GG and the official One Piece Card Game site. Those sites have their own privacy policies, which apply once you are there. Some marketplace links may be affiliate links.",
        ]),
        PolicySection(title: "Children", paragraphs: [
            "LogPoseDeck collects no personal data from anyone, including children.",
        ]),
        PolicySection(title: "Contact", paragraphs: [
            "Questions about privacy, or anything else: https://github.com/chezley/one-piece-tcg-collection/issues",
        ]),
        PolicySection(title: "Changes", paragraphs: [
            "If the app ever starts to collect data, for example to sync your collection with an account, this policy will be updated first and will say what is collected, why, how long it is kept and how to delete it. The date at the top shows when it last changed.",
        ]),
    ]
}

/// One source of the app's data, with a link.
struct DataSource: Identifiable, Hashable {
    let id: String
    let name: String
    let url: URL
    /// What the app uses it for.
    let provides: String
}

/// One section of the privacy policy.
struct PolicySection: Identifiable, Hashable {
    let title: String
    let paragraphs: [String]

    var id: String { title }
}
