package app.wallettracker.data

import android.content.Context
import app.wallettracker.R
import app.wallettracker.domain.Recurrence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Everything the first-launch setup decided, saved in one go. Negative ids are new items. */
data class SetupPlan(
    val mainCurrency: String,
    val rates: Map<String, Double>,
    val accounts: List<Account>,
    val archivedCategoryIds: Set<Long>,
    val newCategories: List<Category>,
    val recurring: List<Recurring>,
    val budgets: List<Budget>,
    val platforms: List<String> = emptyList(),
)

/** A rate can be stored and divided by only when it is above 0 and finite. */
internal fun usableRate(v: Double) = v > 0.0 && v.isFinite()

/** Whether changing the main currency to [newMain] re-expresses the rates (true) or clears them all (false). */
fun AppData.keepsRatesOnMainChange(newMain: String): Boolean = rates[newMain]?.perMain?.let(::usableRate) == true

/**
 * Single source of truth. Every change is written to SQLite on a background
 * thread, then the in-memory copy is refreshed so all screens update.
 */
class Repository(private val context: Context, private val db: WalletDb) {

    /** One change at a time, in the order they were asked for (on several threads two quick ones could swap places). */
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val mutex = Mutex()
    private val _data = MutableStateFlow(AppData())
    val data: StateFlow<AppData> = _data.asStateFlow()

    init {
        scope.launch {
            mutex.withLock {
                if (db.isEmpty()) seedDefaults()
                reload()
                postDueRecurring()
            }
        }
    }

    fun saveTxn(t: Txn) = write {
        val d = _data.value
        val old = d.txnById[t.id]
        val id = db.upsertTxn(t)
        // Moved to an account in another currency: its fees move along (upsertTxn), and their amounts are converted too.
        val from = old?.let { d.currencyOf(it) }
        val to = d.currencyOf(t)
        if (from != null && from != to) {
            db.setAmounts(d.linkedTo[t.id].orEmpty().filter { it.link == LinkKind.FEE }.mapNotNull { f -> d.fx.convertOrNull(f.amount, from, to)?.let { f.id to it } }.toMap())
        }
        debtsAfter(old, t.copy(id = id))
    }

    /** An entry was saved: the credits and debts it repays, or repaid before. */
    private fun debtsAfter(old: Txn?, t: Txn) = settleOrReopen(_data.value.transactions.filter { it.id != t.id } + t, setOfNotNull(old?.debtId, t.debtId))

    /**
     * The entries are now [after] (saved, changed or deleted): are the credits and debts [touched] settled?
     * In one currency nothing is stored: what's still due is the amount minus the entries that repay it. An entry in
     * another currency is a few cents off when turned back (rounding), and changes with every new rate: so a debt repaid
     * at today's rate is marked as settled, and opened again when less of it is repaid than before.
     */
    private fun settleOrReopen(after: List<Txn>, touched: Set<Long>) {
        val d = _data.value
        for (id in touched) {
            val debt = d.debts.firstOrNull { it.id == id } ?: continue
            val was = d.transactions.filter { it.debtId == id }
            val now = after.filter { it.debtId == id }
            fun foreign(l: List<Txn>) = l.filter { d.currencyOf(it) != debt.currency }
            fun paid(l: List<Txn>) = d.copy(transactions = l).debtPaid(debt)
            // One cent of each payment, in the debt's currency: that much is rounding.
            val rounding = foreign(now).sumOf { (d.fx.convertOrNull(100, d.currencyOf(it), debt.currency) ?: 0L) / 100 + 1 }
            val settled = foreign(now).isNotEmpty() && debt.amount - paid(now) <= rounding
            val closed = when {
                settled -> true
                !debt.closed -> false
                // Closed by hand, and now there's an entry that repays it: from here on the entries decide.
                now.any { n -> was.none { it.id == n.id } } -> false
                foreign(was).isNotEmpty() && (foreign(now).isEmpty() || now.size < was.size || paid(now) < paid(was)) -> false
                else -> true
            }
            if (closed != debt.closed) db.upsertDebt(debt.copy(closed = closed))
        }
    }

