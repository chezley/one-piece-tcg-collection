package com.chezley.onepiecetcg.domain

import com.chezley.onepiecetcg.data.model.Card

/** Minimal catalog card for logic tests. */
internal fun card(
    id: String,
    name: String = id,
    type: String = "Character",
    colors: List<String> = listOf("Red"),
    setCode: String = id.substringBefore('-'),
    rarity: String = "C",
    cost: Int? = null,
    life: Int? = null,
    traits: List<String> = emptyList(),
    effect: String? = null,
    variants: List<String> = emptyList(),
    variantRarities: Map<String, String> = emptyMap(),
    reprintSets: Map<String, String> = emptyMap(),
) = Card(id = id, name = name, setCode = setCode, cardNumber = id, rarity = rarity, cost = cost, type = type,
    colors = colors, life = life, traits = traits, effect = effect, variants = variants,
    variantRarities = variantRarities, reprintSets = reprintSets)
