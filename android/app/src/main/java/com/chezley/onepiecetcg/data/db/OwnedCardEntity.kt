package com.chezley.onepiecetcg.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.data.model.OwnedCard
import com.chezley.onepiecetcg.domain.Grading
import com.chezley.onepiecetcg.domain.GradingCompany

@Entity(
    tableName = "owned_cards",
    foreignKeys = [
        ForeignKey(
            entity = CardEntity::class,
            parentColumns = ["id"],
            childColumns = ["cardId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("cardId")],
)
data class OwnedCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: String,
    val quantity: Int,
    val condition: CardCondition,
    val dateAdded: Long,
    /**
     * Printing ID of an alternate art or reprint (`OP01-001_p1`); null for the
     * standard art and for copies added before printings were tracked.
     */
    val printing: String? = null,
    // The grading of a graded copy (a slab), stored flat (v6); see [grading].
    // All null for raw copies.
    val gradingCompany: String? = null,
    val gradingCompanyName: String? = null,
    val grade: Double? = null,
    val certNumber: String? = null,
    val blackLabel: Boolean? = null,
) {
    /** The grading of a graded copy; null for raw copies (or an unknown company from a newer app). */
    val grading: Grading?
        get() {
            val company = GradingCompany.fromLabel(gradingCompany) ?: return null
            return Grading(company, gradingCompanyName, grade ?: return null, certNumber, blackLabel == true)
        }

    /** A copy with [g]'s fields (null: a raw copy). */
    fun withGrading(g: Grading?): OwnedCardEntity {
        val n = g?.normalized()
        return copy(
            gradingCompany = n?.company?.label,
            gradingCompanyName = n?.companyName,
            grade = n?.grade,
            certNumber = n?.certNumber,
            blackLabel = if (n?.blackLabel == true) true else null,
        )
    }
}

/** Result of joining an [OwnedCardEntity] with its referenced [CardEntity]. */
data class OwnedCardWithCard(
    @Embedded val ownedCard: OwnedCardEntity,
    @Relation(parentColumn = "cardId", entityColumn = "id") val card: CardEntity,
)

fun OwnedCardWithCard.toDomain(): OwnedCard = OwnedCard(
    id = ownedCard.id,
    card = card.toDomain(),
    quantity = ownedCard.quantity,
    condition = ownedCard.condition,
    dateAdded = ownedCard.dateAdded,
    printing = ownedCard.printing,
    grading = ownedCard.grading,
)
