package app.wallettracker.domain

import app.wallettracker.data.AppData
import app.wallettracker.data.CategoryKind
import app.wallettracker.data.TxKind
import app.wallettracker.data.Txn
import app.wallettracker.data.AccountType
import app.wallettracker.data.statements.Statement
import app.wallettracker.data.statements.StatementLine
import kotlin.math.abs

/** Why the app proposes what it proposes for a line. */
enum class Suggestion { RULE, HISTORY, KEYWORD, TRANSFER, NONE }

/** For a possible duplicate: the user's answer. */
enum class Decision { UNDECIDED, IMPORT, SKIP }

/** One bank line on the review screen, with the app's proposal (all editable by the user). */
data class ImportLine(
    val ref: String,
    val line: StatementLine,
    val kind: TxKind,
    val categoryId: Long?,
    val subcategoryId: Long?,
    /** Transfers: the other account. */
    val counterAccountId: Long?,
    /** Transfers: fee paid on top by the sending account (e.g. the 0,50 € of a card top-up). */
    val fee: Long,
    val note: String,
    val suggestion: Suggestion,
    /** An entry already in the app that looks like the same movement. */
    val duplicateOf: Long?,
    val decision: Decision = Decision.UNDECIDED,
    /** Dated on/before the account's balance date: already inside today's balance. */
    val history: Boolean,
    val include: Boolean = true,
    /** The currency of the account it's imported into ("" = not known). */
    val accountCurrency: String = "",
    /** The user saw that the line is in another currency and wants it as it is. */
    val currencyOk: Boolean = false,
) {
    /** The bank wrote this line in another currency than the account's: its amount can't be taken as it is. */
    val foreign: Boolean get() = !currencyOk && accountCurrency.isNotEmpty() && line.currency.isNotEmpty() && line.currency != accountCurrency
}

/**
 * A line of the file that isn't proposed. [entry] = the app's entry it already is ([imported]: made from this very
 * line; else the same movement recorded another way), null = an earlier import put it aside ("Da gestire", or left out).
 */
class SettledLine(val line: StatementLine, val entry: Long?, val imported: Boolean, propose: () -> ImportLine) {
    /** What would be proposed for it, if that entry turned out to be another movement. */
    val proposal: ImportLine by lazy(propose)
}

data class ImportPlan(
    val source: String,
    val accountId: Long,
    val lines: List<ImportLine>,
    val alreadyImported: Int,
    /** Transfers already in the app from the other side (e.g. the bank file already showed the card top-up). */
    val alreadyRecorded: Int,
    val pendingAtBank: Int,
    val closingBalance: Long?,
    val lastDate: Long?,
    /** Entries already in the app that a line of this file matched (imported before, the other side of a transfer, typed by hand). */
    val matched: Set<Long> = emptySet(),
    /** The lines that aren't proposed, and why. */
    val settled: List<SettledLine> = emptyList(),
)

/**
 * Turns a bank statement into proposals, on the phone, using (in this order): rules learned from the
 * user's earlier imports, the user's own past entries with a similar description, a few built-in
 * keywords, and signs of transfers between the user's own accounts. Works the same for any bank.
 */
object ImportPlanner {

