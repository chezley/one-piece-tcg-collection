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
    // The grading of a graded copy (a slab), stored flat (SchemaV2, Migration.swift);
    // use `grading`. All nil for raw copies and in stores from before grading.
    var gradingCompany: String?
    var gradingCompanyName: String?
    var grade: Double?
    var certNumber: String?
    var blackLabel: Bool?

    init(card: Card, quantity: Int = 1, condition: CardCondition = .nearMint, dateAdded: Date = Date(),
         printingID: String? = nil, grading: Grading? = nil) {
        self.card = card
        self.quantity = quantity
        self.condition = condition
        self.dateAdded = dateAdded
        self.printingID = printingID == card.id ? nil : printingID
        self.gradingCompany = nil
        self.gradingCompanyName = nil
        self.grade = nil
        self.certNumber = nil
        self.blackLabel = nil
        self.grading = grading
    }

    /// Set for a graded copy (a slab). A graded copy is its own entry and never
    /// merges with raw copies. Same as `OwnedCard.grading` on the website.
    var grading: Grading? {
        get {
            guard let raw = gradingCompany, let company = GradingCompany(rawValue: raw), let grade else { return nil }
            return Grading(company: company, companyName: gradingCompanyName, grade: grade,
                           certNumber: certNumber, blackLabel: blackLabel ?? false)
        }
        set {
            let g = newValue.flatMap { $0.normalized() }
            gradingCompany = g?.company.rawValue
            gradingCompanyName = g?.companyName
            grade = g?.grade
            certNumber = g?.certNumber
            blackLabel = g?.blackLabel == true ? true : nil
        }
    }

    var isGraded: Bool { gradingCompany != nil }

    /// The printing these copies are: `printingID`, or the card ID for the standard art.
    var printing: String { printingID ?? card?.id ?? "" }

    /// Whether these are copies of an alternate art or reprint rather than the standard art.
    var isAlternateArt: Bool { printingID != nil }
}
