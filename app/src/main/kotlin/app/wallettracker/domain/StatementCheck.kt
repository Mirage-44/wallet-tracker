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
) {
    enum class Part { MISSING, WAITING, DIFFERENT, LIKELY, ONLY_IN_APP, RECENT, REST, UNREAD }

    /** Where [difference] comes from: only the pieces there are, and together they make it to the cent. */
    val parts: List<Pair<Part, Long>> get() = if (difference == null) emptyList() else listOf(
        Triple(Part.LIKELY, likely != null, likely?.difference ?: 0L),
        Triple(Part.MISSING, missing.isNotEmpty(), missingEffect),
        Triple(Part.WAITING, waiting.isNotEmpty(), waitingEffect),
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

    /** What the missing lines would change on the account (as the bank shows them: money out is negative). */
    val missingEffect: Long get() = missing.sumOf { it.line.amount }
    val waitingEffect: Long get() = waiting.sumOf { it.amount }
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
            val r = StatementMatch.pair(lines, entries.filter { it.txn.date in (from - StatementMatch.FAR)..(end + StatementMatch.NEAR) })
            // An entry typed a day or two after the bank's date is still that line: the comparison goes up to it.
            val to = maxOf(end, r.matches.maxOfOrNull { m -> m.entries.maxOf { it.txn.date } } ?: end)

            // Before the account's first day in the app there's only its starting balance, not single entries.
            val first = entries.minOfOrNull { it.txn.date }
            val typed = account?.balanceDate?.takeIf { it > 0 }
            val born = listOfNotNull(first, typed).minOrNull() ?: 0L
            fun older(day: Long) = day < born || day == born && born == typed
            val (olderLines, missing) = r.lines.partition { older(it.date) }
            val alone = r.entries.map { it.txn }.filter { !older(it.date) && it.date in from..to }.sortedByDescending { it.date }
            val (late, onlyInApp) = alone.partition { it.date > last - BANK_DELAY }
            val proposals = IdentityHashMap<StatementLine, ImportLine>().apply { plan.lines.forEach { put(it.line, it) } }
            val (ready, waiting) = missing.sortedByDescending { it.date }.partition { proposals.containsKey(it) }
            val different = r.matches.filter { it.difference != 0L }.map { m -> Different(m.lines, m.entries.map { it.txn }, m.lines.sumOf { it.amount }, m.entries.sumOf { it.effect }) }

            val bank = st.closingBalance ?: bankTyped
            val app = balanceAt(data, acc, to)
            val unread = if (st.closingBalance != null) st.unexplained ?: 0L else 0L
            // Where the app starts from, and what the bank's balance holds that no line of the statement explains.
            val appStart = app - r.matches.sumOf { m -> m.entries.sumOf { it.effect } } - alone.sumOf { effectOn(it, acc) }
            val unlisted = bank?.let { b -> b - unread - r.matches.flatMap { it.lines }.sumOf { it.amount } - missing.sumOf { it.amount } - appStart } ?: 0L
            // A bank's balance often counts the last movements before the list shows them: are they the app's last entries?
            val counted = if (unlisted == 0L) emptyList() else StatementMatch.exactly(late, unlisted) { effectOn(it, acc) }
            val likely = if (unlisted == 0L || counted.isNotEmpty()) null else
                late.filter { StatementMatch.close(unlisted, effectOn(it, acc), alike = true) }.minByOrNull { abs(unlisted - effectOn(it, acc)) }
                    ?.let { Different(emptyList(), listOf(it), unlisted, effectOn(it, acc)) }
            val rest = if (unlisted == 0L || counted.isNotEmpty() || likely != null) null else Rest(unlisted, maxOf(born, from - 1).coerceAtMost(to), appStart)
            val recent = late.filter { t -> counted.none { it.id == t.id } && likely?.entries?.none { it.id == t.id } != false }
            return StatementCheck(
                acc, from, to, lines.size - olderLines.size, ready.map { proposals.getValue(it) }, waiting, different, onlyInApp, recent, counted, likely, bank, app, rest, unread, olderLines.size, born,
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

    fun pair(lines: List<StatementLine>, entries: List<Entry>): Result {
        val lineUsed = BooleanArray(lines.size)
        val entryUsed = BooleanArray(entries.size)
        val out = ArrayList<Match>()
        fun use(l: List<Int>, e: List<Int>) {
            l.forEach { lineUsed[it] = true }; e.forEach { entryUsed[it] = true }
            out += Match(l.map { lines[it] }, e.map { entries[it] })
        }
        fun freeLines() = lines.indices.filter { !lineUsed[it] }
        fun freeEntries() = entries.indices.filter { !entryUsed[it] }

        // 1. The same amount, the nearest days first; on the same day, the one whose text looks alike.
        class Pair(val l: Int, val e: Int, val days: Long, val alike: Boolean)
        freeLines().flatMap { l -> freeEntries().filter { entries[it].effect == lines[l].amount }.map { e -> Pair(l, e, lines[l].daysFrom(entries[e].txn.date), alike(lines[l], entries[e].txn)) } }
            .filter { it.days <= FAR }.sortedWith(compareBy({ it.days }, { !it.alike }))
            .forEach { p -> if (!lineUsed[p.l] && !entryUsed[p.e]) use(listOf(p.l), listOf(p.e)) }

        // 2. One entry the bank shows as two or three lines (a payment and its fee), or one line typed as two or three entries.
        freeEntries().forEach { e ->
            val x = entries[e]
            val near = freeLines().filter { lines[it].amount.sameSign(x.effect) && abs(lines[it].amount) < abs(x.effect) && lines[it].daysFrom(x.txn.date) <= NEAR }
            sum(near, x.effect) { lines[it].amount }?.let { use(it, listOf(e)) }
        }
        freeLines().forEach { l ->
            val x = lines[l]
            val near = freeEntries().filter { entries[it].effect.sameSign(x.amount) && abs(entries[it].effect) < abs(x.amount) && x.daysFrom(entries[it].txn.date) <= NEAR }
            sum(near, x.amount) { entries[it].effect }?.let { use(listOf(l), it) }
        }

        // 3. Almost the same amount in the same days (a typing slip, a small fee, an exchange rate).
        freeLines().flatMap { l -> freeEntries().map { e -> Pair(l, e, lines[l].daysFrom(entries[e].txn.date), alike(lines[l], entries[e].txn)) } }
            .filter { p -> p.days <= NEAR && close(lines[p.l].amount, entries[p.e].effect, p.alike) }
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

    /** Two or three of [from] that make exactly [target]. */
    private fun sum(from: List<Int>, target: Long, amount: (Int) -> Long): List<Int>? {
        if (from.size !in 2..30) return null
        for (a in from.indices) for (b in a + 1 until from.size) if (amount(from[a]) + amount(from[b]) == target) return listOf(from[a], from[b])
        for (a in from.indices) for (b in a + 1 until from.size) for (c in b + 1 until from.size)
            if (amount(from[a]) + amount(from[b]) + amount(from[c]) == target) return listOf(from[a], from[b], from[c])
        return null
    }

    /** Within 1.00 or 3%; within 10% when the shop's name says it's the same movement. */
    fun close(a: Long, b: Long, alike: Boolean): Boolean {
        if (!a.sameSign(b)) return false
        val big = maxOf(abs(a), abs(b))
        return abs(a - b) <= maxOf(minOf(100L, big / 4), big * (if (alike) 10 else 3) / 100)
    }

    private val plainWords = setOf("pagamento", "operazione", "carta", "commissioni", "bonifico", "favore", "payment", "card", "transfer", "della", "delle", "dalla", "with", "from")

    private fun words(s: String) = Regex("\\p{L}{4,}").findAll(s.lowercase()).map { it.value }.filter { it !in plainWords }.toSet()

    /** Does the bank's text name the shop, the online shop or something of the description? */
    private fun alike(l: StatementLine, t: Txn): Boolean {
        val bank = words(l.description)
        return words(listOf(t.note, t.place, t.shop).joinToString(" ")).any { it in bank }
    }
}