    /**
     * [transferRules]: what the user chose before for a shop key that was a transfer (key -> the other account).
     */
    fun plan(st: Statement, accountId: Long, data: AppData, transferRules: Map<String, Long> = emptyMap()): ImportPlan {
        val account = data.accountById[accountId]
        val pending = st.lines.count { it.pending }
        val lines = st.lines.filter { !it.pending }
        val refs = refs(st.source, lines)
        fun proposal(i: Int, kind: TxKind, counter: Long? = null, dup: Long? = null, category: Triple<Long?, Long?, Suggestion> = Triple(null, null, Suggestion.NONE)): ImportLine {
            val l = lines[i]
            val line = ImportLine(
                refs[i], l, kind, category.first, category.second, counter, 0, clean(l.description), category.third, duplicateOf = dup,
                history = account != null && l.date <= account.balanceDate, accountCurrency = account?.currency.orEmpty(),
            )
            return if (line.foreign) line.copy(note = "${line.note} (${l.currency})") else line // "Da gestire" doesn't keep the currency apart
        }

        val claimed = HashSet<Long>() // existing entries already matched to a line
        val recorded = HashMap<Int, Long>() // transfers already in the app: line -> entry
        val maybe = HashMap<Int, Long>() // possible duplicates: line -> entry

        // 1) Imported before.
        val known = known(st.source, accountId, lines, refs, data)
        known.here.values.forEach { r -> r.entry?.let { claimed += it } }
        known.perhaps.forEach { (i, id) -> if (claimed.add(id)) maybe[i] = id }

        val origins = Origins(data.transactions)
        val alike = Alike(lines)

        /** An entry a line may be (±3 days). */
        class Option(val line: Int, val entry: Txn) {
            val off = off(lines[line], entry, accountId)
            val days = lines[line].daysFrom(entry.date)
            val named = alike(line, entry)
        }
        /** Two lines that are the same in everything: which one an entry is makes no difference. */
        fun twins(a: Int, b: Int) = lines[a].date == lines[b].date && lines[a].amount == lines[b].amount && key(lines[a].description) == key(lines[b].description)
        fun options(open: List<Int>, fits: (Int, Txn) -> Boolean) = open.filter { it !in recorded && it !in maybe }
            .flatMap { i -> data.transactions.filter { it.id !in claimed && lines[i].daysFrom(it.date) <= 3 && fits(i, it) }.map { Option(i, it) } }
            .sortedWith(compareBy({ it.off }, { !it.named }, { it.days }, { it.line }))

        /** Each entry to one line: as many lines as possible, the pairs that fit best first (the amount, then the shop's name, then the day). */
        fun pair(options: List<Option>): Map<Int, Option> {
            val of = HashMap<Int, Option>()
            val lineOf = HashMap<Long, Int>()
            fun put(o: Option) { of[o.line] = o; lineOf[o.entry.id] = o.line }
            options.forEach { o -> if (o.line !in of && o.entry.id !in lineOf) put(o) }
            val byLine = options.groupBy { it.line }
            // No entry left for a line: another line may have one to spare.
            fun place(i: Int, tried: HashSet<Long>, depth: Int): Boolean = depth < 40 && byLine[i].orEmpty().any { o ->
                tried.add(o.entry.id) && (lineOf[o.entry.id].let { holder -> holder == null || place(holder, tried, depth + 1) }).also { if (it) put(o) }
            }
            byLine.keys.forEach { i -> if (i !in of) place(i, HashSet(), 0) }
            return of
        }

        /** Possible duplicates among [open]. A line left without an entry, whose entry went to a line that may be the wrong one, is asked about too. */
        fun ask(open: List<Int>, fits: (Int, Txn) -> Boolean) {
            val options = options(open, fits)
            val of = pair(options)
            val lineOf = of.values.associate { it.entry.id to it.line }
            of.forEach { (i, o) -> maybe[i] = o.entry.id }
            options.groupBy { it.line }.forEach { (i, all) ->
                if (i !in of) all.firstOrNull { o -> lineOf[o.entry.id].let { h -> h != null && !twins(h, i) && (o.named || !alike(h, o.entry)) } }?.let { maybe[i] = it.entry.id }
            }
            claimed += lineOf.keys
        }

        // 2) Transfers between the user's own accounts, already saved from the other account's file (or by hand): same money, ±3 days.
        val open = lines.indices.filter { it !in known.here && it !in maybe }
        val counters = lines.indices.mapNotNull { i -> transferCounterpart(lines[i], accountId, data, transferRules)?.let { i to it } }.toMap()
        val home = open.filter { i -> lines[i].currency.let { it.isEmpty() || account == null || it == account.currency } }
        fun other(i: Int) = counters[i]?.takeIf { it > 0 && it != accountId } // -1 = a transfer, but the other account is unknown
        fun sameFile(t: Txn) = t.importRef != null && t.importRef.startsWith(st.source + "|")
        /** Was the transfer imported from a file of this very account (true), of the other one (false)? null = can't tell. */
        fun own(i: Int, t: Txn): Boolean? = origins.fromSender(t, st.source, accountId)?.let { it == lines[i].amount < 0 }
        fun transfer(i: Int, t: Txn) = t.kind == TxKind.TRANSFER && moves(t, accountId, lines[i], other(i))
        // Typed by hand or from the other account's file, it's this line. From this account's own files it's another line, that
        // isn't in this one: the bank may have changed its day, or it's a second withdrawal. Only the user knows.
        fun certain(i: Int, t: Txn) = t.importRef == null || own(i, t) == false || own(i, t) == true && !sameFile(t) && t.date == lines[i].date && off(lines[i], t, accountId) == 0L
        // On a line that doesn't say it's a transfer, only the same money to the cent, and only when the file has all the days
        // around it: then it's the only line that can be it.
        val from = lines.minOfOrNull { it.date } ?: 0L
        val to = lines.maxOfOrNull { it.date } ?: 0L
        fun covered(i: Int, t: Txn) = own(i, t) == false && (t.date == lines[i].date || from <= t.date - 3 && to >= t.date + 3)
        fun rival(i: Int, t: Txn) = transfer(i, t) && (i in counters || off(lines[i], t, accountId) == 0L && !(sameFile(t) && own(i, t) == true))
        // First the ones of the same day, when there's one entry for the line and no other line of that day (of those days, if
        // the text doesn't say which account the money went to) can be it.
        options(home) { i, t -> i in counters && transfer(i, t) && certain(i, t) }.filter { it.off == 0L && it.entry.date == lines[it.line].date }.groupBy { it.line }.forEach { (i, of) ->
            val e = of.singleOrNull()?.entry ?: return@forEach
            if (e.id !in claimed && home.none { j -> j != i && j !in recorded && lines[j].daysFrom(e.date) <= (if (other(i) != null) 0 else 3) && rival(j, e) && !twins(j, i) }) { recorded[i] = e.id; claimed += e.id }
        }
        // Then the others, in groups of lines and entries that could be each other: if every line has its entry, that's it;
        // if a line is left without, which one it is only the user knows.
        val options = options(home, ::rival)
        val pairs = pair(options)
        groups(options.map { it.line to it.entry.id }).forEach { group ->
            val whole = group.all { it in pairs } || group.all { twins(it, group[0]) }
            group.forEach { i ->
                val o = pairs[i] ?: (if (whole) null else options.first { it.line == i }) ?: return@forEach
                when {
                    whole && (if (i in counters) certain(i, o.entry) else covered(i, o.entry)) -> recorded[i] = o.entry.id

                    else -> maybe[i] = o.entry.id
                }
                claimed += o.entry.id
            }
        }
        // 3) An entry typed by hand, or imported from another kind of file, that looks like the same movement: same account and kind, same amount, ±3 days.
        val ordinary = home.filter { it !in counters }
        ask(open.filter { it !in counters }) { i, t ->
            t.kind == kindOf(lines[i]) && !sameFile(t) && lines[i].amount.let { a -> a != 0L && holds(t, accountId, abs(a)) }
        }
        // The other side of a transfer with a small difference (a fee), which may as well be a payment like any other.
        ask(ordinary) { i, t -> t.importRef != null && transfer(i, t) && !(sameFile(t) && own(i, t) == true) }
        val out = ArrayList<ImportLine>()
        val settled = ArrayList<SettledLine>()
        lines.indices.forEach { i ->
            val l = lines[i]
            val here = known.here[i]
            val counter = counters[i]
            // Expense or income, with a category suggestion; or a transfer.
            val propose = {
                if (counter == null) proposal(i, kindOf(l), dup = maybe[i], category = suggest(data, kindOf(l), l.description, clean(l.description)))
                else proposal(i, TxKind.TRANSFER, counter.takeIf { it > 0 && it != accountId }, dup = maybe[i], category = Triple(null, null, Suggestion.TRANSFER))
            }
            when {
                here != null -> settled += SettledLine(l, here.entry, true, propose)
                i in recorded -> settled += SettledLine(l, recorded[i], false, propose)
                else -> out += propose()
            }
        }
        return ImportPlan(
            st.source, accountId, out.sortedByDescending { it.line.date }, known.here.size, recorded.size, pending,
            st.closingBalance, lines.maxOfOrNull { it.date }, claimed.toSet(), settled,
        )
    }

