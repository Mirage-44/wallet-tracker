package app.wallettracker

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import app.wallettracker.data.Account
import app.wallettracker.data.AppData
import app.wallettracker.data.AppTheme
import app.wallettracker.data.AccountType
import app.wallettracker.data.Repository
import app.wallettracker.data.statements.BankStatements
import app.wallettracker.data.statements.StatementFile
import app.wallettracker.data.statements.TableImport
import app.wallettracker.domain.ImportPlan
import app.wallettracker.domain.ImportPlanner
import app.wallettracker.data.AutoBackup
import app.wallettracker.data.Backup
import app.wallettracker.data.Budget
import app.wallettracker.data.CatPart
import app.wallettracker.data.Category
import app.wallettracker.data.CategoryKind
import app.wallettracker.data.Debt
import app.wallettracker.data.DebtDirection
import app.wallettracker.data.Frequency
import app.wallettracker.data.Goal
import app.wallettracker.data.HomeSection
import app.wallettracker.data.InboxItem
import app.wallettracker.data.InboxType
import app.wallettracker.data.LinkKind
import app.wallettracker.data.Person
import app.wallettracker.data.Rate
import app.wallettracker.data.Recurring
import app.wallettracker.data.Subcategory
import app.wallettracker.data.Trip
import app.wallettracker.data.TxKind
import app.wallettracker.data.Txn
import app.wallettracker.domain.Calc
import app.wallettracker.domain.Decision
import app.wallettracker.domain.Period
import app.wallettracker.domain.PeriodType
import app.wallettracker.domain.TxFilter
import app.wallettracker.ui.screens.HomeActions
import app.wallettracker.ui.screens.HomeModel
import app.wallettracker.ui.screens.HomePanel
import app.wallettracker.ui.theme.WalletTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlinx.coroutines.runBlocking
import java.time.LocalDate

