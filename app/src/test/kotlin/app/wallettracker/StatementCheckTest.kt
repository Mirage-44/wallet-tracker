package app.wallettracker

import app.wallettracker.data.Account
import app.wallettracker.data.AppData
import app.wallettracker.data.TxKind
import app.wallettracker.data.Txn
import app.wallettracker.data.statements.Statement
import app.wallettracker.data.statements.StatementLine
import app.wallettracker.domain.ImportPlanner
import app.wallettracker.domain.StatementCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Version 2.2: checking an account against a bank statement. */
class StatementCheckTest {
    private val d0 = LocalDate.of(2026, 11, 1).toEpochDay()
    private val bank = Account(id = 1, name = "Banca", currency = "EUR", startBalance = 100_000, color = 0)
    private val cash = Account(id = 2, name = "Contanti", currency = "EUR", startBalance = 5_000, color = 0)

    private fun data(vararg t: Txn) = AppData(accounts = listOf(bank, cash), transactions = t.toList(), mainCurrency = "EUR", loaded = true)

    @Test
    fun findsForgottenExpensesAndExplainsTheDifference() {
        // Typed by hand: the supermarket (one day off from the bank) and a coffee the bank never saw (cash-like mistake).
        val shop = Txn(id = 1, kind = TxKind.EXPENSE, date = d0 + 3, amount = 4_250, accountId = 1, note = "Supermercato")
        val coffee = Txn(id = 2, kind = TxKind.EXPENSE, date = d0 + 5, amount = 150, accountId = 1, note = "Caffè")
        val other = Txn(id = 3, kind = TxKind.EXPENSE, date = d0 + 5, amount = 999, accountId = 2) // another account: not this check's business
        val d = data(shop, coffee, other)
        // The bank: the supermarket, plus a forgotten pharmacy and a forgotten refund.
        val st = Statement(
            source = "test", format = "CSV",
            lines = listOf(
                StatementLine(d0 + 4, -4_250, description = "SUPERMERCATO CENTRO"),
                StatementLine(d0 + 6, -1_800, description = "FARMACIA"),
                StatementLine(d0 + 9, 500, description = "RIMBORSO"),
            ),
            closingBalance = 100_000 - 4_250 - 1_800 + 500,
        )
        val plan = ImportPlanner.plan(st, 1, d)
        val check = StatementCheck.of(d, st, plan)
        assertEquals(3, check.lines)
        assertEquals(1, check.found)
        assertEquals(listOf("FARMACIA", "RIMBORSO"), check.missing.map { it.line.description }.sorted())
        assertEquals(listOf(2L), check.onlyInApp.map { it.id }) // the coffee: in the app, not at the bank
        assertEquals(100_000L - 4_250 - 150, check.appAtEnd)
        // Bank minus app: −1.800 + 500 (missing) + 150 (the coffee the bank doesn't have).
        assertEquals(-1_800L + 500 + 150, check.difference)
        assertEquals(-1_300L, check.missingEffect)
        assertEquals(150L, check.afterAdding) // still off by the coffee
        assertTrue(!check.allGood)
    }

    @Test
    fun everythingMatches() {
        val t = Txn(id = 1, kind = TxKind.EXPENSE, date = d0, amount = 1_000, accountId = 1)
        val d = data(t)
        val st = Statement("test", "CSV", listOf(StatementLine(d0, -1_000, description = "X")), closingBalance = 99_000)
        val check = StatementCheck.of(d, st, ImportPlanner.plan(st, 1, d))
        assertTrue(check.allGood)
        assertEquals(0L, check.difference)
        // No balance in the file: the user can type it; without it there's no difference to show.
        val noBalance = st.copy(closingBalance = null).let { StatementCheck.of(d, it, ImportPlanner.plan(it, 1, d)) }
        assertNull(noBalance.difference)
        assertEquals(0L, st.copy(closingBalance = null).let { StatementCheck.of(d, it, ImportPlanner.plan(it, 1, d), bankTyped = 99_000) }.difference)
    }

    /** The parts of the difference always add up to it, whatever is wrong. */
    private fun StatementCheck.partsAddUp() = assertEquals(
        difference, parts.sumOf { it.second },
    )

    private fun line(day: Int, amount: Long, text: String, vararg other: Int) = StatementLine(d0 + day, amount, description = text, otherDates = other.map { d0 + it })
    private fun spent(id: Long, day: Int, amount: Long, note: String = "") = Txn(id = id, kind = TxKind.EXPENSE, date = d0 + day, amount = amount, accountId = 1, note = note)
    private fun check(d: AppData, closing: Long?, vararg l: StatementLine, asOf: Int? = null) =
        Statement("test", "PDF", l.toList(), closingBalance = closing, asOf = asOf?.let { d0 + it }).let { StatementCheck.of(d, it, ImportPlanner.plan(it, 1, d)) }

    /** The bank already took a payment off the balance but doesn't list it yet, and it was a little more than what was typed. */
    @Test
    fun anAmountTheBankCountsButDoesNotListYet() {
        val d = data(spent(1, 2, 3_000, "Libreria"), spent(2, 7, 1_200, "Cinema"))
        val c = check(d, 100_000 - 3_000 - 1_230, line(3, -3_000, "LIBRERIA LUME"), line(8, 0, "NOTA"))
        assertEquals(-30L, c.difference)
        assertEquals(listOf(2L), c.likely!!.entries.map { it.id })
        assertEquals(-1_230L, c.likely!!.bank)
        assertEquals(-30L, c.likely!!.difference)
        assertNull(c.rest)
        c.partsAddUp()
        // Exactly the same amount: nothing is wrong, the bank just doesn't list it yet.
        val same = check(d, 100_000 - 3_000 - 1_200, line(3, -3_000, "LIBRERIA LUME"), line(8, 0, "NOTA"))
        assertEquals(listOf(2L), same.counted.map { it.id })
        assertTrue(same.allGood)
        // Not counted by the bank yet either: it's the difference, and it's named.
        val later = check(d, 100_000 - 3_000, line(3, -3_000, "LIBRERIA LUME"), line(8, 0, "NOTA"))
        assertEquals(listOf(2L), later.recent.map { it.id })
        assertEquals(1_200L, later.difference)
        later.partsAddUp()
    }