    private fun kindOf(l: StatementLine) = if (l.amount < 0) TxKind.EXPENSE else TxKind.INCOME

    /** The lines that share an entry, directly or through others. */
    private fun groups(links: List<Pair<Int, Long>>): List<List<Int>> {
        val parent = HashMap<Int, Int>()
        fun root(i: Int): Int { var r = i; while (parent.getValue(r) != r) r = parent.getValue(r); var x = i; while (x != r) { val next = parent.getValue(x); parent[x] = r; x = next }; return r }
        val byEntry = HashMap<Long, Int>()
        links.forEach { (i, e) -> parent.putIfAbsent(i, i); val first = byEntry.putIfAbsent(e, i); if (first != null) parent[root(i)] = root(first) }
        return parent.keys.sorted().groupBy { root(it) }.values.toList()
    }

    /** The entry takes [amount] from (or gives it to) the account: all of it, or its share when it's split. */
    private fun holds(t: Txn, accountId: Long, amount: Long) =
        t.accountId == accountId && t.amount == amount || t.splits.any { it.accountId == accountId && it.amount == amount }

    /** How far the entry's money on this account is from the line's, in cents. */
    private fun off(l: StatementLine, t: Txn, accountId: Long): Long =
        if (t.kind != TxKind.TRANSFER) 0L else abs((if (t.toAccountId == accountId && l.amount > 0) t.received else t.amount) - abs(l.amount))

    /** The transfer [t] moved about this money out of / into the account ([other]: the account on the other side, null = any). */
    private fun moves(t: Txn, accountId: Long, l: StatementLine, other: Long?): Boolean =
        if (l.amount < 0) t.accountId == accountId && (other == null || t.toAccountId == other) && close(t.amount, abs(l.amount))
        else t.toAccountId == accountId && (other == null || t.accountId == other) && close(t.received, abs(l.amount))

    // ---------------------------------------------------------------- lines imported before

    /**
     * Stable id per bank line, so the same line is never imported twice (also across overlapping files): the bank's own
     * id when there is one, else day, amount and shop. The same id again in one file gets a number ("…|2").
     */
    private fun refs(source: String, lines: List<StatementLine>): List<String> {
        val seen = HashMap<String, Int>()
        val taken = HashSet<String>()
        return lines.map { l ->
            val base = base(source, l)
            var ref: String
            do {
                val n = seen.merge(base, 1, Int::plus)!!
                ref = if (l.ref != null && n == 1) base else "$base|$n"
            } while (!taken.add(ref))
            ref
        }
    }

    private fun base(source: String, l: StatementLine) = l.ref?.let { "$source|$it" } ?: "$source|${l.date}|${l.amount}|${key(l.description)}"

    /** A bank line an earlier import saved ([entry]) or put aside (null). [here]: on the account being imported into. */
    private class Stored(val ref: String, val entry: Long?, val here: Boolean, val date: Long, val amounts: List<Long>, val text: String)

