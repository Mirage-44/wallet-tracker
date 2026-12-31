package app.wallettracker.data.statements

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * One line of a bank statement, already cleaned up.
 * [amount] is signed (negative = money out), in cents.
 */
data class StatementLine(
    val date: Long,
    val amount: Long,
    /** The line's currency when the file says it; "" = the currency of the account it's imported into. */
    val currency: String = "",
    val description: String,
    /** The bank's own label for the line (a "type" or "category" column, OFX TRNTYPE, CAMT bank code). */
    val bankType: String = "",
    /** Not yet final at the bank (pending / authorised). */
    val pending: Boolean = false,
    /** Fees folded into this line (a separate "fee - <shop>" line merged into its purchase), in cents; already in [amount]. */
    val fee: Long = 0,
    /** Balance after this line, when the file gives it. */
    val balanceAfter: Long? = null,
    /** The bank's own id of the line, when the file has one. */
    val ref: String? = null,
    /** Other days the line speaks of: its value date, the day of the card payment written in its text. */
    val otherDates: List<Long> = emptyList(),
) {
    /** How many days from [day] to the nearest of the line's dates. */
    fun daysFrom(day: Long): Long = minOf(abs(date - day), otherDates.minOfOrNull { abs(it - day) } ?: Long.MAX_VALUE)
}

data class Statement(
    /**
     * Where the lines come from: the kind of file plus its layout (column names) or the account written in it.
     * Part of every line's import id, and the key the chosen app account is remembered under.
     */
    val source: String,
    /** Shown to the user: "CSV", "Excel", "OFX", "QIF", "CAMT.053", "MT940". */
    val format: String,
    val lines: List<StatementLine>,
    /** Balances printed in the file, when present. */
    val openingBalance: Long? = null,
    val closingBalance: Long? = null,
    /** The file's currency, when it says. */
    val currency: String? = null,
    /** The day the closing balance is about, when the file says it; null = the day of its last line. */
    val asOf: Long? = null,
    /** How many accounts the file has: only the first one with movements is read (they can't go on one account of the app). */
    val accountsInFile: Int = 1,
) {
    /**
     * How far the lines are from the change between the two balances printed in the file: 0 = every line was read;
     * null = the file doesn't print both. A PDF is read by position, so this is how a missed line shows up.
     */
    val unexplained: Long? get() = openingBalance?.let { o -> closingBalance?.let { c -> c - o - lines.filter { !it.pending }.sumOf { it.amount } } }
}

/** A file that was read: ready (the format says what everything is), or a table whose columns the user confirms once. */
sealed interface StatementFile {
    data class Ready(val statement: Statement) : StatementFile
    data class Table(val table: StatementTable) : StatementFile
}

/**
 * Reads bank statements from any bank, on the phone (nothing is sent anywhere):
 * - tables: CSV (any separator), Excel .xls and .xlsx: the app guesses the columns, the user confirms once;
 * - PDF statements: the table is rebuilt from where the text sits on the page, then the same as above;
 * - standard bank formats: OFX/QFX, QIF, CAMT.053 (ISO 20022 XML) and MT940.
 */
object BankStatements {

    /**
     * [password]: for a PDF locked by the bank. Throws [PdfProblem] when a PDF can't be read, another exception for a
     * file that is no statement or is damaged (also one made to fill the memory: never an Error, which would close the app).
     */
    fun read(fileName: String, bytes: ByteArray, password: String = ""): StatementFile = try {
        open(bytes, password)
    } catch (e: OutOfMemoryError) {
        throw IllegalStateException("too big")
    } catch (e: StackOverflowError) {
        throw IllegalStateException("too deep")
    }