    /** A new purchase paid in a foreign currency: saved together with the card's fee, linked to it. */
    fun saveTxnWithFee(t: Txn, feeCents: Long) = write { debtsAfter(null, t.copy(id = db.insertWithFee(t, feeCents))) }

    /** A new entry saved together with its fee or refund (filled in on the same screen), linked to it. */
    fun saveTxnWithLinked(t: Txn, child: Txn) = saveTxnWithLinked(t, listOf(child))
    fun saveTxnWithLinked(t: Txn, children: List<Txn>) = write { debtsAfter(null, t.copy(id = db.insertWithLinked(t, children))) }
    fun deleteTxn(id: Long) = deleteTxns(setOf(id))

    /**
     * Deletes entries. Imported history entries (dated up to their account's balance date) had moved
     * that account's starting balance back when imported; that is undone, so today's balance stays the same.
     */
    fun deleteTxns(ids: Set<Long>) = write {
        val d = _data.value
        // A purchase's fees go with it (they only exist because of it); its refunds stay, unlinked.
        val gone = d.transactions.filter { it.id in ids || (it.link == LinkKind.FEE && it.linkedTo in ids) }
        db.inTransaction { tx ->
            gone.forEach { t ->
                tx.delete("split_parts", "tx_id=?", arrayOf(t.id.toString()))
                tx.delete("category_parts", "tx_id=?", arrayOf(t.id.toString()))
                tx.delete("transactions", "id=?", arrayOf(t.id.toString()))
                tx.execSQL("UPDATE transactions SET linked_to = NULL, link_kind = NULL WHERE linked_to = ?", arrayOf<Any>(t.id))
            }
            gone.mapTo(HashSet()) { it.id }.let { g -> settleOrReopen(d.transactions.filter { it.id !in g }, gone.mapNotNull { it.debtId }.toSet()) }
            d.accounts.forEach { a ->
                val history = gone.filter { it.importRef != null && it.involves(a.id) && it.date <= a.balanceDate }
                if (history.isEmpty()) return@forEach
                val effect = app.wallettracker.domain.Calc.balances(AppData(accounts = listOf(a.copy(startBalance = 0)), transactions = history))[a.id] ?: 0L
                if (effect != 0L) db.shiftStartBalanceIn(tx, a.id, effect)
            }
        }
    }

    fun saveCryptoAccount(a: Account, holdings: List<Holding>) = write {
        db.saveCryptoAccount(a.copy(currency = "EUR", startBalance = 0, foreignFeePct = 0.0), holdings)
    }

    /** Saves downloaded prices. Only the price: the coins may have been changed while the (slow, Tor) download ran. */
    fun updatePrices(priced: List<Holding>) = write {
        val byCoin = priced.associateBy { it.accountId to it.symbol }
        db.updateHoldings(
            _data.value.holdings.filter { !it.priceTyped }.mapNotNull { h ->
                byCoin[h.accountId to h.symbol]?.takeIf { it.priceSource != null }
                    ?.let { h.copy(priceEur = it.priceEur, pricedAt = it.pricedAt, priceSource = it.priceSource, coinId = h.coinId ?: it.coinId) }?.takeIf { it != h }
            }
        )
    }

    /** Setting a (new) starting balance also sets its date: older bank lines are then treated as history. */
    fun saveAccount(a: Account) = write {
        val old = _data.value.accountById[a.id]
        val today = LocalDate.now().toEpochDay()
        val dated = when {
            old == null || old.startBalance != a.startBalance -> a.copy(balanceDate = today)
            else -> a.copy(balanceDate = old.balanceDate) // renaming etc. keeps the date
        }
        db.upsertAccount(dated)
    }

    // ---------------------------------------------------------------- bank statement import

    data class ImportResult(val imported: Int, val toInbox: Int, val skipped: Int, val historyLines: Int, val balanceMismatch: Boolean)

