import Foundation
import SwiftData

/// A card the user owns: a reference to a `Card` plus how many copies,
/// in what condition and printing, and when it was added to the collection.
/// Different conditions and printings (standard vs. alternate art) are
/// separate entries, like `OwnedCard` on the website.
@Model
final class OwnedCard {
    var card: Card?
    var quantity: Int
    var condition: CardCondition
    var dateAdded: Date
    /// Printing ID of an alternate art or reprint (`OP01-001_p1`). nil for
    /// the standard art, and for copies saved before printings were tracked.
    var printingID: String?

    init(card: Card, quantity: Int = 1, condition: CardCondition = .nearMint, dateAdded: Date = Date(),
         printingID: String? = nil) {
        self.card = card
        self.quantity = quantity
        self.condition = condition
        self.dateAdded = dateAdded
        self.printingID = printingID == card.id ? nil : printingID
    }

    /// The printing these copies are: `printingID`, or the card ID for the standard art.
    var printing: String { printingID ?? card?.id ?? "" }

    /// Whether these are copies of an alternate art or reprint rather than the standard art.
    var isAlternateArt: Bool { printingID != nil }
}
