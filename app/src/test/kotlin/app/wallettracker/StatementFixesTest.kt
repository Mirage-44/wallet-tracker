package app.wallettracker

import app.wallettracker.data.Account
import app.wallettracker.data.AccountType
import app.wallettracker.data.AppData
import app.wallettracker.data.Category
import app.wallettracker.data.CategoryKind
import app.wallettracker.data.ImportRule
import app.wallettracker.data.InboxItem
import app.wallettracker.data.InboxType
import app.wallettracker.data.Rate
import app.wallettracker.data.TxKind
import app.wallettracker.data.Txn
import app.wallettracker.data.statements.BankStatements
import app.wallettracker.data.statements.PdfProblem
import app.wallettracker.data.statements.PdfTable
import app.wallettracker.data.statements.Statement
import app.wallettracker.data.statements.StatementDates
import app.wallettracker.data.statements.StatementFile
import app.wallettracker.data.statements.StatementLine
import app.wallettracker.data.statements.StatementTable
import app.wallettracker.data.statements.TableImport
import app.wallettracker.data.statements.Values
import app.wallettracker.domain.ImportPlan
import app.wallettracker.domain.ImportPlanner
import app.wallettracker.domain.StatementCheck
import app.wallettracker.domain.Suggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The bank statement bugs found in the review of 30 Dec 2026, with invented files: each test failed before its fix. */
class StatementFixesTest {
    /** Dates like 03/11 are read as the phone's language writes them: these files are for a European phone, whatever this computer uses. */
    private val computers = java.util.Locale.getDefault()
    @org.junit.Before fun european() = java.util.Locale.setDefault(java.util.Locale.ITALY)
    @org.junit.After fun back() = java.util.Locale.setDefault(computers)


    // ---------------------------------------------------------------- helpers

    private fun day(s: String) = LocalDate.parse(s).toEpochDay()
    private val bank = Account(id = 1, name = "Banca", currency = "EUR", startBalance = 100_000, color = 0)
    private val cash = Account(id = 2, name = "Contanti", currency = "EUR", startBalance = 5_000, color = 0, type = AccountType.CASH)
    private val reais = Account(id = 3, name = "Contoreais", currency = "BRL", startBalance = 0, color = 0)
    private fun data(vararg t: Txn, rates: Map<String, Rate> = emptyMap(), balanceDate: Long = 0) =
        AppData(accounts = listOf(bank.copy(balanceDate = balanceDate), cash, reais), transactions = t.toList(), mainCurrency = "EUR", rates = rates, loaded = true)

    private fun spent(id: Long, day: String, amount: Long, note: String = "", ref: String? = null, account: Long = 1) =
        Txn(id = id, kind = TxKind.EXPENSE, date = day(day), amount = amount, accountId = account, note = note, importRef = ref)
    private fun moved(id: Long, day: String, amount: Long, ref: String? = null) =
        Txn(id = id, kind = TxKind.TRANSFER, date = day(day), amount = amount, accountId = 1, toAccountId = 2, importRef = ref)
    private fun line(day: String, amount: Long, text: String, ref: String? = null, currency: String = "") = StatementLine(day(day), amount, currency, text, ref = ref)
    private fun statement(vararg l: StatementLine, closing: Long? = null, source: String = "tab:x") = Statement(source, "CSV", l.toList(), closingBalance = closing)
    private fun check(d: AppData, st: Statement) = StatementCheck.of(d, st, ImportPlanner.plan(st, 1, d))
    private fun ImportPlan.texts() = lines.map { it.line.description }

    private fun table(b: ByteArray): StatementTable = (BankStatements.read("file", b) as StatementFile.Table).table
    private fun read(b: ByteArray): Statement = when (val f = BankStatements.read("file", b)) { is StatementFile.Ready -> f.statement; is StatementFile.Table -> TableImport.apply(f.table, f.table.guess) }
    private fun read(text: String) = read(text.trimIndent().toByteArray())
    private fun Statement.amounts() = lines.map { it.amount }
    private fun Statement.days() = lines.map { LocalDate.ofEpochDay(it.date).toString() }
    private fun pdf(today: String = "2026-12-30", draw: TestPdf.() -> Unit): Statement =
        PdfTable.read(TestPdf().page(draw).bytes(), today = LocalDate.parse(today)).let { TableImport.apply(it, it.guess) }

    /** A file the app can't read is an exception (the screen says so), never an Error: that would close the app. */
    private fun refused(b: ByteArray) = try { BankStatements.read("file", b); fail("read") } catch (e: Exception) { }

    /** Saving a reviewed file the way Repository.applyImport does it: what's stored, and with which ids. */
    private fun save(plan: ImportPlan, d: AppData): List<Txn> {
        val saved = ArrayList<Txn>()
        plan.lines.forEach { l -> ImportPlanner.toTxn(l, plan.accountId).let { t -> if (!ImportPlanner.sameTransferExists(d.transactions + saved, t)) saved += t } }
        return saved
    }
    private fun AppData.with(t: List<Txn>) = copy(transactions = transactions + t.mapIndexed { i, x -> x.copy(id = 1_000L + i) })

    // ---------------------------------------------------------------- 1, 7: transfers

    @Test
    fun n1_twoEqualWithdrawalsStayTwo() {
        val st = statement(line("2026-11-18", -10_000, "PRELIEVO SPORTELLO"), line("2026-11-18", -10_000, "PRELIEVO SPORTELLO"))
        val d = data()
        val saved = save(ImportPlanner.plan(st, 1, d), d)
        assertEquals(2, saved.size)
        // The same file again adds nothing; the next one, with a third withdrawal, adds that one.
        val then = d.with(saved)
        assertEquals(2, ImportPlanner.plan(st, 1, then).alreadyImported)
        val next = statement(line("2026-11-20", -10_000, "PRELIEVO SPORTELLO"))
        assertEquals(1, save(ImportPlanner.plan(next, 1, then), then).size)
    }

    @Test
    fun n1_anEntryIsTheSameAsOneLineOnly() {
        // One withdrawal typed by hand, two at the bank.
        val d = data(moved(9, "2026-11-18", 5_000))
        val plan = ImportPlanner.plan(statement(line("2026-11-20", -5_000, "PRELIEVO"), line("2026-11-18", -5_000, "PRELIEVO")), 1, d)
        assertEquals(1, plan.alreadyRecorded)
        assertEquals(day("2026-11-20"), plan.lines.single().line.date) // the other one has the entry's own day
        val used = plan.matched.toHashSet()
        assertFalse(ImportPlanner.sameTransferExists(d.transactions, ImportPlanner.toTxn(plan.lines.single(), 1), used))
        // A line the user turned into a transfer finds the entry once, not twice.
        val free = HashSet<Long>()
        val t = Txn(kind = TxKind.TRANSFER, date = day("2026-11-19"), amount = 5_000, accountId = 1, toAccountId = 2, importRef = "tab:x|1|-5000|X|1")
        assertTrue(ImportPlanner.sameTransferExists(d.transactions, t, free))
        assertFalse(ImportPlanner.sameTransferExists(d.transactions, t, free))
    }

    @Test
    fun n7_aPaymentIsNotSwallowedByATransferOfAboutTheSameAmount() {
        val d = data(moved(9, "2026-11-18", 1_000, ref = "tab:card|20775|1000|RICARICA|1"))
        val plan = ImportPlanner.plan(statement(line("2026-11-17", -1_050, "TRATTORIA SOLE"), line("2026-11-18", -1_000, "RICARICA CARTA")), 1, d)
        assertEquals(listOf("TRATTORIA SOLE"), plan.texts())
        assertNull(plan.lines.single().duplicateOf)
        assertEquals(1, plan.alreadyRecorded)
        // Without the top-up's own line it may be the transfer (with a fee): the user is asked.
        val alone = ImportPlanner.plan(statement(line("2026-11-17", -1_050, "TRATTORIA SOLE")), 1, d)
        assertEquals(9L, alone.lines.single().duplicateOf)
        assertTrue(ImportPlanner.needsAttention(alone.lines.single(), d))
    }

    // ---------------------------------------------------------------- 4: currencies

    @Test
    fun n4_aTransferToAnotherCurrencyArrivesConverted() {
        val d = data(rates = mapOf("BRL" to Rate("BRL", 6.0)))
        val out = ImportPlanner.plan(statement(line("2026-11-18", -10_000, "BONIFICO CONTOREAIS")), 1, d).lines.single()
        assertFalse(ImportPlanner.needsAttention(out, d))
        ImportPlanner.toTxn(out, 1, data = d).let { t -> assertEquals(listOf(1L, 3L, 10_000L, 60_000L), listOf(t.accountId, t.toAccountId, t.amount, t.received)) }
        // Money in: what arrived is what the bank says, what left the other account is worked out.
        val into = ImportPlanner.plan(statement(line("2026-11-18", 10_000, "BONIFICO CONTOREAIS")), 1, d).lines.single()
        ImportPlanner.toTxn(into, 1, data = d).let { t -> assertEquals(listOf(3L, 1L, 60_000L, 10_000L), listOf(t.accountId, t.toAccountId, t.amount, t.received)) }
        // Same currency: nothing to work out.
        assertNull(ImportPlanner.toTxn(ImportPlanner.plan(statement(line("2026-11-18", -10_000, "PRELIEVO")), 1, d).lines.single(), 1, data = d).amountIn)
    }

    @Test
    fun n4_withoutARateTheTransferWaitsForTheUser() {
        val d = data()
        assertTrue(ImportPlanner.needsAttention(ImportPlanner.plan(statement(line("2026-11-18", -10_000, "BONIFICO CONTOREAIS")), 1, d).lines.single(), d))
    }