    /**
     * Saves a reviewed statement in one go:
     * - ready lines become entries (with the bank line id, so they're never imported twice);
     * - lines still needing a decision go to "Da gestire"; unticked/"same entry" lines are remembered as handled;
     * - the user's category choices become rules for next time;
     * - lines up to an account's balance date were already inside its balance, so its starting balance
     *   moves back by their total and today's balance stays the same;
     * - if the bank printed a closing balance and it differs from the app's, that goes to "Da gestire".
     */
    suspend fun applyImport(plan: app.wallettracker.domain.ImportPlan, lines: List<app.wallettracker.domain.ImportLine>): ImportResult =
        withContext(io) {
            mutex.withLock {
                val d = _data.value
                var imported = 0; var toInbox = 0; var skipped = 0
                val saved = ArrayList<Txn>()
                // Existing transfers that already are one line of this file: the next identical line is another transfer.
                val used = plan.matched.toHashSet()
                val savedBefore = d.transactions.filter { it.importRef != null }.groupBy { it.importRef }
                db.inTransaction { tx ->
                    for (l in lines) {
                        val handled = !l.include || (l.duplicateOf != null && l.decision == app.wallettracker.domain.Decision.SKIP)
                        when {
                            // This very line was saved since the review was opened (the same import run twice).
                            savedBefore[l.ref].orEmpty().any { it.id !in plan.matched && it.date == l.line.date && it.involves(plan.accountId) && kotlin.math.abs(l.line.amount).let { a -> it.amount == a || it.received == a } } -> skipped++
                            handled -> { db.insertInboxIn(tx, inboxOf(plan.accountId, l).copy(resolved = true)); skipped++ }
                            app.wallettracker.domain.ImportPlanner.needsAttention(l, d) -> { db.insertInboxIn(tx, inboxOf(plan.accountId, l)); toInbox++ }
                            app.wallettracker.domain.ImportPlanner.sameTransferExists(d.transactions, app.wallettracker.domain.ImportPlanner.toTxn(l, plan.accountId, data = d), used, plan.accountId) -> {
                                // The other bank's statement already recorded this transfer: remember the line, don't save it twice.
                                db.insertInboxIn(tx, inboxOf(plan.accountId, l).copy(resolved = true)); skipped++
                            }
                            else -> {
                                val t = app.wallettracker.domain.ImportPlanner.toTxn(l, plan.accountId, d.knownShops, d)
                                db.upsertTxnIn(tx, t)
                                saved += t
                                imported++
                                if (l.kind != TxKind.TRANSFER && l.categoryId != null) {
                                    db.upsertRuleIn(tx, ImportRule(app.wallettracker.domain.ImportPlanner.ruleKey(l.line.description), l.kind, l.categoryId, l.subcategoryId))
                                }
                            }
                        }
                    }
                    keepTodaysBalance(tx, d, saved)
                }
                reload()
                val after = _data.value
                val (day, closing) = bankBalance(after, plan, saved)
                val mismatch = closing != null && balanceDiffers(after, plan.accountId, closing, day)
                // A notice from an earlier import is out of date now: replaced, or gone if it all matches.
                // (One about a later day still counts.)
                val old = after.inboxOpen.filter { it.type == InboxType.BALANCE && it.accountId == plan.accountId && it.date <= day }
                if (closing != null && (mismatch || old.isNotEmpty())) {
                    db.inTransaction { tx ->
                        old.forEach { tx.delete("inbox", "id = ?", arrayOf(it.id.toString())) }
                        if (mismatch) db.insertInboxIn(tx, InboxItem(type = InboxType.BALANCE, accountId = plan.accountId, expected = closing, date = day))
                    }
                    reload()
                }
                ImportResult(imported, toInbox, skipped, saved.count { t -> t.involves(plan.accountId) && t.date <= (d.accountById[plan.accountId]?.balanceDate ?: 0) }, mismatch)
            }
        }