    private fun open(bytes: ByteArray, password: String): StatementFile {
        if (isPdf(bytes)) return StatementFile.Table(PdfTable.read(bytes, password))
        if (bytes.size > 8 && bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte()) return StatementFile.Table(TableImport.table(XlsReader.read(bytes), "Excel"))
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return StatementFile.Table(movements(XlsxReader.sheets(bytes)))
        val text = Values.decode(bytes)
        val head = text.take(6000)
        val start = text.trimStart()
        return when {
            head.contains("OFXHEADER", true) || head.contains("<OFX>", true) -> StatementFile.Ready(Values.foldFees(OfxReader.read(text)))
            head.contains("camt.05", true) || head.contains("BkToCstmrStmt") || head.contains("BkToCstmrAcctRpt") -> StatementFile.Ready(Values.foldFees(CamtReader.read(bytes)))
            Regex("(?m)^:20:").containsMatchIn(head) && text.contains(":61:") -> StatementFile.Ready(Values.foldFees(Mt940Reader.read(text)))
            start.startsWith("!Type", true) || start.startsWith("!Account", true) || start.startsWith("!Option", true) -> StatementFile.Ready(Values.foldFees(QifReader.read(text)))
            // A photo or a web page isn't a table; but one with a column of days is, whatever else it has inside.
            else -> TableImport.table(CsvReader.read(text), "CSV").let { t ->
                require(t.guess.date >= 0 || !Values.binary(head) && !markup.containsMatchIn(start.take(200))) { "not a table" }
                StatementFile.Table(t)
            }
        }
    }

    /** A page of a website, also when it's called ".xls": its tags aren't columns. */
    private val markup = Regex("^<(!doctype|html|head|body|table|meta|style|\\?xml)", RegexOption.IGNORE_CASE)

    /** The first sheet, unless it has no dates at all (a summary) and another one has the movements. */
    private fun movements(sheets: Sequence<List<List<Any?>>>): StatementTable {
        val first = TableImport.table(sheets.first(), "Excel")
        if (first.rows.any { r -> r.any { c -> StatementDates.formats.any { StatementDates.parse(c, it) != null } } }) return first
        return sheets.drop(1).mapNotNull { runCatching { TableImport.table(it, "Excel") }.getOrNull() }.firstOrNull { it.guess.complete } ?: first
    }

    /** "%PDF-" near the start (some programs put a few bytes before it). */
    private fun isPdf(b: ByteArray): Boolean = String(b, 0, minOf(b.size, 1024), Charsets.ISO_8859_1).contains("%PDF-")
}

/** Small helpers shared by the readers. */
internal object Values {