    @Test
    fun n4_aLineInAnotherCurrencyWaitsForTheUser() {
        val d = data().copy(categories = listOf(Category(id = 5, kind = CategoryKind.EXPENSE, name = "Viaggi", icon = "x", color = 0)))
        fun attention(currency: String) = ImportPlanner.plan(statement(line("2026-11-21", -10_000, "HOTEL", currency = currency)), 1, d).lines.single().copy(categoryId = 5).let { ImportPlanner.needsAttention(it, d) }
        assertTrue(attention("USD"))
        assertEquals("HOTEL (USD)", ImportPlanner.plan(statement(line("2026-11-21", -10_000, "HOTEL", currency = "USD")), 1, d).lines.single().note)
        assertFalse(attention("EUR"))
        assertFalse(attention(""))
    }

    // ---------------------------------------------------------------- 5: CAMT

    private fun camt(entries: String, account: String = "XX00TEST1") = "<Stmt><Acct><Id><IBAN>$account</IBAN></Id><Ccy>EUR</Ccy></Acct>" +
        "<Bal><Tp><CdOrPrtry><Cd>OPBD</Cd></CdOrPrtry></Tp><Amt Ccy=\"EUR\">100.00</Amt><CdtDbtInd>CRDT</CdtDbtInd></Bal>" +
        "<Bal><Tp><CdOrPrtry><Cd>CLBD</Cd></CdOrPrtry></Tp><Amt Ccy=\"EUR\">100.00</Amt><CdtDbtInd>CRDT</CdtDbtInd></Bal>$entries</Stmt>"
    private fun ntry(day: String, amount: String, side: String, text: String, more: String = "") =
        "<Ntry>$more<Amt Ccy=\"EUR\">$amount</Amt><CdtDbtInd>$side</CdtDbtInd><Sts>BOOK</Sts><BookgDt><Dt>$day</Dt></BookgDt><AddtlNtryInf>$text</AddtlNtryInf></Ntry>"
    private fun document(statements: String) = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.053.001.02\"><BkToCstmrStmt>$statements</BkToCstmrStmt></Document>".toByteArray()

    @Test
    fun n5_aReversalKeepsTheDirectionTheBankGives() {
        val s = read(document(camt(ntry("2026-11-10", "30.00", "DBIT", "DIRECT DEBIT GYM") + ntry("2026-11-12", "30.00", "CRDT", "RETURNED DIRECT DEBIT GYM", "<RvslInd>true</RvslInd>"))))
        assertEquals(listOf(-3_000L, 3_000L), s.amounts())
        assertEquals(0L, s.unexplained)
    }

    // ---------------------------------------------------------------- 6: the bank's own ids

    @Test
    fun n6_theSameIdTwiceInAFileGivesTwoLines() {
        val s = read(
            """
            !Type:Bank
            D20/11/2026
            T-42.10
            NDEBIT
            PGrocery
            ^
            D21/11/2026
            T-5.00
            NDEBIT
            PNewsagent
            ^
            """
        )
        val plan = ImportPlanner.plan(s, 1, data())
        assertEquals(2, plan.lines.map { it.ref }.toSet().size) // the list needs a key of its own for each (it crashed)
        assertTrue(plan.lines.any { it.ref.endsWith("|DEBIT") }) // the first keeps the id older versions gave it
        assertEquals(2, ImportPlanner.plan(s, 1, data().with(save(plan, data()))).alreadyImported)
    }

    @Test
    fun n6_anIdThatStartsAgainEveryMonthIsNotTheSameLine() {
        val d = data(spent(9, "2026-10-10", 3_000, "GYM", ref = "camt:a|1"))
        val plan = ImportPlanner.plan(statement(line("2026-11-12", -4_500, "BOOKSHOP", ref = "1"), source = "camt:a"), 1, d)
        assertEquals(0, plan.alreadyImported)
        assertEquals(listOf("BOOKSHOP"), plan.texts())
        // A rent with the same id every month.
        val rent = data(spent(9, "2026-10-01", 50_000, "RENT", ref = "camt:a|LEASE-7"))
        assertEquals(1, ImportPlanner.plan(statement(line("2026-11-01", -50_000, "RENT", ref = "LEASE-7"), source = "camt:a"), 1, rent).lines.size)
    }

    /** Whatever older versions stored is still recognised, also when the user changed the entry since. */
    @Test
    fun n6_oldIdsStayValid() {
        val nov = day("2026-11-10")
        val d = data(
            spent(1, "2026-11-10", 1_230, "Libreria", ref = "tab:x|$nov|-1230|LIBRERIA LUME|1"),
            spent(2, "2026-11-12", 777, "changed", ref = "tab:x|$nov|-900|BAR SOLE|1"), // day, amount and text changed by the user
            spent(3, "2026-11-11", 2_000, "Cinema", ref = "ofx:b|F1"),
            spent(4, "2026-11-11", 999, "Cena divisa", ref = "ofx:b|F2"), // was 40.00
            spent(5, "2026-11-13", 500, "Edicola", ref = "old-name|${day("2026-11-13")}|-500|EDICOLA|1"), // how older versions called the file
            spent(6, "2026-11-14", 300, "A", ref = "ofx:b|SAME"), spent(7, "2026-11-14", 400, "B", ref = "ofx:b|SAME"), // both stored with one id
        ).copy(inbox = listOf(
            InboxItem(id = 1, type = InboxType.IMPORT_LINE, accountId = 1, date = day("2026-11-15"), amount = -600, description = "X", importRef = "ofx:b|F3", resolved = true),
            InboxItem(id = 2, type = InboxType.IMPORT_LINE, accountId = 1, date = nov, amount = -700, description = "Y", importRef = "tab:x|$nov|-700|YOGA|1"),
        ))
        val table = ImportPlanner.plan(statement(line("2026-11-10", -1_230, "LIBRERIA LUME"), line("2026-11-10", -900, "BAR SOLE"), line("2026-11-13", -500, "EDICOLA"), line("2026-11-10", -700, "YOGA")), 1, d)
        assertEquals(4, table.alreadyImported)
        val ofx = ImportPlanner.plan(
            statement(
                line("2026-11-11", -2_000, "CINEMA", "F1"), line("2026-11-11", -4_000, "PIZZERIA", "F2"), line("2026-11-15", -600, "X", "F3"),
                line("2026-11-14", -400, "B", "SAME"), line("2026-11-14", -300, "A", "SAME"), source = "ofx:b",
            ), 1, d,
        )
        assertEquals(5, ofx.alreadyImported)
        assertTrue(ofx.lines.isEmpty())
    }

    // ---------------------------------------------------------------- 9, 10, 15, 31: what a line is

    @Test
    fun n9_cardPaymentsAreNotWithdrawals() {
        val d = data()
        fun kind(text: String) = ImportPlanner.plan(statement(line("2026-11-18", -3_000, text)), 1, d).lines.single().let { it.kind to it.counterAccountId }
        assertEquals(TxKind.EXPENSE to null, kind("PAGAMENTO CARTA ATM MILANO METRO"))
        assertEquals(TxKind.EXPENSE to null, kind("ATM S.P.A. BIGLIETTO"))
        assertEquals(TxKind.EXPENSE to null, kind("PAGAMENTO BANCOMAT SUPERMERCATO CENTRALE"))
        assertEquals(TxKind.EXPENSE to null, kind("RICARICA TELEFONICA NUMERO 12"))
        listOf("PRELIEVO BANCOMAT VIA ROMA", "ATM CASH 1234", "BANCOMAT VIA ROMA", "CASH WITHDRAWAL").forEach { assertEquals(it, TxKind.TRANSFER to 2L, kind(it)) }
        assertEquals(TxKind.TRANSFER to null, kind("RICARICA CARTA PREPAGATA"))
    }

    @Test
    fun n10_theSameFeeOnTwoAccountsOfOneBank() {
        val ref = "tab:x|${day("2026-11-30")}|-200|CANONE MENSILE|1"
        val d = data(spent(9, "2026-11-30", 200, "CANONE MENSILE", ref = ref, account = 1))
        val st = statement(line("2026-11-30", -200, "CANONE MENSILE"))
        assertEquals(1, ImportPlanner.plan(st, 1, d).alreadyImported)
        // On the other account it isn't imported yet; the user is asked, because the entry could also have been moved there.
        val other = ImportPlanner.plan(st, 2, d)
        assertEquals(0, other.alreadyImported)
        assertEquals(9L, other.lines.single().duplicateOf)
        assertEquals(1, ImportPlanner.plan(st, 2, d.copy(transactions = d.transactions + spent(10, "2026-11-30", 200, ref = ref, account = 2))).alreadyImported)
    }

    @Test
    fun n10_theOtherSideOfATransferBetweenAccountsOfOneBank() {
        val d = data(moved(9, "2026-11-18", 7_000, ref = "tab:x|${day("2026-11-18")}|-7000|GIRO|1"))
        assertEquals(1, ImportPlanner.plan(statement(line("2026-11-18", 7_000, "ACCREDITO DA MARIO")), 2, d).alreadyRecorded)
        // On the account it left, the same amount again is another movement.
        assertEquals(1, ImportPlanner.plan(statement(line("2026-11-19", -7_000, "ADDEBITO VARIO")), 1, d).lines.size)
    }

    @Test
    fun n15_theSameMonthFromAnotherKindOfFileAsksFirst() {
        val nov = day("2026-11-18")
        val d = data(spent(9, "2026-11-18", 4_590, "SUPERMERCATO CENTRALE", ref = "tab:csv|$nov|-4590|SUPERMERCATO CENTRALE|1"))
        val plan = ImportPlanner.plan(statement(line("2026-11-18", -4_590, "PAGAMENTO POS SUPERMERCATO CENTRALE"), source = "tab:pdf"), 1, d)
        assertEquals(9L, plan.lines.single().duplicateOf)
    }