    /**
     * The day to compare on, and the bank's balance that day: the statement's last day and its closing balance. When its last
     * lines were typed in the app a day or two later, up to that day (plus what else is in the app until then).
     */
    private fun bankBalance(d: AppData, plan: app.wallettracker.domain.ImportPlan, saved: List<Txn>): Pair<Long, Long?> {
        val end = plan.lastDate ?: LocalDate.now().toEpochDay()
        val closing = plan.closingBalance ?: return end to null
        val soon = d.transactions.filter { it.date in end + 1..end + 3 && it.involves(plan.accountId) }
        // An entry that only looked like a line of the statement, and the user said it's another one, is not in the bank's balance.
        val added = saved.mapTo(HashSet()) { it.importRef }
        val same = plan.matched - plan.lines.filter { it.ref in added }.mapNotNull { it.duplicateOf }.toSet()
        val to = soon.filter { it.id in same }.maxOfOrNull { it.date } ?: return end to closing
        return to to closing + soon.filter { it.id !in same && it.date <= to }.sumOf { app.wallettracker.domain.StatementCheck.effectOn(it, plan.accountId) }
    }

    /**
     * Does the bank's closing balance differ from the app's on the statement's last day ([end])? Today's balance would
     * always differ when importing last month's statement. Lines still waiting in "Da gestire" are the reason, not a mistake.
     */
    private fun balanceDiffers(d: AppData, accountId: Long, closing: Long, end: Long): Boolean {
        // Before the day the account's balance was set, the app doesn't know the balance: nothing to compare.
        if (end < (d.accountById[accountId]?.balanceDate ?: 0)) return false
        val waiting = d.inboxOpen.filter { it.type == InboxType.IMPORT_LINE && it.accountId == accountId && it.date <= end && it.date > (d.accountById[accountId]?.balanceDate ?: 0) }
            .filter { it.duplicateOf == null || it.duplicateOf !in d.txnById } // maybe the same as an entry already counted
            .sumOf { it.amount }
        return app.wallettracker.domain.StatementCheck.balanceAt(d, accountId, end) + waiting != closing
    }

    /** For every account touched, entries dated up to its balance date are history: shift its starting balance back. */
    private fun keepTodaysBalance(tx: android.database.sqlite.SQLiteDatabase, d: AppData, saved: List<Txn>) {
        d.accounts.forEach { a ->
            val history = saved.filter { it.involves(a.id) && it.date <= a.balanceDate }
            if (history.isEmpty()) return@forEach
            val effect = app.wallettracker.domain.Calc.balances(AppData(accounts = listOf(a.copy(startBalance = 0)), transactions = history))[a.id] ?: 0L
            if (effect != 0L) db.shiftStartBalanceIn(tx, a.id, -effect)
        }
    }

    private fun inboxOf(accountId: Long, l: app.wallettracker.domain.ImportLine) = InboxItem(
        type = InboxType.IMPORT_LINE, accountId = accountId, date = l.line.date, amount = l.line.amount, description = l.note,
        kind = l.kind, categoryId = l.categoryId, subcategoryId = l.subcategoryId, counterAccountId = l.counterAccountId,
        fee = l.fee, importRef = l.ref, duplicateOf = l.duplicateOf,
    )