    /** [here]: line -> what was stored of it; [perhaps]: line -> an entry that may be it (on another account, or changed by the user since). */
    private class Known(val here: Map<Int, Stored>, val perhaps: Map<Int, Long>)

    private val counted = Regex("\\|\\d+$")

    /**
     * Already imported: the same id, or the same line (date, amount, shop, n) imported into this account from a file
     * read differently before (older app versions named the file kind differently).
     * A bank's own id isn't always unique (a word like "DEBIT", a number that starts again in every statement): it
     * counts only for the same day and amount, each stored line once. Two accounts of one bank can have the same line
     * too (a monthly fee): on another account it's only a possible duplicate, and the user is asked.
     */
    private fun known(source: String, accountId: Long, lines: List<StatementLine>, refs: List<String>, data: AppData): Known {
        val stored = ArrayList<Stored>()
        data.transactions.forEach { t -> if (t.importRef != null) stored += Stored(t.importRef, t.id, t.involves(accountId), t.date, listOf(t.amount, t.received), key(t.note)) }
        // A line put aside and handled later is stored twice: once is enough.
        val asEntries = stored.groupingBy { Triple(it.ref, it.date, it.amounts[0]) }.eachCount().toMutableMap()
        data.inbox.forEach { i ->
            if (i.importRef == null) return@forEach
            val k = Triple(i.importRef, i.date, abs(i.amount))
            val n = asEntries[k] ?: 0
            if (n > 0) asEntries[k] = n - 1
            else stored += Stored(i.importRef, null, i.accountId == null || i.accountId == accountId, i.date, listOf(abs(i.amount)), key(i.description))
        }
        val byRef = stored.groupBy { it.ref }
        val byTail = stored.filter { it.here }.groupBy { it.ref.substringAfter('|') }
        val byBase = stored.groupBy { it.ref.replace(counted, "") }
        val byBaseTail = stored.filter { it.here }.groupBy { it.ref.substringAfter('|').replace(counted, "") }

        val here = HashMap<Int, Stored>()
        val perhaps = HashMap<Int, Long>()
        val used = HashSet<Stored>()
        lines.forEachIndexed { i, l ->
            if (l.ref != null) return@forEachIndexed
            val same = byRef[refs[i]].orEmpty()
            val found = same.firstOrNull { it.here && it.entry != null } ?: same.firstOrNull { it.here } ?: byTail[refs[i].substringAfter('|')].orEmpty().let { s -> s.firstOrNull { it.entry != null } ?: s.firstOrNull() }
            if (found != null) { here[i] = found; used += found }
            else {
                // The same purchase from before its fee was on the statement, or the same line on another account.
                val beforeFee = if (l.fee == 0L) null else refs[i].substringAfterLast('|').let { n -> byRef["$source|${l.date}|${l.amount + l.fee}|${key(l.description)}|$n"] }?.firstOrNull { it.here && it.entry != null }
                // The same line read the other way round by an older version (money in instead of out), and put right by the user.
                val otherWay = byRef["$source|${l.date}|${-l.amount}|${key(l.description)}|${refs[i].substringAfterLast('|')}"].orEmpty().firstOrNull { it.here && it.entry != null }
                (beforeFee ?: same.firstOrNull { it.entry != null } ?: otherWay)?.let { perhaps[i] = it.entry!! }
            }
        }
        val banks = lines.indices.filter { lines[it].ref != null }
        fun candidates(i: Int) = lines[i].ref!!.let { r -> (byRef["$source|$r"].orEmpty() + byBase["$source|$r"].orEmpty() + byTail[r].orEmpty() + byBaseTail[r].orEmpty()).distinct() }
        fun pass(fits: (StatementLine, Stored) -> Boolean) = banks.forEach { i ->
            if (i !in here) candidates(i).filter { it.here && it !in used && fits(lines[i], it) }.let { c -> c.firstOrNull { it.entry != null } ?: c.firstOrNull() }?.let { here[i] = it; used += it }
        }
        fun exact(l: StatementLine, s: Stored) = s.date == l.date && abs(l.amount) in s.amounts
        pass { l, s -> exact(l, s) && s.text == key(l.description) }
        pass(::exact)
        val count = banks.groupingBy { lines[it].ref }.eachCount()
        fun once(l: StatementLine) = count[l.ref] == 1
        pass { l, s -> s.date == l.date && once(l) } // its amount was changed, in the app or by the bank
        pass { l, s -> s.entry == null && once(l) && abs(l.amount) in s.amounts && l.daysFrom(s.date) <= 8 } // still waiting, and the bank moved its day
        // The same id on another day: the user changed the entry since, or the bank uses the number again (some start from 1
        // in every statement: when nothing of the file is where it was stored, that's it). Else only the user knows.
        val rest = banks.filter { it !in here }
        fun left(i: Int) = candidates(i).filter { it.entry != null && it !in used && it.here }
        fun far(i: Int) = once(lines[i]) && left(i).let { c -> c.isNotEmpty() && c.none { abs(lines[i].amount) in it.amounts || lines[i].daysFrom(it.date) <= 21 } }
        val startsAgain = banks.none { it in here } && rest.count(::far) >= 3
        // An id that comes back in the file: an entry of these days whose line isn't found was changed, and may be this one.
        val days = (lines.minOfOrNull { it.date } ?: 0L) - 3..(lines.maxOfOrNull { it.date } ?: 0L) + 3
        rest.forEach { i ->
            val l = lines[i]
            val same = if (startsAgain && far(i)) null else left(i).filter { once(l) || l.daysFrom(it.date) <= (if (abs(l.amount) in it.amounts) 8 else if (it.date in days) 21 else 0) }.minByOrNull { l.daysFrom(it.date) }
            (same ?: candidates(i).firstOrNull { it.entry != null && it !in used && !it.here && abs(l.amount) in it.amounts && it.date == l.date })?.let { perhaps[i] = it.entry!!; used += it }
        }
        return Known(here, perhaps)
    }

