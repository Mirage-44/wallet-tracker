package app.wallettracker.domain

import app.wallettracker.data.AppData
import app.wallettracker.data.TxKind
import app.wallettracker.data.Txn
import app.wallettracker.data.statements.Statement
import app.wallettracker.data.statements.StatementLine
import java.util.IdentityHashMap
import kotlin.math.abs

/**
 * "Does the app match the bank?" for one account and one statement (the user's request, 5 Dec 2026): the
 * app never checks balances by itself, but when a statement is opened it says what doesn't match, and where every
 * cent of the difference comes from. The parts always add up to [difference]:
 *
 * - [missing]: bank lines with no entry in the app (forgotten expenses, income…), ready to be added;
 * - [waiting]: bank lines an earlier import put aside ("Da gestire", or left out by the user);
 * - [different]: the same movement with another amount in the app;
 * - [onlyInApp] and [recent]: entries no bank line matches (typed twice, on the wrong account…), and among them the
 *   last days' ones, which may simply not have reached the bank yet;
 * - [likely]: the bank's balance already includes an amount its list of lines doesn't show yet, and it's almost the
 *   amount of one of the last days' entries: probably that one, charged a little more or less;
 * - [rest]: an amount no line explains (counted by the bank but not listed, or already there when the account started);
 * - [unread]: the file's own lines don't add up to its balances (a line of a PDF that couldn't be read).
 */