    /** "Da gestire": import a waiting line as the user finally decided (today's balance kept for history lines). */
    suspend fun resolveInboxLine(item: InboxItem, t: Txn) = withContext(io) {
        mutex.withLock {
            val d = _data.value
            // Tapped twice, or its account was deleted meanwhile: nothing to do any more.
            if (d.inboxOpen.none { it.id == item.id } || listOfNotNull(t.accountId, t.toAccountId).any { it !in d.accountById }) return@withLock
            // A transfer typed by hand before the import already was one of its lines, if it was the same: only later ones, or other files' ones, can be this one.
            val others = if (item.kind == TxKind.TRANSFER) d.transactions.filter { it.importRef != null || it.createdAt > item.createdAt } else d.transactions
            db.inTransaction { tx ->
                if (app.wallettracker.domain.ImportPlanner.sameTransferExists(others, t, account = item.accountId)) {
                    // Already recorded from the other bank's statement: just mark the item as handled.
                    tx.execSQL("UPDATE inbox SET resolved = 1 WHERE id = ?", arrayOf(item.id))
                    return@inTransaction
                }
                db.upsertTxnIn(tx, t)
                keepTodaysBalance(tx, d, listOf(t))
                if (t.kind != TxKind.TRANSFER && t.categoryId != null) {
                    db.upsertRuleIn(tx, ImportRule(app.wallettracker.domain.ImportPlanner.ruleKey(item.description), t.kind, t.categoryId, t.subcategoryId))
                }
                tx.execSQL("UPDATE inbox SET resolved = 1 WHERE id = ?", arrayOf(item.id))
            }
            reload()
        }
    }

    /** "Da gestire": not needed (kept as handled so the same bank line isn't asked again). */
    fun dismissInbox(item: InboxItem) = write { if (item.type == InboxType.BALANCE) db.deleteInbox(item.id) else db.setInboxResolved(item.id) }

    /**
     * "Da gestire": make the app's balance equal to the bank's on the statement's last day. What happened after that
     * day stays on top of it: a statement of last month must not take this month's entries out of today's balance.
     */
    fun alignBalance(item: InboxItem) = write {
        val d = _data.value
        val account = d.accountById[item.accountId]
        if (account != null) {
            val day = item.date.takeIf { it > 0 } ?: LocalDate.now().toEpochDay()
            val current = app.wallettracker.domain.StatementCheck.balanceAt(d, account.id, day)
            // The balance was corrected by hand for a later day since: this notice is out of date, nothing to move.
            if (day >= account.balanceDate) db.inTransaction { tx -> db.shiftStartBalanceIn(tx, account.id, item.expected - current, day) }
        }
        db.deleteInbox(item.id)
    }
    fun saveCategory(c: Category) = write { db.upsertCategory(c) }
    fun setBudgets(list: List<Budget>) = write { db.setBudgets(list) }
    fun deleteRecurring(id: Long) = write { db.deleteRecurring(id) }

    /** Saves a recurring item; the entries already due are created right after it (see [write]). */
    fun saveRecurring(r: Recurring) = write {
        val old = _data.value.recurring.firstOrNull { it.id == r.id }
        val sameSchedule = old != null && r.startDate == old.startDate && r.frequency == old.frequency
        val next = when {
            // Switched back on with its old date: it goes on from now, without the entries missed while it was off.
            old != null && !old.active && r.active && r.nextDate == old.nextDate ->
                maxOf(r.nextDate, Recurrence.after(r.frequency, LocalDate.ofEpochDay(r.startDate), LocalDate.now().minusDays(1)).toEpochDay())
            // The editor was opened before an entry was added (left open past midnight): don't add it again.
            old != null && sameSchedule && r.nextDate < old.nextDate -> old.nextDate
            else -> r.nextDate
        }
        db.upsertRecurring(r.copy(nextDate = next))
    }

    /** Saves a rate; one of 0 or less (or not finite) is no rate, so it removes the stored one instead. */
    fun setRate(currency: String, perMain: Double) = setRates(mapOf(currency to perMain))

    /** Saves several rates at once (online update), with [setRate]'s rule for rates of 0 or less. */
    fun setRates(rates: Map<String, Double>) = write {
        val now = System.currentTimeMillis()
        db.inTransaction { tx ->
            rates.forEach { (c, v) ->
                if (usableRate(v)) db.setRateIn(tx, Rate(c, v, now)) else tx.delete("rates", "currency=?", arrayOf(c))
            }
        }
    }

    fun deleteRate(currency: String) = write { db.deleteRate(currency) }