    /** An entry typed after the statement's last line, up to the day the statement was made, counts too. */
    @Test
    fun theComparisonGoesUpToTheStatementsOwnDay() {
        val d = data(spent(1, 2, 3_000, "Libreria"), spent(2, 11, 500, "Bar"))
        val c = check(d, 97_000, line(3, -3_000, "LIBRERIA"), asOf = 12)
        assertEquals(d0 + 12, c.to)
        assertEquals(100_000L - 3_000 - 500, c.appAtEnd)
        assertEquals(500L, c.difference)
        assertEquals(listOf(2L), c.recent.map { it.id })
        c.partsAddUp()
    }

    @Test
    fun lateCardPaymentsAndSplitLinesAreFound() {
        // Paid on day 2, on the account on day 8 (the bank writes both); and a bill the bank splits in two lines.
        val d = data(spent(1, 2, 12_400, "Volo"), spent(2, 5, 1_150, "Telefono e commissione"))
        val c = check(d, 100_000 - 13_550, line(8, -12_400, "COMPAGNIA AEREA Operazione carta", 2), line(5, -1_100, "ADDEBITO SDD TELEFONO"), line(5, -50, "COMMISSIONI TELEFONO"))
        assertTrue(c.missing.isEmpty() && c.onlyInApp.isEmpty() && c.recent.isEmpty())
        assertTrue(c.allGood)
        assertEquals(3, c.found)
    }

    @Test
    fun aTypingSlipIsShownAsADifferentAmount() {
        val d = data(spent(1, 2, 4_250, "Supermercato"), spent(2, 3, 1_000, "Bar"))
        val c = check(d, 100_000 - 4_205 - 1_000, line(3, -4_205, "SUPERMERCATO CENTRO"), line(3, -1_000, "BAR"), line(20, 0, "NOTA"))
        assertEquals(45L, c.difference)
        assertEquals(listOf(1L), c.different.single().entries.map { it.id })
        assertEquals(45L, c.different.single().difference)
        assertTrue(c.missing.isEmpty() && c.onlyInApp.isEmpty())
        c.partsAddUp()
    }

    /** Lines from before the account was in the app are inside its starting balance: not missing. */
    @Test
    fun olderLinesAreNotMissing() {
        val d = data(spent(1, 6, 2_000, "Scarpe")).let { x -> x.copy(accounts = x.accounts.map { if (it.id == 1L) it.copy(balanceDate = d0 + 5) else it }) }
        val c = check(d, 97_100, line(1, -9_999, "VECCHIA"), line(5, -1, "STESSO GIORNO"), line(6, -2_000, "SCARPE"), line(7, -900, "PANE"))
        assertEquals(2, c.older)
        assertEquals(2, c.lines)
        assertEquals(listOf(-900L), c.missing.map { it.line.amount })
        assertNull(c.rest)
        assertEquals(0L, c.afterAdding)
        // The app started from another balance than the bank's: said, with the day.
        val off = check(d, 97_000, line(1, -9_999, "VECCHIA"), line(6, -2_000, "SCARPE"), line(7, -900, "PANE"))
        assertEquals(-100L, off.rest!!.amount)
        assertEquals(d0 + 5, off.rest!!.day)
        assertEquals(100_000L, off.rest!!.app)
        off.partsAddUp()
    }

    /** Hundreds of made-up statements with things missing, doubled and mistyped: the parts always make the whole. */
    @Test
    fun thePartsAlwaysMakeTheWhole() {
        val r = java.util.Random(5)
        repeat(300) {
            val txns = (1..(5 + r.nextInt(20))).map { spent(it.toLong(), r.nextInt(30), 100L + r.nextInt(9_000), "Voce $it") }
            val lines = txns.filter { r.nextInt(5) > 0 }.map { t ->
                val slip = if (r.nextInt(6) == 0) r.nextInt(80) - 40 else 0
                StatementLine(t.date + r.nextInt(4), -(t.amount + slip), description = "RIGA ${t.id}")
            } + (0..r.nextInt(4)).map { StatementLine(d0 + r.nextInt(30), -(200L + r.nextInt(5_000)), description = "DIMENTICATA") }
            val d = data(*txns.toTypedArray())
            val st = Statement("test", "PDF", lines, closingBalance = 100_000L + lines.sumOf { it.amount } - (if (r.nextInt(3) == 0) r.nextInt(900) else 0))
            StatementCheck.of(d, st, ImportPlanner.plan(st, 1, d)).partsAddUp()
        }
    }

    @Test
    fun transfersCountOnBothSides() {
        val topUp = Txn(id = 1, kind = TxKind.TRANSFER, date = d0, amount = 2_000, accountId = 1, toAccountId = 2, fee = 50)
        assertEquals(-2_050L, StatementCheck.effectOn(topUp, 1))
        assertEquals(2_000L, StatementCheck.effectOn(topUp, 2))
        assertEquals(100_000L - 2_050, StatementCheck.balanceAt(data(topUp), 1, d0))
        assertEquals(100_000L, StatementCheck.balanceAt(data(topUp), 1, d0 - 1))
    }
}