    /** Text of a file: UTF-8 (with or without BOM), UTF-16 with BOM, otherwise Windows-1252 (old bank exports). */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1252"))
        }
    }

    /** A photo, a song…: a text file has almost no control characters. */
    fun binary(s: String): Boolean = s.count { it < ' ' && it != '\t' && it != '\n' && it != '\r' } * 100 > s.length

    /** Tags inside tags inside tags…: no statement is that deep, and reading such a file would run out of room. */
    fun tooDeep(xml: ByteArray): Boolean {
        if (xml.size > 1 && (xml[0] == 0.toByte() || xml[1] == 0.toByte() || xml[0] == 0xFF.toByte() || xml[0] == 0xFE.toByte())) return false // two bytes per letter
        var depth = 0
        for (i in 0 until xml.size - 1) {
            if (xml[i] == '<'.code.toByte()) when (xml[i + 1].toInt()) { '/'.code -> depth--; '!'.code, '?'.code -> Unit; else -> depth++ }
            else if (xml[i] == '/'.code.toByte() && xml[i + 1] == '>'.code.toByte()) depth--
            if (depth > 500) return true
        }
        return false
    }

    /** Lower case, no accents, trimmed: for comparing names written in any language. */
    fun plain(s: String): String = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").trim()

    /** A short, stable key for a name (a file's layout, an account number): never shown, never sent. */
    fun key(s: String): String = Integer.toHexString(plain(s).hashCode())

    fun cents(v: Double): Long = (v * 100).roundToLong()

    /** Excel's day number (days since 1899-12-30) as an epoch day. */
    fun excelDay(serial: Double): Long = LocalDate.of(1899, 12, 30).plusDays(serial.toLong()).toEpochDay()

    /**
     * A number cell, or text like "1.234,56 €", "-12.75", "1,234.50", "(12.50)", "12,50-", "1'234.50", "12.50 DR".
     * [decimalComma]: what the column uses (true = "12,50"), null = decide from this value.
     */
    fun number(v: Any?, decimalComma: Boolean? = null): Double? = when (v) {
        is Double -> v
        is Float -> v.toDouble()
        is Int -> v.toDouble()
        is Long -> v.toDouble()
        is String -> parseNumber(v, decimalComma)
        else -> null
    }

    private fun parseNumber(raw: String, decimalComma: Boolean?): Double? {
        // Every dash is a minus: banks print the typographic ones too.
        var s = raw.trim().replace(dashes, "-")
        if (s.isEmpty()) return null
        // Dates and times are not amounts.
        if (s.contains('/') || s.contains(':') || Regex("^\\d{1,4}[.\\-]\\d{1,2}[.\\-]\\d{1,4}$").matches(s)) return null
        var negative = false
        // "(12.50)", also with the currency outside: "(12,50) €".
        if (inBrackets.matches(s)) { negative = true; s = s.replace(Regex("[()\\-]"), "") }
        val mark = markAfter.find(s)?.also { s = s.substring(0, it.range.last) }?.groupValues?.get(1)
        val debitMark = mark == "D" || Regex("(?i)(^|[^a-z])(dr|db|debit)([^a-z]|$)").containsMatchIn(s)
        // Letters are allowed only as a currency or a debit/credit mark around the number.
        val noMarks = s.replace(Regex("(?i)R\\$|zł|kč|\\b([a-z]{3}|kr|ft|lei|lv|dr|db|cr|debit|credit)\\b"), "")
        if (Regex("\\p{L}").containsMatchIn(noMarks)) return null
        s = s.replace(Regex("[^0-9.,+\\-]"), "")
        if (s.endsWith("-")) { negative = !negative; s = s.dropLast(1) }
        if (s.startsWith("-")) { negative = !negative; s = s.drop(1) } else if (s.startsWith("+")) s = s.drop(1)
        if (s.isEmpty() || s.none { it.isDigit() } || s.any { it == '-' || it == '+' }) return null
        val lastDot = s.lastIndexOf('.')
        val lastComma = s.lastIndexOf(',')
        val sep: Char? = when {
            lastDot >= 0 && lastComma >= 0 -> if (lastComma > lastDot) ',' else '.'
            decimalComma == true -> if (lastComma >= 0) ',' else null
            decimalComma == false -> if (lastDot >= 0) '.' else null
            lastComma >= 0 -> if (s.count { it == ',' } == 1 && s.length - lastComma - 1 != 3) ',' else null
            lastDot >= 0 -> if (s.count { it == '.' } == 1 && s.length - lastDot - 1 != 3) '.' else null
            else -> null
        }
        val norm = if (sep == null) s.replace(",", "").replace(".", "") else {
            val i = s.lastIndexOf(sep)
            s.substring(0, i).replace(",", "").replace(".", "") + "." + s.substring(i + 1).replace(",", "").replace(".", "")
        }
        val d = norm.toDoubleOrNull() ?: return null
        val signed = if (negative) -d else d
        return if (debitMark && signed > 0) -signed else signed
    }

    private val dashes = Regex("[\\u00AD\\u2010-\\u2015\\u2212\\uFE63\\uFF0D]")
    private val inBrackets = Regex("^[^0-9()]*\\([^()]*[0-9][^()]*\\)[^0-9()]*$")
    /** "12,50 D", "12,50 C": debit or credit. */
    private val markAfter = Regex("[.,][0-9]{2} ?([DC])$")

    /** Does a column write decimals with a comma ("12,50") or a dot ("12.50")? null = can't tell. */
    fun decimalComma(values: List<Any?>): Boolean? {
        var comma = 0
        var dot = 0
        values.forEach { v ->
            val s = (v as? String)?.replace(Regex("[^0-9.,]"), "") ?: return@forEach
            val lc = s.lastIndexOf(',')
            val ld = s.lastIndexOf('.')
            when {
                lc > ld && s.length - lc - 1 in 1..2 -> comma++
                ld > lc && s.length - ld - 1 in 1..2 -> dot++
            }
        }
        return when { comma > dot -> true; dot > comma -> false; else -> null }
    }

    /**
     * Some banks list a fee as its own line right next to the purchase ("Commissioni - <shop>", "Fee - <shop>"):
     * it's folded into that purchase (same day, same shop), so one purchase = one entry.
     */
    private val feeLine = Regex("^(commission[ie]?|commissions?|fees?|tarifa|taxa|frais|geb[uü]hr(?:en)?)\\s*[-:–]\\s*(.+)$", RegexOption.IGNORE_CASE)

    fun foldFees(lines: List<StatementLine>): List<StatementLine> {
        val (fees, others) = lines.partition { feeLine.matches(it.description.trim()) }
        if (fees.isEmpty()) return lines
        val result = others.toMutableList()
        val used = HashSet<Int>()
        val unmatched = ArrayList<StatementLine>()
        fees.forEach { f ->
            val shop = feeLine.find(f.description.trim())!!.groupValues[2].trim()
            // The nearest purchase of that shop on that day that has no fee yet, else any of that shop/day.
            val idx = result.indices.firstOrNull { it !in used && result[it].date == f.date && result[it].description.trim().equals(shop, true) && result[it].amount < 0 }
                ?: result.indices.firstOrNull { result[it].date == f.date && result[it].description.trim().equals(shop, true) }
            if (idx == null) unmatched += f else {
                used += idx
                val p = result[idx]
                result[idx] = p.copy(amount = p.amount + f.amount, fee = p.fee + abs(f.amount))
            }
        }
        return result + unmatched
    }

    fun foldFees(st: Statement): Statement = st.copy(lines = foldFees(st.lines))
}

