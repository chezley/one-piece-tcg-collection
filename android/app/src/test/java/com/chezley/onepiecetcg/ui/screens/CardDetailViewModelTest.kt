package com.chezley.onepiecetcg.ui.screens

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chezley.onepiecetcg.data.db.AppDatabase
import com.chezley.onepiecetcg.data.db.toEntity
import com.chezley.onepiecetcg.data.model.Card
import com.chezley.onepiecetcg.data.model.CardCondition
import com.chezley.onepiecetcg.data.repository.RoomCardRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class CardDetailViewModelTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: RoomCardRepository

    private val luffy = Card(id = "OP01-001", name = "Monkey D. Luffy", setCode = "OP01", cardNumber = "OP01-001", rarity = "L")
    private val luffyWithArts = luffy.copy(variants = listOf("OP01-001_p1"))

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repository = RoomCardRepository(db.cardDao(), db.ownedCardDao(), db.cardSetDao())
        runBlocking { db.cardDao().insertAll(listOf(luffyWithArts.toEntity())) }
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    /** Waits for the view model to reflect the database (Room runs queries on its own threads). */
    private fun CardDetailViewModel.awaitState(predicate: (CardDetailUiState) -> Boolean) =
        runBlocking { withTimeout(5_000) { uiState.first(predicate) } }

    @Test
    fun loadsAnUnownedCardWithNoCopies() {
        val state = CardDetailViewModel(luffy.id, repository).awaitState { !it.isLoading }
        assertEquals(luffy.id, state.card?.id)
        assertEquals(0, state.total)
    }

    @Test
    fun loadsCopiesPerCondition() {
        runBlocking {
            repository.addOwnedCard(luffy, 3, CardCondition.NEAR_MINT)
            repository.addOwnedCard(luffy, 1, CardCondition.DAMAGED)
        }
        val state = CardDetailViewModel(luffy.id, repository).awaitState { !it.isLoading && it.total == 4 }
        assertEquals(mapOf(CardCondition.NEAR_MINT to 3, CardCondition.DAMAGED to 1), state.owned)
    }

    @Test
    fun incrementingPersistsPerCondition() {
        val vm = CardDetailViewModel(luffy.id, repository)
        vm.awaitState { !it.isLoading }
        vm.increment(CardCondition.LIGHTLY_PLAYED)
        vm.awaitState { it.quantity(CardCondition.LIGHTLY_PLAYED) == 1 }
        vm.increment(CardCondition.LIGHTLY_PLAYED)
        vm.increment(CardCondition.NEAR_MINT)
        vm.awaitState { it.quantity(CardCondition.LIGHTLY_PLAYED) == 2 && it.quantity(CardCondition.NEAR_MINT) == 1 }
        runBlocking {
            withTimeout(5_000) { repository.observeOwnedCards().first { owned -> owned.sumOf { it.quantity } == 3 } }
            assertEquals(2, db.ownedCardDao().getEntry(luffy.id, CardCondition.LIGHTLY_PLAYED.name, null)?.quantity)
        }
    }

    @Test
    fun decrementingToZeroRemovesThatConditionsEntry() {
        runBlocking { repository.addOwnedCard(luffy, 1, CardCondition.NEAR_MINT) }
        val vm = CardDetailViewModel(luffy.id, repository)
        vm.awaitState { it.total == 1 }
        vm.decrement(CardCondition.NEAR_MINT)
        vm.awaitState { it.total == 0 }
        runBlocking {
            withTimeout(5_000) { repository.observeOwnedCards().first { it.isEmpty() } }
            assertNull(db.ownedCardDao().getEntry(luffy.id, CardCondition.NEAR_MINT.name, null))
        }
    }

    @Test
    fun showsAnAlternateArt() {
        val vm = CardDetailViewModel(luffy.id, repository)
        vm.showPrinting("OP01-001_p1")
        assertEquals("OP01-001_p1", vm.uiState.value.shownPrinting)
    }

    @Test
    fun stepperEditsTheShownPrinting() {
        runBlocking { repository.addOwnedCard(luffyWithArts, 2, CardCondition.NEAR_MINT) }
        val vm = CardDetailViewModel(luffyWithArts.id, repository)
        vm.awaitState { it.total == 2 }
        vm.showPrinting("OP01-001_p1")
        assertEquals(0, vm.uiState.value.quantity(CardCondition.NEAR_MINT))
        vm.increment(CardCondition.NEAR_MINT)
        val state = vm.awaitState { it.total == 3 }
        assertEquals(mapOf("OP01-001" to 2, "OP01-001_p1" to 1), state.byPrinting)
        assertEquals(mapOf(CardCondition.NEAR_MINT to 1), state.owned)
        runBlocking {
            withTimeout(5_000) { repository.observeOwnedCards().first { owned -> owned.sumOf { it.quantity } == 3 } }
            assertEquals(1, db.ownedCardDao().getEntry(luffy.id, CardCondition.NEAR_MINT.name, "OP01-001_p1")?.quantity)
            assertEquals(2, db.ownedCardDao().getEntry(luffy.id, CardCondition.NEAR_MINT.name, null)?.quantity)
        }
    }

    @Test
    fun opensOnTheLinkedPrintingWhenItBelongsToTheCard() {
        val linked = CardDetailViewModel(luffyWithArts.id, repository, initialPrinting = "OP01-001_p1").awaitState { !it.isLoading }
        assertEquals("OP01-001_p1", linked.printing)
        val other = CardDetailViewModel(luffyWithArts.id, repository, initialPrinting = "OP01-025_p1").awaitState { !it.isLoading }
        assertEquals("OP01-001", other.printing)
    }
}