    @Test
    fun n15_aFeeThatArrivesLaterDoesNotDoubleThePurchase() {
        val first = read("Data;Descrizione;Importo\n18/11/2026;Libreria Lume;-12,30\n17/11/2026;Bar;-1,00")
        val d = data().let { x -> x.with(save(ImportPlanner.plan(first, 1, x), x)) }
        val then = read("Data;Descrizione;Importo\n18/11/2026;Commissioni - Libreria Lume;-0,50\n18/11/2026;Libreria Lume;-12,30\n17/11/2026;Bar;-1,00")
        val plan = ImportPlanner.plan(then, 1, d)
        assertEquals(d.transactions.first { it.amount == 1_230L }.id, plan.lines.single().duplicateOf)
    }

    @Test
    fun n31_aChoiceIsRememberedForTheShopNotForTheBanksOpeningWords() {
        val a = "PAGAMENTO EFFETTUATO CON CARTA PRESSO SPORTELLO NORD"
        val b = "PAGAMENTO EFFETTUATO CON CARTA PRESSO SUPERMERCATO UNO"
        val d = data()
        fun kind(text: String, rules: Map<String, Long>) = ImportPlanner.plan(statement(line("2026-11-10", -4_000, text)), 1, d, rules).lines.single().kind
        assertEquals(TxKind.EXPENSE, kind(b, mapOf(ImportPlanner.key(a) to 2L))) // stored by an older version
        assertEquals(TxKind.TRANSFER, kind("SPORTELLO NORD 12", mapOf(ImportPlanner.key("SPORTELLO NORD 12") to 2L))) // ordinary ones work as before
        // A text without letters is nobody's shop.
        assertEquals(TxKind.EXPENSE, kind("123456", mapOf("" to 2L)))
        val category = Category(id = 5, kind = CategoryKind.EXPENSE, name = "Casa", icon = "x", color = 0)
        val learned = d.copy(categories = listOf(category), importRules = listOf(ImportRule("", TxKind.EXPENSE, 5, null)))
        assertEquals(Suggestion.NONE, ImportPlanner.plan(statement(line("2026-11-10", -4_000, "98765")), 1, learned).lines.single().suggestion)
    }

    @Test
    fun n31_theNewKey() {
        assertEquals("SPORTELLO NORD", ImportPlanner.ruleKey("PAGAMENTO EFFETTUATO CON CARTA PRESSO SPORTELLO NORD"))
        listOf("PAYPAL *UBER BR 123", "COMMISSIONI", "PAGAMENTO POS LIBRERIA LUME", "PAGAMENTO CARTA").forEach { assertEquals(ImportPlanner.key(it), ImportPlanner.ruleKey(it)) }
        assertEquals(TxKind.TRANSFER, ImportPlanner.plan(statement(line("2026-11-10", -4_000, "PAGAMENTO EFFETTUATO CON CARTA PRESSO SPORTELLO NORD")), 1, data(), mapOf("SPORTELLO NORD" to 2L)).lines.single().kind)
    }

    // ---------------------------------------------------------------- 11 to 14, 25: tables

    @Test
    fun n11_balanceRowsAmongTheMovements() {
        val s = read(
            """
            Data;Historico;Documento;Valor
            01/11/2026;Saldo Anterior;0;1.234,56
            03/11/2026;PADARIA SOL;101;-12,00
            30/11/2026;S A L D O;0;1.222,56
            """
        )
        assertEquals(listOf(-1_200L), s.amounts())
        assertEquals(123_456L, s.openingBalance)
        assertEquals(122_256L, s.closingBalance)
        // "Saldo" is also how a bill is settled: only a row that is what the others make is a balance.
        val bill = read("Data;Descrizione;Importo\n01/11/2026;Saldo iniziale;100,00\n03/11/2026;Saldo;-30,00\n04/11/2026;Saldo fattura 12;-20,00\n30/11/2026;Saldo;50,00")
        assertEquals(listOf(-3_000L, -2_000L), bill.amounts())
        assertEquals(5_000L, bill.closingBalance)
    }

    @Test
    fun n12_theDirectionInAColumnOfItsOwn() {
        assertEquals(listOf(-1_250L, 180_000L), read("Date;Description;Amount;D/C\n20/11/2026;BOOKSHOP;12,50;D\n21/11/2026;SALARY;1.800,00;C").amounts())
        assertEquals(listOf(-1_250L), read("Date;Description;Amount;D/C\n20/11/2026;BOOKSHOP;12,50;D").amounts())
        assertEquals(listOf(-1_250L, 180_000L), read("\"Datum\",\"Omschrijving\",\"Af Bij\",\"Bedrag (EUR)\"\n\"20261120\",\"BOEKHANDEL\",\"Af\",\"12,50\"\n\"20261121\",\"WERKGEVER\",\"Bij\",\"1800,00\"").amounts())
        // Amounts that already have a sign are left alone, and so is a column that only looks like it.
        assertEquals(listOf(-1_250L, 180_000L), read("Date;Description;Amount;Type\n20/11/2026;BOOKSHOP;-12,50;Debit\n21/11/2026;SALARY;1.800,00;Credit").amounts())
        assertEquals(listOf(1_250L, 180_000L), read("Date;Description;Amount;Zone\n20/11/2026;REFUND;12,50;D\n21/11/2026;SALARY;1.800,00;D").amounts())
    }

    @Test
    fun n12_oneSignedColumnForDebitAndCredit() {
        assertEquals(listOf(-1_250L, 180_000L), read("Date;Description;Debit/Credit\n20/11/2026;BOOKSHOP;-12,50\n21/11/2026;SALARY;1.800,00").amounts())
        // Columns confirmed with an older version, when it was taken for the money in.
        val t = table("Date;Description;Debit/Credit\n20/11/2026;BOOKSHOP;-12,50\n21/11/2026;SALARY;1.800,00".toByteArray())
        assertEquals(listOf(-1_250L, 180_000L), TableImport.apply(t, t.guess.copy(amount = null, credit = 2)).amounts())
    }

    @Test
    fun n13_signsWrittenInOtherWays() {
        mapOf(
            "–12,50" to -12.5, "\u201112,50" to -12.5, "\u00AD12,50" to -12.5, "−12,50" to -12.5, "12,50–" to -12.5, "(12,50) €" to -12.5, "€ (12.50)" to -12.5, "(12.50)" to -12.5,
            "12,50 D" to -12.5, "12,50 C" to 12.5, "12,50" to 12.5, "-12,50" to -12.5, "+12,50" to 12.5, "1.234,56 CR" to 1234.56, "12,50 DR" to -12.5,
        ).forEach { (text, value) -> assertEquals(text, value, Values.number(text)!!, 0.0001) }
        listOf("–", "", "D", "20/11/2026", "Via Roma 12 D").forEach { assertNull(it, Values.number(it)) }
    }

    @Test
    fun n14_theClosingBalanceIsTheNewestRows() {
        assertEquals(98_950L, read("Data;Descrizione;Importo;Saldo\n20/11/2026;Commissioni - Libreria Lume;-0,50;989,50\n20/11/2026;Libreria Lume;-10,00;990,00\n19/11/2026;Bar;-5,00;1.000,00").closingBalance)
        assertEquals(98_500L, read("Data;Descrizione;Importo;Saldo\n01/11/2026;Commissioni - Libreria Lume;-0,50;999,50\n05/11/2026;Bar;-5,00;994,50\n20/11/2026;Cinema;-9,50;985,00").closingBalance)
        // All on one day: the running balance says which row is the last.
        assertEquals(8_500L, read("Data;Descrizione;Importo;Saldo\n20/11/2026;Bar;-5,00;95,00\n20/11/2026;Cinema;-10,00;85,00").closingBalance)
        assertEquals(8_500L, read("Data;Descrizione;Importo;Saldo\n20/11/2026;Cinema;-10,00;85,00\n20/11/2026;Bar;-5,00;95,00").closingBalance)
    }

    @Test
    fun n25_monthFirstDatesAfterManyRowsThatCouldBeEither() {
        val rows = (0 until 61).map { "12/${(12 - it / 6).coerceAtLeast(1)}/2026,Shop $it,-1.00" } + "11/25/2026,Book shop,-7.00" + "11/20/2026,Cinema,-9.00"
        val t = table(("Date,Description,Amount\n" + rows.joinToString("\n")).toByteArray())
        assertEquals("mdy", t.guess.dateFormat)
        // Also when the columns were confirmed on a file whose days could all be months.
        val s = TableImport.apply(t, t.guess.copy(dateFormat = "dmy"))
        assertEquals(63, s.lines.size)
        assertEquals("2026-11-20", s.days().last())
    }

    @Test
    fun n25_daysAsPlainNumbersInExcel() {
        val t = table(xlsx("sheet1" to listOf(listOf("Transactiedatum", "Omschrijving", "Bedrag"), listOf(20261120.0, "Winkel", -5.0), listOf(20261121.0, "Bakker", -2.5))))
        assertEquals(listOf("2026-11-20", "2026-11-21"), TableImport.apply(t, t.guess).days())
        assertEquals(day("2026-11-20"), StatementDates.parse(46_346.0, "dmy"))
    }

    @Test
    fun n25_qifDates() {
        fun qif(vararg days: String) = "!Type:Bank\n" + days.withIndex().joinToString("") { (i, d) -> "D$d\nT-${i + 1}.00\nPShop $i\n^\n" }
        assertEquals(listOf("2026-11-03", "2026-11-05"), read(qif("03/11/2026", "05/11/2026")).days())
        assertEquals(listOf("2026-11-25", "2026-11-03"), read(qif("11/25/2026", "11/03/2026")).days())
        assertEquals(listOf("2026-11-05", "2026-11-18"), read(qif("11/ 5'26", "11/18'26")).days())
    }