data class StatementCheck(
    val accountId: Long,
    val from: Long,
    /** The day compared: the statement's own date, else its last line's. */
    val to: Long,
    /** Lines compared: those since the account exists in the app. */
    val lines: Int,
    val missing: List<ImportLine>,
    val waiting: List<StatementLine>,
    val different: List<Different>,
    val onlyInApp: List<Txn>,
    val recent: List<Txn>,
    /** Last days' entries the statement doesn't list, but its balance already includes to the cent. */
    val counted: List<Txn>,
    val likely: Different?,
    /** The bank's balance on [to] (from the file, or typed by the user); null if unknown. */
    val bank: Long?,
    /** The app's balance of the account at the end of [to]. */
    val appAtEnd: Long,
    val rest: Rest?,
    val unread: Long,
    /** Lines older than the account in the app: already inside the balance it started with, so not compared. */
    val older: Int,
    /** The account's first day in the app. */
    val firstDay: Long,
    /** The day the account's starting balance was last set: what happened up to then is inside it, in the app or not. */
    val balanceDay: Long = 0L,
) {
    enum class Part { MISSING, WAITING, DIFFERENT, LIKELY, ONLY_IN_APP, RECENT, REST, UNREAD }

    /** Where [difference] comes from: only the pieces there are, and together they make it to the cent. */
    val parts: List<Pair<Part, Long>> get() = if (difference == null) emptyList() else listOf(
        Triple(Part.LIKELY, likely != null, likely?.difference ?: 0L),
        Triple(Part.MISSING, missing.any { it.line.date > balanceDay }, missingEffect),
        Triple(Part.WAITING, waiting.any { it.date > balanceDay }, waitingEffect),
        Triple(Part.DIFFERENT, different.isNotEmpty(), differentEffect),
        Triple(Part.ONLY_IN_APP, onlyInApp.isNotEmpty(), onlyInAppEffect),
        Triple(Part.RECENT, recent.isNotEmpty(), recentEffect),
        Triple(Part.REST, rest != null, rest?.amount ?: 0L),
        Triple(Part.UNREAD, unread != 0L, unread),
    ).filter { it.second }.map { it.first to it.third }

    /** A movement both have, with amounts that aren't the same ([bank] and [app] as they move the balance). */
    data class Different(val lines: List<StatementLine>, val entries: List<Txn>, val bank: Long, val app: Long) {
        val difference: Long get() = bank - app
    }

    /** [amount] of the bank's balance that no line explains; [app] = the app's balance on [day], before anything compared here. */
    data class Rest(val amount: Long, val day: Long, val app: Long)

    /** Lines of the statement already in the app. */
    val found: Int get() = lines - missing.size - waiting.size

    /**
     * What the missing lines would change on the account (as the bank shows them: money out is negative). Those up to
     * [balanceDay] change nothing: importing them adds history, and the balance the user set stays the same.
     */
    val missingEffect: Long get() = missing.sumOf { moved(it.line) }
    val waitingEffect: Long get() = waiting.sumOf { moved(it) }
    private fun moved(l: StatementLine) = if (l.date > balanceDay) l.amount else 0L
    val differentEffect: Long get() = different.sumOf { it.difference }
    val onlyInAppEffect: Long get() = -onlyInApp.sumOf { effectOn(it, accountId) }
    val recentEffect: Long get() = -recent.sumOf { effectOn(it, accountId) }

    /** Bank minus app; null without the bank's balance. */
    val difference: Long? get() = bank?.let { it - appAtEnd }

    /** The difference left once the missing lines are added (0 = everything explained). */
    val afterAdding: Long? get() = difference?.let { it - missingEffect }

    val allGood: Boolean get() = missing.isEmpty() && waiting.isEmpty() && different.isEmpty() && onlyInApp.isEmpty() && recent.isEmpty() && likely == null && (difference ?: 0L) == 0L

    companion object {
        /** An entry this many days before the statement's last line, or later, may not have reached the bank yet. */
        const val BANK_DELAY = 4L

        /** How [t] moves [accountId]'s balance. */
        fun effectOn(t: Txn, accountId: Long): Long = when (t.kind) {
            TxKind.EXPENSE -> -(if (t.isSplit) t.splits.filter { it.accountId == accountId }.sumOf { it.amount } else if (t.accountId == accountId) t.amount else 0L)
            TxKind.INCOME -> if (t.isSplit) t.splits.filter { it.accountId == accountId }.sumOf { it.amount } else if (t.accountId == accountId) t.amount else 0L
            TxKind.TRANSFER -> (if (t.accountId == accountId) -(t.amount + t.fee) else 0L) + (if (t.toAccountId == accountId) t.received else 0L)
        }

        /** The account's balance at the end of [day]. */
        fun balanceAt(data: AppData, accountId: Long, day: Long): Long {
            val a = data.accountById[accountId] ?: return 0L
            return a.startBalance + data.transactions.filter { it.date <= day }.sumOf { effectOn(it, accountId) }
        }

        /**
         * The check of [st] against [plan]'s account, with the entries as they are now in [data] ([plan] only gives the
         * proposals for the missing lines). [bankTyped]: the balance the user typed, if the file has none.
         */
        fun of(data: AppData, st: Statement, plan: ImportPlan, bankTyped: Long? = null): StatementCheck {
            val acc = plan.accountId
            val booked = st.lines.filter { !it.pending }
            val lines = booked.filter { it.amount != 0L } // a note without an amount moves nothing
            val account = data.accountById[acc]
            val entries = data.transactions.mapNotNull { t -> effectOn(t, acc).takeIf { it != 0L }?.let { StatementMatch.Entry(t, it) } }
            val from = booked.minOfOrNull { it.date } ?: plan.lastDate ?: 0L
            val last = booked.maxOfOrNull { it.date } ?: from
            val end = maxOf(st.asOf ?: last, last)
            // The entry each line was imported as, whatever the user changed in it since.
            val own = IdentityHashMap<StatementLine, Long>().apply { plan.settled.forEach { s -> if (s.imported && s.entry != null) put(s.line, s.entry) } }
            val imported = own.values.toHashSet()
            var r = StatementMatch.pair(
                lines, entries.filter { it.txn.date in (from - StatementMatch.FAR)..(end + StatementMatch.NEAR) || it.txn.id in imported && it.txn.date in (from - 31)..end }, own,
            )
            // An entry typed a day or two after the bank's date is still that line: the comparison goes up to it.
            val to = maxOf(end, r.matches.maxOfOrNull { m -> m.entries.maxOf { it.txn.date } } ?: end)

            // Before the account's first day in the app there's only its starting balance, not single entries.
            val first = entries.minOfOrNull { it.txn.date }
            val typed = account?.balanceDate?.takeIf { it > 0 }
            val born = listOfNotNull(first, typed).minOrNull() ?: 0L
            fun older(day: Long) = day < born || day == born && born == typed
            fun alone() = r.entries.map { it.txn }.filter { !older(it.date) && it.date in from..to }.sortedByDescending { it.date }

            val bank = st.closingBalance ?: bankTyped
            val app = balanceAt(data, acc, to)
            // Only a PDF's lines can go unread: they're found by where they sit on the page.
            val unread = if (st.closingBalance != null && st.format == "PDF") st.unexplained ?: 0L else 0L
            // Where the app starts from, and what the bank's balance holds that no line of the statement explains.
            fun appStart() = app - r.matches.sumOf { m -> m.entries.sumOf { it.effect } } - alone().sumOf { effectOn(it, acc) }
            fun unlisted() = bank?.let { b ->
                b - unread - r.matches.flatMap { it.lines }.sumOf { it.amount } - r.lines.filter { !older(it.date) && it.date > (typed ?: 0L) }.sumOf { it.amount } - appStart()
            } ?: 0L
            // An entry from days before the statement is usually a late card payment, but it can be last week's same
            // expense, and this week's one forgotten: the bank's balance tells.
            val doubtful = r.matches.filter { m ->
                m.difference == 0L && m.lines.size == 1 && m.entries.size == 1 && !own.containsKey(m.lines[0]) && m.entries[0].txn.date.let { it < from && m.lines[0].daysFrom(it) > StatementMatch.NEAR }
            }
            val wrong = unlisted().let { u -> if (u == 0L) emptyList() else StatementMatch.exactly(doubtful, u) { it.lines[0].amount } }
            if (wrong.isNotEmpty()) r = StatementMatch.Result(r.matches - wrong.toSet(), r.lines + wrong.flatMap { it.lines }, r.entries + wrong.flatMap { it.entries })

            val (olderLines, missing) = r.lines.partition { older(it.date) }
            val alone = alone()
            val (late, onlyInApp) = alone.partition { it.date > last - BANK_DELAY }
            val proposals = IdentityHashMap<StatementLine, ImportLine>().apply { plan.lines.forEach { put(it.line, it) } }
            // Put aside by an import; or imported, and its entry now has another day or account: adding it would double it.
            // A line only taken for an entry that turned out to be another movement is missing.
            val aside = IdentityHashMap<StatementLine, Boolean>()
            val open = missing.mapTo(java.util.Collections.newSetFromMap(IdentityHashMap())) { it }
            val exists = data.transactions.mapTo(HashSet()) { it.id }
            val paired = r.matches.flatMapTo(HashSet()) { m -> m.entries.map { it.txn.id } }
            /** Is the entry it may be still there, and no other line's? Then the question stays. */
            fun ImportLine.asked(id: Long?) = copy(duplicateOf = id?.takeIf { it in exists && it !in paired })
            plan.settled.forEach { s ->
                if (s.line !in open) return@forEach
                if (s.entry == null || s.imported && s.entry in exists) aside[s.line] = true else proposals[s.line] = s.proposal.asked(s.entry)
            }
            plan.lines.forEach { if (it.duplicateOf != null && it.line in open) proposals[it.line] = it.asked(it.duplicateOf) }
            val (ready, waiting) = missing.sortedByDescending { it.date }.partition { !aside.containsKey(it) && proposals.containsKey(it) }
            val different = r.matches.filter { it.difference != 0L }.map { m -> Different(m.lines, m.entries.map { it.txn }, m.lines.sumOf { it.amount }, m.entries.sumOf { it.effect }) }

            val unlisted = unlisted()
            // A bank's balance often counts the last movements before the list shows them: are they the app's last entries?
            val counted = if (unlisted == 0L) emptyList() else StatementMatch.exactly(late, unlisted) { effectOn(it, acc) }
            val likely = if (unlisted == 0L || counted.isNotEmpty()) null else
                late.filter { StatementMatch.close(unlisted, effectOn(it, acc), alike = true) }.minByOrNull { abs(unlisted - effectOn(it, acc)) }
                    ?.let { Different(emptyList(), listOf(it), unlisted, effectOn(it, acc)) }
            val rest = if (unlisted == 0L || counted.isNotEmpty() || likely != null) null else Rest(unlisted, maxOf(born, from - 1).coerceAtMost(to), appStart())
            val recent = late.filter { t -> counted.none { it.id == t.id } && likely?.entries?.none { it.id == t.id } != false }
            return StatementCheck(
                acc, from, to, lines.size - olderLines.size, ready.map { proposals.getValue(it) }, waiting, different, onlyInApp, recent, counted, likely, bank, app, rest, unread, olderLines.size, born, typed ?: 0L,
            )
        }
    }
}

