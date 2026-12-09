import Foundation
import SwiftData

/// A single card in the catalog, e.g. "Monkey D. Luffy" (OP01-001).
@Model
final class Card {
    @Attribute(.unique) var id: String
    var name: String
    var setCode: String
    var cardNumber: String
    var rarity: String
    /// Play cost. `nil` for Leaders (they have `life` instead).
    var cost: Int?
    var power: Int?
    var attribute: String?
    /// Card category: "Leader", "Character", "Event" or "Stage".
    /// (Named `type` for backwards compatibility with the original schema.)
    var type: String?
    var imageURL: String?

    /// Colors joined with "/", e.g. "Red" or "Red/Green". Stored as one
    /// string so SwiftData predicates can filter on it; use `colors`.
    var colorsRaw: String = ""
    /// Leader life. `nil` for every other category.
    var life: Int?
    var counter: Int?
    /// Card traits ("Straw Hat Crew", "Supernovas", ...) joined with "/".
    var traitsRaw: String = ""
    var effect: String?
    var trigger: String?
    /// Alternate-art / reprint print IDs (`OP01-001_p1`, `OP01-001_r1`)
    /// joined with "/". See `Printings`; use `variants`.
    var variantsRaw: String = ""
    /// Products the card was released in ("OP-01", "PRB-01", "PROMO"), joined with "/".
    var productsRaw: String = ""
    /// Rarity code of each alt art ("OP01-016_p4=SP/…"); use `variantRarities`.
    var variantRaritiesRaw: String = ""
    /// Product each reprint was reprinted in ("OP01-120_r1=PRB-01/…"); use `reprintSets`.
    var reprintSetsRaw: String = ""

    init(
        id: String,
        name: String,
        setCode: String,
        cardNumber: String,
        rarity: String,
        cost: Int? = nil,
        power: Int? = nil,
        attribute: String? = nil,
        type: String? = nil,
        imageURL: String? = nil,
        colors: [String] = [],
        life: Int? = nil,
        counter: Int? = nil,
        traits: [String] = [],
        effect: String? = nil,
        trigger: String? = nil,
        variants: [String] = [],
        products: [String] = [],
        variantRarities: [String: String] = [:],
        reprintSets: [String: String] = [:]
    ) {
        self.id = id
        self.name = name
        self.setCode = setCode
        self.cardNumber = cardNumber
        self.rarity = rarity
        self.cost = cost
        self.power = power
        self.attribute = attribute
        self.type = type
        self.imageURL = imageURL
        self.colorsRaw = colors.joined(separator: "/")
        self.life = life
        self.counter = counter
        self.traitsRaw = traits.joined(separator: "/")
        self.effect = effect
        self.trigger = trigger
        self.variantsRaw = variants.joined(separator: "/")
        self.productsRaw = products.joined(separator: "/")
        self.variantRaritiesRaw = Printings.encodeRarities(variantRarities)
        self.reprintSetsRaw = Printings.encodeRarities(reprintSets)
    }

    var colors: [String] {
        colorsRaw.split(separator: "/").map(String.init)
    }

    var traits: [String] {
        traitsRaw.split(separator: "/").map(String.init)
    }

    var variants: [String] {
        variantsRaw.split(separator: "/").map(String.init)
    }

    /// Rarity code of each alt art (`OP01-016_p4` → "SP"): SP, TR, JDG, STP,
    /// PRE, CS, UP, MR (manga rare, also on manga reprints `_rN`), or the
    /// card's own rarity for a plain parallel.
    var variantRarities: [String: String] {
        Printings.decodeRarities(variantRaritiesRaw)
    }

    /// Product each reprint was reprinted in (`OP01-120_r1` → "PRB-01").
    var reprintSets: [String: String] {
        Printings.decodeRarities(reprintSetsRaw)
    }

    /// "SP", "UP 2", "SR Alt Art", "PRB-01 Reprint", "Standard"… See `Printings.label`.
    func printingLabel(_ printingID: String) -> String {
        Printings.label(printingID, id: id, variants: variants, rarities: variantRarities, reprintSets: reprintSets)
    }

    /// "Special Rare (SP)" etc. See `Printings.title`.
    func printingTitle(_ printingID: String) -> String {
        Printings.title(printingID, id: id, variants: variants, rarities: variantRarities, reprintSets: reprintSets)
    }

    var products: [String] {
        productsRaw.split(separator: "/").map(String.init)
    }

    /// Display names for rarity codes. Same as `RARITY_LABELS` in web/src/lib/search.ts.
    static let rarityLabels: [String: String] = [
        "L": "Leader", "C": "Common", "UC": "Uncommon", "R": "Rare", "SR": "Super Rare",
        "SEC": "Secret Rare", "SP CARD": "Special", "TR": "Treasure Rare", "P": "Promo",
    ]

    var rarityLabel: String { Card.rarityLabels[rarity] ?? rarity }

    /// Standard art first, then the alternate arts and reprints.
    var printings: [String] {
        Printings.printings(id: id, variants: variants)
    }

    /// Image of one printing (`id` for the standard art).
    func printingImageURL(_ printingID: String) -> String? {
        Printings.imageURL(standard: imageURL, cardID: id, printingID: printingID)
    }

    var category: CardCategory? {
        type.flatMap(CardCategory.init(rawValue:))
    }

    var isLeader: Bool { category == .leader }

    /// Value-type snapshot used by the (SwiftData-free) deck rules.
    var deckCard: DeckCard {
        DeckCard(id: id, category: category, colors: colors, effect: effect, cost: cost, traits: traits)
    }
}