/** Money that got lost, doubled or shown wrong before 2.7.2 (found in the review of 30 Dec 2026). Invented data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS-w400dp-h880dp-xxhdpi")
class MoneyFixesTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var app: WalletApp
    private val today = LocalDate.now()
    private val day = today.toEpochDay()
    private val eur = Account(id = 1, name = "Bank", currency = "EUR", color = 0)
    private val brl = Account(id = 2, name = "Conta", currency = "BRL", color = 0)
    private val food = Category(id = 10, kind = CategoryKind.EXPENSE, name = "Food", icon = "restaurant", color = 0)
    private val gifts = Category(id = 11, kind = CategoryKind.EXPENSE, name = "Gifts", icon = "restaurant", color = 0)
    private fun rate(v: Double) = mapOf("BRL" to Rate("BRL", v))
    private fun base(rate: Double? = 6.3) = AppData(
        accounts = listOf(eur, brl), categories = listOf(food, gifts), mainCurrency = "EUR",
        rates = rate?.let { rate(it) } ?: emptyMap(), loaded = true,
    )

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun load(d: AppData) = runBlocking { app.repo.replaceAll(d) }
    private val now get() = app.repo.data.value

    /** Waits until every change asked for so far is saved (changes run one after the other). */
    private fun settled(): AppData {
        runBlocking { app.repo.savePerson(Person(name = "marker")) }
        return now
    }

    // ------------------------------------------------------------------ totals

    @Test
    fun aLossInOneCurrencyIsNotShownAsAGain() {
        // Earned € 1,000, spent R$ 600 (€ 100): the net is +€ 900, made of +€ 1,000 and −R$ 600.
        val d = base(6.0).copy(
            transactions = listOf(
                Txn(id = 1, kind = TxKind.INCOME, date = day, amount = 100_000, accountId = 1),
                Txn(id = 2, kind = TxKind.EXPENSE, date = day, amount = 60_000, accountId = 2, categoryId = 10),
            ),
        )
        compose.setContent {
            WalletTheme(AppTheme.LIME, followPhone = false, privacy = false) {
                HomePanel(HomeSection.MONTH, size = 1, HomeModel(d), privacy = false, actions = HomeActions())
            }
        }
        fun count(text: String) = compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size
        assertEquals("a loss with a plus sign", 0, count("+R\$600.00"))
        assertTrue("the loss with its minus sign", count("−R\$600.00") >= 1)
    }

    @Test
    fun theSameMonthAddsUpTheSameEverywhere() {
        // 40 bus tickets of R$ 5.00 at 6.35 are R$ 200.00 = € 31.50, not 40 times a rounded € 0.79.
        val tickets = (1..40L).map { Txn(id = it, kind = TxKind.EXPENSE, date = day, amount = 500, accountId = 2, categoryId = 10) }
        val d = base(6.35).copy(transactions = tickets, budgets = listOf(Budget(null, 10_000), Budget(10, 10_000)))
        val month = Period(PeriodType.MONTH, today)
        assertEquals(3_150L, Calc.inOut(d, tickets).spending)
        assertEquals(listOf(10L to 3_150L), Calc.spendingByCategory(d, month))
        assertEquals(listOf(3_150L, 3_150L), Calc.budgetUse(d, month).map { it.spent })
        assertEquals(3_150L, Calc.monthlyTotals(d, listOf(java.time.YearMonth.from(today))).single().spending)
        assertEquals(3_150L, Calc.spendingSeries(d, month, today).second.sumOf { it.value })
    }

    @Test
    fun aTripsCategoriesAddUpToItsTotal() {
        val trip = Trip(id = 5, name = "Trip", startDate = day, endDate = day, currency = "BRL")
        val d = base().copy(
            trips = listOf(trip),
            transactions = listOf(Txn(id = 1, kind = TxKind.EXPENSE, date = day, amount = 10_000, accountId = 2, categoryId = 10, tripId = 5)),
        )
        val use = Calc.tripUse(d, trip, today)
        assertEquals(10_000L, use.spent)
        assertEquals(listOf(10L to 10_000L), use.byCategory)
    }

    // ------------------------------------------------------------------ debts

    private val owed = Debt(id = 3, personId = 7, direction = DebtDirection.OWED_TO_ME, amount = 10_000, currency = "BRL", createdAt = 1)

    @Test
    fun aDebtPaidBackInAnotherCurrencyStaysPaid() {
        load(base().copy(people = listOf(Person(7, "Anna", createdAt = 1)), debts = listOf(owed)))
        // R$ 100.00 at 6.30 = € 15.87, which is R$ 99.98 when turned back.
        app.repo.settleDebt(now.debts.single(), Txn(kind = TxKind.INCOME, date = day, amount = 1_587, accountId = 1))
        assertTrue("still open for 2 cents", settled().openDebts.isEmpty())
        // The rate moves: what was paid back is still paid back.
        app.repo.setRate("BRL", 6.0)
        assertTrue("open again after a new rate", settled().openDebts.isEmpty())
        // It was only € 5 after all: open again; and corrected once more: closed.
        app.repo.setRate("BRL", 6.3)
        val entry = settled().transactions.single()
        app.repo.saveTxn(entry.copy(amount = 500))
        assertEquals(1, settled().openDebts.size)
        app.repo.saveTxn(entry)
        assertTrue(settled().openDebts.isEmpty())
        // The entry that closed it is deleted: the debt is open again.
        app.repo.deleteTxn(now.transactions.single().id)
        assertEquals(1, settled().openDebts.size)
    }

    @Test
    fun aDebtPaidBackInPartStaysOpen() {
        load(base().copy(people = listOf(Person(7, "Anna", createdAt = 1)), debts = listOf(owed)))
        app.repo.settleDebt(now.debts.single(), Txn(kind = TxKind.INCOME, date = day, amount = 1_000, accountId = 1))
        assertEquals(1, settled().openDebts.size)
    }

    /** Repaid with € 15.87, and so settled. */
    private fun settledInEuros(): Txn {
        load(base().copy(people = listOf(Person(7, "Anna", createdAt = 1)), debts = listOf(owed)))
        app.repo.settleDebt(now.debts.single(), Txn(kind = TxKind.INCOME, date = day, amount = 1_587, accountId = 1))
        assertTrue(settled().openDebts.isEmpty())
        return now.transactions.single()
    }

    @Test
    fun aDebtIsOpenAgainWhenItsRepaymentNoLongerRepaysIt() {
        val entry = settledInEuros()
        app.repo.saveTxn(entry.copy(debtId = null))
        assertEquals("the entry repays nothing now", 1, settled().openDebts.size)
        app.repo.saveTxn(entry)
        assertTrue(settled().openDebts.isEmpty())
        app.repo.saveTxn(entry.copy(accountId = 2, amount = 5_000)) // R$ 50.00 of the R$ 100.00, in the debt's own currency
        assertEquals(5_000L, settled().openDebts.single().let { now.debtRemaining(it) })
    }

    @Test
    fun aDebtRepaidInTwoCurrenciesFollowsBothEntries() {
        load(base().copy(people = listOf(Person(7, "Anna", createdAt = 1)), debts = listOf(owed)))
        fun pay(amount: Long, account: Long) = app.repo.settleDebt(now.debts.single(), Txn(kind = TxKind.INCOME, date = day, amount = amount, accountId = account))
        pay(5_000, 2) // R$ 50.00
        assertEquals(1, settled().openDebts.size)
        pay(794, 1) // and € 7.94 = R$ 50.02
        assertTrue(settled().openDebts.isEmpty())
        app.repo.deleteTxn(now.transactions.single { it.accountId == 2L }.id)
        assertEquals("R$ 50.00 are due again", 1, settled().openDebts.size)
        // The other way round: first in euros, then the rest in reais.
        pay(4_999, 2)
        assertTrue(settled().openDebts.isEmpty())
        app.repo.setRate("BRL", 6.0)
        assertTrue("open again after a new rate", settled().openDebts.isEmpty())
    }

    @Test
    fun aRepaymentDeletedWhileThereIsNoRateOpensTheDebt() {
        load(base().copy(people = listOf(Person(7, "Anna", createdAt = 1)), debts = listOf(owed)))
        repeat(2) { app.repo.settleDebt(settled().debts.single(), Txn(kind = TxKind.INCOME, date = day, amount = 794, accountId = 1, createdAt = it + 1L)) }
        assertTrue(settled().openDebts.isEmpty())
        app.repo.deleteRate("BRL")
        app.repo.deleteTxn(settled().transactions.first().id)
        assertEquals(1, settled().openDebts.size)
    }

    @Test
    fun aDebtClosedByHandCanBeOpenedAgain() {
        load(base().copy(people = listOf(Person(7, "Anna", createdAt = 1)), debts = listOf(owed)))
        app.repo.settleDebt(now.debts.single(), Txn(kind = TxKind.INCOME, date = day, amount = 800, accountId = 1))
        app.repo.saveDebt(settled().debts.single().copy(closed = true))
        assertTrue(settled().openDebts.isEmpty())
        app.repo.saveDebt(now.debts.single().copy(closed = false))
        assertEquals(1, settled().openDebts.size)
    }

    @Test
    fun aDebtThatGrowsIsOpenAgain() {
        settledInEuros()
        app.repo.saveDebt(now.debts.single().copy(amount = 20_000))
        assertEquals(1, settled().openDebts.size)
    }

    @Test
    fun aRepaymentWithAFeeSettlesTheDebtToo() {
        load(base().copy(people = listOf(Person(7, "Anna", createdAt = 1)), debts = listOf(owed.copy(direction = DebtDirection.I_OWE))))
        app.repo.saveTxnWithLinked(
            Txn(kind = TxKind.EXPENSE, date = day, amount = 1_587, accountId = 1, categoryId = 10, debtId = 3),
            listOf(Txn(kind = TxKind.EXPENSE, date = day, amount = 16, accountId = 1, link = LinkKind.FEE)),
        )
        assertTrue(settled().openDebts.isEmpty())
    }

    // ------------------------------------------------------------------ recurring entries

    private fun recurringTransfer(next: Long = day) = Recurring(
        kind = TxKind.TRANSFER, amount = 10_000, accountId = 1, toAccountId = 2, frequency = Frequency.MONTHLY, startDate = next, nextDate = next,
    )

    @Test
    fun aRecurringTransferIsConvertedForTheOtherCurrency() {
        load(base())
        app.repo.saveRecurring(recurringTransfer())
        val t = settled().transactions.single()
        assertEquals(63_000L, t.received)
        assertEquals(63_000L, Calc.balances(now)[2L])
    }

    @Test
    fun withoutARateTheRecurringTransferWaits() {
        load(base(rate = null))
        app.repo.saveRecurring(recurringTransfer())
        assertTrue(settled().transactions.isEmpty())
        assertEquals("still due", day, now.recurring.single().nextDate)
        app.repo.setRate("BRL", 6.3)
        assertEquals(63_000L, settled().transactions.single().received)
    }

    @Test
    fun switchingARecurringEntryBackOnDoesNotAddTheMissedOnes() {
        val start = today.minusMonths(4).toEpochDay()
        val paused = Recurring(id = 1, kind = TxKind.EXPENSE, amount = 3_000, categoryId = 10, accountId = 1, startDate = start, nextDate = start, active = false)
        load(base().copy(recurring = listOf(paused)))
        app.repo.saveRecurring(paused.copy(active = true))
        val d = settled()
        assertTrue("entries for the paused months", d.transactions.all { it.date == day })
        assertTrue(d.recurring.single().nextDate > day)
    }

    @Test
    fun savingAnEditorOpenedBeforeMidnightDoesNotAddTheSameEntryTwice() {
        val r = Recurring(id = 1, kind = TxKind.EXPENSE, amount = 3_000, categoryId = 10, accountId = 1, startDate = day, nextDate = day)
        load(base().copy(recurring = listOf(r)))
        app.repo.refreshRecurring()
        assertEquals(1, settled().transactions.size)
        app.repo.saveRecurring(r.copy(note = "Gym")) // the editor still holds yesterday's "next date"
        assertEquals(1, settled().transactions.size)
    }

    // ------------------------------------------------------------------ main currency, bank balance

    @Test
    fun aNewMainCurrencyConvertsTheBudgets() {
        load(base(6.0).copy(budgets = listOf(Budget(null, 50_000), Budget(10, 10_000))))
        app.repo.setMainCurrency("BRL")
        assertEquals(listOf(300_000L, 60_000L), settled().budgets.map { it.amount })
    }

    @Test
    fun aligningToAnOldStatementKeepsWhatHappenedSince() {
        // On the 1st the bank had 1,000.00 and the app 990.00; since then 200.00 were spent.
        val then = day - 20
        load(
            base().copy(
                accounts = listOf(eur.copy(startBalance = 99_000, balanceDate = then - 30), brl),
                transactions = listOf(Txn(id = 1, kind = TxKind.EXPENSE, date = day - 5, amount = 20_000, accountId = 1, categoryId = 10)),
                inbox = listOf(InboxItem(id = 4, type = InboxType.BALANCE, accountId = 1, expected = 100_000, date = then)),
            ),
        )
        app.repo.alignBalance(now.inbox.single())
        assertEquals("1,000.00 then, minus 200.00", 80_000L, Calc.balances(settled())[1L])
        assertTrue(now.inboxOpen.isEmpty())
    }

    @Test
    fun anOutOfDateWarningDoesNotMoveACorrectedBalance() {
        // The balance was corrected by hand yesterday; the warning is about a day before that.
        load(
            base().copy(
                accounts = listOf(eur.copy(startBalance = 70_000, balanceDate = day - 1), brl),
                inbox = listOf(InboxItem(id = 4, type = InboxType.BALANCE, accountId = 1, expected = 100_000, date = day - 30)),
            ),
        )
        app.repo.alignBalance(now.inbox.single())
        assertEquals(70_000L, Calc.balances(settled())[1L])
        assertTrue(now.inboxOpen.isEmpty())
    }

    // ------------------------------------------------------------------ importing a bank statement
    private val cash = Account(id = 3, name = "Pocket", currency = "EUR", color = 0, type = AccountType.CASH)
    private fun d(back: Int): String = today.minusDays(back.toLong()).toString()

    private fun import(csv: String, plan: ImportPlan = planOf(csv)): Repository.ImportResult = runBlocking {
        app.repo.applyImport(plan, plan.lines.map { if (it.kind == TxKind.TRANSFER) it else it.copy(categoryId = 10) })
    }

    private fun planOf(csv: String): ImportPlan {
        val st = when (val f = BankStatements.read("statement.csv", csv.trimIndent().toByteArray())) {
            is StatementFile.Ready -> f.statement
            is StatementFile.Table -> TableImport.apply(f.table, f.table.guess)
        }
        return ImportPlanner.plan(st, 1, now)
    }

    @Test
    fun twoIdenticalWithdrawalsAreTwoWithdrawals() {
        load(base().copy(accounts = listOf(eur, brl, cash)))
        val r = import("Data;Descrizione;Importo\n${d(2)};PRELIEVO ATM VIA ROMA;-100,00\n${d(2)};PRELIEVO ATM VIA ROMA;-100,00")
        assertEquals(2, r.imported)
        assertEquals(listOf(10_000L, 10_000L), now.transactions.map { it.amount })
        // The same file again adds nothing.
        assertEquals(0, planOf("Data;Descrizione;Importo\n${d(2)};PRELIEVO ATM VIA ROMA;-100,00\n${d(2)};PRELIEVO ATM VIA ROMA;-100,00").lines.size)
    }

    @Test
    fun oneWithdrawalTypedByHandAndTwoAtTheBank() {
        val typed = Txn(id = 5, kind = TxKind.TRANSFER, date = day - 2, amount = 10_000, accountId = 1, toAccountId = 3, createdAt = 1)
        load(base().copy(accounts = listOf(eur, brl, cash), transactions = listOf(typed)))
        import("Data;Descrizione;Importo\n${d(2)};PRELIEVO ATM VIA ROMA;-100,00\n${d(2)};PRELIEVO ATM VIA ROMA;-100,00")
        assertEquals("the forgotten one is added", 2, now.transactions.size)
    }

    @Test
    fun anOldStatementThatMatchesGivesNoWarning() {
        // 20 days ago the bank had 90.00, and the app too; 30.00 more were spent since.
        load(
            base().copy(
                accounts = listOf(eur.copy(startBalance = 10_000, balanceDate = day - 60), brl),
                transactions = listOf(Txn(id = 1, kind = TxKind.EXPENSE, date = day - 5, amount = 3_000, accountId = 1, categoryId = 10)),
            ),
        )
        val r = import("Data;Descrizione;Importo;Saldo\n${d(21)};CARTOLERIA LUNA;-4,00;96,00\n${d(20)};LIBRERIA LUME;-6,00;90,00")
        assertEquals(2, r.imported)
        assertFalse("the balances match on the statement's day", r.balanceMismatch)
        assertTrue(now.inboxOpen.isEmpty())
    }

    @Test
    fun aStatementFromBeforeTheBalanceWasSetIsNotCompared() {
        // The balance was set 10 days ago (right); the statement ends before that, and what happened in between isn't in the app.
        load(base().copy(accounts = listOf(eur.copy(startBalance = 50_000, balanceDate = day - 10), brl)))
        val r = import("Data;Descrizione;Importo;Saldo\n${d(21)};CARTOLERIA LUNA;-4,00;796,00\n${d(20)};LIBRERIA LUME;-6,00;790,00")
        assertFalse(r.balanceMismatch)
        assertTrue(now.inboxOpen.isEmpty())
        assertEquals("today's balance stays", 50_000L, Calc.balances(now)[1L])
    }

    /** Typed by hand: € 12.50 at the bar, [back] days ago; the bank shows it 20 days ago and then 83.50. */
    private fun barTypedByHand(back: Int): Pair<String, ImportPlan> {
        load(
            base().copy(
                accounts = listOf(eur.copy(startBalance = 10_000, balanceDate = day - 60), brl),
                transactions = listOf(Txn(id = 1, kind = TxKind.EXPENSE, date = day - back, amount = 1_250, accountId = 1, categoryId = 10, note = "Bar Luna", createdAt = 1)),
            ),
        )
        val csv = "Data;Descrizione;Importo;Saldo\n${d(21)};CARTOLERIA SOLE;-4,00;96,00\n${d(20)};BAR LUNA;-12,50;83,50"
        return csv to planOf(csv)
    }

    @Test
    fun aLineThatMayBeAnEntryAlreadyTypedIsNotCountedTwice() {
        val (csv, plan) = barTypedByHand(20)
        val r = import(csv, plan) // left undecided: it waits in "To handle"
        assertEquals(1, r.toInbox)
        assertFalse("the balances are the same", r.balanceMismatch)
    }

    @Test
    fun aPurchaseTypedADayLaterIsNoDifference() {
        val (csv, plan) = barTypedByHand(19)
        val r = import(csv, plan.copy(lines = plan.lines.map { if (it.duplicateOf != null) it.copy(decision = Decision.SKIP) else it }))
        assertFalse("the bank's 20th is the app's 19th", r.balanceMismatch)
    }

    @Test
    fun anotherPurchaseLikeTheLastOneIsNotInTheBanksBalance() {
        // € 12.50 at the bar twice: on the statement's last day (bank), and the day after (typed by hand).
        val (csv, plan) = barTypedByHand(19)
        val r = import(csv, plan.copy(lines = plan.lines.map { if (it.duplicateOf != null) it.copy(decision = Decision.IMPORT) else it }))
        assertEquals(2, r.imported)
        assertFalse("83.50 on that day in both", r.balanceMismatch)
    }

    @Test
    fun anOlderStatementKeepsTheWarningAboutALaterDay() {
        load(
            base().copy(
                accounts = listOf(eur.copy(startBalance = 10_000, balanceDate = day - 60), brl),
                inbox = listOf(InboxItem(id = 9, type = InboxType.BALANCE, accountId = 1, expected = 1, date = day - 3)),
            ),
        )
        import("Data;Descrizione;Importo;Saldo\n${d(21)};CARTOLERIA LUNA;-4,00;96,00\n${d(20)};LIBRERIA LUME;-6,00;90,00")
        assertEquals(listOf(day - 3), now.inboxOpen.map { it.date })
    }

    @Test
    fun aStatementThatDoesNotMatchReplacesTheOldWarning() {
        load(
            base().copy(
                accounts = listOf(eur.copy(startBalance = 10_000, balanceDate = day - 60), brl),
                inbox = listOf(InboxItem(id = 9, type = InboxType.BALANCE, accountId = 1, expected = 1, date = day - 40)),
            ),
        )
        val r = import("Data;Descrizione;Importo;Saldo\n${d(21)};CARTOLERIA LUNA;-4,00;95,00\n${d(20)};LIBRERIA LUME;-6,00;89,00")
        assertTrue(r.balanceMismatch)
        val notice = now.inboxOpen.single()
        assertEquals(8_900L, notice.expected)
        assertEquals(day - 20, notice.date)
    }

    @Test
    fun theSameImportRunTwiceSavesOnce() {
        load(base())
        val csv = "Data;Descrizione;Importo\n${d(3)};LIBRERIA LUME;-6,00\n${d(2)};CARTOLERIA LUNA;-4,00"
        val plan = planOf(csv)
        import(csv, plan)
        val again = import(csv, plan) // the page was drawn again while it saved, and "Import" was tapped once more
        assertEquals(0, again.imported)
        assertEquals(2, now.transactions.size)
    }

    // ------------------------------------------------------------------ deleting
    private val bill = Txn(
        id = 1, kind = TxKind.EXPENSE, date = day, amount = 10_000, accountId = 1, categoryId = 10,
        parts = listOf(CatPart(10, null, 6_000), CatPart(11, 21, 4_000)),
    )

    @Test
    fun aCategoryUsedInADividedBillIsInUse() {
        load(base().copy(transactions = listOf(bill), subcategories = listOf(Subcategory(id = 21, categoryId = 11, name = "Birthday"))))
        assertFalse(app.repo.canDeleteCategory(11))
        assertEquals(1, app.repo.subcategoryUses(21))
    }

    @Test
    fun deletingAnAccountTakesItsWaitingBankLinesAlong() {
        load(
            base().copy(
                inbox = listOf(
                    InboxItem(id = 1, type = InboxType.IMPORT_LINE, accountId = 2, amount = -500, date = day, categoryId = 11),
                    InboxItem(id = 2, type = InboxType.BALANCE, accountId = 2, expected = 100, date = day),
                    InboxItem(id = 3, type = InboxType.IMPORT_LINE, accountId = 1, counterAccountId = 2, amount = -500, date = day, categoryId = 11),
                ),
                goals = listOf(Goal(id = 1, name = "Bike", target = 100, currency = "BRL", accountId = 2, color = 0)),
            ),
        )
        app.repo.deleteAccount(2)
        app.repo.deleteCategory(11)
        val left = settled().inbox.single()
        assertEquals(3L, left.id)
        assertNull("the other account is gone", left.counterAccountId)
        assertNull("the category is gone", left.categoryId)
    }

    @Test
    fun movingAPurchaseToAnotherCurrencyConvertsItsFee() {
        load(base())
        app.repo.saveTxnWithFee(Txn(kind = TxKind.EXPENSE, date = day, amount = 10_000, accountId = 1, categoryId = 10), 100)
        val bought = settled().transactions.single { it.link != LinkKind.FEE }
        app.repo.saveTxn(bought.copy(accountId = 2, amount = 63_000))
        val fee = settled().transactions.single { it.link == LinkKind.FEE }
        assertEquals(2L, fee.accountId)
        assertEquals("€ 1.00 = R$ 6.30", 630L, fee.amount)
    }

    // ------------------------------------------------------------------ backup, search

    @Test
    fun aBackupThatWouldBreakTheAppIsRefusedOrRepaired() {
        val good = base().copy(recurring = listOf(recurringTransfer().copy(id = 1)))
        // A recurring entry of an account that isn't in the file can never be added: it's left out.
        val noAccount = Backup.import(Backup.export(good.copy(recurring = good.recurring.map { it.copy(accountId = 99) })))
        assertTrue(noAccount.recurring.isEmpty())
        assertEquals(1, Backup.import(Backup.export(good)).recurring.size)
        // Impossible dates and amounts: the file is damaged, nothing is replaced.
        val badDate = good.copy(recurring = good.recurring.map { it.copy(startDate = 9_000_000_000_000_000, nextDate = 9_000_000_000_000_000) })
        assertThrows(IllegalArgumentException::class.java) { Backup.import(Backup.export(badDate)) }
        val badEntry = good.copy(transactions = listOf(bill.copy(parts = emptyList(), date = Long.MAX_VALUE)))
        assertThrows(IllegalArgumentException::class.java) { Backup.import(Backup.export(badEntry)) }
    }

    @Test
    fun aVeryLongNumberCanBeSearched() {
        assertFalse(TxFilter.amountMatches(bill, "20261230123456789012,50"))
        assertFalse(TxFilter.amountMatches(bill, "20261230123456789012"))
        assertTrue(TxFilter.amountMatches(bill, "100,00"))
    }

    @Test
    fun aClockOnceSetAheadDoesNotStopTheBackups() {
        app.prefs.setBackupUri("content://folder")
        val t = System.currentTimeMillis()
        app.prefs.setLastBackup(t + 400L * 24 * 3_600_000)
        assertTrue(AutoBackup.isDue(app.prefs, t))
        app.prefs.setLastBackup(t - 1_000)
        assertFalse(AutoBackup.isDue(app.prefs, t))
    }
}