/** Pairs a bank's lines with the app's entries: each line and each entry is used once. */
object StatementMatch {
    /** Days between the bank's date and the user's for the same movement: usual, and at most (late card payments). */
    const val NEAR = 3L
    const val FAR = 8L

    class Entry(val txn: Txn, val effect: Long)
    class Match(val lines: List<StatementLine>, val entries: List<Entry>) {
        val difference: Long get() = lines.sumOf { it.amount } - entries.sumOf { it.effect }
    }
    class Result(val matches: List<Match>, val lines: List<StatementLine>, val entries: List<Entry>)

    /** [own]: the entry (its id) a line was imported as: it's that line's whatever its amount and day are now, and no other's. */
    fun pair(lines: List<StatementLine>, entries: List<Entry>, own: Map<StatementLine, Long> = emptyMap()): Result {
        val lineUsed = BooleanArray(lines.size)
        val entryUsed = BooleanArray(entries.size)
        val out = ArrayList<Match>()
        val at = HashMap<Long, Int>().apply { entries.forEachIndexed { e, x -> put(x.txn.id, e) } }
        val ownEntry = IntArray(lines.size) { l -> own[lines[l]]?.let { at[it] } ?: -1 }
        val ownLine = IntArray(entries.size) { -1 }.also { o -> ownEntry.forEachIndexed { l, e -> if (e >= 0) o[e] = l } }
        /** Neither was imported as something else. */
        fun strangers(l: Int, e: Int) = ownEntry[l] < 0 && ownLine[e] < 0
        fun use(l: List<Int>, e: List<Int>) {
            l.forEach { lineUsed[it] = true }; e.forEach { entryUsed[it] = true }
            out += Match(l.map { lines[it] }, e.map { entries[it] })
        }
        fun freeLines() = lines.indices.filter { !lineUsed[it] }
        fun freeEntries() = entries.indices.filter { !entryUsed[it] }
        val bankWords = arrayOfNulls<Set<String>>(lines.size)
        val appWords = arrayOfNulls<Set<String>>(entries.size)
        fun bankWords(l: Int) = bankWords[l] ?: words(lines[l].description).also { bankWords[l] = it }
        fun appWords(e: Int) = appWords[e] ?: words(entries[e].txn).also { appWords[e] = it }
        /** Does the bank's text name the shop, the online shop or something of the description? */
        fun alike(l: Int, e: Int) = appWords(e).let { w -> w.isNotEmpty() && bankWords(l).let { b -> w.any { it in b } } }

        // 1. The same amount, the nearest days first; on the same day, the one whose text looks alike.
        class Pair(val l: Int, val e: Int, val days: Long, val alike: Boolean)
        lines.indices.forEach { l -> ownEntry[l].let { e -> if (e >= 0 && entries[e].effect == lines[l].amount) use(listOf(l), listOf(e)) } }
        val byEffect = freeEntries().groupBy { entries[it].effect }
        freeLines().flatMap { l -> byEffect[lines[l].amount].orEmpty().filter { strangers(l, it) }.map { e -> Triple(l, e, lines[l].daysFrom(entries[e].txn.date)) } }
            .filter { it.third <= FAR }.map { (l, e, days) -> Pair(l, e, days, alike(l, e)) }.sortedWith(compareBy({ it.days }, { !it.alike }))
            .forEach { p -> if (!lineUsed[p.l] && !entryUsed[p.e]) use(listOf(p.l), listOf(p.e)) }

        // 2. One entry the bank shows as two or three lines (a payment and its fee), or one line typed as two or three entries.
        freeEntries().forEach { e ->
            val x = entries[e]
            val mine = ownLine[e].takeIf { it >= 0 && !lineUsed[it] }
            val near = freeLines().filter { it == mine || ownEntry[it] < 0 && lines[it].amount.sameSign(x.effect) && abs(lines[it].amount) < abs(x.effect) && lines[it].daysFrom(x.txn.date) <= NEAR }
            sum(near, x.effect, mine) { lines[it].amount }?.let { use(it, listOf(e)) }
        }
        freeLines().forEach { l ->
            val x = lines[l]
            val mine = ownEntry[l].takeIf { it >= 0 && !entryUsed[it] }
            val near = freeEntries().filter { it == mine || ownLine[it] < 0 && entries[it].effect.sameSign(x.amount) && abs(entries[it].effect) < abs(x.amount) && x.daysFrom(entries[it].txn.date) <= NEAR }
            sum(near, x.amount, mine) { entries[it].effect }?.let { use(listOf(l), it) }
        }
        // Imported, and its amount changed in the app since.
        lines.indices.forEach { l -> ownEntry[l].let { e -> if (e >= 0 && !lineUsed[l] && !entryUsed[e]) use(listOf(l), listOf(e)) } }

        // 3. Almost the same amount in the same days (a typing slip, a small fee, an exchange rate).
        freeLines().flatMap { l ->
            freeEntries().filter { e -> strangers(l, e) && close(lines[l].amount, entries[e].effect, alike = true) && lines[l].daysFrom(entries[e].txn.date) <= NEAR }
                .map { e -> Pair(l, e, lines[l].daysFrom(entries[e].txn.date), alike(l, e)) }
                .filter { p -> close(lines[l].amount, entries[p.e].effect, p.alike) }
        }
            .sortedWith(compareBy({ !it.alike }, { abs(lines[it.l].amount - entries[it.e].effect) }, { it.days }))
            .forEach { p -> if (!lineUsed[p.l] && !entryUsed[p.e]) use(listOf(p.l), listOf(p.e)) }

        return Result(out, freeLines().map { lines[it] }, freeEntries().map { entries[it] })
    }