    // ---------------------------------------------------------------- 3, 19, 22 to 24, 26: PDF

    private fun signed(a: String, b: String, c: String, balance: Boolean): TestPdf.() -> Unit = {
        text(40, 100, "Data"); text(140, 100, "Descrizione"); right(450, 100, "Importo"); if (balance) right(560, 100, "Saldo")
        text(40, 132, "03/11/2026"); text(140, 132, "STIPENDIO"); right(450, 132, a); if (balance) right(560, 132, "1.500,00")
        text(40, 148, "04/11/2026"); text(140, 148, "PANIFICIO"); right(450, 148, b); if (balance) right(560, 148, "1.480,00")
        text(40, 164, "25/11/2026"); text(140, 164, "CINEMA"); right(450, 164, c); if (balance) right(560, 164, "1.470,00")
    }

    @Test
    fun n3_aMinusStuckToTheCurrency() {
        listOf("R\$", "€").forEach { cur ->
            listOf(true, false).forEach { balance ->
                val s = pdf(draw = signed("$cur 500,00", "-$cur 20,00", "-$cur 10,00", balance))
                assertEquals("$cur $balance", listOf(50_000L, -2_000L, -1_000L), s.amounts())
                assertEquals(listOf("STIPENDIO", "PANIFICIO", "CINEMA"), s.lines.map { it.description })
                if (balance) { assertEquals(100_000L, s.openingBalance); assertEquals(0L, s.unexplained) }
            }
        }
    }

    /** The day as a heading, its movements below with their running balance. */
    @Test
    fun n3_aMinusStuckToTheCurrencyUnderADayHeading() {
        val s = pdf {
            text(40, 116, "1 de Novembro de 2026"); text(400, 116, "Saldo do dia: R\$ 1.480,00")
            text(40, 132, "Pix recebido: FULANO"); right(450, 132, "R\$ 500,00"); right(560, 132, "R\$ 1.500,00")
            text(40, 148, "Compra no debito: PADARIA"); right(450, 148, "-R\$ 20,00"); right(560, 148, "R\$ 1.480,00")
            text(40, 170, "3 de Novembro de 2026"); text(400, 170, "Saldo do dia: R\$ 1.470,00")
            text(40, 186, "Compra no debito: CINEMA"); right(450, 186, "-R\$ 10,00"); right(560, 186, "R\$ 1.470,00")
        }
        assertEquals(listOf(50_000L, -2_000L, -1_000L), s.amounts())
        assertEquals(listOf("2026-11-01", "2026-11-01", "2026-11-03"), s.days())
        assertEquals(147_000L, s.closingBalance)
    }

    @Test
    fun n13_aSoftHyphenAsMinusInAPdf() {
        assertEquals(listOf(90_000L, -1_250L, -1_000L), pdf(draw = signed("900,00", "\u00AD12,50", "\u00AD10,00", false)).amounts())
    }

    @Test
    fun n19_theDayPrintedWithTheClosingBalance() {
        val st = pdf {
            text(40, 60, "Documento generato il 12/12/2026"); text(40, 72, "Saldo iniziale al 01/11/2026"); right(420, 72, "1.000,00"); text(40, 84, "Saldo finale al 30/11/2026"); right(420, 84, "978,50")
            text(40, 100, "Data"); text(140, 100, "Descrizione"); right(420, 100, "Importo")
            text(40, 116, "10/11/2026"); text(140, 116, "LIBRERIA"); right(420, 116, "-12,50"); text(40, 132, "28/11/2026"); text(140, 132, "CINEMA"); right(420, 132, "-9,00")
        }
        assertEquals(day("2026-11-30"), st.asOf)
        val c = check(data(spent(1, "2026-11-10", 1_250, "Libreria"), spent(2, "2026-11-28", 900, "Cinema"), spent(3, "2026-12-05", 7_000, "Spesa di dicembre")), st)
        assertEquals(0L, c.difference)
        assertTrue(c.allGood)
    }

    @Test
    fun n22_daysAndTimesWithADotAreNotAmounts() {
        val french = pdf {
            text(40, 60, "Releve du 01/11/2026 au 30/11/2026")
            text(40, 100, "Date"); text(90, 100, "Libelle"); text(330, 100, "Valeur"); right(460, 100, "Debit"); right(550, 100, "Credit")
            text(40, 116, "03.11"); text(90, 116, "LIBRAIRIE LUME"); text(330, 116, "03.11"); right(460, 116, "12,50")
            text(40, 132, "05.11"); text(90, 132, "VIREMENT SALAIRE"); text(330, 132, "05.11"); right(550, 132, "800,00")
            text(40, 148, "21.11"); text(90, 148, "CINEMA"); text(330, 148, "21.11"); right(460, 148, "9,00")
        }
        assertEquals(listOf(-1_250L, 80_000L, -900L), french.amounts())
        assertEquals(listOf("2026-11-03", "2026-11-05", "2026-11-21"), french.days())
        val times = pdf {
            text(40, 100, "Data"); text(140, 100, "Descrizione"); right(500, 100, "Importo")
            text(40, 116, "03.11 09.15"); text(140, 116, "BAR SOLE"); right(500, 116, "-1,50")
            text(40, 132, "15.11 21.40"); text(140, 132, "CINEMA"); right(500, 132, "-9,00")
        }
        assertEquals(listOf(-150L, -900L), times.amounts())
        // A statement that writes its amounts with a dot is still read that way.
        assertEquals(listOf(50_000L, -2_000L), pdf {
            text(40, 60, "Period 01.11.2026 - 30.11.2026"); text(40, 100, "Date"); text(140, 100, "Details"); right(450, 100, "Amount")
            text(40, 132, "03.11"); text(140, 132, "SALARY"); right(450, 132, "500.00"); text(40, 148, "21.11"); text(140, 148, "BAKERY"); right(450, 148, "-20.00")
        }.amounts())
    }

    @Test
    fun n23_anOldStatementPrintedAgain() {
        fun s(period: String) = pdf {
            text(40, 60, period); text(40, 72, "Stampato il 30/12/2026")
            text(40, 100, "Data"); text(120, 100, "Descrizione"); right(420, 100, "Importo")
            text(40, 116, "10/11"); text(120, 116, "LIBRERIA"); right(420, 116, "-12,50"); text(40, 132, "21/11"); text(120, 132, "CINEMA"); right(420, 132, "-9,00")
        }
        assertEquals(listOf("2025-11-10", "2025-11-21"), s("Estratto dal 01/11/2025 al 30/11/2025").days())
        assertEquals(listOf("2026-11-10", "2026-11-21"), s("Estratto dal 01/11/2026 al 30/11/2026").days())
        assertEquals(listOf("2026-11-10", "2026-11-21"), s("Condizioni in vigore dal 01/01/2025 al 31/12/2025").days())
    }

    @Test
    fun n24_amountsAreNotDates() {
        assertEquals(listOf("2026-11-03", "2026-11-05"), pdf {
            text(40, 100, "Date"); text(140, 100, "Details"); right(420, 100, "Paid out")
            text(40, 116, "03/11/2026"); text(140, 116, "BOOK SHOP"); right(420, 116, "4.50"); text(40, 132, "05/11/2026"); text(140, 132, "CINEMA"); right(420, 132, "9.99")
            text(40, 160, "All amounts in GBP")
        }.days())
    }

    /** The printed balances say how a number is meant; without them it's read as before. */
    @Test
    fun n26_thousandsWithASpace() {
        fun s(amount: String, closing: String?) = pdf {
            if (closing != null) { text(40, 60, "Solde initial"); right(420, 60, "100,00"); text(40, 72, "Solde final"); right(420, 72, closing) }
            text(40, 100, "Date"); text(140, 100, "Libelle"); right(420, 100, "Montant")
            text(40, 116, "03/11/2026"); text(140, 116, "VIREMENT"); right(420, 116, amount); text(40, 132, "15/11/2026"); text(140, 132, "CINEMA"); right(420, 132, "-9,00")
        }
        listOf("1 234,56" to "1 325,56", "1 234,56€" to "1 325,56€", "1 234,56" to "1.325,56").forEach { (a, c) -> s(a, c).let { assertEquals(a, listOf(123_456L, -900L), it.amounts()); assertEquals("VIREMENT", it.lines[0].description); assertEquals(0L, it.unexplained) } }
        // A code of the bank before the amount.
        assertEquals(listOf(23_456L, -900L), s("48 234,56", "325,56").amounts())
        assertEquals(listOf(23_456L, -900L), s("48 234,56", null).amounts())
    }
    // ---------------------------------------------------------------- 16, 17, 28 to 30: files