    /** Changes the main currency and re-expresses every rate against the new one. */
    fun setMainCurrency(newMain: String) = write {
        val d = _data.value
        if (newMain == d.mainCurrency) return@write
        val now = System.currentTimeMillis()
        val pivot = d.rates[newMain]?.perMain // old-main units -> newMain units
        db.inTransaction { tx ->
            if (pivot != null && d.keepsRatesOnMainChange(newMain)) {
                d.rates.values.filter { it.currency != newMain }.forEach {
                    db.setRateIn(tx, Rate(it.currency, it.perMain / pivot, now))
                }
                db.setRateIn(tx, Rate(d.mainCurrency, 1.0 / pivot, now))
                tx.delete("rates", "currency=?", arrayOf(newMain))
                // Budgets are in the main currency: € 500 becomes R$ 3.000, not R$ 500.
                db.setBudgets(d.budgets.map { it.copy(amount = d.fx.fromMain(it.amount, newMain)) })
            } else {
                // The new main currency has no usable rate: the old rates (per old main unit) can't be
                // re-expressed, and kept as they are they would give wrong amounts. All become no rate.
                tx.delete("rates", null, null)
            }
            db.setMeta("main_currency", newMain) // together with the rates: one without the other gives wrong totals
        }
    }

    /** Called when the app comes to the front: adds recurring entries that became due. */
    fun refreshRecurring() = write { /* reload + post happen in write() */ }

    /** Accounts and categories can only be deleted while nothing uses them; otherwise archive them. */
    fun canDeleteAccount(id: Long): Boolean = _data.value.let { d ->
        d.transactions.none { it.involves(id) } && d.recurring.none { it.accountId == id || it.toAccountId == id }
    }

    fun canDeleteCategory(id: Long): Boolean = _data.value.let { d ->
        d.transactions.none { t -> t.categoryId == id || t.parts.any { it.categoryId == id } } && d.recurring.none { it.categoryId == id }
    }

    /** Turns every archived category back on in one go. */
    fun unarchiveAllCategories() = write { db.writableDatabase.execSQL("UPDATE categories SET archived = 0 WHERE archived = 1") }

    fun saveSubcategory(s: Subcategory) = write { db.upsertSubcategory(s) }

    // ----- savings goals -----
    fun saveGoal(g: Goal) = write { db.upsertGoal(g) }
    fun deleteGoal(id: Long) = write { db.deleteGoal(id) }

    /** Money put aside for (or taken back from) a goal by hand; never below zero. */
    fun addToGoal(id: Long, delta: Long) = write {
        val g = _data.value.goals.firstOrNull { it.id == id } ?: return@write
        db.upsertGoal(g.copy(saved = (g.saved + delta).coerceAtLeast(0)))
    }

    // ----- payment platforms (PayPal, Wise…) -----
    /** Adds a platform right away and returns its id (used from the entry screen). */
    suspend fun addPlatform(name: String): Long = withContext(io) {
        mutex.withLock {
            val existing = _data.value.platforms.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
            val id = existing?.id ?: db.upsertPlatform(Platform(name = name.trim(), sort = _data.value.platforms.size))
            reload()
            id
        }
    }

    fun deletePlatform(id: Long) = write { db.deletePlatform(id) }

    // ----- people and their credits/debts -----
    /** Saves a person and returns the id (used on the spot when adding a debt). */
    suspend fun savePerson(p: Person): Long = withContext(io) {
        mutex.withLock { val id = db.upsertPerson(p); reload(); id }
    }
    fun deletePerson(id: Long) = write { db.deletePerson(id) }
    fun saveDebt(d: Debt) = write {
        val now = _data.value
        val old = now.debts.firstOrNull { it.id == d.id }
        // Settled by entries in another currency, and now the amount is higher: the rest is still due.
        val more = old != null && old.closed && d.closed && d.amount > old.amount && now.transactions.any { it.debtId == d.id && now.currencyOf(it) != d.currency }
        db.upsertDebt(if (more) d.copy(closed = false) else d)
    }
    fun deleteDebt(id: Long) = write { db.deleteDebt(id) }

