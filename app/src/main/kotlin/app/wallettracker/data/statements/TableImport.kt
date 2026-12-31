package app.wallettracker.data.statements

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.floor

/**
 * Which column of a table holds what. -1 / null = not used. Indexes count from 0.
 * Either [amount] (one column, + and −) or [credit] / [debit] (money in / money out in two columns).
 */
data class ColumnMapping(
    val date: Int = -1,
    val dateFormat: String = "dmy",
    val description: List<Int> = emptyList(),
    val amount: Int? = null,
    val credit: Int? = null,
    val debit: Int? = null,
    val currency: Int? = null,
    val balance: Int? = null,
    val ref: Int? = null,
    val status: Int? = null,
    val type: Int? = null,
    /** Spending written as positive numbers in the file (some card statements): signs are flipped. */
    val invert: Boolean = false,
) {
    val complete: Boolean get() = date >= 0 && description.isNotEmpty() && (amount != null || credit != null || debit != null)

    /** Every column it uses exists in [columns]. */
    fun fits(columns: Int): Boolean = (listOf(date) + description + listOfNotNull(amount, credit, debit, currency, balance, ref, status, type)).all { it in 0 until columns }

    fun toJson(): String = JSONObject().apply {
        put("date", date); put("dateFormat", dateFormat); put("description", JSONArray(description))
        amount?.let { put("amount", it) }; credit?.let { put("credit", it) }; debit?.let { put("debit", it) }
        currency?.let { put("currency", it) }; balance?.let { put("balance", it) }; ref?.let { put("ref", it) }
        status?.let { put("status", it) }; type?.let { put("type", it) }; put("invert", invert)
    }.toString()

    companion object {
        fun fromJson(s: String): ColumnMapping? = runCatching {
            val o = JSONObject(s)
            fun opt(k: String) = if (o.has(k)) o.getInt(k) else null
            val d = o.getJSONArray("description")
            ColumnMapping(
                date = o.getInt("date"), dateFormat = o.optString("dateFormat", "dmy"), description = (0 until d.length()).map { d.getInt(it) },
                amount = opt("amount"), credit = opt("credit"), debit = opt("debit"), currency = opt("currency"), balance = opt("balance"),
                ref = opt("ref"), status = opt("status"), type = opt("type"), invert = o.optBoolean("invert", false),
            )
        }.getOrNull()
    }
}

/** A table read from a CSV or Excel file, with the app's guess of its columns. */
data class StatementTable(
    val rows: List<List<Any?>>,
    val format: String,
    /** Index of the row with the column names; -1 = the file has none. */
    val header: Int,
    val guess: ColumnMapping,
    /** The file's layout (its column names): the next file with the same layout reuses the confirmed columns. */
    val signature: String,
    /** The currency written around the amounts, when no column says it (PDF). */
    val currency: String? = null,
    /** The day the final balance is about, when the file says it (PDF). */
    val asOf: Long? = null,
) {
    val columns: Int = rows.maxOfOrNull { it.size } ?: 0
    val dataRows: List<List<Any?>> get() = rows.drop(header + 1)

    /** The column's name in the file ("" when the file has no names). */
    fun name(i: Int): String = if (header >= 0) TableImport.text(rows[header].getOrNull(i)) else ""

    /** The first value in that column, as an example. */
    fun sample(i: Int): String = dataRows.asSequence().map { TableImport.text(it.getOrNull(i)) }.firstOrNull { it.isNotEmpty() }.orEmpty()
}

/** Reads any bank's table: finds the column names, guesses what each column is, and turns rows into lines. */
object TableImport {

    enum class Role { DATE, DESCRIPTION, AMOUNT, CREDIT, DEBIT, CURRENCY, BALANCE, REF, STATUS, TYPE }

