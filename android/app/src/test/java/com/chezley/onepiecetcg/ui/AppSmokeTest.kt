package com.chezley.onepiecetcg.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.MainActivity
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Runs the real app (catalog seeding, Room, navigation) and walks through
 * every tab and the main flows, so a screen that crashes or loses its wiring
 * fails the build. Card art can't load here; cards render as colored tiles.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AppSmokeTest {
    val compose = createAndroidComposeRule<MainActivity>()

    /** Each test starts a fresh app: forget the previous test's database before the activity launches. */
    @get:Rule val rules: RuleChain = RuleChain
        .outerRule(object : ExternalResource() {
            override fun before() = AppGraph.resetForTests()
            override fun after() = AppGraph.resetForTests()
        })
        .around(compose)

    /** The screen's vertical list (the alternate-arts strip scrolls horizontally). */
    private val verticalScroll = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    private fun waitForText(text: String, substring: Boolean = false) {
        try {
            compose.waitUntil(20_000) { compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            throw AssertionError("\"$text\" never appeared. Screen:\n" + compose.onAllNodes(isRoot()).printToString(maxDepth = 30), e)
        }
    }

    private fun tab(label: String) =
        compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()

    @Test
    fun buildsADeckWithAlternateArtAndQuickBuy() {
        tab("Decks")
        waitForText("No decks yet")
        compose.onNodeWithText("New deck", useUnmergedTree = true).performClick()
        waitForText("Choose a Leader")
        waitForText("OP01-001 · Life 5", substring = true)
        compose.onAllNodes(verticalScroll).onLast().performScrollToNode(hasText("OP01-001 · Life 5", substring = true))
        compose.onNode(hasText("OP01-001 · Life 5", substring = true)).performClick()
        waitForText("0/50 cards + Leader = 1/51")
        compose.onAllNodesWithContentDescription("Add one", substring = true).onFirst().performClick()
        waitForText("1/50 cards + Leader = 2/51")
        compose.onNodeWithText("Choose art").performClick()
        compose.onNodeWithContentDescription("Parallel 1, OP01-001_p1").performClick()
        waitForText("Parallel 1")
        compose.onNodeWithContentDescription("Deck actions").performClick()
        compose.onNodeWithText("Quick buy").performClick()
        compose.onNodeWithText("Cardmarket").performClick()
        waitForText("Copy list & open Cardmarket Wants")
        waitForText("1x Roronoa Zoro OP01-001 (V.2)", substring = true)
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("1/50")
    }

    @Test
    fun browsesToACardAndTracksCopies() {
        waitForText("Kouzuki Oden") // catalog order: EB01 first
        compose.onNodeWithText("Name, number, trait or effect").performTextInput("OP01-120")
        waitForText("1 cards")
        compose.onNodeWithText("Shanks").performClick()
        waitForText("In your collection · 0".uppercase())
        compose.onNodeWithContentDescription("Add one Standard copy").performClick()
        waitForText("In your collection · 1".uppercase())
        waitForText("Total 1 · 1 standard · 0 alt art")
        compose.onNode(verticalScroll).performScrollToNode(hasText("Alternate arts · 5".uppercase()))
        compose.onNodeWithContentDescription("Parallel 2, OP01-120_p2").performClick()
        compose.onNode(verticalScroll).performScrollToNode(hasText("Parallel 2 · OP01-120_p2"))
        // The stepper now edits the Parallel 2 copies; the tile shows how many you own.
        compose.onNode(verticalScroll).performScrollToNode(hasText("Owned · Parallel 2"))
        compose.onNodeWithContentDescription("Add one Parallel 2 copy").performClick()
        waitForText("In your collection · 2".uppercase())
        waitForText("Total 2 · 1 standard · 1 alt art")
        compose.onNode(verticalScroll).performScrollToNode(hasText("Alternate arts · 5".uppercase()))
        compose.onNodeWithContentDescription("Parallel 2, OP01-120_p2, 1 owned").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()

        tab("Collection")
        waitForText("1 unique cards · 2 copies · 1 alternate art")
        waitForText("OP01-120_p2 · ", substring = true)
        // One row per printing; each shows the card's total across printings as "(2)".
        compose.onAllNodesWithContentDescription("2 in total").assertCountEquals(2)
        compose.onNodeWithText("Alternate art").performClick()
        waitForText("Parallel 2", substring = true)
        compose.onAllNodesWithText("Shanks").assertCountEquals(1)
        tab("Stats")
        waitForText("Catalog completion")
        tab("Settings")
        waitForText("Export backup")
    }
}
