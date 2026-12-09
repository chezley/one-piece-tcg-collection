package com.chezley.onepiecetcg.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.domain.Printings

/** Separator for list columns (colors, traits, variants, products); never part of a value. */
internal const val LIST_SEPARATOR = "|"

internal fun List<String>.joinColumn(): String = joinToString(LIST_SEPARATOR)
internal fun String.splitColumn(): List<String> = if (isEmpty()) emptyList() else split(LIST_SEPARATOR)

@Entity(tableName = "cards")
data class CardEntity(
    @PrimaryKey val id: String,
    val name: String,
    val setCode: String,
    val cardNumber: String,
    val rarity: String,
    val cost: Int?,
    val power: Int?,
    val attribute: String?,
    val type: String?,
    val imageUrl: String?,
    // Added in schema version 2 (see Migrations.kt).
    @ColumnInfo(defaultValue = "") val colors: String = "",
    val life: Int? = null,
    val counter: Int? = null,
    @ColumnInfo(defaultValue = "") val traits: String = "",
    val effect: String? = null,
    val trigger: String? = null,
    @ColumnInfo(defaultValue = "") val variants: String = "",
    @ColumnInfo(defaultValue = "") val products: String = "",
    // Added in schema version 4: "OP01-016_p4=SP/…" (Printings.encodeRarities).
    @ColumnInfo(defaultValue = "") val variantRarities: String = "",
    @ColumnInfo(defaultValue = "") val reprintSets: String = "",
)

fun CardEntity.toDomain(): Card = Card(
    id = id,
    name = name,
    setCode = setCode,
    cardNumber = cardNumber,
    rarity = rarity,
    cost = cost,
    power = power,
    attribute = attribute,
    type = type,
    imageUrl = imageUrl,
    colors = colors.splitColumn(),
    life = life,
    counter = counter,
    traits = traits.splitColumn(),
    effect = effect,
    trigger = trigger,
    variants = variants.splitColumn(),
    products = products.splitColumn(),
    variantRarities = Printings.decodeRarities(variantRarities),
    reprintSets = Printings.decodeRarities(reprintSets),
)

fun Card.toEntity(): CardEntity = CardEntity(
    id = id,
    name = name,
    setCode = setCode,
    cardNumber = cardNumber,
    rarity = rarity,
    cost = cost,
    power = power,
    attribute = attribute,
    type = type,
    imageUrl = imageUrl,
    colors = colors.joinColumn(),
    life = life,
    counter = counter,
    traits = traits.joinColumn(),
    effect = effect,
    trigger = trigger,
    variants = variants.joinColumn(),
    products = products.joinColumn(),
    variantRarities = Printings.encodeRarities(variantRarities),
    reprintSets = Printings.encodeRarities(reprintSets),
)