    /** Column names in Italian, English, Portuguese, Spanish, French, German and Dutch (no accents). Earlier = better. */
    private val names: Map<Role, List<String>> = mapOf(
        Role.DATE to listOf(
            "data operazione", "data contabile", "data movimento", "data registrazione", "transaction date", "booking date", "posting date",
            "posted date", "date posted", "data de lancamento", "data do lancamento", "data lancamento", "fecha operacion", "fecha", "buchungstag",
            "buchungsdatum", "date operation", "date", "data", "datum", "dato",
        ),
        Role.DESCRIPTION to listOf(
            "descrizione", "description", "causale", "dettagli", "details", "merchant", "beneficiario", "payee", "memo", "narrative", "concepto",
            "descricao", "historico", "libelle", "verwendungszweck", "buchungstext", "omschrijving", "controparte", "counterparty", "name", "nome",
        ),
        Role.AMOUNT to listOf("importo", "amount", "valor", "importe", "montant", "betrag", "bedrag", "ammontare", "totale"),
        Role.CREDIT to listOf("entrate", "accrediti", "avere", "credit", "credito", "entrada", "entradas", "money in", "paid in", "deposit", "income", "haben", "credits", "incoming", "abono", "gutschrift"),
        Role.DEBIT to listOf("uscite", "addebiti", "dare", "debit", "debito", "saida", "saidas", "money out", "paid out", "withdrawal", "soll", "debits", "outgoing", "cargo", "lastschrift", "belastung"),
        Role.CURRENCY to listOf("currency", "divisa", "moneda", "moeda", "wahrung", "devise", "ccy", "valuta"),
        Role.BALANCE to listOf("saldo", "balance", "running balance", "solde", "kontostand"),
        Role.REF to listOf("id", "transaction id", "reference", "riferimento", "ref", "referencia"),
        Role.STATUS to listOf("stato", "status", "state", "estado", "contabilizzazione"),
        Role.TYPE to listOf("transaction details type", "categoria", "category", "tipo", "type", "transaction type"),
    )

    private val openingLabels = listOf("saldo iniziale", "opening balance", "saldo inicial", "solde initial", "anfangssaldo", "saldo di apertura", "beginsaldo")
    private val closingLabels = listOf("saldo finale", "saldo contabile", "closing balance", "saldo final", "solde final", "endsaldo", "saldo di chiusura", "eindsaldo")
    private val pendingWords = Regex("pending|in sospeso|da contabilizzare|non contabilizzat|in attesa|in lavorazione|pendente|em processamento|autorizzat|authori[sz]ed|reserved|vorgemerkt|en attente")
    private val doneWords = Regex("contabilizzat|booked|completed|posted|eseguit|settled|cleared|efetivad|concluid|gebucht|comptabilise")

    /** "Contabilizzato", "Pending"…: does the cell say whether the line is final at the bank? */
    internal fun isState(v: Any?): Boolean = Values.plain(text(v)).let { it.isNotEmpty() && (doneWords.containsMatchIn(it) || pendingWords.containsMatchIn(it)) }

    private val dateInside = Regex("\\b\\d{1,2}[./\\-]\\d{1,2}[./\\-]\\d{4}\\b")

    /**
     * The other days a line speaks of: a second date column (value date) and a date written in its text ("Operazione
     * carta del 14.11.2026"). A card payment often reaches the account days later: this is when it really happened.
     */
    private fun otherDates(r: List<Any?>, date: Long, m: ColumnMapping, format: String, valueColumn: Int?): List<Long> {
        val near = (date - 31)..(date + 5)
        return (listOfNotNull(valueColumn?.let { StatementDates.parse(r.getOrNull(it), format) }) +
            m.description.flatMap { c -> dateInside.findAll(text(r.getOrNull(c))).map { StatementDates.parse(it.value, if (format == "mdy") "mdy" else "dmy") }.filterNotNull().toList() })
            .filter { it != date && it in near }.distinct()
    }

    fun text(v: Any?): String = when (v) {
        null -> ""
        is String -> v.trim()
        is Double -> if (v == floor(v) && abs(v) < 1e15) v.toLong().toString() else v.toString()
        else -> v.toString().trim()
    }

    // ---------------------------------------------------------------- reading the table