/** Dates written in the usual ways, in several languages. */
object StatementDates {
    /** "dmy" 20/11/2026, "mdy" 11/20/2026, "ymd" 2026-11-20, "text" 20 novembre 2026 / Nov 20, 2026, "compact" 20261120. */
    val formats = listOf("dmy", "mdy", "ymd", "text", "compact")

    private val numeric = Regex("(\\d{1,4})[/.\\-](\\d{1,2})[/.\\-](\\d{1,4})")
    private val compact = Regex("(?<!\\d)(\\d{4})(\\d{2})(\\d{2})(?!\\d)")
    private val dayFirst = Regex("(\\d{1,2})(?:st|nd|rd|th|º)?[\\s.\\-/]+(?:de\\s+)?([a-z]{3,12})\\.?(?:\\s+de)?[\\s.,\\-/]+(\\d{2,4})")
    private val monthFirst = Regex("([a-z]{3,12})\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?,?\\s+(\\d{4})")

    private val monthNames: Map<String, Int> = buildMap {
        listOf(
            listOf("gennaio", "febbraio", "marzo", "aprile", "maggio", "giugno", "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre"),
            listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december"),
            listOf("janeiro", "fevereiro", "marco", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro"),
            listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"),
            listOf("janvier", "fevrier", "mars", "avril", "mai", "juin", "juillet", "aout", "septembre", "octobre", "novembre", "decembre"),
            listOf("januar", "februar", "marz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember"),
            listOf("januari", "februari", "maart", "april", "mei", "juni", "juli", "augustus", "september", "oktober", "november", "december"),
        ).forEach { names -> names.forEachIndexed { i, n -> put(n, i + 1); if (n.length > 3) putIfAbsent(n.take(3), i + 1) } }
        put("sept", 9); put("juil", 7)
    }

    /** "nov", "Novembro", "sett": the word is a month's name, not just something that starts like one. */
    internal fun monthOf(word: String): Int? = Values.plain(word).trimEnd('.', ',').let { w ->
        if (w.length < 3) null else monthNames[w] ?: monthNames.entries.firstOrNull { w.length >= 4 && it.key.startsWith(w) }?.value
    }
    internal fun isMonth(word: String): Boolean = monthOf(word) != null

    private fun month(word: String): Int? = Values.plain(word).trimEnd('.').let { w -> monthNames[w] ?: monthNames[w.take(4)] ?: monthNames[w.take(3)] }

    private fun year(s: String): Int = s.toInt().let { if (s.length <= 2) (if (it > 79) 1900 + it else 2000 + it) else it }

    private fun day(y: Int, m: Int, d: Int): Long? = runCatching { LocalDate.of(y, m, d).toEpochDay() }.getOrNull()

    /** A date cell in the given format; Excel's own date numbers are understood whatever the format. */
    fun parse(v: Any?, format: String): Long? {
        if (v is Double) return when {
            v in 20_000.0..80_000.0 -> Values.excelDay(v)
            // 20261120 as a number.
            format == "compact" && v in 19_000_101.0..29_991_231.0 && v % 1.0 == 0.0 -> parse(v.toLong().toString(), format)
            else -> null
        }
        val s = Values.plain((v as? String) ?: v?.toString() ?: return null)
        if (s.isEmpty()) return null
        // The date must start the cell ("20/11/2026 14:30" yes; "Card payment of 20/11" no: that's a description).
        fun Regex.atStart(): MatchResult? = find(s)?.takeIf { it.range.first == 0 }
        return when (format) {
            "dmy", "mdy", "ymd" -> numeric.atStart()?.let { m ->
                val (a, b, c) = m.destructured
                when (format) {
                    "ymd" -> if (a.length == 4) day(a.toInt(), b.toInt(), c.toInt()) else null
                    "dmy" -> if (a.length <= 2 && c.length != 3) day(year(c), b.toInt(), a.toInt()) else null
                    else -> if (a.length <= 2 && c.length != 3) day(year(c), a.toInt(), b.toInt()) else null
                }
            }
            "compact" -> compact.atStart()?.let { m -> day(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
            "text" -> dayFirst.atStart()?.let { m -> month(m.groupValues[2])?.let { mo -> day(year(m.groupValues[3]), mo, m.groupValues[1].toInt()) } }
                ?: monthFirst.atStart()?.let { m -> month(m.groupValues[1])?.let { mo -> day(m.groupValues[3].toInt(), mo, m.groupValues[2].toInt()) } }
            else -> null
        }
    }

    /**
     * The format that reads the most values of a column (ties: day first, unless the phone is set to the US);
     * null when no format reads at least 60% of them. [all]: the whole column, looked at when its first days could all be months.
     */
    fun detect(values: List<Any?>, monthFirst: Boolean = Locale.getDefault().country == "US", all: List<Any?> = values): String? {
        val sample = values.filter { it != null && (it !is String || it.isNotBlank()) }.take(60)
        if (sample.isEmpty()) return null
        // Dates written with dots (20.11.2026) are never month-first.
        val dotted = sample.any { it is String && Regex("^\\s*\\d{1,2}\\.\\d{1,2}\\.\\d{2,4}").containsMatchIn(it) }
        val order = if (monthFirst && !dotted) listOf("mdy", "dmy", "ymd", "text", "compact") else formats
        val counts = order.map { f -> f to sample.count { parse(it, f) != null } }
        val best = counts.maxByOrNull { it.second } ?: return null
        if (best.second < sample.size * 0.6) return null
        // Every day so far is 12 or less, so it could be the month: the rest of the column tells.
        val twin = if (best.first == "dmy") "mdy" else if (best.first == "mdy") "dmy" else return best.first
        return if (counts.first { it.first == twin }.second < best.second) best.first else fitting(all, best.first)
    }

    /** [format], unless it's day/month taken for month/day (or the other way round) and leaves out dates the other one reads. */
    fun fitting(values: List<Any?>, format: String): String {
        val twin = when (format) { "dmy" -> "mdy"; "mdy" -> "dmy"; else -> return format }
        if (values.none { parse(it, format) == null && parse(it, twin) != null }) return format
        return if (values.count { parse(it, twin) != null } > values.count { parse(it, format) != null }) twin else format
    }
}