    /** Which account's file an imported transfer came from. */
    private class Origins(transactions: List<Txn>) {
        /** The accounts of the ordinary entries made from each kind of file. */
        private val accounts: Map<String, Set<Long>> by lazy {
            HashMap<String, HashSet<Long>>().apply {
                transactions.forEach { t -> if (t.importRef != null && t.kind != TxKind.TRANSFER && t.accountId != null) getOrPut(t.importRef.substringBefore('|')) { HashSet() } += t.accountId }
            }
        }

        /**
         * The account the money left (true) or the one it reached (false); null = can't tell. [source]: the file being
         * imported now, and [account] the one it's of.
         */
        fun fromSender(t: Txn, source: String?, account: Long?): Boolean? {
            val p = t.importRef?.split('|') ?: return null
            // An id made of day, amount, shop and number: the sign of the amount tells.
            if (p.size == 5 && p[1].toLongOrNull() != null) p[2].toLongOrNull()?.let { return it < 0 }
            // The bank's own id. The kinds of file with the account in their name are of one account only; a table's layout
            // can be the same for two accounts of a bank, so of this very layout nothing is known.
            if (p[0] == source) return if (account == null || source.startsWith("tab:") || source.startsWith("qif:")) null else t.accountId == account
            val on = accounts[p[0]] ?: return null
            return (t.accountId in on).takeIf { it != (t.toAccountId in on) }
        }
    }

    /** Does the bank's text name something of the entry (its shop, its description)? */
    private class Alike(private val lines: List<StatementLine>) {
        private val ofLine = HashMap<Int, Set<String>>()
        private val ofEntry = HashMap<Long, Set<String>>()
        operator fun invoke(line: Int, t: Txn): Boolean {
            val entry = ofEntry.getOrPut(t.id) { StatementMatch.words(t) }
            return entry.isNotEmpty() && ofLine.getOrPut(line) { StatementMatch.words(lines[line].description) }.let { b -> entry.any { it in b } }
        }
    }

    /** True when the line can't be saved yet: the user must decide something (else it goes to "Da gestire"). */
    fun needsAttention(l: ImportLine, data: AppData): Boolean = when {
        l.duplicateOf != null && l.decision == Decision.UNDECIDED -> true
        l.foreign -> true
        // To an account in another currency: the app's rate says how much arrives there; without a rate it can't be saved.
        l.kind == TxKind.TRANSFER -> l.counterAccountId == null || l.accountCurrency.isNotEmpty() &&
            data.accountById[l.counterAccountId]?.let { data.fx.convertOrNull(abs(l.line.amount), l.accountCurrency, it.currency) == null } == true
        l.categoryId == null -> true
        else -> data.subsOf(l.categoryId).let { subs -> subs.isNotEmpty() && subs.none { it.id == l.subcategoryId } }
    }

    /**
     * Safety net: the same internal transfer (same accounts, same money, ±3 days) is already saved, by hand or from the
     * other account's file. Two lines of one account's files are two transfers, however alike: neither the ones just saved
     * (no id yet) nor those imported from this side count. [used]: entries that already are another line of the file; the
     * one found is added. [account]: the account whose file the line is from.
     */
    fun sameTransferExists(existing: List<Txn>, t: Txn, used: MutableSet<Long> = HashSet(), account: Long? = null): Boolean {
        if (t.kind != TxKind.TRANSFER) return false
        val origins = Origins(existing)
        val source = t.importRef?.substringBefore('|')
        val sender = if (account != null) t.accountId == account else origins.fromSender(t, null, null)
        val same = existing.filter { e ->
            e.id != 0L && e.id !in used && e.kind == TxKind.TRANSFER && e.accountId == t.accountId && e.toAccountId == t.toAccountId &&
                abs(e.date - t.date) <= 3 && close(e.amount, t.amount) && (e.importRef == null || sender != null && origins.fromSender(e, source, account) == !sender)
        }.minWithOrNull(compareBy({ abs(it.amount - t.amount) }, { abs(it.date - t.date) })) ?: return false
        used += same.id
        return true
    }