    /**
     * A credit/debt was paid: records [entry] (which repays it), and a debt that had been closed by hand
     * goes back to "open", so the entry is what closes it.
     */
    fun settleDebt(d: Debt, entry: Txn) = write {
        val t = entry.copy(debtId = d.id)
        debtsAfter(null, t.copy(id = db.upsertTxn(t)))
    }

    // ----- trips -----
    /** Saves a trip and returns its id. */
    suspend fun saveTrip(t: Trip): Long = withContext(io) {
        mutex.withLock { val id = db.upsertTrip(t); reload(); id }
    }
    fun deleteTrip(id: Long) = write { db.deleteTrip(id) }
    fun setTrip(ids: Collection<Long>, tripId: Long?) = write { db.setTrip(ids, tripId) }

    // ----- places -----
    fun saveCityPin(p: CityPin) = write { db.upsertCityPin(p) }
    fun setStoreCity(store: String, city: String, country: String, online: Boolean) = write { db.setStoreCity(store, city, country, online) }

    /** Splits a purchase: each person owes their share (person id -> cents). One debt per person, linked to the purchase. */
    fun splitExpense(txnId: Long, shares: Map<Long, Long>, dueDate: Long?) = write {
        val d = _data.value
        val t = d.transactions.firstOrNull { it.id == txnId } ?: return@write
        shares.filterValues { it > 0 }.forEach { (pid, cents) ->
            db.upsertDebt(Debt(personId = pid, direction = DebtDirection.OWED_TO_ME, amount = cents, currency = d.currencyOf(t), note = t.note.trim(), dueDate = dueDate, originTxnId = t.id))
        }
    }

    /** Adds a category right away and returns its id (used from the entry screen's menu). */
    suspend fun addCategory(c: Category): Long = withContext(io) {
        mutex.withLock {
            val id = db.upsertCategory(c.copy(id = 0))
            reload()
            id
        }
    }

    /** Adds a sub-category right away and returns its id. */
    suspend fun addSubcategory(s: Subcategory): Long = withContext(io) {
        mutex.withLock {
            val id = db.upsertSubcategory(s.copy(id = 0))
            reload()
            id
        }
    }

    /** How many entries and recurring items use a sub-category (to warn before deleting it). */
    fun subcategoryUses(id: Long): Int = _data.value.let { d ->
        d.transactions.count { t -> t.subcategoryId == id || t.parts.any { it.subcategoryId == id } } + d.recurring.count { it.subcategoryId == id }
    }

    /** Deletes a sub-category; what used it moves to the given category/sub-category (default: same category, none). */
    fun deleteSubcategory(id: Long, toCategoryId: Long? = null, toSubcategoryId: Long? = null) =
        write { db.deleteSubcategory(id, toCategoryId, toSubcategoryId) }

    fun deleteAccount(id: Long) = write { if (canDeleteAccount(id)) db.deleteAccount(id) }
    fun deleteCategory(id: Long) = write { if (canDeleteCategory(id)) db.deleteCategory(id) }

    /** Replaces everything (backup import). */
    suspend fun replaceAll(newData: AppData) = withContext(io) {
        mutex.withLock {
            db.replaceAll(newData)
            reload()
        }
    }

