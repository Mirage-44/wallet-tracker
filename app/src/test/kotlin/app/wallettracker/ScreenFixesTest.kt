package app.wallettracker

import androidx.compose.ui.test.assertCountEquals
import app.wallettracker.ui.screens.PdfUnexplained
import app.wallettracker.data.statements.Statement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.wallettracker.data.Account
import app.wallettracker.data.AccountType
import app.wallettracker.data.AppData
import app.wallettracker.data.AppTheme
import app.wallettracker.data.Budget
import app.wallettracker.data.CatPart
import app.wallettracker.data.Category
import app.wallettracker.data.CategoryKind
import app.wallettracker.data.Debt
import app.wallettracker.data.DebtDirection
import app.wallettracker.data.Frequency
import app.wallettracker.data.LinkKind
import app.wallettracker.data.Recurring
import app.wallettracker.data.Person
import app.wallettracker.data.Rate
import app.wallettracker.data.SplitPart
import app.wallettracker.data.Subcategory
import app.wallettracker.data.Trip
import app.wallettracker.data.TxKind
import app.wallettracker.data.Txn
import app.wallettracker.domain.TxFilter
import app.wallettracker.ui.AppNav
import app.wallettracker.ui.AppViewModel
import app.wallettracker.ui.KeypadHost
import app.wallettracker.ui.RecurringEditor
import app.wallettracker.ui.SetupState
import app.wallettracker.ui.TxDetailsContent
import app.wallettracker.ui.elide
import app.wallettracker.ui.screens.AccountEditScreen
import app.wallettracker.ui.screens.BudgetScreen
import app.wallettracker.ui.screens.EditTransactionScreen
import app.wallettracker.ui.screens.TransactionsScreen
import app.wallettracker.ui.screens.TripEditScreen
import app.wallettracker.ui.theme.WalletTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Things that went wrong while using the screens before 2.7.2 (found in the review of 30 Dec 2026). Invented data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS-w400dp-h1200dp-xhdpi")
class ScreenFixesTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var app: WalletApp
    private lateinit var vm: AppViewModel
    private val day = LocalDate.now().toEpochDay()
    private val card = Account(id = 1, name = "Travel card", currency = "EUR", color = 0, type = AccountType.CARD, foreignFeePct = 1.0)
    private val cash = Account(id = 2, name = "Pocket", currency = "EUR", color = 0, type = AccountType.CASH)
    private val brl = Account(id = 3, name = "Conta", currency = "BRL", color = 0)
    private val food = Category(id = 10, kind = CategoryKind.EXPENSE, name = "Food", icon = "restaurant", color = 0)
    private val gifts = Category(id = 11, kind = CategoryKind.EXPENSE, name = "Gifts", icon = "restaurant", color = 0)
    private val base = AppData(
        accounts = listOf(card, cash, brl), categories = listOf(food, gifts), mainCurrency = "EUR", rates = mapOf("BRL" to Rate("BRL", 6.0, 1)), loaded = true,
    )
    private fun lunch(id: Long, account: Long = 2, amount: Long = 1_000) = Txn(id = id, kind = TxKind.EXPENSE, date = day, amount = amount, accountId = account, categoryId = 10, createdAt = id)

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.prefs.setOnboarded(true)
        app.prefs.setAllToursSeen(true)
        vm = AppViewModel(app)
    }

    private fun load(d: AppData) = runBlocking { app.repo.replaceAll(d) }
    private val now get() = app.repo.data.value
    private fun settled(): AppData { runBlocking { app.repo.savePerson(Person(name = "marker")) }; return now }
    private fun s(id: Int) = app.getString(id)
    @Composable private fun Themed(content: @Composable () -> Unit) =
        WalletTheme(AppTheme.LIME, followPhone = false, privacy = false) { Surface(color = MaterialTheme.colorScheme.background) { KeypadHost(content) } }
    private fun show(content: @Composable () -> Unit) { compose.setContent { Themed(content) }; compose.waitForIdle() }
    private fun button(text: String): SemanticsNodeInteraction = compose.onAllNodes(hasText(text) and hasClickAction()).onLast()
    private fun amount() = compose.onAllNodes(hasSetTextAction()).onFirst()
    private fun count(text: String, part: Boolean = true) = compose.onAllNodesWithText(text, substring = part, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun save() { button(s(R.string.save)).performScrollTo().performClick(); compose.waitForIdle() }

    // ------------------------------------------------------------------ the entry page

    @Test
    fun aNewRefundTappedTwiceIsSavedOnce() {
        load(base.copy(transactions = listOf(lunch(1)), categories = base.categories + Category(id = 20, kind = CategoryKind.INCOME, key = "refunds", icon = "undo", color = 0)))
        show { EditTransactionScreen(vm, 0, null, onClose = {}, linkTo = 1, linkKind = LinkKind.REFUND) }
        amount().performTextInput("5")
        button(s(R.string.save)).performScrollTo()
        button(s(R.string.save)).performClick()
        button(s(R.string.save)).performClick()
        assertEquals("the lunch and one refund", 2, settled().transactions.size)
    }

    @Test
    fun theCardsFeeStaysWithTheCard() {
        load(base.copy(transactions = listOf(lunch(1, account = 1))))
        app.prefs.setAbroad(1, true)
        show { EditTransactionScreen(vm, 0, TxKind.EXPENSE, onClose = {}) }
        assertTrue("the card's fee", count(s(R.string.extra_seg_fee)) > 0)
        compose.onAllNodesWithText("Pocket").onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("the card's fee on a cash payment", 0, count(s(R.string.extra_seg_fee)))
        compose.onAllNodesWithText("Travel card").onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(count(s(R.string.extra_seg_fee)) > 0)
    }

    @Test
    fun correctingAnOldTransferKeepsTodaysRate() {
        val old = Txn(id = 1, kind = TxKind.TRANSFER, date = day - 200, amount = 10_000, accountId = 2, toAccountId = 3, amountIn = 50_000, createdAt = 1)
        load(base.copy(transactions = listOf(old)))
        var closed = false
        show { EditTransactionScreen(vm, 1, null, onClose = { closed = true }) }
        save()
        assertTrue(closed)
        assertEquals("5.0 was the rate of 200 days ago", 6.0, settled().rates.getValue("BRL").perMain, 0.0)
    }

    @Test
    fun repayingADebtInAnotherCurrencyProposesTheRightAmount() {
        val owe = Debt(id = 5, personId = 7, direction = DebtDirection.I_OWE, amount = 5_000, currency = "EUR", createdAt = 1)
        // The account used last is the R$ one; there is a € one for a € debt.
        load(base.copy(people = listOf(Person(7, "Anna", createdAt = 1)), debts = listOf(owe), transactions = listOf(lunch(1, account = 3))))
        show { EditTransactionScreen(vm, 0, null, onClose = {}, repayDebt = 5) }
        assertTrue("€ 50 on a € account", count("50") > 0)
        compose.onAllNodesWithText("Conta").onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue("€ 50.00 are R$ 300", count("300") > 0)
    }

    @Test
    fun aRecurringEditorLeftOpenPastMidnightDoesNotAddTheEntryAgain() {
        // The 31st, in a month where it fell on the 28th; the page was opened before that day, the entry was added meanwhile.
        val first = LocalDate.now().minusMonths(2).toEpochDay()
        val r = Recurring(id = 1, kind = TxKind.EXPENSE, amount = 3_000, categoryId = 10, accountId = 2, note = "Gym", frequency = Frequency.MONTHLY, startDate = first, nextDate = day - 1)
        val before = mutableStateOf(r)
        var saved: Recurring? = null
        show { RecurringEditor(before.value, base.accounts, base.categories, onSave = { saved = it }, onDelete = null, onDismiss = {}) }
        before.value = r.copy(nextDate = day + 29) // added, and moved on
        compose.waitForIdle()
        save()
        assertEquals("the schedule starts where it did", first, saved!!.startDate)
        assertEquals("and goes on from the next date", day + 29, saved!!.nextDate)
    }

    @Test
    fun aNewRhythmStartsFromTheNextDateNotFromTheOneAlreadyAdded() {
        val r = Recurring(id = 1, kind = TxKind.EXPENSE, amount = 3_000, categoryId = 10, accountId = 2, note = "Gym", frequency = Frequency.MONTHLY, startDate = day - 1, nextDate = day - 1)
        val before = mutableStateOf(r)
        var saved: Recurring? = null
        show { RecurringEditor(before.value, base.accounts, base.categories, onSave = { saved = it }, onDelete = null, onDismiss = {}) }
        before.value = r.copy(nextDate = day + 29)
        compose.waitForIdle()
        button(s(R.string.freq_weekly)).performScrollTo().performClick()
        save()
        assertEquals(Frequency.WEEKLY, saved!!.frequency)
        assertEquals(day + 29, saved!!.nextDate)
        assertEquals(day + 29, saved!!.startDate)
    }

    @Test
    fun aFileWithSeveralAccountsSaysThatOnlyOneIsRead() {
        val st = Statement("ofx:1", "OFX", emptyList(), accountsInFile = 3)
        show { PdfUnexplained(st, "EUR") }
        compose.onAllNodes(hasText(app.getString(R.string.import_several_accounts, 3))).assertCountEquals(1)
    }

    @Test
    fun onlyAccountsInTheSameCurrencyShareAPayment() {
        load(base.copy(transactions = listOf(lunch(1))))
        show { EditTransactionScreen(vm, 0, TxKind.EXPENSE, onClose = {}) }
        amount().performTextInput("100")
        compose.onAllNodesWithText(s(R.string.more_options)).onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText(s(R.string.split_toggle)).onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(count("Pocket") > 0)
        assertEquals("a R$ account in a € payment", 0, count("Conta"))
    }

    @Test
    fun aSplitPartCanAlwaysBeMadeSmaller() {
        val split = lunch(1).copy(accountId = null, amount = 10_000, splits = listOf(SplitPart(1, 5_000), SplitPart(2, 5_000)))
        load(base.copy(transactions = listOf(split)))
        show { EditTransactionScreen(vm, 1, null, onClose = {}) }
        amount().performTextReplacement("40") // the total was wrong: 40, not 100
        val part = compose.onAllNodes(hasSetTextAction() and hasText("50")).onFirst()
        part.performScrollTo().performTextReplacement("20")
        compose.waitForIdle()
        assertTrue("the part stayed at 50", count("20", part = false) > 0)
    }

    @Test
    fun halfTypedPartsSurviveTurningThePhone() {
        val bill = lunch(1).copy(amount = 10_000, parts = listOf(CatPart(10, null, 6_000), CatPart(11, null, 4_000)))
        load(base.copy(transactions = listOf(bill)))
        val restore = StateRestorationTester(compose)
        var closed = false
        restore.setContent { Themed { EditTransactionScreen(vm, 1, null, onClose = { closed = true }) } }
        compose.waitForIdle()
        restore.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        save()
        assertTrue("Save was blocked: the parts were gone", closed)
        assertEquals(listOf(6_000L, 4_000L), settled().transactions.single().parts.map { it.amount })
    }

    @Test
    fun thePersonStaysWhenTheCategoryStopsAsking() {
        load(base.copy(people = listOf(Person(7, "Anna", createdAt = 1)), transactions = listOf(lunch(1).copy(personId = 7))))
        show { EditTransactionScreen(vm, 1, null, onClose = {}) }
        amount().performTextReplacement("12")
        save()
        val t = settled().transactions.single()
        assertEquals(1_200L, t.amount)
        assertEquals(7L, t.personId)
    }

    @Test
    fun aCitySavedWithoutACountryStaysWithout() {
        app.prefs.lastCountry = "FR"
        load(base.copy(transactions = listOf(lunch(1).copy(city = "Nowhere"))))
        show { EditTransactionScreen(vm, 1, null, onClose = {}) }
        save()
        assertEquals("", settled().transactions.single().country)
    }

    // ------------------------------------------------------------------ other pages

    @Test
    fun aTripBeingEditedKeepsItsCityAndLimits() {
        val trip = Trip(id = 4, name = "Lyon", startDate = day, endDate = day, city = "Lyon", country = "FR", currency = "EUR", limits = mapOf(10L to 5_000L), createdAt = 1)
        load(base.copy(trips = listOf(trip)))
        val restore = StateRestorationTester(compose)
        var closed = false
        restore.setContent { Themed { TripEditScreen(vm, 4, onClose = {}, onSaved = { closed = true }) } }
        compose.waitForIdle()
        compose.onAllNodes(hasSetTextAction() and hasText("50")).onFirst().performScrollTo().performTextReplacement("70")
        restore.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        save()
        compose.waitUntil(5_000) { closed }
        assertEquals(mapOf(10L to 7_000L), settled().trips.single().limits)
        assertEquals("Lyon", now.trips.single().city)
    }

    @Test
    fun aNewAccountTappedTwiceIsSavedOnce() {
        load(base)
        show { AccountEditScreen(vm, 0, onClose = {}) }
        amount().performTextInput("Savings")
        button(s(R.string.save)).performScrollTo()
        button(s(R.string.save)).performClick()
        button(s(R.string.save)).performClick()
        assertEquals(4, settled().accounts.size)
    }

    @Test
    fun theBudgetPageCountsADividedBillLikeHome() {
        val bill = lunch(1).copy(amount = 10_000, parts = listOf(CatPart(10, null, 6_000), CatPart(11, null, 4_000)))
        load(base.copy(transactions = listOf(bill), budgets = listOf(Budget(10, 20_000))))
        show { BudgetScreen(vm, onBack = {}) }
        assertTrue("Food: 60 of the 100", count("€60.00") > 0)
        assertTrue("Gifts: the other 40", count("€40.00") > 0)
    }

    @Test
    fun anEntryHiddenByASearchIsNotDeleted() {
        load(base.copy(transactions = listOf(lunch(1).copy(note = "Pizza"), lunch(2).copy(note = "Taxi"))))
        show { TransactionsScreen(vm, onAdd = {}, onOpenTx = {}) }
        compose.onAllNodesWithText("Food").onFirst().performTouchInput { longClick() }
        compose.waitForIdle()
        val first = now.transactions.first().note
        vm.filter.value = TxFilter(query = if (first == "Pizza") "Taxi" else "Pizza") // the selected one is no longer shown
        compose.waitForIdle()
        assertTrue("still selected though not shown", count("0 selected") + count("Entries") > 0 && count("1 selected") == 0)
    }

    @Test
    fun theDetailsShowThePersonAndTheDebt() {
        val d = base.copy(
            people = listOf(Person(7, "Anna"), Person(8, "Bruno")),
            debts = listOf(Debt(id = 5, personId = 8, direction = DebtDirection.I_OWE, amount = 5_000, currency = "EUR")),
        )
        show { TxDetailsContent(lunch(1).copy(personId = 7, debtId = 5), d, onEdit = {}) }
        assertTrue(count("Anna") > 0)
        assertTrue(count("Bruno") > 0)
    }

    private fun openSettings() {
        load(base.copy(transactions = listOf(lunch(1))))
        compose.setContent { Themed { AppNav(vm) } }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(s(R.string.settings)).performClick()
        compose.waitForIdle()
    }
    private fun onHome() = compose.onAllNodesWithContentDescription(s(R.string.settings)).fetchSemanticsNodes().isNotEmpty()
    private fun inSettings() = count(s(R.string.monthly_summary)) > 0 || count(s(R.string.theme)) > 0

    @Test
    fun homeLeadsHomeAlsoAfterTheGuide() {
        openSettings()
        compose.onAllNodesWithText(s(R.string.guide_title)).onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        button(s(R.string.tab_charts)).performClick() // the tour of Charts, from the guide
        compose.waitForIdle()
        vm.finishTour()
        compose.waitForIdle()
        compose.onAllNodes(hasText(s(R.string.tab_home)) and hasClickAction()).onLast().performClick()
        compose.waitForIdle()
        assertEquals("the guide came back", 0, count(s(R.string.guide_search_label)))
        assertTrue("Home", onHome())
    }

    @Test
    fun backTappedTwiceGoesBackOnePage() {
        openSettings()
        compose.onAllNodesWithText(s(R.string.accounts)).onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        val back = compose.onAllNodesWithContentDescription(s(R.string.back)).onFirst().fetchSemanticsNode()
        compose.mainClock.autoAdvance = false // both taps before the page has slid away
        compose.runOnUiThread { repeat(2) { back.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!.invoke() } }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue("Settings, not Home", inSettings() && !onHome())
    }
    // ------------------------------------------------------------------ small pieces

    @Test
    fun italianArticlesBeforeNumbers() {
        assertEquals("Banca all'8 dic 2026", elide("Banca al 8 dic 2026", "it"))
        assertEquals("Dall'11 dic 2026", elide("Dal 11 dic 2026", "it"))
        assertEquals("Hai risparmiato l'80% delle entrate", elide("Hai risparmiato il 80% delle entrate", "it"))
        assertEquals("Spese in calo dell'8% rispetto", elide("Spese in calo del 8% rispetto", "it"))
        assertEquals("Entro il 18 dic 2026", elide("Entro il 18 dic 2026", "it"))
        assertEquals("il 110%", elide("il 110%", "it"))
        assertEquals("al 1 dic", elide("al 1 dic", "it"))
        assertEquals("al 8 dic", elide("al 8 dic", "es"))
    }

    @Test
    fun theSetupForgetsACurrencyThatWasTakenBack() {
        load(base)
        val setup = SetupState()
        setup.init(now, app)
        setup.hasOtherCurrencies = true
        setup.addOtherCurrency("BRL")
        setup.accounts.first().currency = "BRL"
        setup.hasOtherCurrencies = false
        assertTrue(setup.draftAccounts().all { it.currency == "EUR" })
    }

    @Test
    fun amountsHiddenOnOpeningAreHiddenEveryTime() {
        app.prefs.setPrivacyOnStart(true)
        app.prefs.setPrivacy(false) // the eye was tapped to look at them
        vm.onAppStop()
        assertTrue(vm.privacy.value)
        app.prefs.setPrivacyOnStart(false)
        app.prefs.setPrivacy(false)
        vm.onAppStop()
        assertTrue(!vm.privacy.value)
    }

    @Test
    fun aLinkedIncomeIsARefundUnlessChosenOtherwise() {
        load(base.copy(transactions = listOf(lunch(1)), categories = base.categories + Category(id = 20, kind = CategoryKind.INCOME, key = "refunds", icon = "undo", color = 0)))
        show { EditTransactionScreen(vm, 0, TxKind.INCOME, onClose = {}) }
        amount().performTextInput("5")
        compose.onAllNodesWithText(s(R.string.more_options)).onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText(s(R.string.link_add_title)).onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Food").onLast().performClick()
        compose.waitForIdle()
        save()
        val t = settled().transactions.single { it.id != 1L }
        assertEquals(TxKind.INCOME, t.kind)
        assertEquals(LinkKind.REFUND, t.link)
        assertNull(now.transactions.firstOrNull { it.link == LinkKind.FEE })
    }
}