    /**
     * Builds the entry to save for a line imported into [accountId]. [data]: for a transfer to or from an account in
     * another currency, whose amount on the other side is worked out with the app's rate.
     */
    fun toTxn(l: ImportLine, accountId: Long, shops: List<String> = emptyList(), data: AppData? = null): Txn {
        val amount = abs(l.line.amount)
        return when (l.kind) {
            TxKind.TRANSFER -> {
                val out = l.line.amount < 0
                val there = data?.let { d ->
                    val mine = d.accountById[accountId]?.currency
                    val other = d.accountById[l.counterAccountId]?.currency
                    if (mine == null || other == null || mine == other) null else d.fx.convertOrNull(amount, mine, other)
                }
                Txn(
                    kind = TxKind.TRANSFER, date = l.line.date, amount = if (out || there == null) amount else there,
                    accountId = if (out) accountId else l.counterAccountId, toAccountId = if (out) l.counterAccountId else accountId,
                    amountIn = if (there == null) null else if (out) there else amount,
                    fee = l.fee, note = l.note, importRef = l.ref,
                )
            }
            else -> Txn(
                kind = l.kind, date = l.line.date, amount = amount, categoryId = l.categoryId, subcategoryId = l.subcategoryId,
                accountId = accountId, note = l.note, importRef = l.ref,
            ).let { t ->
                // An online shop used before, named in the bank's description ("IFOOD *…"): bought online there.
                shopIn(l.line.description, shops)?.let { t.copy(online = true, shop = it) } ?: t
            }
        }
    }

    /** An online shop the user has used, named in the bank's description ("IFOOD *PIZZERIA" -> iFood). */
    fun shopIn(description: String, shops: List<String>): String? {
        val d = description.lowercase().replace(Regex("[^a-z0-9]+"), " ")
        return shops.firstOrNull { s ->
            val n = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
            n.length >= 3 && Regex("\\b${Regex.escape(n)}\\b").containsMatchIn(d)
        }
    }

    // ---------------------------------------------------------------- transfers

    /** Words that name a kind of account, not a particular one (they appear in ordinary bank texts). */
    private val genericAccountWords = setOf(
        "conto", "carta", "contanti", "banca", "bancario", "corrente", "prepagata", "credito", "debito", "risparmi", "portafoglio",
        "account", "card", "cash", "bank", "credit", "debit", "savings", "checking", "current", "wallet", "prepaid",
        "conta", "cartao", "dinheiro", "poupanca", "cuenta", "tarjeta", "efectivo", "compte", "carte", "especes", "konto", "karte", "bargeld",
        "main", "principale", "personal", "personale", "the", "mio", "mia", "my",
    )

    /** Cash withdrawals, in several languages. */
    private val withdrawal = Regex("\\b(prelievo|prelievi|cash withdrawal|withdrawal|saque|retiro|retrait|abhebung|geldopname)\\b")
    /** The machine or its card circuit: a withdrawal too, unless the text speaks of a payment ("PAGAMENTO BANCOMAT") or of ATM, Milan's public transport. */
    private val cashMachine = Regex("\\b(bancomat|atm|geldautomat)\\b")
    private val payment = Regex("\\b(pagamento|pagam|pag|pos|acquisto|acquisti|spesa|payment|purchase|paid|compra|pagto|paiement|achat|kartenzahlung|metro|atm (milano|s\\.?p\\.?a))\\b")
    /** Money moved between own accounts / card top-ups, in several languages. */
    private val ownTransfer = Regex("\\b(ricarica|ric\\.? ?prep|giroconto|giro conto|trasferimento tra conti|top ?up|topped up|money added|recarga|rechargement|aufladung|umbuchung|overboeking eigen)\\b")
    /** A phone's credit, not a card's. */
    private val phoneCredit = Regex("\\b(ricarica|recarga|top ?up|rechargement|aufladung)\\b.*\\b(telefon\\p{L}*|cellular\\p{L}*|celular\\p{L}*|movil|handy)\\b")
    private val cardCredit = Regex("\\b(carta|carte|card|cartao|tarjeta|prepagata|prepaid|conto|conta|cuenta|account|wallet|bank\\p{L}*|app)\\b")
    private val cashWords = Regex("\\b(cash|contant[ei]|sportello|dinheiro|efectivo|especes|bargeld)\\b")