    private fun xlsx(vararg sheets: Pair<String, List<List<Any>>>): ByteArray = zip(*sheets.map { (name, rows) ->
        name to "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>" + rows.withIndex().joinToString("") { (r, cells) ->
            "<row r=\"${r + 1}\">" + cells.withIndex().joinToString("") { (c, v) -> if (v is String) "<c r=\"${'A' + c}${r + 1}\" t=\"inlineStr\"><is><t>$v</t></is></c>" else "<c r=\"${'A' + c}${r + 1}\"><v>$v</v></c>" } + "</row>"
        } + "</sheetData></worksheet>"
    }.toTypedArray())
    private fun zip(vararg sheets: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> sheets.forEach { (n, s) -> z.putNextEntry(ZipEntry("xl/worksheets/$n.xml")); z.write(s.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    /** The container of an old Excel file: a header, one sector of table, one of directory, the workbook. */
    private fun xls(workbook: ByteArray, mini: Boolean = false): ByteArray {
        val w = workbook.copyOf(if (mini) 512 else maxOf(4096, (workbook.size + 511) / 512 * 512))
        val n = w.size / 512
        val b = ByteBuffer.allocate(512 * (4 + n)).order(ByteOrder.LITTLE_ENDIAN)
        b.putLong(0, 0xE11AB1A1E011CFD0uL.toLong()); b.putShort(30, 9); b.putShort(32, 6); b.putInt(48, 1); b.putInt(56, 4096); b.putInt(60, if (mini) 2 + n else -2); b.putInt(68, -2)
        for (i in 0 until 109) b.putInt(76 + i * 4, if (i == 0) 0 else -1)
        for (i in 0 until 128) b.putInt(512 + i * 4, -1)
        b.putInt(512, -3); b.putInt(516, -2); for (i in 0 until n) b.putInt(512 + (2 + i) * 4, if (i == n - 1) -2 else 3 + i)
        b.putInt(512 + (2 + n) * 4, -2)
        fun entry(k: Int, name: String, type: Int, start: Int, size: Int) { val o = 1024 + k * 128; name.forEachIndexed { i, c -> b.putChar(o + i * 2, c) }; b.putShort(o + 64, ((name.length + 1) * 2).toShort()); b.put(o + 66, type.toByte()); b.putInt(o + 116, start); b.putInt(o + 120, size) }
        entry(0, "Root Entry", 5, if (mini) 2 else -2, if (mini) w.size else 0); entry(1, "Workbook", 2, if (mini) 0 else 2, w.size)
        b.position(1536); b.put(w)
        return b.array() // [mini]: its own little table is all zeros, so the first piece is followed by itself
    }
    private fun record(type: Int, data: ByteArray): ByteArray = ByteBuffer.allocate(4 + data.size).order(ByteOrder.LITTLE_ENDIAN).putShort(type.toShort()).putShort(data.size.toShort()).put(data).array()
    private val globals = record(0x0809, byteArrayOf(0, 6, 5, 0) + ByteArray(12))

    @Test(timeout = 60_000)
    fun n16_anExcelFileWithAPasswordIsRefused() {
        val r = java.util.Random(7)
        repeat(40) { refused(xls(globals + record(0x002F, ByteArray(54)) + record(0x00FC, ByteArray(400).also(r::nextBytes)) + record(0x000A, ByteArray(0)))) }
        // The same without the mark that says it's locked: damaged. Refused too, or read as empty, but it always ends.
        repeat(200) { refused(xls(globals + record(0x00FC, ByteArray(400).also(r::nextBytes)) + record(0x000A, ByteArray(0)))) }
        // A count of texts no memory could hold.
        refused(xls(globals + record(0x00FC, byteArrayOf(1, 0, 0, 0, -1, -1, -1, 0x7F)) + record(0x000A, ByteArray(0))))
    }

    @Test(timeout = 60_000)
    fun n16_aPieceOfAnExcelFileThatFollowsItself() = refused(xls(globals + record(0x000A, ByteArray(0)), mini = true))

    @Test
    fun n16_filesMadeToFillTheMemory() {
        refused(zip("sheet1" to "<worksheet><sheetData><row r=\"1\"><c r=\"ZZZZZZ1\"><v>1</v></c></row></sheetData></worksheet>"))
        refused(zip("sheet1" to "<worksheet><sheetData><row r=\"2000000000\"><c r=\"A1\"><v>1</v></c></row></sheetData></worksheet>"))
        refused(zip("sheet1" to "<worksheet>" + " ".repeat(45_000_000) + "</worksheet>"))
        refused(zip("sheet1" to "<worksheet>" + "<a>".repeat(100_000) + "</a>".repeat(100_000) + "</worksheet>"))
        refused(document("<a>".repeat(100_000) + "</a>".repeat(100_000)))
    }

    private fun drawing(page: String, vararg forms: Pair<String, String>): ByteArray {
        val names = forms.indices.joinToString("") { "/F$it ${5 + it} 0 R" }
        fun stream(n: Int, dict: String, s: String) = "$n 0 obj\n<<$dict/Length ${s.length}>>\nstream\n$s\nendstream\nendobj\n"
        return ("%PDF-1.4\n1 0 obj\n<</Type/Catalog/Pages 2 0 R>>\nendobj\n2 0 obj\n<</Type/Pages/Kids[3 0 R]/Count 1>>\nendobj\n3 0 obj\n<</Type/Page/Parent 2 0 R/Resources<</XObject<<$names>>>>/Contents 4 0 R>>\nendobj\n" +
            stream(4, "", page) + forms.withIndex().joinToString("") { (i, f) -> stream(5 + i, "/Type/XObject/Subtype/Form/Resources<</XObject<<$names>>>>${f.first}", f.second) } + "trailer\n<</Root 1 0 R>>\n").toByteArray()
    }

    @Test(timeout = 60_000)
    fun n17_piecesOfAPdfThatDrawEachOther() {
        fun scan(b: ByteArray) = try { BankStatements.read("x.pdf", b); fail() } catch (e: PdfProblem) { assertEquals(PdfProblem.Reason.NO_TEXT, e.reason) }
        scan(drawing("/F0 Do", "" to "/F0 Do ".repeat(12))) // itself
        scan(drawing("/F0 Do", *(0 until 10).map { "" to "/F${it + 1} Do ".repeat(12) }.toTypedArray())) // each the next one, twelve times
    }

    @Test
    fun n28_twoAccountsInOneFileAreNotMixed() {
        val mt = read(":20:A\n:25:ACC1\n:60F:C261101EUR100,00\n:61:2611181118D15,50NTRFNONREF\n:86:Shop\n:62F:C261130EUR84,50\n:20:B\n:25:ACC2\n:60F:C261101EUR500,00\n:61:2611191119D20,00NTRFNONREF\n:86:Other\n:62F:C261130EUR480,00")
        assertEquals(listOf(-1_550L), mt.amounts())
        assertEquals(0L, mt.unexplained)
        fun ofx(id: String, amount: String, balance: String) = "<STMTRS><CURDEF>USD<BANKACCTFROM><ACCTID>$id</BANKACCTFROM><BANKTRANLIST><STMTTRN><DTPOSTED>20261118<TRNAMT>$amount<FITID>1<NAME>SHOP</STMTTRN></BANKTRANLIST><LEDGERBAL><BALAMT>$balance</LEDGERBAL></STMTRS>"
        read("<OFX>" + ofx("111", "-42.10", "10.00") + ofx("222", "-7.00", "900.00") + "</OFX>").let { assertEquals(listOf(-4_210L), it.amounts()); assertEquals(1_000L, it.closingBalance) }
        assertEquals(listOf(-4_210L, -700L), read("<OFX>" + ofx("111", "-42.10", "10.00") + ofx("111", "-7.00", "3.00") + "</OFX>").amounts()) // one account, two pieces
        val camt = read(document(camt(ntry("2026-11-10", "30.00", "DBIT", "GYM")) + camt(ntry("2026-11-11", "7.00", "DBIT", "OTHER"), account = "XX00TEST2")))
        assertEquals(listOf(-3_000L), camt.amounts())
    }

    @Test
    fun n29_aPhotoOrAWebPageIsNotATable() {
        val photo = ByteArray(200_000).also { java.util.Random(1).nextBytes(it) }.also { listOf(0xFF, 0xD8, 0xFF, 0xE0).forEachIndexed { i, x -> it[i] = x.toByte() } }
        refused(photo)
        refused("<html><body><table><tr><td>Data</td><td>Importo</td></tr><tr><td>20/11/2026</td><td>-5,00</td></tr></table></body></html>".toByteArray())
        assertEquals("CSV", table("Data;Descrizione;Importo\n20/11/2026;Caffè;-5,00\n".toByteArray(charset("windows-1252"))).format)
    }

    @Test
    fun n30_theMovementsOnTheSecondSheet() {
        val summary = listOf(listOf("Riepilogo", "Totale"), listOf("Conto", 12.0))
        fun moves(shop: String) = listOf(listOf("Data", "Descrizione", "Importo"), listOf("20/11/2026", shop, -5.0))
        assertEquals(listOf("BAR"), read(xlsx("sheet1" to summary, "sheet2" to moves("BAR"))).lines.map { it.description })
        assertEquals(listOf("BAR"), read(xlsx("sheet1" to moves("BAR"), "sheet2" to moves("CINEMA"))).lines.map { it.description }) // the first one, as always
    }

    // ---------------------------------------------------------------- 18, 20, 21, 33: the statement check

    private fun StatementCheck.partsAddUp() = assertEquals(difference, parts.sumOf { it.second })

    @Test
    fun n18_lastWeeksExpenseIsNotThisWeeks() {
        val d = data(spent(1, "2026-10-30", 1_000, "Palestra"), spent(2, "2026-11-20", 700, "Cinema"))
        val lines = arrayOf(line("2026-11-06", -1_000, "PALESTRA"), line("2026-11-20", -700, "CINEMA"))
        val c = check(d, statement(*lines, closing = 97_300))
        assertEquals(listOf("PALESTRA"), c.missing.map { it.line.description })
        assertNull(c.rest)
        assertEquals(0L, c.afterAdding)
        c.partsAddUp()
        // A late card payment, when the balance says it's the same one.
        assertTrue(check(d, statement(*lines, closing = 98_300)).allGood)
    }

    @Test
    fun n20_anImportedEntryWhoseAmountWasChanged() {
        val st = statement(line("2026-11-10", -10_000, "RISTORANTE"), line("2026-11-25", 0, "NOTA"), closing = 90_000)
        val ref = "tab:x|${day("2026-11-10")}|-10000|RISTORANTE|1"
        val c = check(data(spent(1, "2026-11-10", 5_000, "Cena", ref = ref)), st)
        assertEquals(listOf(1L), c.different.single().entries.map { it.id })
        assertTrue(c.waiting.isEmpty() && c.onlyInApp.isEmpty() && c.missing.isEmpty())
        c.partsAddUp()
        // Divided in two by the user: nothing is wrong.
        assertTrue(check(data(spent(1, "2026-11-10", 6_000, "Cena", ref = ref), spent(2, "2026-11-10", 4_000, "Vino")), st).allGood)
    }

    @Test
    fun n20_aForgottenWithdrawalCanBeAdded() {
        val st = statement(line("2026-11-20", -5_000, "PRELIEVO"), line("2026-11-18", -5_000, "PRELIEVO"), closing = 90_000)
        val c = check(data(moved(9, "2026-11-18", 5_000)), st)
        assertEquals(listOf(day("2026-11-20")), c.missing.map { it.line.date })
        assertTrue(c.waiting.isEmpty())
        // Really put aside by an import: still said so.
        val aside = InboxItem(id = 1, type = InboxType.IMPORT_LINE, accountId = 1, date = day("2026-11-20"), amount = -5_000, description = "PRELIEVO", importRef = "tab:x|${day("2026-11-20")}|-5000|PRELIEVO|1")
        assertEquals(1, check(data(moved(9, "2026-11-18", 5_000)).copy(inbox = listOf(aside)), st).waiting.size)
    }

    @Test
    fun n21_linesAlreadyInsideTheBalanceTheUserSet() {
        val d = data(spent(1, "2026-11-02", 1_000, "Bar"), balanceDate = day("2026-11-25"))
        val c = check(d, statement(line("2026-11-02", -1_000, "BAR"), line("2026-11-10", -1_800, "FARMACIA"), line("2026-11-30", -500, "EDICOLA"), closing = 98_500))
        assertEquals(2, c.missing.size)
        assertEquals(listOf(StatementCheck.Part.MISSING to -500L), c.parts)
        assertNull(c.rest)
        assertEquals(0L, c.afterAdding)
        c.partsAddUp()
    }

    @Test
    fun n21_onlyAPdfHasUnreadLines() {
        val lines = listOf(line("2026-11-10", -1_000, "BAR"))
        val d = data(spent(1, "2026-11-10", 1_000, "Bar"))
        val csv = check(d, Statement("t", "CSV", lines, openingBalance = 90_000, closingBalance = 99_500))
        assertEquals(0L, csv.unread)
        csv.partsAddUp()
        assertEquals(10_500L, check(d, Statement("t", "PDF", lines, openingBalance = 90_000, closingBalance = 99_500)).unread)
    }

    /** Two thousand lines against two thousand entries of another account: it used to take many seconds. */
    @Test(timeout = 20_000)
    fun n33_aBigStatementIsCheckedQuickly() {
        val start = day("2026-01-01")
        val d = data(*(1..2_000).map { Txn(id = it.toLong(), kind = TxKind.EXPENSE, date = start + it % 330, amount = 100_000L + it * 7, accountId = 1, note = "Voce $it supermercato centrale") }.toTypedArray())
        val st = Statement("t", "CSV", (1..2_000).map { StatementLine(start + it % 330, -(5_000L + it * 3), description = "PAGAMENTO NEGOZIO NUMERO $it CITTA") }, closingBalance = 0)
        val plan = ImportPlanner.plan(st, 1, d)
        val t = System.nanoTime()
        StatementCheck.of(d, st, plan)
        assertTrue("${(System.nanoTime() - t) / 1_000_000} ms", System.nanoTime() - t < 3_000_000_000)
    }

    // ================================================================ the second review (30 Dec 2026): nothing read right by 2.7.1 may come out worse

    private fun income(id: Long, day: String, amount: Long, note: String, ref: String? = null) = Txn(id = id, kind = TxKind.INCOME, date = day(day), amount = amount, accountId = 1, note = note, importRef = ref)

    @Test
    fun r1_anotherPeriodInTheTextDoesNotChangeTheYear() {
        fun s(title: String, below: String?, footer: String?) = pdf {
            text(40, 45, title); text(40, 100, "Data"); text(140, 100, "Descrizione"); right(480, 100, "Importo")
            text(40, 116, "03/11"); text(140, 116, "BAR SOLE"); right(480, 116, "-3,20"); text(40, 132, "14/11"); text(140, 132, "CINEMA"); right(480, 132, "-9,00")
            text(40, 148, "25/11"); text(140, 148, "CONGUAGLIO GAS"); right(480, 148, "-49,00"); if (below != null) text(140, 158, below); if (footer != null) text(40, 200, footer)
        }.days()
        val year2026 = listOf("2026-11-03", "2026-11-14", "2026-11-25")
        assertEquals(year2026, s("Estratto conto al 30/11/2026", "dal 01/11/2025 al 30/11/2025", null))
        assertEquals(year2026, s("Estratto conto al 30/11/2026", null, "Tassi applicati dal 01/10/2025 al 31/12/2025"))
        assertEquals(year2026, s("Stampato il 30/12/2026", null, "Tassi applicati nel periodo dal 01/10/2025 al 31/12/2025"))
        assertEquals(year2026, s("Movimenti al 30/11/2026 periodo tassi dal 01/11/2025 al 30/11/2025", null, null))
    }

    @Test
    fun r2_aPaymentNamedLikeABalanceStays() {
        val revolut = read(
            "Type,Product,Started Date,Completed Date,Description,Amount,Fee,Currency,State,Balance\n" +
                "CARD_PAYMENT,Current,2026-11-03 10:11:12,2026-11-04 09:00:00,New Balance,-89.00,0.00,EUR,COMPLETED,96.80\nCARD_PAYMENT,Current,2026-11-05 10:11:12,2026-11-05 10:11:12,Bar,-3.00,0.00,EUR,COMPLETED,93.80"
        )
        assertEquals(listOf(-8_900L, -300L), revolut.amounts())
        assertEquals(9_380L, revolut.closingBalance)
        listOf("Saldo finale", "Saldo precedente", "New Balance", "Saldo contabile").forEach { name ->
            val s = read("Data;Descrizione;Importo\n03/11/2026;$name;-450,00\n04/11/2026;BAR;-3,20")
            assertEquals(name, listOf(-45_000L, -320L), s.amounts())
            assertNull(s.closingBalance)
        }
        // Two pairs of shoes, and by chance the purchase between them is their difference.
        assertEquals(3, read("Data;Descrizione;Importo\n03/11/2026;New Balance;-89,00\n04/11/2026;BAR;-10,00\n05/11/2026;New Balance;-99,00").lines.size)
        // Only the opening balance, nothing to check it with: it's shown, as before.
        assertEquals(2, read("Data;Descrizione;Importo\n01/11/2026;Saldo iniziale;1.000,00\n04/11/2026;BAR;-3,20").lines.size)
        // With a column of balances: the row that leaves the balance where it was.
        val s = read("Data;Descrizione;Importo;Saldo\n03/11/2026;BAR;-3,20;96,80\n04/11/2026;CINEMA;-9,00;87,80\n30/11/2026;Saldo finale;87,80;87,80")
        assertEquals(listOf(-320L, -900L), s.amounts())
        assertEquals(8_780L, s.closingBalance)
    }

    @Test
    fun r3_anEntryTheUserChangedIsAskedNotAddedAgain() {
        val ofx = "ofx:b"
        val moved = ImportPlanner.plan(statement(line("2026-11-20", -10_000, "RISTORANTE", "F1"), source = ofx), 1, data(spent(1, "2026-11-18", 5_000, "Cena", "$ofx|F1")))
        assertEquals(1L, moved.lines.single().duplicateOf)
        val salary = ImportPlanner.plan(statement(line("2026-11-22", 150_000, "STIPENDIO", "F2"), source = ofx), 1, data(income(1, "2026-12-01", 150_000, "Stipendio", "$ofx|F2")))
        assertEquals(1L, salary.lines.single().duplicateOf)
        val far = ImportPlanner.plan(statement(line("2026-09-20", -10_000, "RISTORANTE", "F1"), source = ofx), 1, data(spent(1, "2026-11-18", 5_000, "Cena", "$ofx|F1")))
        assertEquals(1L, far.lines.single().duplicateOf)
        // Still waiting in "Da gestire", and the bank moved its day.
        val waiting = data().copy(inbox = listOf(InboxItem(id = 1, type = InboxType.IMPORT_LINE, accountId = 1, date = day("2026-11-20"), amount = -700, description = "SHOP", importRef = "$ofx|F3")))
        assertEquals(1, ImportPlanner.plan(statement(line("2026-11-21", -700, "SHOP", "F3"), source = ofx), 1, waiting).alreadyImported)
        // Numbers that start again in every statement: nothing is where it was, so nothing is asked.
        val october = data(*(1..5).map { spent(it.toLong(), "2026-10-0$it", 1_000L * it, "Ottobre $it", "camt:a|$it") }.toTypedArray())
        val november = ImportPlanner.plan(statement(*(1..5).map { line("2026-11-2$it", -(777L + it), "NOVEMBRE $it", "$it") }.toTypedArray(), source = "camt:a"), 1, october)
        assertEquals(5, november.lines.count { it.duplicateOf == null })
    }

    @Test
    fun r4_theShopsNameSaysWhichEntryItIs() {
        val lines = arrayOf(line("2026-11-04", -2_500, "TRENITALIA"), line("2026-11-01", -2_500, "CINEMA NORD"))
        val named = ImportPlanner.plan(statement(*lines), 1, data(spent(1, "2026-11-01", 2_500, "Trenitalia"), spent(2, "2026-10-31", 2_500, "Cinema Nord")))
        assertEquals(mapOf("TRENITALIA" to 1L, "CINEMA NORD" to 2L), named.lines.associate { it.line.description to it.duplicateOf })
        // Without names both still get one, though the nearest day would leave one line without.
        val blank = ImportPlanner.plan(statement(*lines), 1, data(spent(1, "2026-11-01", 2_500), spent(2, "2026-10-31", 2_500)))
        assertEquals(setOf(1L, 2L), blank.lines.map { it.duplicateOf }.toSet())
        // One entry, two payments it may be: asked for both. Two equal coffees of one day are simply one more.
        val one = ImportPlanner.plan(statement(*lines), 1, data(spent(1, "2026-11-02", 2_500)))
        assertEquals(listOf<Long?>(1L, 1L), one.lines.map { it.duplicateOf })
        val coffees = ImportPlanner.plan(statement(line("2026-11-01", -120, "BAR SOLE"), line("2026-11-01", -120, "BAR SOLE")), 1, data(spent(1, "2026-11-01", 120, "Bar")))
        assertEquals(1, coffees.lines.count { it.duplicateOf == null })
    }

    @Test
    fun r6_theCurrencyOfThePurchaseAbroadIsNotTheLines() {
        val n26 = "\"Booking Date\",\"Value Date\",\"Partner Name\",Type,\"Payment Reference\",\"Account Name\",\"Amount (EUR)\",\"Original Amount\",\"Original Currency\",\"Exchange Rate\"\n" +
            "2026-11-03,2026-11-04,PADARIA SOL,Presentment,,Main Account,-12.50,-78.00,BRL,6.24\n2026-11-05,2026-11-05,Bar Sole,Presentment,,Main Account,-3.20,-3.20,EUR,1"
        val card = "Data;Descrizione;Importo in euro;Importo in valuta originale;Valuta\n03/11/2026;PADARIA SOL;-12,50;78,00;BRL\n04/11/2026;BAR SOLE;-3,20;3,20;EUR"
        val other = "Data;Descrizione;Titolare;Importo;Valuta estera;Divisa\n03/11/2026;PADARIA SOL;X;-12,50;78,00;BRL\n04/11/2026;BAR SOLE;X;-3,20;;"
        listOf(n26, card, other).forEach { text ->
            val s = read(text)
            assertEquals(listOf(-1_250L, -320L), s.amounts())
            assertTrue(ImportPlanner.plan(s, 1, data()).lines.none { it.foreign || "(BRL)" in it.note })
        }
        // A real column of currencies still counts, until the user says it's fine.
        val l = ImportPlanner.plan(read("Date,Description,Amount,Currency\n2026-11-20,BOOKSHOP,-12.50,EUR\n2026-11-21,HOTEL,-100.00,USD"), 1, data()).lines.first { it.line.description == "HOTEL" }
        assertTrue(l.foreign)
        assertFalse(l.copy(currencyOk = true).foreign)
    }

    @Test
    fun r7_theRunningBalanceIsNotTheAmount() {
        assertEquals(listOf(-320L, 150_000L), read("Data;Descrizione;Dare;Avere;Saldo dare/avere\n03/11/2026;BAR;3,20;;96,80\n04/11/2026;STIPENDIO;;1.500,00;1.596,80").amounts())
        assertEquals(listOf(-320L, 150_000L), read("Date,Description,Debit,Credit,Balance (Debit/Credit)\n03/11/2026,BAR,3.20,,96.80\n14/11/2026,SALARY,,1500.00,1596.80").amounts())
    }

    @Test
    fun r8_anEntryThatExistsIsNotOfferedAgain() {
        val ref = { d: String, a: Long, k: String -> "tab:x|${day(d)}|$a|$k|1" }
        val st = statement(line("2026-11-10", -1_000, "BAR"), line("2026-11-27", 150_000, "STIPENDIO"), closing = 249_000)
        val c = check(data(spent(1, "2026-11-10", 1_000, "Bar", ref("2026-11-10", -1_000, "BAR")), income(2, "2026-12-01", 150_000, "Stipendio", ref("2026-11-27", 150_000, "STIPENDIO"))), st)
        assertTrue(c.missing.isEmpty())
        assertEquals(1, c.waiting.size)
        // An entry changed by the user, with a bank id: missing for the check, but the question stays with it.
        val ofx = statement(line("2026-11-20", -10_000, "RISTORANTE", "F1"), line("2026-11-28", 0, "NOTA", "F2"), closing = 90_000, source = "ofx:b")
        assertEquals(1L, check(data(spent(1, "2026-10-18", 5_000, "Cena", "ofx:b|F1")), ofx).missing.single().duplicateOf)
        // A line whose possible twin turned out to be another line's entry has nothing left to ask.
        val two = statement(line("2026-11-04", -2_500, "TRENITALIA"), line("2026-11-01", -2_500, "CINEMA NORD"), closing = 95_000)
        assertNull(check(data(spent(1, "2026-11-01", 2_500)), two).missing.single().duplicateOf)
    }

    @Test
    fun r9_qifDaysOfTheFirstOfTheMonth() {
        fun qif(vararg days: String) = "!Type:Bank\n" + days.withIndex().joinToString("") { (i, d) -> "D$d\nT${if (i % 2 == 0) "-5.00" else "12.00"}\nP${if (i % 2 == 0) "Account fee" else "Interest"}\n^\n" }
        assertEquals(listOf("2026-01-01", "2026-02-01", "2026-03-01"), read(qif("01/01/2026", "01/02/2026", "01/03/2026")).days())
        assertEquals(listOf("2026-11-05", "2026-12-05"), read(qif("05/11/2026", "05/12/2026")).days())
    }

    @Test
    fun r10_oneLayoutHasOneSign() {
        fun s(vararg rows: String) = "Account Number,Transaction Description,Transaction Date,Transaction Type,Transaction Amount\n" + rows.joinToString("\n")
        val both = s("1234,Bakery,11/03/26,Debit,3.20", "1234,Salary,11/14/26,Credit,1500.00")
        val debits = s("1234,Bakery,11/03/26,Debit,3.20", "1234,Cinema,11/14/26,Debit,10.00")
        assertEquals(listOf(-320L, 150_000L), read(both).amounts())
        assertEquals(listOf(-320L, -1_000L), read(debits).amounts())
        listOf("Uscita", "Addebito", "Dare").forEach { assertEquals(it, listOf(-320L, -900L), read("Data;Descrizione;Importo;Tipo\n03/11/2026;BAR;3,20;$it\n04/11/2026;CINEMA;9,00;$it").amounts()) }
        // The switch keeps meaning what it meant, for who turned it on with an older version.
        val t = table(debits.toByteArray())
        assertEquals(listOf(-320L, -1_000L), TableImport.apply(t, t.guess.copy(invert = true)).amounts())
        // One-letter codes under a name that says nothing are left alone.
        assertEquals(listOf(320L, 900L), read("Data;Descrizione;Importo;Zona\n03/11/2026;RIMBORSO;3,20;D\n04/11/2026;RIMBORSO;9,00;C").amounts())
    }

    @Test
    fun r12_topUpsOfACardByPhone() {
        fun kind(text: String, amount: Long) = ImportPlanner.plan(statement(line("2026-11-18", amount, text)), 1, data()).lines.single().kind
        assertEquals(TxKind.TRANSFER, kind("RICARICA CARTA PREPAGATA DA MOBILE BANKING", -5_000))
        assertEquals(TxKind.TRANSFER, kind("Top up via mobile app", 5_000))
        assertEquals(TxKind.TRANSFER, kind("RICARICA CARTA DA CELLULARE", -5_000))
        assertEquals(TxKind.TRANSFER, kind("BANCOMAT PAGAMENTO CONTANTE SPORTELLO", -5_000))
        assertEquals(TxKind.EXPENSE, kind("RICARICA TELEFONICA", -1_000))
    }

    @Test
    fun r13_theFileSaysHowManyAccountsItHas() {
        val mt = { n: Int -> (1..n).joinToString("\n") { ":20:A$it\n:25:ACC$it\n:60F:C261101EUR100,00\n:61:2611181118D15,50NTRFNONREF\n:86:Shop $it\n:62F:C261130EUR84,50" } }
        assertEquals(listOf(1, 3), listOf(read(mt(1)).accountsInFile, read(mt(3)).accountsInFile))
        val ofx = { n: Int -> "<OFX>" + (1..n).joinToString("") { "<STMTRS><ACCTID>$it<BANKTRANLIST><STMTTRN><DTPOSTED>20261118<TRNAMT>-1.00<FITID>1<NAME>A</STMTTRN></BANKTRANLIST></STMTRS>" } + "</OFX>" }
        assertEquals(listOf(1, 2), listOf(read(ofx(1)).accountsInFile, read(ofx(2)).accountsInFile))
        val gym = ntry("2026-11-10", "30.00", "DBIT", "GYM")
        assertEquals(listOf(1, 2), listOf(read(document(camt(gym))).accountsInFile, read(document(camt(gym) + camt(gym, account = "XX00TEST2"))).accountsInFile))
        assertEquals(1, read("Data;Descrizione;Importo\n20/11/2026;Bar;-1,50").accountsInFile)
    }

    @Test
    fun r14_aSecondWithdrawalInAFileWithIdsIsAsked() {
        val fee = spent(5, "2026-11-02", 100, "Canone", "tab:n|ID1")
        val d = data(moved(1, "2026-11-30", 5_000, "tab:n|ID7"), fee)
        val plan = ImportPlanner.plan(statement(line("2026-12-01", -5_000, "PRELIEVO", "ID9"), source = "tab:n"), 1, d)
        assertEquals(0, plan.alreadyRecorded)
        assertEquals(1L, plan.lines.single().duplicateOf)
        // The user wants it: it's saved, and it isn't taken for the other one.
        val t = ImportPlanner.toTxn(plan.lines.single(), 1)
        assertFalse(ImportPlanner.sameTransferExists(d.transactions, t, plan.matched.toHashSet()))
        assertFalse(ImportPlanner.sameTransferExists(d.transactions, t))
        assertFalse(ImportPlanner.sameTransferExists(listOf(d.transactions[0]), t, account = 1)) // nothing else says whose the file is
        // From the other account's file it is the same one.
        assertTrue(ImportPlanner.sameTransferExists(listOf(moved(1, "2026-11-30", 5_000, "tab:c|${day("2026-11-30")}|5000|RICARICA|1")), t, account = 1))
    }

    @Test
    fun r15_aPaymentIsNotAWithdrawalOfAnotherFileOfTheAccount() {
        val d = data(moved(1, "2026-11-28", 5_000, "tab:csv|${day("2026-11-28")}|-5000|PRELIEVO|1"))
        val plan = ImportPlanner.plan(statement(line("2026-12-01", -5_000, "TRATTORIA SOLE"), source = "tab:pdf"), 1, d)
        assertEquals(0, plan.alreadyRecorded)
        assertEquals(1L, plan.lines.single().duplicateOf)
        // The same withdrawal, the same day, from the other kind of file: that's it.
        assertEquals(1, ImportPlanner.plan(statement(line("2026-11-28", -5_000, "PRELIEVO CONTANTE"), source = "tab:pdf"), 1, d).alreadyRecorded)
    }

    @Test
    fun r15_aPaymentIsSwallowedOnlyWhenNothingElseCanBeTheTransfer() {
        val d = data(moved(1, "2026-11-10", 5_000, "tab:card|${day("2026-11-10")}|5000|RICARICA|1"))
        fun plan(vararg l: StatementLine) = ImportPlanner.plan(statement(line("2026-11-01", -100, "BAR"), *l, line("2026-11-30", -200, "BAR")), 1, d)
        assertEquals(1, plan(line("2026-11-11", -5_000, "ADDEBITO VARIO")).alreadyRecorded)
        // Two that could be it: asked for both.
        val two = plan(line("2026-11-11", -5_000, "ADDEBITO VARIO"), line("2026-11-12", -5_000, "TRATTORIA SOLE"))
        assertEquals(0, two.alreadyRecorded)
        assertEquals(2, two.lines.count { it.duplicateOf == 1L })
        // A top-up and a withdrawal of the same money, and a withdrawal typed by hand on the day of the top-up.
        val typed = ImportPlanner.plan(statement(line("2026-11-18", -2_000, "RICARICA CARTA"), line("2026-11-19", -2_000, "PRELIEVO SPORTELLO")), 1, data(moved(2, "2026-11-18", 2_000)))
        assertEquals(0, typed.alreadyRecorded)
        assertEquals(2, typed.lines.count { it.duplicateOf == 2L })
        // A file that starts after the transfer may not have it.
        assertEquals(1L, ImportPlanner.plan(statement(line("2026-11-12", -5_000, "TRATTORIA SOLE")), 1, d).lines.single().duplicateOf)
    }

    @Test
    fun r16_theOtherSideInAFileWithIdsIsAsked() {
        val prepaid = Account(id = 3, name = "Viaggi Prepagata", currency = "EUR", startBalance = 0, color = 0)
        val d = data().let { x -> x.copy(accounts = listOf(bank, cash, prepaid), transactions = listOf(Txn(id = 1, kind = TxKind.TRANSFER, date = day("2026-11-18"), amount = 7_000, accountId = 3, toAccountId = 1, importRef = "tab:n|ID1"))) }
        assertEquals(1L, ImportPlanner.plan(statement(line("2026-11-18", 7_000, "ACCREDITO DA MARIO", "ID2"), source = "tab:n"), 1, d).lines.single().duplicateOf)
    }

    @Test
    fun r18_theShopInAPdfAndOtherWordsForInAndOut() {
        val s = pdf {
            text(40, 100, "Data"); text(140, 100, "Descrizione"); right(480, 100, "Importo")
            text(40, 116, "03/11/2026"); text(140, 116, "NEW BALANCE MILANO"); right(480, 116, "-89,00"); text(40, 132, "04/11/2026"); text(140, 132, "BAR SOLE"); right(480, 132, "-3,20")
            text(40, 180, "New balance on 30/11/2026"); right(480, 180, "407,80")
        }
        assertEquals(listOf(-8_900L, -320L), s.amounts())
        assertEquals(40_780L, s.closingBalance)
        assertEquals(listOf(-320L, 150_000L), read("Data;Descrizione;Dare/Avere;Importo\n03/11/2026;BAR;D;3,20\n04/11/2026;STIP;A;1.500,00").amounts())
        assertEquals(listOf(-320L, 90_000L), read("Date;Description;Amount;Direction\n03/11/2026;BAR;3,20;DBIT\n04/11/2026;STIP;900,00;CRDT").amounts())
    }

    /** Found while checking the rest against 2.7.1. */
    @Test
    fun r_otherThingsThatStayAsTheyWere() {
        // A bank that writes a reversal with the way of the first payment: the balances tell.
        val s = read(document(camt(ntry("2026-11-10", "30.00", "DBIT", "GYM") + ntry("2026-11-12", "30.00", "DBIT", "GYM RETURNED", "<RvslInd>true</RvslInd>"))))
        assertEquals(listOf(-3_000L, 3_000L), s.amounts())
        // A little file filled up with zeros is still a table.
        assertEquals(listOf(-150L, -900L), read("Data;Descrizione;Importo\n20/11/2026;Bar;-1,50\n21/11/2026;Cinema;-9,00\n".toByteArray() + ByteArray(900)).amounts())
        // A purchase of about the same amount may be the same one, also when nobody wrote what it was.
        val c = check(data(spent(9, "2026-11-02", 700, "Cinema"), spent(1, "2026-11-12", 150, "Giornale")), statement(line("2026-11-02", -700, "CINEMA"), line("2026-11-10", -120, "EDICOLA CENTRALE"), closing = 99_180))
        assertEquals(1, c.different.size)
    }

    // ---------------------------------------------------------------- the last look: other banks' files

    @Test
    fun s1_aLineCorrectedInAnOlderVersionIsAskedNotDoubled() {
        // 2.7.1 read this file as money in; the user changed the entry to an expense.
        val csv = "Data;Descrizione;Tipo;Importo\n02/12/2026;BAR LUME;Debito;12,50\n01/12/2026;EDICOLA;Debito;3,00"
        val st = read(csv)
        assertEquals(listOf(-1_250L, -300L), st.amounts())
        val d = data(spent(5, "2026-12-02", 1_250, "Bar", "${st.source}|${day("2026-12-02")}|1250|BAR LUME|1"))
        val plan = ImportPlanner.plan(st, 1, d)
        assertEquals(listOf(5L, null), plan.lines.map { it.duplicateOf })
    }

    @Test
    fun s3_notYetBookedInAColumnCalledContabilizzazione() {
        val st = read("Data;Operazione;Contabilizzazione;Importo\n28/11/2026;BAR LUME;CONTABILIZZATO;-3,00\n29/11/2026;EDICOLA SOLE;NON CONTABILIZZATO;-4,00")
        assertEquals(listOf(false, true), st.lines.map { it.pending })
        assertEquals(listOf("BAR LUME", "EDICOLA SOLE"), st.lines.map { it.description })
    }

    @Test
    fun s4_debCredIsTheWayOfTheMoney() =
        assertEquals(listOf(-1_250L, 90_000L), read("Conta;Data_Mov;Historico;Valor;Deb_Cred\n1;02/12/2026;PADARIA SOL;12,50;D\n1;03/12/2026;SALARIO;900,00;C").amounts())

    @Test
    fun s5_twoAmountColumnsAreBothRead() {
        assertEquals(listOf(-1_250L, 150_000L), read("Transaction Date,Transaction Description,Debit Amount,Credit Amount,Balance\n01/12/2026,BAR LUME,12.50,,87.50\n02/12/2026,SALARY,,1500.00,1587.50").amounts())
        assertEquals(listOf(-1_250L, 150_000L), read("Datum;Avisierungstext;Gutschrift in CHF;Lastschrift in CHF;Saldo in CHF\n01.12.2026;BAR LUME;;-12.50;87.50\n02.12.2026;LOHN;1500.00;;1587.50").amounts())
        assertEquals(listOf(-1_250L, 150_000L), read("Datum;Beschreibung;Belastung;Gutschrift;Einzelbetrag;Saldo\n01.12.2026;BAR LUME;-12.50;;;87.50\n02.12.2026;LOHN;;1500.00;;1587.50").amounts())
        // Two columns that are both filled aren't the two ways of the money.
        assertEquals(listOf(1_000L, 500L), read("Date,Description,Debit amount,Available credit\n01/12/2026,A,10.00,990.00\n02/12/2026,B,5.00,985.00").amounts())
        // One amount next to them, or one column for both: as before.
        assertEquals(listOf(-1_250L, 1_000L), read("Data;Descrizione;Importo;Saldo\n01/12/2026;BAR;-12,50;87,50\n02/12/2026;RESO;10,00;97,50").amounts())
    }

    @Test
    fun s6_theCurrencyAbroadIsNotTheFiles() {
        val st = read("Booking Date,Partner Name,Amount (EUR),Original Amount,Original Currency\n2026-12-01,BAR SOL,-3.00,-18.00,BRL\n2026-12-02,PADARIA,-2.00,-12.00,BRL")
        assertEquals("EUR", st.currency)
        assertEquals(listOf(-300L, -200L), st.amounts())
        assertNull(read("Date,Description,Amount,Original Currency\n2026-12-01,BAR SOL,-3.00,BRL\n2026-12-02,PADARIA,-2.00,BRL").currency)
        assertEquals("BRL", read("Date,Description,Amount,Currency\n2026-12-01,BAR SOL,-3.00,BRL").currency)
    }
}
