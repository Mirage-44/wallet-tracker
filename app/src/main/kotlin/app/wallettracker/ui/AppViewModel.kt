package app.wallettracker.ui

import app.wallettracker.domain.StatementCheck
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.wallettracker.R
import app.wallettracker.WalletApp
import app.wallettracker.data.Account
import app.wallettracker.data.RatesOnline
import app.wallettracker.data.CryptoPrices
import app.wallettracker.data.Coin
import app.wallettracker.data.CoinList
import app.wallettracker.data.Holding
import app.wallettracker.data.Reminders
import app.wallettracker.domain.Translate
import app.wallettracker.data.RatesFrequency
import app.wallettracker.data.AccountType
import app.wallettracker.data.InboxItem
import app.wallettracker.data.Repository
import app.wallettracker.data.statements.BankStatements
import app.wallettracker.data.statements.ColumnMapping
import app.wallettracker.data.statements.Statement
import app.wallettracker.data.statements.PdfProblem
import app.wallettracker.data.statements.StatementFile
import app.wallettracker.data.statements.StatementTable
import app.wallettracker.data.statements.TableImport
import app.wallettracker.data.statements.Values
import app.wallettracker.domain.ImportLine
import app.wallettracker.domain.ImportPlan
import app.wallettracker.domain.ImportPlanner
import app.wallettracker.domain.Suggestion
import app.wallettracker.data.TxKind
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.flow.first
import app.wallettracker.data.Subcategory
import app.wallettracker.data.AppData
import app.wallettracker.data.AutoBackup
import app.wallettracker.data.Backup
import app.wallettracker.data.BackupFrequency
import app.wallettracker.data.Budget
import app.wallettracker.data.Category
import app.wallettracker.data.CategoryKind
import app.wallettracker.data.Defaults
import app.wallettracker.data.Recurring
import app.wallettracker.data.AppTheme
import app.wallettracker.data.Txn
import app.wallettracker.data.Geo
import app.wallettracker.data.LinkKind
import app.wallettracker.domain.Period
import app.wallettracker.domain.PeriodType
import app.wallettracker.domain.TxFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shared state for every screen. */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WalletApp
    private val repo = app.repo
    private val prefs = app.prefs

    init {
        // The coins suggested while adding one to a crypto account (offline, ~15 KB, loads once).
        CoinList.init(app)
    }

    val data: StateFlow<AppData> = repo.data
    val theme: StateFlow<AppTheme> = prefs.theme
    val followPhone: StateFlow<Boolean> = prefs.followPhone
    val privacy: StateFlow<Boolean> = prefs.privacy
    val privacyOnStart: StateFlow<Boolean> = prefs.privacyOnStart
    val hideInRecents: StateFlow<Boolean> = prefs.hideInRecents
    val hideInNotifications: StateFlow<Boolean> = prefs.hideInNotifications
    val entryScale: StateFlow<Float> = prefs.entryScale
    fun setEntryScale(v: Float) = prefs.setEntryScale(v)
    val rowTitle: StateFlow<app.wallettracker.data.RowField> = prefs.rowTitle
    val rowSubtitle: StateFlow<app.wallettracker.data.RowField> = prefs.rowSubtitle
    fun setRowTitle(f: app.wallettracker.data.RowField) = prefs.setRowTitle(f)
    val showMainEquivalent: StateFlow<Boolean> = prefs.showMainEquivalent
    fun setShowMainEquivalent(on: Boolean) = prefs.setShowMainEquivalent(on)
    val chartCurrency: StateFlow<String> = prefs.chartCurrency
    fun setChartCurrency(c: String) = prefs.setChartCurrency(c)
    val onlineSameAsStore: StateFlow<Boolean> = prefs.onlineSameAsStore
    fun setOnlineSameAsStore(on: Boolean) = prefs.setOnlineSameAsStore(on)
    fun setRowSubtitle(f: app.wallettracker.data.RowField) = prefs.setRowSubtitle(f)
    val onboarded: StateFlow<Boolean> = prefs.onboarded
    val lockEnabled: StateFlow<Boolean> = prefs.lockEnabled
    val biometric: StateFlow<Boolean> = prefs.biometric
    val backupUri: StateFlow<String?> = prefs.backupUri
    val backupFrequency: StateFlow<BackupFrequency> = prefs.backupFrequency
    val lastBackup: StateFlow<Long> = prefs.lastBackup
    val pinLength: Int get() = prefs.pinLength

    /** Filters of the entries list; kept here so other screens can open the list pre-filtered. */
    val filter = MutableStateFlow(TxFilter())

    /** Period shown on the charts screen. */
    val chartPeriod = MutableStateFlow(Period(PeriodType.MONTH))

    /** What the first-launch setup has collected so far. */
    val setup = SetupState()

    // ----- app lock -----
    /** Locked when the app starts with a PIN set, and every time it goes to the background. */
    val locked = MutableStateFlow(prefs.lockEnabled.value)

    fun unlock() {
        prefs.clearWrongPins()
        locked.value = false
    }

    /** The square (recent apps) button was pressed: coming back must ask for the PIN too. */
    fun lockNow() {
        if (prefs.lockEnabled.value) locked.value = true
    }

    fun checkPin(pin: String) = prefs.checkPin(pin)
    /** Milliseconds until another PIN can be tried (after too many wrong ones). */
    fun pinWait(): Long = prefs.pinWait()
    fun setPin(pin: String?) = prefs.setPin(pin)
    fun setBiometric(on: Boolean) = prefs.setBiometric(on)

    /**
     * When the app opens one of Android's own file pickers (backup folder, export…), leaving for it
     * must not lock. The mark is only trusted for a few seconds, so a picker that never opened
     * can't leave the lock switched off by mistake (an old cause of "it didn't lock this time").
     */
    private var pickerAt = 0L

    fun allowExternalActivity() {
        pickerAt = SystemClock.elapsedRealtime()
    }

    // ----- quick tours (one per tab): which one is showing, null = none -----
    val tourOn = MutableStateFlow<String?>(null)
    fun tourSeen(id: String) = prefs.tourSeen(id)
    fun startTour(id: String) { tourOn.value = id }
    fun finishTour() { tourOn.value?.let { prefs.setTourSeen(it) }; tourOn.value = null }

    /** True for a few seconds after the app itself opened a picker or a permission question. */
    fun expectingOwnActivity(): Boolean = pickerAt != 0L && SystemClock.elapsedRealtime() - pickerAt < 5_000

    /**
     * The app left the screen (home, another app, screen off). Lock right now, not on return:
     * the next frame drawn is then already the lock screen, so amounts never flash on return.
     */
    fun onAppStop() {
        val toOwnPicker = pickerAt != 0L && SystemClock.elapsedRealtime() - pickerAt < 5_000
        pickerAt = 0L
        stoppedAt = SystemClock.elapsedRealtime()
        if (prefs.lockEnabled.value && !toOwnPicker) locked.value = true
        // "Hide amounts on opening" means every opening, also when the app was still in memory.
        if (prefs.privacyOnStart.value && !toOwnPicker) { if (!prefs.privacy.value) hideAtOnce = true; prefs.setPrivacy(true) }
        if (prefs.onboarded.value && AutoBackup.isDue(prefs)) {
            viewModelScope.launch(Dispatchers.IO) { AutoBackup.run(app, prefs, data.value) }
        }
    }

    /** When the app last left the screen (phone's running time); 0 = not yet. */
    private var stoppedAt = 0L
    /** Amounts hidden while the app was away: on return they must be gone from the first moment, without the soft change. */
    var hideAtOnce = false
    private var lastDay = java.time.LocalDate.now()

    /** Activity came back: add recurring entries now due, and update rates if the user asked for that. */
    fun onAppStart() {
        // Away for one of its own pickers, but for longer than choosing a file takes: ask for the PIN after all.
        // (Once: this also runs when the phone is turned, and that isn't coming back.)
        val left = stoppedAt
        stoppedAt = 0L
        if (left != 0L && SystemClock.elapsedRealtime() - left > 120_000) lockNow()
        // Charts showed the current month and a new one began: show the new one.
        val today = java.time.LocalDate.now()
        if (today != lastDay) {
            chartPeriod.value.let { if (it.contains(lastDay.toEpochDay())) chartPeriod.value = it.copy(anchor = today) }
            lastDay = today
        }
        if (prefs.onboarded.value) {
            repo.refreshRecurring()
            autoUpdateRates()
            Reminders.schedule(app, prefs)
        }
        // The world's cities, for quick suggestions while typing a place (offline, loads once).
        viewModelScope.launch(Dispatchers.Default) { runCatching { Geo.loadCities(app) } }
    }

    // ----- places and trips -----
    /** The country for a new entry: the last one chosen, else the phone's own. */
    fun lastCountry(): String = prefs.lastCountry.ifBlank { java.util.Locale.getDefault().country.takeIf { it.length == 2 } ?: "" }
    fun setLastCountry(cc: String) { if (cc.length == 2) prefs.lastCountry = cc }
    suspend fun saveTrip(t: app.wallettracker.data.Trip): Long = repo.saveTrip(t)
    fun deleteTrip(id: Long) = repo.deleteTrip(id)
    fun setTrip(ids: Collection<Long>, tripId: Long?) = repo.setTrip(ids, tripId)
    fun saveCityPin(p: app.wallettracker.data.CityPin) = repo.saveCityPin(p)
    fun setStoreCity(store: String, city: String, country: String, online: Boolean) = repo.setStoreCity(store, city, country, online)

    /**
     * Someone paid back what they owed (from "Saldato"): records the money coming in on [accountId], as a
     * refund (linked to the shared purchase, if any), so the balance and the entries are right.
     */
    fun settleCredit(d: app.wallettracker.data.Debt, accountId: Long, amount: Long, date: Long) {
        val data = data.value
        val origin = d.originTxnId?.takeIf { data.txnById.containsKey(it) }
        val entry = Txn(
            kind = TxKind.INCOME, date = date, amount = amount, accountId = accountId,
            categoryId = data.categories.firstOrNull { it.key == "refunds" && !it.archived }?.id,
            note = data.personById[d.personId]?.name.orEmpty(),
            linkedTo = origin, link = if (origin != null) LinkKind.REFUND else null,
        )
        repo.settleDebt(d, entry)
    }

    // ----- reminders for recurring entries -----
    val remindersOn: StateFlow<Boolean> = prefs.remindersOn
    val reminderDaysBefore: StateFlow<Int> = prefs.reminderDaysBefore
    val reminderTime: StateFlow<Int> = prefs.reminderTime

    fun setRemindersOn(on: Boolean) { prefs.setRemindersOn(on); Reminders.schedule(app, prefs) }
    fun setReminderDaysBefore(d: Int) { prefs.setReminderDaysBefore(d); prefs.lastReminderDay = 0; Reminders.schedule(app, prefs) }
    fun setReminderTime(minutes: Int) { prefs.setReminderTime(minutes); prefs.lastReminderDay = 0; Reminders.schedule(app, prefs) }

    // ----- bank statement import -----
    /** The review of a file being imported. [table]/[columns]: kept for a table, so its columns can be changed. */
    data class ImportSession(
        val statement: Statement, val plan: ImportPlan, val lines: List<ImportLine>,
        val table: StatementTable? = null,
        val columns: ColumnMapping? = null,
        /** Opened to check the account against the statement (what's missing), not to import it all. */
        val check: Boolean = false,
    )

    /** A table whose columns the user is confirming (first time a layout is seen, or "Colonne" from the review). */
    data class ColumnsStep(val table: StatementTable, val columns: ColumnMapping)

    /** Why a bank file couldn't be opened (the last four: only PDFs). */
    enum class FileProblem { NOT_READ, LOCKED, WRONG_PASSWORD, SCAN, NO_LINES }

    val importSession = MutableStateFlow<ImportSession?>(null)
    /** The next file is opened to check the account against it (see [StatementCheck]). */
    var checkingStatement = false
    val importColumns = MutableStateFlow<ColumnsStep?>(null)

    /** The app account a file belongs to: the one chosen last time for the same file kind, else one in the file's currency. */
    private fun defaultAccount(st: Statement): Long? {
        val accs = data.value.moneyAccounts
        prefs.importAccount(st.source)?.takeIf { id -> accs.any { it.id == id } }?.let { return it }
        val cur = st.currency
        return (if (cur != null) accs.filter { it.currency == cur } else accs).let { l -> l.firstOrNull { it.type == AccountType.BANK } ?: l.firstOrNull() }?.id
            ?: accs.firstOrNull()?.id
    }

    /**
     * Reads a bank file. Standard formats go straight to the review; a table with a known layout too (its columns
     * were confirmed before); a new table first shows the columns step. [password]: for a locked PDF (used once,
     * never saved). Returns what went wrong, or null when it worked.
     */
    suspend fun loadStatement(uri: Uri, password: String = ""): FileProblem? = withContext(Dispatchers.IO) {
        try {
            val bytes = app.contentResolver.openInputStream(uri)?.use { readUpTo(it, MAX_STATEMENT) } ?: return@withContext FileProblem.NOT_READ
            data.first { it.loaded }
            when (val f = BankStatements.read(uri.lastPathSegment ?: "file", bytes, password)) {
                is StatementFile.Ready -> {
                    if (f.statement.lines.isEmpty()) return@withContext FileProblem.NOT_READ
                    importColumns.value = null
                    startReview(f.statement, null, null)
                }
                is StatementFile.Table -> {
                    val t = f.table
                    val saved = prefs.importColumns(Values.key(t.signature))
                        ?.let { ColumnMapping.fromJson(it) }?.takeIf { it.complete && it.fits(t.columns) }
                    val st = saved?.let { TableImport.apply(t, it) }
                    if (saved != null && st != null && st.lines.isNotEmpty()) startReview(st, t, saved)
                    else importColumns.value = ColumnsStep(t, t.guess)
                }
            }
            null
        } catch (e: PdfProblem) {
            when (e.reason) {
                PdfProblem.Reason.PASSWORD -> FileProblem.LOCKED
                PdfProblem.Reason.WRONG_PASSWORD -> FileProblem.WRONG_PASSWORD
                PdfProblem.Reason.NO_TEXT -> FileProblem.SCAN
                PdfProblem.Reason.NO_LINES -> FileProblem.NO_LINES
            }
        } catch (e: Exception) {
            FileProblem.NOT_READ
        } catch (e: OutOfMemoryError) { // a damaged file can ask for absurd amounts of memory: it's just not readable
            FileProblem.NOT_READ
        } catch (e: StackOverflowError) {
            FileProblem.NOT_READ
        }
    }

    /** Columns confirmed: remembered for this layout, then the review. False when no line can be read with them. */
    fun confirmColumns(m: ColumnMapping): Boolean {
        val step = importColumns.value ?: return false
        val st = TableImport.apply(step.table, m)
        if (st.lines.isEmpty()) return false
        prefs.setImportColumns(Values.key(step.table.signature), m.toJson())
        importColumns.value = null
        startReview(st, step.table, m)
        return true
    }

    /** From the review: change the columns of the table being imported. */
    fun editColumns() {
        val s = importSession.value ?: return
        val t = s.table ?: return
        importColumns.value = ColumnsStep(t, s.columns ?: t.guess)
    }

    fun cancelColumns() { importColumns.value = null }

    private fun startReview(st: Statement, table: StatementTable?, columns: ColumnMapping?) {
        val acc = defaultAccount(st) ?: return
        replan(st, acc, table, columns)
    }

    private fun replan(
        st: Statement, accountId: Long,
        table: StatementTable? = importSession.value?.table,
        columns: ColumnMapping? = importSession.value?.columns,
    ) {
        val plan = ImportPlanner.plan(st, accountId, data.value, prefs.transferRules())
        importSession.value = ImportSession(st, plan, plan.lines, table, columns, check = importSession.value?.check ?: checkingStatement)
    }

    /** The user says which account the file belongs to: remembered for next time, proposals redone. */
    fun setImportAccount(accountId: Long) {
        val s = importSession.value ?: return
        prefs.setImportAccount(s.statement.source, accountId)
        replan(s.statement, accountId)
    }

    fun updateImportLine(ref: String, change: (ImportLine) -> ImportLine) {
        val s = importSession.value ?: return
        importSession.value = s.copy(lines = s.lines.map { if (it.ref == ref) change(it) else it })
    }

    /**
     * The user decided what one line is: the same choice goes to the other lines of the same shop
     * that the user hasn't decided yet (e.g. 37 taxi rides → one decision). Returns how many were updated.
     */
    fun decideImportLine(ref: String, kind: TxKind, cat: Long?, sub: Long?, counter: Long?, note: String): Int {
        val s = importSession.value ?: return 0
        val edited = s.lines.firstOrNull { it.ref == ref } ?: return 0
        val key = ImportPlanner.ruleKey(edited.line.description)
        val d = data.value
        var others = 0
        val lines = s.lines.map { l ->
            when {
                l.ref == ref -> l.copy(kind = kind, categoryId = cat, subcategoryId = sub, counterAccountId = counter, note = note, include = true)
                key.isNotBlank() && ImportPlanner.ruleKey(l.line.description) == key && (l.line.amount < 0) == (edited.line.amount < 0) &&
                    (ImportPlanner.needsAttention(l, d) || l.suggestion == Suggestion.KEYWORD) && l.duplicateOf == null -> {
                    others++
                    l.copy(kind = kind, categoryId = cat, subcategoryId = sub, counterAccountId = counter)
                }
                else -> l
            }
        }
        importSession.value = s.copy(lines = lines)
        return others
    }

    private var importing: kotlinx.coroutines.Deferred<Repository.ImportResult?>? = null

    /**
     * Saves the reviewed lines, once: a second tap, or the page drawn again after turning the phone while it saves,
     * waits for the same import instead of starting another one.
     */
    suspend fun applyImport(): Repository.ImportResult? =
        (importing?.takeIf { it.isActive } ?: viewModelScope.async { runImport() }.also { importing = it }).await()

    private suspend fun runImport(): Repository.ImportResult? {
        val s = importSession.value ?: return null
        val r = repo.applyImport(s.plan, s.lines)
        // Transfers the user confirmed: the same shop will be proposed as a transfer to that account next time.
        prefs.addTransferRules(
            s.lines.filter { it.include && it.kind == TxKind.TRANSFER && it.counterAccountId != null }
                .associate { ImportPlanner.ruleKey(it.line.description) to it.counterAccountId!! }
        )
        importSession.value = null
        checkingStatement = false // the next file is an import again, not a check
        return r
    }

    fun clearImport() { importSession.value = null; importColumns.value = null; checkingStatement = false }

    /** From the check: the lines missing in the app go to the usual review (categories, "maybe already recorded", then import). */
    fun addMissingFromCheck(missing: List<ImportLine>) {
        val s = importSession.value ?: return
        importSession.value = s.copy(check = false, lines = missing.map { it.copy(include = true) })
    }

    /** The check for the file being looked at ([bankTyped]: the bank's balance the user typed, if the file has none). */
    fun statementCheck(bankTyped: Long? = null): StatementCheck? {
        val s = importSession.value ?: return null
        return StatementCheck.of(data.value, s.statement, s.plan, bankTyped)
    }

    // ----- "Da gestire" -----
    suspend fun resolveInboxLine(item: InboxItem, t: Txn) {
        if (t.kind == TxKind.TRANSFER && item.accountId != null) {
            val other = if (t.accountId == item.accountId) t.toAccountId else t.accountId
            other?.let { prefs.addTransferRules(mapOf(ImportPlanner.ruleKey(item.description) to it)) }
        }
        repo.resolveInboxLine(item, t)
    }
    fun dismissInbox(item: InboxItem) = repo.dismissInbox(item)
    fun alignBalance(item: InboxItem) = repo.alignBalance(item)

    // ----- automatic exchange rates -----
    val ratesAuto: StateFlow<RatesFrequency> = prefs.ratesAuto
    val lastRatesOnline: StateFlow<Long> = prefs.lastRatesOnline
    fun setRatesAuto(f: RatesFrequency) = prefs.setRatesAuto(f)

    private fun autoUpdateRates() {
        val f = prefs.ratesAuto.value
        if (f == RatesFrequency.NEVER || System.currentTimeMillis() - prefs.lastRatesOnline.value < f.millis) return
        viewModelScope.launch {
            // Wait for the data, then update every currency in use (silently: no message if offline).
            val d = data.first { it.loaded }
            updateRatesOnline((d.rates.keys + d.missingRates).toList())
            updateCryptoPrices()
        }
    }

    enum class PricesResult { UPDATED, NOTHING_TO_UPDATE, TOR_DOWN, FAILED }

    suspend fun updateCryptoPrices(): PricesResult {
        val (priced, result) = priceCoins(data.value.holdings)
        if (result == PricesResult.UPDATED) repo.updatePrices(priced)
        return result
    }

    suspend fun priceCoins(coins: List<Holding>): Pair<List<Holding>, PricesResult> = withContext(Dispatchers.IO) {
        val wanted = coins.filter { it.downloadable }.mapNotNull { h -> h.trackedId?.let { it to h.symbol } }.toMap()
        if (wanted.isEmpty()) return@withContext coins to PricesResult.NOTHING_TO_UPDATE
        val quote = try {
            CryptoPrices.quote(wanted)
        } catch (e: RatesOnline.TorUnavailable) {
            return@withContext coins to PricesResult.TOR_DOWN
        } catch (e: Exception) {
            return@withContext coins to PricesResult.FAILED
        }
        CoinList.refresh(quote.top) // the current biggest coins become the suggestions
        val priced = CryptoPrices.apply(coins, quote, System.currentTimeMillis())
        priced to if (priced == coins) PricesResult.FAILED else PricesResult.UPDATED
    }

    enum class SearchResult { FOUND, NOTHING, TOR_DOWN, FAILED }

    /** "Search online" for a coin that isn't in the list: only the typed text is sent, through Tor (Orbot). */
    suspend fun searchCoinsOnline(query: String): Pair<List<Coin>, SearchResult> = withContext(Dispatchers.IO) {
        try {
            val found = CryptoPrices.search(query)
            found to if (found.isEmpty()) SearchResult.NOTHING else SearchResult.FOUND
        } catch (e: RatesOnline.TorUnavailable) {
            emptyList<Coin>() to SearchResult.TOR_DOWN
        } catch (e: Exception) {
            emptyList<Coin>() to SearchResult.FAILED
        }
    }

    fun saveCryptoAccount(a: Account, holdings: List<Holding>) = repo.saveCryptoAccount(a, holdings)

    fun saveDownloadedPrices(accountId: Long, priced: List<Holding>) {
        repo.updatePrices(priced.map { it.copy(accountId = accountId) })
    }

    val offerCoinsFor = MutableStateFlow<Long?>(null)

    // ----- settings -----
    fun setTheme(theme: AppTheme) = prefs.setTheme(theme)
    fun setFollowPhone(on: Boolean) = prefs.setFollowPhone(on)
    fun togglePrivacy() = prefs.setPrivacy(!prefs.privacy.value)
    fun setPrivacyOnStart(on: Boolean) = prefs.setPrivacyOnStart(on)
    fun setHideInRecents(on: Boolean) = prefs.setHideInRecents(on)
    fun setHideInNotifications(on: Boolean) = prefs.setHideInNotifications(on)
    fun setBackupUri(uri: String?) {
        val old = prefs.backupUri.value
        prefs.setBackupUri(uri)
        // The app no longer needs the folder it leaves: give the permission back.
        if (old != null && old != uri) runCatching {
            app.contentResolver.releasePersistableUriPermission(Uri.parse(old), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }
    fun setBackupFrequency(f: BackupFrequency) = prefs.setBackupFrequency(f)

    suspend fun backupNow(onProgress: (Float) -> Unit = {}): Boolean =
        withContext(Dispatchers.IO) { AutoBackup.run(app, prefs, data.value, onProgress) }

    // ----- data -----
    fun saveTxn(t: Txn) = repo.saveTxn(t)
    fun saveTxnWithFee(t: Txn, feeCents: Long) = repo.saveTxnWithFee(t, feeCents)
    fun saveTxnWithLinked(t: Txn, child: Txn) = repo.saveTxnWithLinked(t, child)
    fun saveTxnWithLinked(t: Txn, children: List<Txn>) = repo.saveTxnWithLinked(t, children)
    fun abroad(accountId: Long) = prefs.abroad(accountId)
    fun setAbroad(accountId: Long, on: Boolean) = prefs.setAbroad(accountId, on)
    fun deleteTxn(id: Long) = repo.deleteTxn(id)
    fun deleteTxns(ids: Set<Long>) = repo.deleteTxns(ids)
    fun saveAccount(a: Account) = repo.saveAccount(a)
    fun saveCategory(c: Category) = repo.saveCategory(c)
    fun canDeleteAccount(id: Long) = repo.canDeleteAccount(id)
    fun canDeleteCategory(id: Long) = repo.canDeleteCategory(id)
    fun deleteAccount(id: Long) = repo.deleteAccount(id)
    fun deleteCategory(id: Long) = repo.deleteCategory(id)
    fun unarchiveAllCategories() = repo.unarchiveAllCategories()
    fun saveSubcategory(s: Subcategory) = repo.saveSubcategory(s)
    fun saveGoal(g: app.wallettracker.data.Goal) = repo.saveGoal(g)
    suspend fun addPlatform(name: String): Long = repo.addPlatform(name)
    suspend fun savePerson(p: app.wallettracker.data.Person): Long = repo.savePerson(p)
    fun deletePerson(id: Long) = repo.deletePerson(id)
    fun saveDebt(d: app.wallettracker.data.Debt) { repo.saveDebt(d); prefs.lastDebtAlertDay = 0; Reminders.schedule(app, prefs) }
    fun deleteDebt(id: Long) = repo.deleteDebt(id)
    fun splitExpense(txnId: Long, shares: Map<Long, Long>, dueDate: Long?) { repo.splitExpense(txnId, shares, dueDate); Reminders.schedule(app, prefs) }

    val homeOrder: StateFlow<List<app.wallettracker.data.HomeSection>> = prefs.homeOrder
    val homeHidden: StateFlow<Set<app.wallettracker.data.HomeSection>> = prefs.homeHidden
    fun setHomeOrder(l: List<app.wallettracker.data.HomeSection>) = prefs.setHomeOrder(l)
    fun setHomeHidden(s: Set<app.wallettracker.data.HomeSection>) = prefs.setHomeHidden(s)
    val homeSizes: StateFlow<Map<app.wallettracker.data.HomeSection, Int>> = prefs.homeSizes
    fun setHomeSize(s: app.wallettracker.data.HomeSection, size: Int) = prefs.setHomeSize(s, size)
    fun resetHome() = prefs.resetHome()
    val categorySort: StateFlow<app.wallettracker.data.CategorySort> = prefs.categorySort
    fun setCategorySort(s: app.wallettracker.data.CategorySort) = prefs.setCategorySort(s)
    val debtAlerts: StateFlow<Boolean> = prefs.debtAlerts
    fun setDebtAlerts(on: Boolean) { prefs.setDebtAlerts(on); Reminders.schedule(app, prefs) }
    fun deletePlatform(id: Long) = repo.deletePlatform(id)
    fun deleteGoal(id: Long) = repo.deleteGoal(id)
    fun addToGoal(id: Long, delta: Long) = repo.addToGoal(id, delta)

    /** New category made on the fly from the entry screen: the icon suggested from its name (or picked), next colour; editable later in Settings. */
    suspend fun quickAddCategory(name: String, kind: CategoryKind, names: Map<String, String> = emptyMap(), icon: String = "category"): Long {
        val d = data.value
        return repo.addCategory(
            Category(
                kind = kind, name = name.trim(), icon = icon, names = names,
                color = Defaults.palette[d.categories.size % Defaults.palette.size].toInt(), sort = d.categories.size,
            )
        )
    }

    suspend fun quickAddSubcategory(categoryId: Long, name: String, icon: String = "", color: Int? = null, names: Map<String, String> = emptyMap(), askPerson: Boolean = false): Long =
        repo.addSubcategory(
            Subcategory(categoryId = categoryId, name = name.trim(), sort = data.value.subsOf(categoryId).size, icon = icon, color = color, names = names, askPerson = askPerson)
        )
    fun subcategoryUses(id: Long): Int = repo.subcategoryUses(id)
    fun deleteSubcategory(id: Long, toCategoryId: Long? = null, toSubcategoryId: Long? = null) = repo.deleteSubcategory(id, toCategoryId, toSubcategoryId)
    fun setRate(currency: String, perMain: Double) = repo.setRate(currency, perMain)
    fun deleteRate(currency: String) = repo.deleteRate(currency)

    /**
     * Result of an online update: the rate day (ECB, or UN if only the UN answered), how many rates
     * were saved, currencies nobody publishes, and which ones came from the UN (with its rate day).
     */
    data class OnlineRates(val day: String, val updated: Int, val missing: List<String>, val fromUn: List<String> = emptyList(), val unDay: String? = null)

    val ratesViaTor: StateFlow<Boolean> = prefs.ratesViaTor
    fun setRatesViaTor(on: Boolean) = prefs.setRatesViaTor(on)
    /** Why the last update failed: true = Tor (Orbot) didn't answer, false = no connection. */
    var ratesTorFailed = false
        private set

    /**
     * Downloads the ECB rates (and the UN's, only if a currency the ECB lacks is needed) and saves
     * those for [currencies]. Null if nothing could be downloaded.
     */
    suspend fun updateRatesOnline(currencies: List<String>): OnlineRates? = withContext(Dispatchers.IO) {
        val tor = prefs.ratesViaTor.value
        ratesTorFailed = false
        val main = data.value.mainCurrency
        val wanted = currencies.filter { it != main }
        var torDown = false
        fun <T> attempt(block: () -> T): T? = try { block() } catch (e: RatesOnline.TorUnavailable) { torDown = true; null } catch (e: Exception) { null }
        val ecb = attempt { RatesOnline.fetchEcb(tor) }
        val needUn = ecb == null || (wanted + main).any { it !in ecb.perEur }
        val un = if (needUn && !torDown) attempt { RatesOnline.fetchUn(tor) } else null
        if (ecb == null && un == null) {
            ratesTorFailed = torDown
            return@withContext null
        }
        val table = RatesOnline.combine(ecb, un)
        // The main currency was changed while the download ran: these rates would be for the old one.
        if (data.value.mainCurrency != main) return@withContext null
        val found = wanted.mapNotNull { c -> RatesOnline.perMain(table, main, c)?.let { c to it } }.toMap()
        if (found.isNotEmpty()) repo.setRates(found)
        prefs.setLastRatesOnline(System.currentTimeMillis())
        val fromUn = found.keys.filter { ecb == null || it !in ecb.perEur || main !in ecb.perEur }
        OnlineRates(ecb?.day ?: un!!.day, found.size, wanted.filter { it !in found }, fromUn, un?.day)
    }
    fun setMainCurrency(code: String) = repo.setMainCurrency(code)
    fun setBudgets(list: List<Budget>) = repo.setBudgets(list)
    fun saveRecurring(r: Recurring) = repo.saveRecurring(r)
    fun deleteRecurring(id: Long) = repo.deleteRecurring(id)

    /** The backup as text. Waits for the data: right after Android restarted the app there would be nothing in it yet. */
    suspend fun exportBackup(): String = withContext(Dispatchers.Default) { Backup.export(data.first { it.loaded }) }

    /** Restores a backup file. Returns null on success, or why it didn't work (a text of the app). */
    suspend fun importBackup(text: String): Int? = try {
        val restored = withContext(Dispatchers.Default) { Backup.import(text) }
        repo.replaceAll(restored)
        filter.value = TxFilter()
        celebration.value = Celebration(restored = true, accounts = restored.accounts.size, entries = restored.transactions.size)
        null
    } catch (e: Backup.Problem) {
        when (e.reason) {
            Backup.Reason.NOT_OURS -> R.string.backup_err_not_ours
            Backup.Reason.NEWER -> R.string.backup_err_newer
            Backup.Reason.DAMAGED -> R.string.backup_err_damaged
        }
    } catch (e: Exception) {
        R.string.backup_err_damaged
    }

    companion object {
        /** Bigger than any statement; a video picked by mistake is not read into memory. */
        private const val MAX_STATEMENT = 40_000_000
        const val MAX_BACKUP = 60_000_000

        /** The bytes of a file, or null when it's longer than [limit]. */
        fun readUpTo(input: java.io.InputStream, limit: Int): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > limit) return null
                out.write(buffer, 0, n)
            }
        }
    }

    /** Backup restored from the first-launch setup. */
    fun markOnboarded() = prefs.setOnboarded(true)

    /** The "everything is in order" screen with the big tick (after setup or a restore); null = not showing. */
    val celebration = MutableStateFlow<Celebration?>(null)
    fun dismissCelebration() { celebration.value = null }

    private var finishing = false

    /** Saves everything chosen in the first-launch setup (once, also when the button is tapped twice). */
    fun finishSetup() {
        if (finishing) return
        finishing = true
        val s = setup
        viewModelScope.launch {
            val lang = if (app.resources.configuration.locales[0].language == "it") Translate.IT else Translate.EN
            repo.applySetup(s.toPlan().let { p ->
                p.copy(newCategories = p.newCategories.map { c -> if (c.name.isBlank()) c else c.copy(names = Translate.namesFor(c.name, lang)) })
            })
            if (s.wantLock == true && s.pin != null) {
                prefs.setPin(s.pin)
                prefs.setBiometric(s.biometric)
            }
            prefs.setPrivacyOnStart(s.startHidden)
            prefs.setPrivacy(s.startHidden)
            if (s.wantBackup == true && s.backupUri != null) {
                prefs.setBackupUri(s.backupUri)
                prefs.setBackupFrequency(s.backupFrequency)
                prefs.setLastBackup(0L)
            }
            locked.value = false
            celebration.value = Celebration(restored = false)
            prefs.setOnboarded(true)
        }
    }

}
