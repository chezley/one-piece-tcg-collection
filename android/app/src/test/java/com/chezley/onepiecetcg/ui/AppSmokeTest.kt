package com.chezley.onepiecetcg.ui

import android.content.ClipboardManager
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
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
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.ImageLoader
import coil.intercept.Interceptor
import coil.request.ErrorResult
import coil.request.ImageResult
import com.chezley.onepiecetcg.AppGraph
import com.chezley.onepiecetcg.MainActivity
import com.chezley.onepiecetcg.domain.CardFilters
import com.chezley.onepiecetcg.domain.CardSearch
import com.chezley.onepiecetcg.domain.Rotation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Runs the real app (catalog seeding, Room, navigation) and walks through
 * every tab and the main flows, so a screen that crashes or loses its wiring
 * fails the build.
 *
 * The tests never touch the network, so they behave the same on every machine
 * (ticket #203). Card art fails at once (cards render as colored tiles), and
 * the account, sync and data downloads stay offline under Robolectric (see
 * `RemoteData` and `HttpTransport`). CI runners do have network access: the
 * real card art used to download there, and decoding dozens of images kept
 * the main thread busy until a wait timed out (ComposeTimeoutException /
 * AppNotIdleException), depending on how fast the image server answered.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AppSmokeTest {
    val compose = createAndroidComposeRule<MainActivity>()

    /**
     * Each test starts a fresh app: forget the previous test's database before the
     * activity launches, and load no card art (see the class comment).
     */
    @get:Rule val rules: RuleChain = RuleChain
        .outerRule(object : ExternalResource() {
            override fun before() {
                AppGraph.resetForTests()
                Coil.setImageLoader(offlineImageLoader())
            }
            override fun after() {
                AppGraph.resetForTests()
                Coil.reset()
            }
        })
        .around(compose)

    /** An image loader that fails every request at once, without going to the network. */
    private fun offlineImageLoader(): ImageLoader =
        ImageLoader.Builder(ApplicationProvider.getApplicationContext())
            .components {
                add(object : Interceptor {
                    override suspend fun intercept(chain: Interceptor.Chain): ImageResult =
                        ErrorResult(null, chain.request, IOException("No network in tests"))
                })
            }
            .build()

    /** The screen's vertical list (the alternate-arts strip scrolls horizontally). */
    private val verticalScroll = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    private fun waitForText(text: String, substring: Boolean = false, timeoutMs: Long = 20_000) {
        try {
            compose.waitUntil(timeoutMs) { compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            throw AssertionError("\"$text\" never appeared. Screen:\n" + compose.onAllNodes(isRoot()).printToString(maxDepth = 30), e)
        }
    }

    /** Waits until one of [texts] (substrings) is on screen. */
    private fun waitForAnyText(texts: List<String>, timeoutMs: Long = 20_000) {
        try {
            compose.waitUntil(timeoutMs) { texts.any { compose.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isNotEmpty() } }
        } catch (e: Throwable) {
            throw AssertionError("None of $texts appeared. Screen:\n" + compose.onAllNodes(isRoot()).printToString(maxDepth = 30), e)
        }
    }

    private fun tab(label: String) =
        compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()

    @Test
    fun buildsADeckWithAlternateArtAndQuickBuy() {
        // This flow builds a Competitive deck around OP01-001 (block 1, out of Standard since
        // April 1, 2026). Turn rotation off for it: competitiveDecksRefuseRotatedOutLeaders covers rotation.
        Rotation.setCardBlocks(emptyMap())
        tab("Decks")
        waitForText("No competitive decks yet")
        compose.onNodeWithText("New deck", useUnmergedTree = true).performClick()
        waitForText("Choose a Leader")
        waitForText("OP01-001 · Life 5", substring = true)
        compose.onAllNodes(verticalScroll).onLast().performScrollToNode(hasText("OP01-001 · Life 5", substring = true))
        compose.onNode(hasText("OP01-001 · Life 5", substring = true)).performClick()
        waitForText("0/50 cards + Leader = 1/51")
        compose.onAllNodesWithContentDescription("Add one", substring = true).onFirst().performClick()
        waitForText("1/50 cards + Leader = 2/51")
        compose.onNodeWithText("Choose art").performClick()
        // Rarity names: OP01-001_p1 is the Leader alt art.
        compose.onNodeWithContentDescription("L Alt Art, OP01-001_p1").performClick()
        waitForText("L Alt Art", substring = true)
        compose.onNodeWithContentDescription("Deck actions").performClick()
        // Quick buy opens the Settings marketplace (Cardmarket by default) and copies the list.
        compose.onNodeWithText("Quick buy · Cardmarket").performClick()
        waitForText("Cardmarket opened and your list is copied", substring = true)
        val clipboard = compose.activity.getSystemService(ClipboardManager::class.java)
        assertEquals("1x Roronoa Zoro OP01-001 (V.2) (Romance Dawn)\n1x Izo EB01-002 (V.1) (Memorial Collection)", clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.trim())
        // Deck tools: test hand, health check and the tournament-list comparison. The comparison
        // shows the closest list, or (when the daily data has no lists for this Leader, which
        // happens as it rotates out) says there is nothing to compare with: either means it opened.
        for ((item, shows) in listOf(
            "Test hand" to listOf("Draw odds"),
            "Health check" to listOf("Cost curve"),
            "Compare with tournament lists" to listOf("Closest list (", "so there is nothing to compare with"),
        )) {
            compose.onNodeWithContentDescription("Deck actions").performClick()
            compose.onNodeWithText(item).performClick()
            waitForAnyText(shows)
            compose.onNodeWithText("Done").performClick()
        }
        // Competitive → Casual moves the deck to the other Decks tab.
        compose.onNodeWithContentDescription("Deck actions").performClick()
        compose.onNodeWithText("Move to Casual").performClick()
        waitForText("Moved to Casual decks.")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Casual (1)")
        compose.onNodeWithText("Casual (1)").performClick()
        waitForText("1/50")
        compose.onNodeWithText("Matchups").performClick()
        waitForText("Matchups", substring = true)
        // Leave Matchups before the test ends: left open, it keeps the next test's Compose from
        // ever going idle (importsATournamentListAndOpensSpoilers then times out).
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Casual (1)")
    }

    @Test
    fun competitiveDecksRefuseRotatedOutLeaders() {
        tab("Decks")
        waitForText("No competitive decks yet")
        compose.onNodeWithText("New deck", useUnmergedTree = true).performClick()
        waitForText("Choose a Leader")
        waitForText("OP01-001 · Life 5", substring = true)
        compose.onAllNodes(verticalScroll).onLast().performScrollToNode(hasText("OP01-001 · Life 5", substring = true))
        waitForText("Rotated out")
        compose.onNode(hasText("OP01-001 · Life 5", substring = true)).performClick()
        waitForText("is a block 1 card and left Standard on April 1, 2026", substring = true)
    }

    @Test
    fun browsesToACardAndTracksCopies() {
        waitForText("Kouzuki Oden") // catalog order: EB01 first
        compose.onNodeWithText("Name, number, trait or effect").performTextInput("OP01-120")
        waitForText("1 cards")
        compose.onNodeWithText("Shanks").performClick()
        waitForText("In your collection · 0".uppercase())
        // Prices and the price chart push the stepper below the fold.
        compose.onNode(verticalScroll).performScrollToNode(hasContentDescription("Add one Standard copy"))
        compose.onNodeWithContentDescription("Add one Standard copy").performClick()
        waitForText("In your collection · 1".uppercase())
        waitForText("Total 1 · 1 standard · 0 alt art")
        compose.onNode(verticalScroll).performScrollToNode(hasText("Alternate arts · 5".uppercase()))
        // Rarity names: OP01-120_p2 is the Manga Rare.
        compose.onNodeWithContentDescription("Manga Rare, OP01-120_p2").performClick()
        compose.onNode(verticalScroll).performScrollToNode(hasText("Manga Rare · OP01-120_p2"))
        // The stepper now edits the Manga Rare copies.
        compose.onNode(verticalScroll).performScrollToNode(hasText("Manga Rare copies"))
        compose.onNodeWithContentDescription("Add one Manga Rare copy").performClick()
        waitForText("In your collection · 2".uppercase())
        waitForText("Total 2 · 1 standard · 1 alt art")
        compose.onNode(verticalScroll).performScrollToNode(hasText("Alternate arts · 5".uppercase()))
        compose.onNodeWithContentDescription("Manga Rare, OP01-120_p2, 1 owned").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()

        tab("Collection")
        waitForText("1 unique cards · 2 copies · 1 alternate art")
        waitForText("OP01-120_p2 · ", substring = true)
        // One row per printing; each shows the card's total across printings as "(2)".
        compose.onAllNodesWithContentDescription("2 in total").assertCountEquals(2)
        compose.onNodeWithText("Alternate art").performClick()
        waitForText("Manga Rare", substring = true)
        compose.onAllNodesWithText("Shanks").assertCountEquals(1)
        tab("Stats")
        waitForText("Catalog completion")
        tab("Settings")
        waitForText("Export backup")
    }

    @Test
    fun importsATournamentListAndOpensSpoilers() {
        tab("Events")
        // Bundled results change daily: open the first event with lists, then its winner.
        compose.waitUntil(20_000) { compose.onAllNodesWithText(" lists", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(" lists", substring = true).onFirst().performClick()
        // Wait for the standings themselves: the "Full results on …" link sits
        // below them and is off screen (never composed) for big events.
        waitForText("1st")
        compose.onAllNodesWithText("1st").onFirst().performClick()
        waitForText("Main deck")
        // Enabled once the catalog has loaded and the list can be checked against the deck rules.
        val importButton = hasText("Import to my decks") and isEnabled()
        compose.waitUntil(20_000) { compose.onAllNodes(importButton).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(importButton).performClick()
        // Asks which Decks tab; Casual always works (Competitive is left out for lists that break the ban list).
        waitForText("Import to which decks?")
        compose.onNodeWithText("Casual").performClick()
        waitForText("+ Leader = ", substring = true, timeoutMs = 30_000)
        compose.onNodeWithContentDescription("Back").performClick()

        tab("Browse")
        // Spoilers banner: the bundled data announces sets until 2027.
        waitForText("Next: ", substring = true)
        compose.onNodeWithText("Next: ", substring = true).performClick()
        waitForText("Spoilers")
        compose.onAllNodesWithText(" revealed", substring = true).onFirst().performClick()
        waitForText("Card list")
    }

    /** A key press and release on a hardware keyboard, as the activity's window gets it. */
    private fun press(keyCode: Int, metaState: Int = 0) {
        compose.runOnUiThread {
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                compose.activity.dispatchKeyEvent(KeyEvent(0, 0, action, keyCode, 0, metaState))
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun keyboardMovesThroughCardsAndSearches() {
        waitForText("Kouzuki Oden")
        val ids = AppGraph.get(compose.activity).let { graph ->
            runBlocking { CardSearch.filter(graph.cards.observeCards().first(), CardFilters(), emptyMap()) }.map { it.id }
        }
        // The first card, then the next one: + adds a copy, − takes it off again.
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_EQUALS)
        compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("${ids[1]}, 1 owned", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        press(KeyEvent.KEYCODE_MINUS)
        compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("${ids[1]}, 1 owned", substring = true)).fetchSemanticsNodes().isEmpty() }
        // Enter opens it, ← / → step through the list and stop at its start; + adds a copy.
        press(KeyEvent.KEYCODE_ENTER)
        waitForText("${ids[1]} · ", substring = true)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitForText("${ids[2]} · ", substring = true)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForText("${ids[1]} · ", substring = true)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForText("${ids[0]} · ", substring = true)
        press(KeyEvent.KEYCODE_EQUALS)
        waitForText("In your collection · 1".uppercase())
        // Back goes to the list, not to the cards stepped over.
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Name, number, trait or effect")

        // Ctrl+F on a screen without a search field opens Browse's; while typing, keys only type.
        tab("Stats")
        waitForText("Catalog completion")
        press(KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        waitForText("Name, number, trait or effect")
        val search = compose.onNode(hasSetTextAction())
        search.assertIsFocused()
        press(KeyEvent.KEYCODE_EQUALS)
        search.assertIsFocused()
        search.assertTextContains("=")
        // ↓ leaves the field for the first card.
        search.performTextReplacement("OP01-120")
        waitForText("1 cards")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        search.assertIsNotFocused()
        press(KeyEvent.KEYCODE_ENTER)
        waitForText("OP01-120 · ", substring = true)
    }

    @Test
    fun keyboardBuildsADeckAndTurnsBinderPages() {
        Rotation.setCardBlocks(emptyMap())
        tab("Decks")
        waitForText("No competitive decks yet")
        compose.onNodeWithText("New deck", useUnmergedTree = true).performClick()
        waitForText("Choose a Leader")
        waitForText("OP01-001 · Life 5", substring = true)
        compose.onAllNodes(verticalScroll).onLast().performScrollToNode(hasText("OP01-001 · Life 5", substring = true))
        compose.onNode(hasText("OP01-001 · Life 5", substring = true)).performClick()
        waitForText("0/50 cards + Leader = 1/51")
        // Down the pool far enough to scroll, adding the last card marked.
        repeat(12) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        press(KeyEvent.KEYCODE_EQUALS)
        // The Leader and the count are scrolled away; Ctrl+F brings the search field back.
        press(KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        compose.waitUntil(20_000) { compose.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        press(KeyEvent.KEYCODE_ESCAPE)
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        compose.onNode(verticalScroll).performScrollToNode(hasText("1/50 cards + Leader = 2/51"))
        // h opens Test hand, whose own window gets n.
        press(KeyEvent.KEYCODE_H)
        waitForText("Draw odds")
        compose.onNodeWithText("Turn 1 (no draw)").performClick()
        waitForText("Turn 1")
        compose.onNode(isFocused() and hasAnyAncestor(isDialog())).performKeyInput { pressKey(Key.N) }
        waitForText("Opening hand")
        compose.onNodeWithText("Done").performClick()

        tab("Collection")
        compose.onNodeWithText("Binder").performClick()
        // One empty page until the catalog has loaded.
        compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("Next page") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitForText("Page 2 of ", substring = true)
        press(KeyEvent.KEYCODE_MOVE_END)
        compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("Next page") and isEnabled()).fetchSemanticsNodes().isEmpty() }
        press(KeyEvent.KEYCODE_MOVE_HOME)
        waitForText("Page 1 of ", substring = true)
    }
}