    /** Saves the first-launch setup atomically, mapping the temporary (negative) ids to real ones. */
    suspend fun applySetup(plan: SetupPlan) = withContext(io) {
        mutex.withLock {
            val current = _data.value
            db.inTransaction { tx ->
                db.setMeta("main_currency", plan.mainCurrency)
                tx.delete("rates", null, null)
                plan.rates.forEach { (cur, r) -> db.setRateIn(tx, Rate(cur, r, System.currentTimeMillis())) }

                val keep = plan.accounts.map { it.id }.filter { it > 0 }.toSet()
                current.accounts.filter { it.id !in keep }.forEach { tx.delete("accounts", "id=?", arrayOf(it.id.toString())) }
                val accountIds = HashMap<Long, Long>()
                val today = LocalDate.now().toEpochDay()
                plan.accounts.forEachIndexed { i, a -> accountIds[a.id] = db.upsertAccountIn(tx, a.copy(sort = i, balanceDate = today)) }

                current.categories.filter { it.id in plan.archivedCategoryIds }.forEach { db.upsertCategoryIn(tx, it.copy(archived = true)) }
                val categoryIds = HashMap<Long, Long>()
                plan.newCategories.forEachIndexed { i, c ->
                    categoryIds[c.id] = db.upsertCategoryIn(tx, c.copy(id = 0, sort = current.categories.size + i))
                }
                fun acc(id: Long?) = id?.let { accountIds[it] ?: it }
                fun cat(id: Long?) = id?.let { categoryIds[it] ?: it }

                plan.recurring.forEach { r ->
                    db.upsertRecurringIn(tx, r.copy(id = 0, accountId = acc(r.accountId), toAccountId = acc(r.toAccountId), categoryId = cat(r.categoryId)))
                }
                tx.delete("budgets", null, null)
                plan.budgets.filter { it.amount > 0 }.forEach { b ->
                    tx.insertOrThrow("budgets", null, android.content.ContentValues().apply {
                        put("category_id", cat(b.categoryId)); put("amount", b.amount)
                    })
                }
                // Payment platforms chosen in the setup (PayPal, Wise…).
                plan.platforms.filter { it.isNotBlank() }.distinctBy { it.lowercase() }.forEachIndexed { i, name ->
                    if (current.platforms.none { it.name.equals(name, ignoreCase = true) }) db.upsertPlatform(Platform(name = name.trim(), sort = current.platforms.size + i))
                }
            }
            reload()
            postDueRecurring()
        }
    }

    private fun write(block: () -> Unit) {
        scope.launch {
            mutex.withLock {
                block()
                reload()
                postDueRecurring()
            }
        }
    }

    private fun reload() {
        _data.value = db.loadAll()
    }

    /** Creates entries for every recurring item whose date has come. */
    private fun postDueRecurring() {
        val today = LocalDate.now()
        val d = _data.value
        val results = d.recurring.mapNotNull { r ->
            val from = d.accountById[r.accountId] ?: return@mapNotNull null
            val to = r.toAccountId?.let { d.accountById[it] ?: return@mapNotNull null }
            // To an account in another currency: what arrives is worked out with the app's rate; with no rate yet, it waits.
            val received = if (r.kind != TxKind.TRANSFER || to == null || to.currency == from.currency) null
                else d.fx.convertOrNull(r.amount, from.currency, to.currency) ?: return@mapNotNull null
            Recurrence.due(r, today, received = received)
        }.filter { it.first.isNotEmpty() }
        if (results.isEmpty()) return
        db.postRecurring(results.flatMap { it.first }, results.map { it.second })
        reload()
    }

    /** The first start: all of it or nothing (closed half way, the next start does it again). */
    private fun seedDefaults() = db.inTransaction { tx ->
        val accounts = listOf(
            Triple(R.string.default_account_bank, AccountType.BANK, 0),
            Triple(R.string.default_account_card, AccountType.CARD, 1),
            Triple(R.string.default_account_cash, AccountType.CASH, 2),
        )
        val main = Currencies.guessMain()
        db.setMeta("main_currency", main)
        accounts.forEach { (res, type, i) ->
            db.upsertAccount(
                Account(
                    name = context.getString(res), currency = main, color = Defaults.accountColors[i].toInt(), sort = i, type = type,
                    balanceDate = LocalDate.now().toEpochDay(),
                )
            )
        }
        Defaults.categories.forEachIndexed { i, c ->
            db.upsertCategory(Category(kind = c.kind, key = c.key, icon = c.icon, color = c.color.toInt(), sort = i))
        }
        db.seedSubcategories(tx); db.applyAskPersonDefaults(tx)
    }
}