    /**
     * Is this line money moving between the user's own accounts? Returns the other account, -1 when it looks
     * like a transfer but the other account isn't known yet, or null when it's not a transfer. In this order:
     * what the user chose before for this shop; another account of the user named in the text; words for cash
     * withdrawals (the cash account, if there's exactly one) and for top-ups / own transfers.
     */
    private fun transferCounterpart(l: StatementLine, accountId: Long, data: AppData, rules: Map<String, Long>): Long? {
        learned(l.description) { rules[it] }?.takeIf { id -> id != accountId && data.moneyAccounts.any { it.id == id } }?.let { return it }
        val d = " " + app.wallettracker.data.statements.TableImport.text(l.description + " " + l.bankType.replace('_', ' ')).lowercase() + " "
        // Another of the user's accounts named in the text: every word of its name, and at least one distinctive word
        // ("Viaggi", "1234"), so plain names like "Carta" or "Conto" never match ordinary card payments.
        data.moneyAccounts.filter { it.id != accountId }.firstOrNull { a ->
            val words = a.name.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }
            val distinctive = words.filter { it !in genericAccountWords }
            distinctive.isNotEmpty() && distinctive.sumOf { it.length } >= 4 &&
                words.all { w -> Regex("(^|[^\\p{L}\\p{N}])${Regex.escape(w)}([^\\p{L}\\p{N}]|$)").containsMatchIn(d) }
        }?.let { return it.id }
        if (l.amount < 0 && (withdrawal.containsMatchIn(d) || cashMachine.containsMatchIn(d) && (!payment.containsMatchIn(d) || cashWords.containsMatchIn(d)))) {
            return data.moneyAccounts.filter { it.type == AccountType.CASH && it.id != accountId }.singleOrNull()?.id ?: -1
        }
        if (ownTransfer.containsMatchIn(d) && (!phoneCredit.containsMatchIn(d) || cardCredit.containsMatchIn(d))) return -1
        return null
    }

    /** Equal, or within a small fee (some services keep a little of each top-up). */
    private fun close(a: Long, b: Long) = abs(a - b) <= maxOf(100L, maxOf(a, b) * 3 / 100)

    // ---------------------------------------------------------------- categories

    private fun suggest(data: AppData, kind: TxKind, raw: String, note: String): Triple<Long?, Long?, Suggestion> {
        val catKind = if (kind == TxKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
        fun valid(cat: Long?) = cat != null && data.categoryById[cat]?.let { it.kind == catKind && !it.archived } == true
        fun validSub(cat: Long?, sub: Long?) = sub?.takeIf { s -> data.subcategoryById[s]?.categoryId == cat }

        // a) What the user chose last time for this shop.
        learned(raw) { k -> data.importRules.firstOrNull { it.key == k && it.kind == kind && valid(it.categoryId) } }?.let {
            return Triple(it.categoryId, validSub(it.categoryId, it.subcategoryId), Suggestion.RULE)
        }
        // b) The user's own entries with a similar description.
        Suggest.forNote(data, kind, note, 1).firstOrNull()?.takeIf { it.score >= 3.0 && valid(it.categoryId) }?.let {
            return Triple(it.categoryId, validSub(it.categoryId, it.subcategoryId), Suggestion.HISTORY)
        }
        // c) Built-in keywords.
        val d = " " + raw.uppercase().replace(Regex("[^A-Z0-9À-Ù ]"), " ") + " "
        keywords.firstOrNull { (words, _, _) -> words.any { it in d } }?.let { (_, catKey, subName) ->
            val cat = data.categories.firstOrNull { it.key == catKey && it.kind == catKind && !it.archived } ?: return@let
            val sub = subName?.let { n -> data.subcategories.firstOrNull { it.categoryId == cat.id && it.name.equals(n, true) } }
            return Triple(cat.id, sub?.id, Suggestion.KEYWORD)
        }
        return Triple(null, null, Suggestion.NONE)
    }

    /** words (with spaces around to match whole words) → category key, sub-category name. */
    private val keywords: List<Triple<List<String>, String, String?>> = listOf(
        Triple(listOf(" UBER "), "transport", "Uber"),
        Triple(listOf(" TRENITALIA ", " ITALO ", " TRENORD ", " TRENO "), "transport", "Treno"),
        Triple(listOf(" METRO ", " ATAC ", " BUS ", " SUBWAY "), "transport", "Bus / Metro"),
        Triple(listOf(" CARBURANT", " ENI ", " Q8 ", " ESSO ", " TAMOIL ", " SHELL ", " IP STATION "), "transport", "Carburante"),
        Triple(listOf(" PARCHEGG", " PARKING ", " EASYPARK "), "transport", "Parcheggio"),
        Triple(listOf(" AUTOSTRAD", " TELEPASS "), "transport", "Pedaggi"),
        Triple(listOf(" TAXI ", " DIDI "), "transport", null),
        Triple(listOf(" ILIAD ", " VODAFONE ", " WINDTRE ", " FASTWEB ", " TIM "), "bills", "Internet"),
        Triple(listOf(" ENEL ", " HERA ", " EDISON "), "bills", "Luce"),
        Triple(listOf(" NETFLIX ", " DISNEY ", " PRIME VIDEO ", " HBO ", " YOUTUBE PREMIUM "), "subscriptions", "Streaming"),
        Triple(listOf(" SPOTIFY ", " DEEZER ", " TIDAL ", " APPLE MUSIC "), "subscriptions", "Musica"),
        Triple(listOf(" OPENAI ", " CHATGPT ", " ANTHROPIC ", " ADOBE ", " MICROSOFT ", " GOOGLE STORAGE ", " ICLOUD "), "subscriptions", "App e software"),
        Triple(listOf(" BURGER", " MCDONALD", " KFC "), "food", "Fast Food"),
        Triple(listOf(" DELIVEROO ", " GLOVO ", " JUST EAT ", " IFOOD ", " UBER EATS ", " DOORDASH "), "food", "Delivery"),
        Triple(listOf(" RISTORANTE", " RESTAURA", " PIZZERIA", " TRATTORIA", " OSTERIA", " BISTRO"), "food", "Ristorante"),
        Triple(listOf(" BAR ", " CAFFE", " CAFE ", " STARBUCKS "), "food", "Bar"),
        Triple(listOf(" FARMACIA", " PHARMA", " DROGARIA "), "health", "Farmacia"),
        Triple(listOf(" HOTEL ", " BOOKING ", " AIRBNB ", " HOSTEL "), "travel", "Alloggio"),
        Triple(listOf(" RYANAIR ", " EASYJET ", " LATAM ", " AZUL ", " ITA AIRWAYS ", " AIRLINES "), "travel", "Voli"),
        Triple(listOf(" ESSELUNGA ", " CONAD ", " COOP ", " LIDL ", " CARREFOUR ", " EUROSPIN ", " ALDI ", " SUPERMERC"), "groceries", null),
        Triple(listOf(" CINEMA "), "leisure", "Cinema"),
        Triple(listOf(" CLUB "), "leisure", "Club / Eventi"),
        Triple(listOf(" PALESTRA ", " FITNESS ", " GYM "), "sport", "Palestra"),
    )

    // ---------------------------------------------------------------- text

    /** Shop key for learned rules: letters only, no numbers or references ("PAYPAL *UBER BR 123" → "PAYPAL UBER BR"). */
    fun key(desc: String): String = words(desc).take(5).joinToString(" ")

    private fun words(desc: String): List<String> = clean(desc).uppercase().replace(Regex("[^A-ZÀ-Ù ]"), " ").split(' ').filter { it.length > 1 }

    /** Words banks put in front of every card payment. */
    private val cardWords = setOf(
        "PAGAMENTO", "PAGAM", "PAG", "EFFETTUATO", "EFFETTUATA", "CON", "CARTA", "CARTE", "PRESSO", "OPERAZIONE", "TRANSAZIONE", "ACQUISTO", "POS", "DI", "DEL", "DA", "IN", "IL", "SU",
        "DEBITO", "CREDITO", "BANCOMAT", "PAGOBANCOMAT", "CONTACTLESS", "VISA", "MASTERCARD", "MAESTRO", "NUM", "DATA", "ORE", "EUR", "EURO",
        "PAYMENT", "PURCHASE", "CARD", "DEBIT", "CREDIT", "WITH", "BY", "AT", "TO", "ON", "THE", "COMPRA", "COM", "CARTAO", "NO", "NA", "TARJETA", "PAGO", "PAIEMENT", "PAR", "KARTENZAHLUNG",
    )

    /**
     * The key a choice is remembered under: [key], unless its five words are the bank's usual opening and the shop comes
     * after them ("PAGAMENTO EFFETTUATO CON CARTA PRESSO …"): then the words that follow. "" = nothing to remember it by.
     */
    fun ruleKey(desc: String): String = words(desc).let { w ->
        if (w.size > 5 && w.take(5).all { it in cardWords }) w.filter { it !in cardWords }.take(5).joinToString(" ") else w.take(5).joinToString(" ")
    }

    /** What was learned for a line's shop; nothing for a text without words, which any other line could have. */
    private fun <T> learned(desc: String, find: (String) -> T?): T? = ruleKey(desc).takeIf { it.isNotBlank() }?.let(find)

    /** A readable description: bank references, masked card numbers and boilerplate removed. */
    fun clean(desc: String): String {
        var s = desc.replace(Regex("\\s+"), " ").trim()
        // Italian bank transfers ("Disposizione bonifico a favore di …"): keep who/what, drop the reference tail.
        Regex("^DISPOSIZIONE BONIFICO (?:ISTANTANEO )?a favore di (.+?) EUR\\s+[\\d.,]+\\s*(.*?)(?:Comm\\. di maggiorazione|Num\\. Bonifico|$)", RegexOption.IGNORE_CASE)
            .find(s)?.let { m -> s = "Bonifico a ${m.groupValues[1].trim()}" + m.groupValues[2].trim().let { if (it.isNotBlank()) " – $it" else "" } }
        Regex("^BONIFICO (?:ISTANTANEO |ESTERI )?o/c:\\s*(.+?)\\s+(?:ABI-CAB|BIC|a favore)", RegexOption.IGNORE_CASE)
            .find(s)?.let { m -> s = "Bonifico da ${m.groupValues[1].trim()}" }
        listOf("Operazione carta", "Num. Bon", "-RIF.", "Comm. di maggiorazione", " CC:", "Spese:").forEach { marker ->
            val i = s.indexOf(marker, ignoreCase = true)
            if (i > 0) s = s.substring(0, i)
        }
        s = s.replace(Regex("\\d{4,}\\*{2,}\\d{3,4}"), "").replace(Regex("\\*{2,}\\d{3,4}"), "") // masked card numbers
        s = s.replace(Regex("\\s+P\\d{6,}"), "") // long membership / reference numbers
        return s.replace(Regex("\\s+"), " ").trim().trimEnd('-', '–', ' ').ifBlank { desc.trim() }
    }
}