    fun table(raw: List<List<Any?>>, format: String): StatementTable {
        val rows = raw.dropLastWhile { r -> r.all { text(it).isEmpty() } }
        require(rows.isNotEmpty()) { "empty file" }
        val header = findHeader(rows)
        val signature = if (header >= 0) rows[header].joinToString("|") { Values.plain(text(it)) }.trimEnd('|') else "nohdr:" + (rows.maxOfOrNull { it.size } ?: 0)
        return StatementTable(rows, format, header, guess(rows, header), signature)
    }

    internal fun score(role: Role, name: String): Int {
        if (name.isEmpty()) return 0
        val words = Regex("[a-z]+").findAll(name).map { it.value }.toSet()
        // "Data valuta" / "Value date" is a second date, not the currency (nor the main date).
        val valueDate = (words.any { it in setOf("data", "date", "fecha", "datum") }) && words.any { it in setOf("valuta", "value", "valor") }
        if (valueDate) return if (role == Role.DATE) 1 else 0
        names.getValue(role).forEachIndexed { i, w ->
            val base = 100 - i
            if (name == w) return base + 100
            if (Regex("(^|[^a-z])${Regex.escape(w)}([^a-z]|$)").containsMatchIn(name)) return base
        }
        return 0
    }

    /** The row with the column names: the best-named row among the first 40 that is followed by a dated row. */
    private fun findHeader(rows: List<List<Any?>>): Int {
        var best = -1
        var bestScore = 0
        for (i in 0 until minOf(rows.size, 40)) {
            val cells = rows[i].map { Values.plain(text(it)) }
            if (cells.count { it.isNotEmpty() && Values.number(it) == null } < 2) continue
            val s = cells.sumOf { c -> Role.entries.maxOf { score(it, c) }.coerceAtMost(1) }
            val datedBelow = rows.drop(i + 1).take(5).any { r -> r.any { c -> StatementDates.formats.any { StatementDates.parse(c, it) != null } } }
            if (s >= 2 && datedBelow && s > bestScore) { best = i; bestScore = s }
        }
        if (best >= 0) return best
        // Names in a language the app doesn't know: a row of plain words right above the first dated row.
        for (i in 0 until minOf(rows.size - 1, 40)) {
            val cells = rows[i].map { text(it) }.filter { it.isNotEmpty() }
            val plainWords = cells.size >= 2 && cells.none { c -> Values.number(c) != null || StatementDates.formats.any { StatementDates.parse(c, it) != null } }
            val datedNext = rows[i + 1].any { c -> StatementDates.formats.any { StatementDates.parse(c, it) != null } }
            if (plainWords && datedNext) return i
        }
        return -1
    }