    private fun Long.sameSign(o: Long) = (this < 0) == (o < 0)

    /** One, two, three or all of [from] that make exactly [target]; none if they don't. */
    fun <T> exactly(from: List<T>, target: Long, amount: (T) -> Long): List<T> {
        from.firstOrNull { amount(it) == target }?.let { return listOf(it) }
        if (from.isNotEmpty() && from.sumOf(amount) == target) return from
        return sum(from.indices.toList(), target) { amount(from[it]) }?.map { from[it] }.orEmpty()
    }

    /** Two or three of [from] that make exactly [target]; [with]: one of them must be this. */
    private fun sum(from: List<Int>, target: Long, with: Int? = null, amount: (Int) -> Long): List<Int>? {
        if (from.size !in 2..30) return null
        for (a in from.indices) for (b in a + 1 until from.size) if ((with == null || from[a] == with || from[b] == with) && amount(from[a]) + amount(from[b]) == target) return listOf(from[a], from[b])
        for (a in from.indices) for (b in a + 1 until from.size) for (c in b + 1 until from.size)
            if ((with == null || from[a] == with || from[b] == with || from[c] == with) && amount(from[a]) + amount(from[b]) + amount(from[c]) == target) return listOf(from[a], from[b], from[c])
        return null
    }

    /** Within 1.00 or 3%; within 10% when the shop's name says it's the same movement. */
    fun close(a: Long, b: Long, alike: Boolean): Boolean {
        if (!a.sameSign(b)) return false
        val big = maxOf(abs(a), abs(b))
        return abs(a - b) <= maxOf(minOf(100L, big / 4), big * (if (alike) 10 else 3) / 100)
    }

    private val plainWords = setOf("pagamento", "operazione", "carta", "commissioni", "bonifico", "favore", "payment", "card", "transfer", "della", "delle", "dalla", "with", "from")

    private val word = Regex("\\p{L}{4,}")

    /** What a text or an entry (its description, shop, online shop) can be recognised by. */
    fun words(s: String): Set<String> = word.findAll(s.lowercase()).map { it.value }.filter { it !in plainWords }.toSet()
    fun words(t: Txn): Set<String> = words(listOf(t.note, t.place, t.shop).joinToString(" "))
}
