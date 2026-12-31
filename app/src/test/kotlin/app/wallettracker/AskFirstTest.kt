package app.wallettracker

import android.app.Notification
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.wallettracker.data.Account
import app.wallettracker.data.AccountType
import app.wallettracker.data.AppData
import app.wallettracker.data.AppTheme
import app.wallettracker.data.CatPart
import app.wallettracker.data.Category
import app.wallettracker.data.CategoryKind
import app.wallettracker.data.Debt
import app.wallettracker.data.DebtDirection
import app.wallettracker.data.LinkKind
import app.wallettracker.data.Person
import app.wallettracker.data.Prefs
import app.wallettracker.data.Rate
import app.wallettracker.data.Reminders
import app.wallettracker.data.SplitPart
import app.wallettracker.data.Trip
import app.wallettracker.data.TxKind
import app.wallettracker.data.Txn
import app.wallettracker.ui.AppViewModel
import app.wallettracker.ui.KeypadHost
import app.wallettracker.ui.screens.EditTransactionScreen
import app.wallettracker.ui.screens.PinJob
import app.wallettracker.ui.screens.PinJobDialog
import app.wallettracker.ui.screens.SplitDialog
import app.wallettracker.ui.theme.WalletTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** 2.7.3: the app asks before something is lost, doubled or unlocked, and can keep names and amounts out of notifications. Invented data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS-w400dp-h1200dp-xhdpi")
class AskFirstTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var app: WalletApp
    private lateinit var vm: AppViewModel
    private val day = LocalDate.now().toEpochDay()
    private val bank = Account(id = 1, name = "Bank", currency = "EUR", color = 0)
    private val cash = Account(id = 2, name = "Pocket", currency = "EUR", color = 0, type = AccountType.CASH)
    private val brl = Account(id = 3, name = "Conta", currency = "BRL", color = 0)
    private val card = Account(id = 4, name = "Travel card", currency = "EUR", color = 0, type = AccountType.CARD, foreignFeePct = 1.0)
    private val food = Category(id = 10, kind = CategoryKind.EXPENSE, name = "Food", icon = "restaurant", color = 0)
    private val gifts = Category(id = 11, kind = CategoryKind.EXPENSE, name = "Gifts", icon = "restaurant", color = 0)
    private val refunds = Category(id = 20, kind = CategoryKind.INCOME, key = "refunds", icon = "undo", color = 0)
    private val dinner = Txn(id = 1, kind = TxKind.EXPENSE, date = day, amount = 6_000, accountId = 1, categoryId = 10, note = "Dinner", createdAt = 1)
    private val base = AppData(
        accounts = listOf(bank, cash, brl, card), categories = listOf(food, gifts, refunds), people = listOf(Person(7, "Anna", createdAt = 1), Person(8, "Bruno", createdAt = 1)),
        transactions = listOf(dinner), mainCurrency = "EUR", rates = mapOf("BRL" to Rate("BRL", 6.0, 1)), loaded = true,
    )
    private var closed = false

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.prefs.setOnboarded(true)
        app.prefs.setAllToursSeen(true)
        vm = AppViewModel(app)
    }

    private fun load(d: AppData) = runBlocking { app.repo.replaceAll(d) }
    private fun s(id: Int) = app.getString(id)
    @Composable private fun Themed(content: @Composable () -> Unit) =
        WalletTheme(AppTheme.LIME, followPhone = false, privacy = false) { Surface(color = MaterialTheme.colorScheme.background) { KeypadHost(content) } }
    private fun show(content: @Composable () -> Unit) { compose.setContent { Themed(content) }; compose.waitForIdle() }
    private fun count(text: String) = compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun tap(text: String) { compose.onAllNodes(hasText(text) and hasClickAction()).onLast().performClick(); compose.waitForIdle() }
    private fun cross() { compose.onNodeWithContentDescription(s(R.string.close)).performClick(); compose.waitForIdle() }
    private fun back() { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; compose.waitForIdle() }
    private val asking get() = count(s(R.string.leave_title)) > 0
    private fun writeNote(t: String) { compose.onAllNodes(hasText(s(R.string.note)) and hasSetTextAction()).onFirst().performScrollTo().performTextInput(t); compose.waitForIdle() }

    // ------------------------------------------------------------------ leaving an entry

    @Test
    fun anEmptyNewEntryClosesAtOnce() {
        load(base)
        show { EditTransactionScreen(vm, 0, TxKind.EXPENSE, onClose = { closed = true }) }
        cross()
        assertTrue(closed)
        assertFalse(asking)
    }

    @Test
    fun choosingOnlyAnAccountIsNotWorthAQuestion() {
        load(base)
        show { EditTransactionScreen(vm, 0, TxKind.EXPENSE, onClose = { closed = true }) }
        compose.onAllNodesWithText("Pocket").onFirst().performScrollTo().performClick()
        cross()
        assertTrue(closed)
    }

    @Test
    fun aCardsOwnFeeIsNotSomethingTyped() {
        load(base.copy(transactions = listOf(dinner.copy(accountId = 4))))
        app.prefs.setAbroad(4, true)
        show { EditTransactionScreen(vm, 0, TxKind.EXPENSE, onClose = { closed = true }) }
        assertTrue("the fee is there", count(s(R.string.extra_seg_fee)) > 0)
        cross()
        assertTrue(closed)
    }

    @Test
    fun somethingTypedIsNotThrownAwayWithoutAsking() {
        load(base)
        show { EditTransactionScreen(vm, 0, TxKind.EXPENSE, onClose = { closed = true }) }
        writeNote("Bread")
        cross()
        assertTrue(asking)
        assertFalse(closed)
        tap(s(R.string.leave_no))
        assertFalse(asking)
        assertTrue("still there", count("Bread") > 0)
        cross()
        tap(s(R.string.leave_yes))
        assertTrue(closed)
    }

    @Test
    fun thePhonesBackAsksToo() {
        load(base)
        show { EditTransactionScreen(vm, 1, null, onClose = { closed = true }) }
        writeNote("X")
        back()
        assertTrue(asking)
        assertFalse(closed)
        assertFalse(compose.activity.isFinishing)
    }

    @Test
    fun withTheNumberPadOpenBackClosesThePadFirst() {
        load(base)
        show { EditTransactionScreen(vm, 0, TxKind.EXPENSE, onClose = { closed = true }) }
        if (count("7") == 0) { compose.onAllNodes(hasSetTextAction()).onFirst().performClick(); compose.waitForIdle() }
        assertTrue("the pad is open", count("7") > 0)
        tap("7")
        back()
        assertFalse("the pad only", asking)
        back()
        assertTrue(asking)
    }

    @Test
    fun turningThePhoneKeepsTheQuestionAndTheText() {
        load(base)
        val restore = StateRestorationTester(compose)
        restore.setContent { Themed { EditTransactionScreen(vm, 0, TxKind.EXPENSE, onClose = { closed = true }) } }
        compose.waitForIdle()
        writeNote("Bread")
        restore.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertFalse(asking)
        cross()
        assertTrue(asking)
    }

    @Test
    fun savingAsksNothing() {
        load(base)
        show { EditTransactionScreen(vm, 1, null, onClose = { closed = true }) }
        writeNote("X")
        compose.onAllNodes(hasText(s(R.string.save)) and hasClickAction()).onLast().performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(closed)
        assertFalse(asking)
    }

    /** Every kind of entry, only looked at: the page fills in much by itself, and none of it may count as a change. */
    @Test
    fun anEntryOnlyLookedAtClosesAtOnce() {
        val entries = listOf(
            dinner,
            Txn(id = 2, kind = TxKind.EXPENSE, date = day - 3, amount = 5_000, categoryId = 10, splits = listOf(SplitPart(1, 2_000), SplitPart(2, 3_000)), createdAt = 2),
            Txn(id = 3, kind = TxKind.EXPENSE, date = day - 3, amount = 5_000, accountId = 1, categoryId = 10, parts = listOf(CatPart(10, null, 3_000), CatPart(11, null, 2_000)), createdAt = 3),
            Txn(id = 4, kind = TxKind.TRANSFER, date = day - 200, amount = 10_000, accountId = 1, toAccountId = 3, amountIn = 50_000, fee = 150, createdAt = 4),
            Txn(id = 5, kind = TxKind.EXPENSE, date = day - 5, amount = 999, accountId = 4, categoryId = 11, online = true, place = "Libreria Lume", shop = "Libreria Lume", createdAt = 5),
            Txn(id = 6, kind = TxKind.EXPENSE, date = day - 5, amount = 1_250, accountId = 2, categoryId = 10, city = "Lyon", country = "FR", place = "Bar Sole", tripId = 30, createdAt = 6),
            Txn(id = 7, kind = TxKind.EXPENSE, date = day, amount = 60, accountId = 1, linkedTo = 1, link = LinkKind.FEE, createdAt = 7),
            Txn(id = 8, kind = TxKind.INCOME, date = day, amount = 2_000, accountId = 1, categoryId = 20, linkedTo = 1, link = LinkKind.REFUND, debtId = 40, createdAt = 8),
            Txn(id = 9, kind = TxKind.EXPENSE, date = day - 9, amount = 700, accountId = 1, categoryId = 10, place = "Bar Luna", createdAt = 9),
        )
        load(base.copy(transactions = entries, trips = listOf(Trip(id = 30, name = "France", startDate = day - 6, endDate = day - 4, currency = "EUR")), debts = listOf(Debt(id = 40, personId = 7, direction = DebtDirection.OWED_TO_ME, amount = 2_000, currency = "EUR", originTxnId = 1))))
        val open = androidx.compose.runtime.mutableStateOf(0L)
        show { androidx.compose.runtime.key(open.value) { if (open.value > 0) EditTransactionScreen(vm, open.value, null, onClose = { closed = true }) } }
        entries.forEach { e ->
            closed = false
            compose.runOnIdle { open.value = e.id }
            compose.mainClock.advanceTimeBy(1_500)
            compose.waitForIdle()
            cross()
            assertTrue("entry ${e.id} asks although nothing was changed", closed && !asking)
        }
    }

    // ------------------------------------------------------------------ dividing twice

    private fun owes(id: Long, person: Long, closed: Boolean = false) = Debt(id = id, personId = person, direction = DebtDirection.OWED_TO_ME, amount = 2_000, currency = "EUR", originTxnId = 1, closed = closed)

    @Test
    fun anExpenseAlreadyDividedSaysSo() {
        load(base.copy(debts = listOf(owes(40, 7), owes(41, 8, closed = true), Debt(id = 42, personId = 8, direction = DebtDirection.I_OWE, amount = 100, currency = "EUR"))))
        show { SplitDialog(vm, dinner, onDismiss = { closed = true }) }
        assertEquals(1, count(app.resources.getQuantityString(R.plurals.split_again_text, 2, "Anna and Bruno")))
        assertEquals(0, count(s(R.string.split_with)))
        tap(s(R.string.split_again_yes))
        assertEquals(1, count(s(R.string.split_with)))
        assertFalse(closed)
    }

    @Test
    fun cancelLeavesItAsItWas() {
        load(base.copy(debts = listOf(owes(40, 7))))
        show { SplitDialog(vm, dinner, onDismiss = { closed = true }) }
        assertEquals(1, count(app.resources.getQuantityString(R.plurals.split_again_text, 1, "Anna")))
        tap(s(R.string.cancel))
        assertTrue(closed)
        assertEquals(1, app.repo.data.value.debts.size)
    }

    @Test
    fun theFirstTimeNothingIsAsked() {
        load(base.copy(debts = listOf(Debt(id = 42, personId = 8, direction = DebtDirection.OWED_TO_ME, amount = 100, currency = "EUR"))))
        show { SplitDialog(vm, dinner, onDismiss = {}) }
        assertEquals(1, count(s(R.string.split_with)))
    }

    // ------------------------------------------------------------------ the PIN in use

    private fun type(pin: String) = pin.forEach { tap(it.toString()) }

    @Test
    fun theLockGoesOffOnlyWithThePin() {
        app.prefs.setPin("1234")
        var set = 0
        show { PinJobDialog(PinJob.OFF, vm.pinLength, vm::checkPin, vm::pinWait, onSet = { app.prefs.setPin(it); set++ }, onDismiss = {}) }
        type("9999")
        assertEquals(0, set)
        assertEquals(1, count(s(R.string.wrong_pin)))
        assertTrue(app.prefs.lockEnabled.value)
        type("1234")
        assertEquals(1, set)
        assertFalse(app.prefs.lockEnabled.value)
    }

    @Test
    fun anotherPinOnlyAfterTheOneInUse() {
        app.prefs.setPin("1234")
        show { PinJobDialog(PinJob.CHANGE, vm.pinLength, vm::checkPin, vm::pinWait, onSet = { app.prefs.setPin(it) }, onDismiss = {}) }
        type("5678"); type("5678")
        assertEquals("not the page for a new one yet", 0, count(s(R.string.choose_pin)))
        assertTrue("the old one still holds", app.prefs.checkPin("1234"))
        type("1234")
        assertEquals(1, count(s(R.string.choose_pin)))
        type("5678"); type("5678")
        assertTrue(app.prefs.checkPin("5678"))
        app.prefs.setPin(null)
    }

    @Test
    fun tooManyWrongOnesHaveToWaitHereToo() {
        app.prefs.setPin("1234")
        var off = false
        show { PinJobDialog(PinJob.OFF, vm.pinLength, vm::checkPin, vm::pinWait, onSet = { off = true }, onDismiss = {}) }
        compose.mainClock.autoAdvance = false // the page counts down: it never stands still
        fun quick(pin: String) = pin.forEach { c -> compose.onAllNodes(hasText(c.toString()) and hasClickAction()).onLast().performClick(); compose.mainClock.advanceTimeByFrame() }
        repeat(5) { quick("9999"); compose.mainClock.advanceTimeBy(400) }
        assertTrue(app.prefs.pinWait() > 0)
        quick("1234")
        assertFalse("the right one, but too early", off)
        app.prefs.setPin(null)
    }

    // ------------------------------------------------------------------ notifications

    private fun texts(n: Notification) = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_SUMMARY_TEXT)
        .mapNotNull { n.extras.getCharSequence(it)?.toString() } + n.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().map { it.toString() } + listOfNotNull(n.tickerText?.toString())

    @Test
    fun aReminderCanKeepNamesAndAmountsToItself() {
        val lines = listOf("Gym · €35.00", "Anna still owes you · €20.00")
        val open = texts(Reminders.notification(app, "x", "Due today", lines, false, null))
        assertTrue(open.containsAll(lines))
        val hidden = Reminders.notification(app, "x", "Due today", lines, true, null)
        assertEquals(listOf("Due today", "2 reminders"), texts(hidden))
        assertEquals(listOf(s(R.string.app_name), "2 reminders"), texts(hidden.publicVersion))
        assertNull(hidden.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES))
        assertNotNull(hidden.smallIcon)
    }

    @Test
    fun theSwitchIsOffAtFirstAndRemembered() {
        assertFalse(app.prefs.hideInNotifications.value)
        app.prefs.setHideInNotifications(true)
        assertTrue(Prefs(app).hideInNotifications.value)
    }
}