    /** The app's guess of every column. Missing parts stay empty (the user fills them in). */
    fun guess(rows: List<List<Any?>>, header: Int): ColumnMapping {
        val data = rows.drop(header + 1).filter { r -> r.any { text(it).isNotEmpty() } }.take(200)
        val n = rows.maxOfOrNull { it.size } ?: 0
        val colNames = (0 until n).map { i -> if (header >= 0) Values.plain(text(rows[header].getOrNull(i))) else "" }
        fun values(c: Int) = data.map { it.getOrNull(c) }.filter { text(it).isNotEmpty() }
        val numericShare = (0 until n).map { c -> values(c).let { v -> if (v.isEmpty()) 0.0 else v.count { Values.number(it) != null }.toDouble() / v.size } }
        // All the rows: the first ones may all be from days that could be months.
        val dateFormats = (0 until n).map { c -> StatementDates.detect(values(c), all = rows.drop(header + 1).map { it.getOrNull(c) }) }
        // 20261120 as a number can also be a document's number: a day only if no other column has them.
        fun numbered(c: Int) = dateFormats[c] == "compact" && values(c).all { it is Double }
        val dates = (0 until n).filter { dateFormats[it] != null }.let { d -> d.filter { !numbered(it) }.ifEmpty { d } }
        val used = HashSet<Int>()
        fun best(role: Role, ok: (Int) -> Boolean): Int? =
            (0 until n).filter { it !in used && ok(it) }.map { it to score(role, colNames[it]) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first?.also { used += it }

        val date = best(Role.DATE) { it in dates } ?: dates.firstOrNull()?.also { used += it }
        // "Debit Amount" and "Credit Amount": two columns, neither of them is the amount.
        fun sided(c: Int, a: Role, b: Role) = numericShare[c] >= 0.5 && score(a, colNames[c]) > 0 && score(b, colNames[c]) == 0 && score(Role.BALANCE, colNames[c]) == 0
        val ins = (0 until n).filter { sided(it, Role.CREDIT, Role.DEBIT) }
        val outs = (0 until n).filter { sided(it, Role.DEBIT, Role.CREDIT) }
        // (A row fills one of the two: "Debit amount" and "Available credit" are both filled in every row.)
        val twoSides = if (ins.isNotEmpty() && outs.isNotEmpty() && data.count { r -> ins.any { text(r.getOrNull(it)).isNotEmpty() } && outs.any { text(r.getOrNull(it)).isNotEmpty() } } * 2 <= data.size) ins + outs else emptyList()
        val amount = best(Role.AMOUNT) { numericShare[it] >= 0.5 && it !in twoSides }
            // "Debit/Credit": one column for both, told apart by the sign (when there are no two columns for them).
            ?: (0 until n).filter { it !in used && numericShare[it] >= 0.5 && score(Role.BALANCE, colNames[it]) == 0 && (score(Role.CREDIT, colNames[it]) > 0 || score(Role.DEBIT, colNames[it]) > 0) }
                .singleOrNull()?.takeIf { bothWays(colNames[it]) }?.also { used += it }
        val credit = if (amount == null) best(Role.CREDIT) { numericShare[it] >= 0.5 } else null
        val debit = if (amount == null) best(Role.DEBIT) { numericShare[it] >= 0.5 } else null
        val balance = best(Role.BALANCE) { numericShare[it] >= 0.5 }
        // No names to go by: a numeric column with both + and − is the amount.
        val amountByContent = if (amount == null && credit == null && debit == null) {
            (0 until n).filter { it !in used && numericShare[it] >= 0.8 }.let { cands ->
                cands.firstOrNull { c -> values(c).mapNotNull { Values.number(it) }.let { v -> v.any { it < 0 } && v.any { it > 0 } } } ?: cands.firstOrNull()
            }?.also { used += it }
        } else null
        val texty = { c: Int -> numericShare[c] < 0.5 && dateFormats[c] == null }
        val description = best(Role.DESCRIPTION, texty)
            ?: (0 until n).filter { it !in used && texty(it) }.let { l -> l.filter { score(Role.STATUS, colNames[it]) == 0 }.ifEmpty { l } }.maxByOrNull { c -> values(c).map { text(it).length }.average().takeIf { !it.isNaN() } ?: 0.0 }?.also { used += it }
        val currency = best(Role.CURRENCY) { c -> values(c).let { v -> v.isNotEmpty() && v.count { text(it).matches(Regex("[A-Za-z]{3}")) } >= v.size * 0.8 } }
        val ref = best(Role.REF) { true }
        val status = best(Role.STATUS, texty)
        val type = best(Role.TYPE, texty)
        return ColumnMapping(
            date = date ?: -1, dateFormat = date?.let { dateFormats[it] } ?: "dmy", description = listOfNotNull(description),
            amount = amount ?: amountByContent, credit = credit, debit = debit, currency = currency, balance = balance,
            ref = ref, status = status, type = type,
        )
    }

    // ---------------------------------------------------------------- rows -> lines

    /** "Debit/Credit", "Dare/Avere": the name speaks of both. */
    private fun bothWays(name: String) = score(Role.CREDIT, name) > 0 && score(Role.DEBIT, name) > 0

    private val foreignName = Regex("(^|[^a-z])(orig[a-z]*|ester[aoe]|foreign|local|cambio|exchange|fx)([^a-z]|$)")
    private val ownCurrency = Regex("(^|[^a-z])(eur|euro|usd|gbp|chf|brl|reais|r\\$)([^a-z]|$)|[€$£]")

    /** The file's currency column is the one of the purchase abroad, not of the amount: the amount's name says its own, or other columns are about that. */
    private fun otherCurrency(amount: String, names: List<String>) = ownCurrency.containsMatchIn(amount) || names.any { foreignName.containsMatchIn(it) }

    /** The currency in a column's name: "Importo (EUR)". */
    private fun currencyIn(name: String): String? = ownCurrency.find(name)?.value?.trim { !it.isLetter() && it !in "€$£" }?.let {
        when (it) { "eur", "euro", "€" -> "EUR"; "usd" -> "USD"; "gbp", "£" -> "GBP"; "chf" -> "CHF"; "brl", "reais", "r$" -> "BRL"; else -> null }
    }

    /** The words a file marks money out and money in with, in a column of their own next to amounts without a sign. */
    private val sides = listOf(
        "dr" to "cr", "db" to "cr", "dbit" to "crdt", "debit" to "credit", "debet" to "credit", "debito" to "credito", "dare" to "avere", "addebito" to "accredito",
        "uscita" to "entrata", "uscite" to "entrate", "saida" to "entrada", "soll" to "haben", "af" to "bij",
    )
    /** Codes that could be anything: the column's name must say what they are. */
    private val sideCodes = listOf("d" to "c", "d" to "a", "s" to "h", "out" to "in", "-" to "+")
    private val sideName = Regex("(^|[^a-z])(debit|credit|debito|credito|dare|avere|d ?/ ?[ca]|c ?/ ?d|dc|cd|deb|cred|segno|sign|soll|haben|s ?/ ?h|sens|in ?/ ?out)([^a-z]|$)")

    /** The column that says money in or out ("D" / "C"), when the amounts are all written without a sign: its index and the word for money out. */
    private fun sideColumn(t: StatementTable, m: ColumnMapping, rows: List<List<Any?>>, dc: Boolean?): Pair<Int, String>? {
        val amounts = m.amount ?: return null
        val filled = rows.filter { (Values.number(it.getOrNull(amounts), dc) ?: return@filter false) != 0.0 }
        if (filled.isEmpty() || filled.any { Values.number(it.getOrNull(amounts), dc)!! < 0 }) return null
        (0 until t.columns).filter { it != amounts && it != m.date && it != m.balance }.forEach { c ->
            val words = filled.map { Values.plain(text(it.getOrNull(c))) }
            if (words.any { it.length > 9 } || words.count { it.isNotEmpty() } < filled.size * 0.8) return@forEach
            val seen = words.filter { it.isNotEmpty() }.toSet()
            (sides + if (sideName.containsMatchIn(Values.plain(t.name(c)))) sideCodes else emptyList()).firstOrNull { (out, into) -> seen.all { it == out || it == into } }?.let { return c to it.first }
        }
        return null
    }

    private val spelledOut = Regex("^(\\p{L} )+\\p{L}$")

    /** "Saldo Anterior", "S A L D O", "Closing balance", also just "Saldo": the name of a balance (or of a bill settled, or of a shop). */
    private fun balanceName(description: String): Boolean {
        val p = Values.plain(description).replace(Regex("\\s+"), " ").trimEnd(':', ' ').let { if (spelledOut.matches(it)) it.replace(" ", "") else it }
        val undated = p.replace(PdfTable.dateInText, "").replace(Regex(" +"), " ").trim()
        val name = undated.replace(Regex(" (al|em|in data|a|au|on|as of|am)$"), "")
        return PdfTable.opening.matches(name) || PdfTable.closing.matches(name) || PdfTable.anyBalance.matches(undated)
    }

    /**
     * The rows that aren't movements but the balance on their day. The name isn't enough ("New Balance" is also a shop,
     * "Saldo" a bill settled): the numbers must say it, that is, two of them differ by the movements between them; or,
     * with a column of balances, the balance there didn't move and is the row's own amount.
     */
    private fun balanceRows(read: List<Read>, newestFirst: Boolean, opening: Long?, closing: Long?): Set<Read> {
        val order = if (newestFirst) read.asReversed() else read
        val isNamed = BooleanArray(order.size) { balanceName(order[it].line.description) }
        val named = order.indices.filter { isNamed[it] }
        if (named.isEmpty()) return emptySet()
        val out = HashSet<Read>()
        if (order.any { it.balance != null }) {
            named.forEach { i ->
                val x = order[i]
                val before = order.getOrNull(i - 1)?.balance
                val after = order.getOrNull(i + 1)
                if (x.amount != 0L && (x.balance == null || x.balance == x.amount) && (before == x.amount || i == 0 && x.balance == null && after?.balance != null && after.balance - after.amount == x.amount)) out += x
            }
            return out
        }
        // The sum of the rows before each one: all of them, and without the named ones.
        val all = LongArray(order.size + 1)
        val moves = LongArray(order.size + 1)
        val others = IntArray(order.size + 1)
        order.forEachIndexed { i, x ->
            val name = isNamed[i]
            all[i + 1] = all[i] + x.amount; moves[i + 1] = moves[i] + (if (name) 0L else x.amount); others[i + 1] = others[i] + (if (name) 0 else 1)
        }
        /** Do the rows between two places (at least one movement) make [change]? */
        fun make(a: Int, b: Int, change: Long) = change != 0L && others[b] > others[a] && (moves[b] - moves[a] == change || all[b] - all[a] == change)
        named.forEach { i ->
            val v = order[i].amount
            if (opening != null && make(0, i, v - opening) || closing != null && make(i + 1, order.size, closing - v)) out += order[i]
            named.forEach { j -> if (j > i && (v >= 0 || order[j].amount >= 0) && make(i + 1, j, order[j].amount - v)) { out += order[i]; out += order[j] } }
        }
        return out
    }

    /** A row with a date and an amount. */
    private class Read(val date: Long, val amount: Long, val balance: Long?, val currency: String, val line: StatementLine)

    /** The table read with [m]: one line per row that has a date and an amount. */
    fun apply(t: StatementTable, m: ColumnMapping): Statement {
        val rows = t.dataRows
        val dc = Values.decimalComma(listOfNotNull(m.amount, m.credit, m.debit, m.balance).flatMap { c -> rows.map { it.getOrNull(c) } })
        val format = StatementDates.fitting(rows.map { it.getOrNull(m.date) }, m.dateFormat)
        // A second column of dates, near the first one: the value date.
        val valueColumn = (0 until t.columns).firstOrNull { c ->
            c != m.date && c !in m.description && rows.count { r -> StatementDates.parse(r.getOrNull(m.date), format)?.let { a -> StatementDates.parse(r.getOrNull(c), format)?.let { b -> b in (a - 31)..(a + 31) } } == true } >= maxOf(1, rows.count { text(it.getOrNull(m.date)).isNotEmpty() } * 8 / 10)
        }
        val statusDone = m.status?.let { s -> rows.any { doneWords.containsMatchIn(Values.plain(text(it.getOrNull(s)))) } } ?: false
        val pdf = t.format == "PDF" // its signs and balances were already worked out from the page
        val names = (0 until t.columns).map { Values.plain(t.name(it)) }
        val bothWays = m.credit != null && m.debit == null && bothWays(names.getOrElse(m.credit) { "" })
        val abroad = otherCurrency(listOfNotNull(m.amount, m.credit, m.debit).joinToString(" ") { names.getOrElse(it) { "" } }, names)
        fun currencyOf(r: List<Any?>) = m.currency?.let { text(r.getOrNull(it)).uppercase().takeIf { c -> c.matches(Regex("[A-Z]{3}")) } }.orEmpty()
        // With the switch "spending is written as positive numbers" on, that's what the user wants, whatever the column says.
        val side = if (pdf || m.invert) null else sideColumn(t, m, rows.filter { StatementDates.parse(it.getOrNull(m.date), format) != null }, dc)
        val read = rows.mapNotNull { r ->
            val date = StatementDates.parse(r.getOrNull(m.date), format) ?: return@mapNotNull null
            var cents = if (m.amount != null) {
                Values.cents(Values.number(r.getOrNull(m.amount), dc) ?: return@mapNotNull null)
            } else {
                val inc = m.credit?.let { Values.number(r.getOrNull(it), dc) }
                val out = m.debit?.let { Values.number(r.getOrNull(it), dc) }
                when {
                    inc != null && inc != 0.0 -> Values.cents(if (bothWays) inc else abs(inc))
                    out != null -> -Values.cents(abs(out))
                    else -> return@mapNotNull null
                }
            }
            if (side != null) { if (Values.plain(text(r.getOrNull(side.first))) == side.second) cents = -cents }
            else if (m.invert) cents = -cents
            val status = m.status?.let { Values.plain(text(r.getOrNull(it))) }.orEmpty()
            val balance = m.balance?.let { Values.number(r.getOrNull(it), dc) }?.let { Values.cents(it) }
            Read(date, cents, balance, currencyOf(r), StatementLine(
                date = date, amount = cents,
                currency = if (abroad) "" else currencyOf(r),
                description = m.description.map { text(r.getOrNull(it)) }.filter { it.isNotEmpty() }.distinct().joinToString(" · "),
                bankType = m.type?.let { text(r.getOrNull(it)) }.orEmpty(),
                pending = status.isNotEmpty() && (pendingWords.containsMatchIn(status) || (statusDone && !doneWords.containsMatchIn(status))),
                balanceAfter = balance,
                ref = m.ref?.let { text(r.getOrNull(it)) }?.takeIf { it.isNotEmpty() },
                otherDates = otherDates(r, date, m, format, valueColumn),
            ))
        }
        // Balances written above the table ("Saldo iniziale 1.250,00 €"), else in a row of their own among the
        // movements, else the balance column's newest row.
        fun labelled(labels: List<String>): Long? = labels.firstNotNullOfOrNull { label ->
            t.rows.take(maxOf(t.header, 0)).firstNotNullOfOrNull { r ->
                val i = r.indexOfFirst { Values.plain(text(it)).trimEnd(':') == label }
                if (i < 0) null else r.drop(i + 1).firstNotNullOfOrNull { v -> Values.number(v)?.let { Values.cents(it) } }
            }
        }
        // The newest row is the first or the last one; when they're of the same day, the one the running balance ends at.
        val newestFirst = when {
            read.size < 2 || read.first().date > read.last().date -> true
            read.first().date < read.last().date -> false
            else -> read.zipWithNext().let { p ->
                p.count { (a, b) -> a.balance != null && b.balance == a.balance + b.amount } <= p.count { (a, b) -> b.balance != null && a.balance == b.balance + a.amount }
            }
        }
        val above = labelled(openingLabels)
        val below = labelled(closingLabels)
        val balances = if (pdf) emptySet() else balanceRows(read, newestFirst, above, below).ifEmpty { if (read.size > 1 && read.first().date == read.last().date) balanceRows(read, !newestFirst, above, below) else emptySet() }
        val lines = read.filter { it !in balances }.map { it.line }.let(Values::foldFees)
        // A balance in a row of its own is the opening one if no movement comes before it, the closing one if none comes after.
        fun edge(rows: List<Read>): Long? = rows.takeWhile { it in balances }.lastOrNull()?.amount
        val opening = above ?: edge(if (newestFirst) read.asReversed() else read)
        val withBalance = read.filter { it.balance != null }
        val closing = below ?: edge(if (newestFirst) read else read.asReversed()) ?: (if (newestFirst) withBalance.firstOrNull() else withBalance.lastOrNull())?.balance
        // Not the one of a purchase abroad: the amount's own name says it better, and an "Original currency" doesn't say it.
        val written = if (m.currency?.let { foreignName.containsMatchIn(names.getOrElse(it) { "" }) } == true) emptyList() else read.map { it.currency }.filter { it.isNotEmpty() }
        val currency = m.amount?.let { currencyIn(names.getOrElse(it) { "" }) } ?: written.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: t.currency
        return Statement("tab:" + Values.key(t.signature), t.format, lines, openingBalance = opening, closingBalance = closing, currency = currency, asOf = t.asOf)
    }
}
