package app.wallettracker.data.statements

import java.time.LocalDate
import kotlin.math.abs

/**
 * Turns a PDF statement into a table like the one a CSV or Excel file gives: date, description, amounts.
 * A PDF only says "this text goes here", so the table is worked out from what the words are (dates on the
 * left, amounts on the right) and from where they sit on the page. Understood layouts:
 * - one line per movement with its date, the description going on in the lines below;
 * - the day written once, above its movements or only on the first one;
 * - the date under the movement;
 * - the amounts after the description, between the dates and the description, or in the middle of the line (with
 *   columns like "Note" or "Categorie" after them);
 * - money in and money out in one signed column, in two columns, or marked D/C.
 * The balances printed in the statement are used to check the result.
 */
internal object PdfTable {

    fun read(bytes: ByteArray, password: String = "", today: LocalDate = LocalDate.now()): StatementTable = table(PdfText.lines(PdfFile(bytes, password)), today)

    fun table(lines: List<PdfLine>, today: LocalDate = LocalDate.now()): StatementTable {
        if (lines.sumOf { l -> l.words.sumOf { it.text.length } } < 20) throw PdfProblem(PdfProblem.Reason.NO_TEXT)
        val tidied = lines.map(::tidy)
        val plain = Reader(tidied, today).table()
        // "1 234,56€": is the 1 the thousands or a number of its own? The sum of the lines tells, when balances are printed.
        // (If it's right both ways, the same thousands are missing in a movement and in a balance: they're thousands.)
        val joined = tidied.map(::spacedThousands)
        val other = if (joined == tidied) null else Reader(joined, today).table()?.takeIf { it.second == true && (plain?.second != true || movements(it.first) != movements(plain.first)) }
        return (other ?: plain)?.first ?: throw PdfProblem(PdfProblem.Reason.NO_LINES)
    }

    private fun movements(t: StatementTable) = TableImport.apply(t, t.guess).lines.map { it.amount }

    /**
     * "1 234,56€" as one number, and "1 234,56" in a font whose letters are all the same width (a space as wide as a digit),
     * where it may also be two: see [table]. (The ordinary ones are joined in any case, by the reader.)
     */
    private fun spacedThousands(l: PdfLine): PdfLine {
        val out = ArrayList<PdfWord>()
        l.words.forEach { x ->
            val p = out.lastOrNull()
            val gap = if (p == null) 0.0 else x.x0 - p.x1
            fun digit(w: PdfWord) = abs(gap - (w.x1 - w.x0) / w.text.length) < 0.06 * x.size
            if (p != null && upToThreeDigits.matches(p.text) && (threeDigits.matches(x.text) || threeDigitsCurrency.matches(x.text)) && (gap < 0.35 * x.size || digit(p) && digit(x)) &&
                out.getOrNull(out.size - 2)?.let { p.x0 - it.x1 > 0.7 * p.size } != false
            ) out[out.size - 1] = PdfWord(p.text + x.text, p.x0, x.x1, p.y, p.size)
            else out += x
        }
        return if (out.size == l.words.size) l else l.copy(words = out)
    }

    /**
     * A sign stuck to the currency ("-R$ 20,00") becomes a word of its own, as in "- R$ 20,00"; and the hyphens some
     * programs write instead of a minus become one, when they stand by a number or a currency.
     */
    private fun tidy(l: PdfLine): PdfLine {
        if (l.words.none { signedCurrency.matches(it.text) || hyphens.containsMatchIn(it.text) }) return l
        val words = l.words.map { w -> w.copy(text = w.text.replace(hyphens, "-")) }
        return l.copy(words = words.flatMapIndexed { i, w ->
            val m = signedCurrency.matchEntire(w.text)
            if (m == null || words.getOrNull(i + 1)?.let { money.matches(it.text) || upToThreeDigits.matches(it.text) } != true) listOf(w)
            else {
                val cut = w.x0 + (w.x1 - w.x0) / w.text.length
                listOf(w.copy(text = m.groupValues[1], x1 = cut), w.copy(text = m.groupValues[2], x0 = cut))
            }
        })
    }

    // ---------------------------------------------------------------- what a word can be

    private const val SIGN = "[+\\-−–]"
    private const val CURRENCY = "(?:R\\$|US\\$|[€$£¥]|EUR|EURO|USD|GBP|BRL|CHF|SEK|NOK|DKK|PLN|CZK|RON|CAD|AUD|JPY)"
    private val money = Regex("^($SIGN)?($CURRENCY)?($SIGN)?(\\()?(\\d{1,3}(?:[.,'’]\\d{3})+|\\d+)([.,])(\\d{2})\\)?($CURRENCY)?($SIGN|D|C|DR|CR|DB)?$", RegexOption.IGNORE_CASE)
    private val currencyWord = Regex("^$CURRENCY$", RegexOption.IGNORE_CASE)
    private val signedCurrency = Regex("^($SIGN)($CURRENCY)$", RegexOption.IGNORE_CASE)
    private val hyphens = Regex("^[\\u00AD\\u2010\\u2011](?=\\d|$CURRENCY)|(?<=\\d)[\\u00AD\\u2010\\u2011]$", RegexOption.IGNORE_CASE)
    private val signWord = Regex("^$SIGN$")
    private val markWord = Regex("^(D|C|DR|CR|DB|S|H|$SIGN)$")

    /** A number with two decimals, as printed. [sign]: -1, 1 or 0 (nothing printed). */
    private class Money(val digits: String, val sign: Int, val x0: Double, val x1: Double) {
        fun text(s: Int = sign) = (if (s < 0) "-" else "") + digits
        val value: Long get() = Values.cents(Values.number(digits) ?: 0.0)
    }

    /** A date as printed; [short] = without the year (10/11, 10 NOV), which is added later. */
    private class DateText(val raw: String, val short: Boolean, val words: Int, val x0: Double, val x1: Double)

    private val fullNumeric = Regex("^(\\d{1,2}[/.\\-]\\d{1,2}[/.\\-](\\d{4}|\\d{2})|\\d{4}[/.\\-]\\d{2}[/.\\-]\\d{2})$")
    private val shortNumeric = Regex("^(\\d{1,2})[/.\\-](\\d{1,2})\\.?$")
    private val dayMonthYear = Regex("^(\\d{1,2})(?:st|nd|rd|th|º|°|\\.)?[ /\\-]?(?:de )?([\\p{L}]{3,12})\\.?,?[ /\\-]?(?:de )?(\\d{4})$", RegexOption.IGNORE_CASE)
    private val gluedYear2 = Regex("^(\\d{1,2})[/\\-]([\\p{L}]{3,12})[/\\-](\\d{2})$", RegexOption.IGNORE_CASE)
    private val monthDayYear = Regex("^([\\p{L}]{3,12})\\.? (\\d{1,2})(?:st|nd|rd|th)?,? (\\d{4})$", RegexOption.IGNORE_CASE)
    private val dayMonth = Regex("^(\\d{1,2})(?:st|nd|rd|th|º|°|\\.)?[ /\\-]?(?:de )?([\\p{L}]{3,12})\\.?$", RegexOption.IGNORE_CASE)
    private val monthDay = Regex("^([\\p{L}]{3,12})\\.? (\\d{1,2})(?:st|nd|rd|th)?$", RegexOption.IGNORE_CASE)
    private val upToThreeDigits = Regex("^$SIGN?\\d{1,3}$")
    private val threeDigits = Regex("^\\d{3}([.,]\\d{2})?$SIGN?$")
    private val threeDigitsCurrency = Regex("^\\d{3}[.,]\\d{2}$CURRENCY$SIGN?$", RegexOption.IGNORE_CASE)

    private val dayAndMonth = Regex("^(\\d{1,2})([/.\\-])(\\d{1,2})([/.\\-]\\d{2,4})?$")
    /** "03.11": as good a day as an amount. */
    private val dottedDay = Regex("^(0?[1-9]|[12]\\d|3[01])\\.(0[1-9]|1[0-2])$")
    internal val dateInText = Regex("\\b\\d{1,2}[/.\\-]\\d{1,2}([/.\\-]\\d{2,4})?\\b")
    private val overdrawn = Regex("\\ba (vostro|vs\\.?|suo) debito\\b")
    private val datedTotal = Regex("^totale? (de |di )?(entradas|saidas|entrate|uscite|movimenti|accrediti|addebiti)$")
    private val clock = Regex("^\\d{1,2}[:.]\\d{2}([:.]\\d{2})?$")

    private fun month(w: String) = StatementDates.isMonth(w)
    private fun dayOk(s: String) = s.toInt() in 1..31

    /** The date the words start with (up to five words: "20 de novembro de 2026"). */
    private fun dateAt(words: List<PdfWord>, from: Int): DateText? {
        for (k in minOf(5, words.size - from) downTo 1) {
            val w = words.subList(from, from + k)
            val t = w.joinToString(" ") { it.text }
            val found: Pair<String, Boolean>? = when {
                k == 1 && fullNumeric.matches(t) -> t to false
                dayMonthYear.matchEntire(t)?.let { dayOk(it.groupValues[1]) && month(it.groupValues[2]) } == true -> dayMonthYear.matchEntire(t)!!.let { "${it.groupValues[1]} ${it.groupValues[2]} ${it.groupValues[3]}" } to false
                k == 1 && gluedYear2.matchEntire(t)?.let { month(it.groupValues[2]) } == true -> t to false
                monthDayYear.matchEntire(t)?.let { dayOk(it.groupValues[2]) && month(it.groupValues[1]) } == true -> t to false
                k == 1 && shortNumeric.matchEntire(t)?.let { m -> val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt(); minOf(a, b) in 1..12 && maxOf(a, b) in 1..31 } == true -> t.trimEnd('.') to true
                k <= 3 && dayMonth.matchEntire(t)?.let { dayOk(it.groupValues[1]) && month(it.groupValues[2]) } == true -> dayMonth.matchEntire(t)!!.let { "${it.groupValues[1]} ${it.groupValues[2]}" } to true
                k == 2 && monthDay.matchEntire(t)?.let { dayOk(it.groupValues[2]) && month(it.groupValues[1]) } == true -> t to true
                else -> null
            }
            if (found != null) return DateText(found.first, found.second, k, w.first().x0, w.last().x1)
        }
        return null
    }

    // ---------------------------------------------------------------- balances and totals

    internal val opening = Regex(
        "\\b(saldo|solde|balance)( contabile| liquido| contable)? (iniziale|precedente|di apertura|inicial|anterior|de abertura|de apertura|initial|precedent)\\b|" +
            "\\b(opening|previous|beginning|starting) balance\\b|\\bbalance brought forward\\b|\\bancien solde\\b|\\banfangssaldo\\b|\\balter (konto|saldo)stand\\b|\\balter saldo\\b|\\b(begin|vorig )saldo\\b",
    )
    internal val closing = Regex(
        "\\b(saldo|solde|balance)( contabile| liquido| contable)? (finale|final|di chiusura|attuale|atual|actual|actuel|de cierre|de fechamento)\\b|" +
            "\\b(closing|ending|new|current) balance\\b|\\bbalance carried forward\\b|\\bnouveau solde\\b|\\bendsaldo\\b|\\bneuer (konto|saldo)stand\\b|\\bneuer saldo\\b|\\b(eind|nieuw )saldo\\b",
    )
    /** New Balance, the shoes, and not the new balance: another word follows that isn't about a day or an amount. */
    private val shop = Regex("^new balance (?!(on|as|at|of|is|in|for|from|after|before|due|carried|brought|forward|eur|euro|usd|gbp|chf|brl)\\b)\\p{L}{3,}")
    private val datedBalance = Regex("^(saldo|solde|balance|kontostand)( contabile| liquido| contable)?( al| em| in data| a| au| on| as of| am| vom| op)? *:?$")
    internal val anyBalance = Regex("^(saldo|solde|balance|kontostand)( contabile| disponibile| disponivel| disponible| liquido| contable| parziale| progressivo| available)?( do dia| del giorno| del dia| del periodo| em conta)?( al| em| in data| a| au| on| as of| am)?[ :]*$")
    private val total = Regex("^(sub ?)?(totale?s?|totais|totaux|summe|riporto|a riportare|transporte|report|resumo|riepilogo|summary)\\b")
    private val moneyIn = Regex("^(totale? (de |di |delle )?)?(entradas|entrate|accrediti|depositos|deposits( and( other)? credits)?|money in|credits|recebidos|creditos)$")
    private val moneyOut = Regex("^(totale? (de |di |delle )?)?(saidas|uscite|addebiti|saques|withdrawals( and( other)? debits)?|money out|debits|purchases|debitos|pagamentos)$")

    // ---------------------------------------------------------------- one line, taken apart

    /** What a line holds: maybe a date at the start, text, amounts at the end. */
    private class Parts(val line: PdfLine, val date: DateText?, val value: DateText?, val text: List<PdfWord>, val money: List<Money>) {
        val plain: String = Values.plain(text.joinToString(" ") { it.text }).trimEnd(':', ' ')
    }

    private class Row(val date: DateText, var value: DateText?, var text: List<PdfWord>, var money: List<Money>, val page: Int, val inherited: Boolean, var sign: Int, var lastY: Double, val size: Double) {
        var extra = 0
        /** Where its first line is. */
        var top = lastY
    }

    private enum class Place { START, MIDDLE, END }

    private class Column(val x0: Double, val x1: Double, var name: String = "")

    private class Reader(val lines: List<PdfLine>, val today: LocalDate) {
        private val comma: Boolean // "12,50" (true) or "12.50"
        private var openingBalance: Money? = null
        private var closingBalance: Money? = null
        /** The day printed with it ("Saldo finale al 30/11/2026"). */
        private var closingDay: Long? = null
        private val monthFirst: Boolean

        /** Where the amounts are: at the end of the line, right after the dates, or between two pieces of text. */
        private var place = Place.END
        private val amountsFirst: Boolean get() = place == Place.START
        /** [Place.MIDDLE]: the right edges of the amounts in the dated lines (their columns). */
        private var edges: List<Double> = emptyList()

        init {
            val amounts = lines.flatMap { l -> l.words.mapNotNull { money.matchEntire(it.text) } }
            // Days written with a dot ("03.11") say nothing, if there's anything else to go by.
            val seps = (amounts.filter { !dottedDay.matches(it.value) }.ifEmpty { amounts }).map { it.groupValues[6] }
            comma = seps.count { it == "," } >= seps.count { it == "." }
            val numeric = lines.flatMap { l -> l.words.mapNotNull { w -> dayAndMonth.matchEntire(w.text)?.groupValues } }
            // "4.50" isn't the 50th of April. Where amounts are in dollars, or the file doesn't say, the month may still come first.
            val dotted = currency().let { it == null || it == "USD" }
            monthFirst = numeric.any { (dotted || it[2] != ".") && it[3].toInt() > 12 && it[1].toInt() <= 12 } && numeric.none { it[1].toInt() > 12 && it[3].toInt() <= 12 }
        }

        private fun amountAt(words: List<PdfWord>, i: Int): Money? {
            val g = money.matchEntire(words[i].text)?.groupValues ?: return null
            if ((g[6] == ",") != comma) return null
            val marks = listOf(g[1], g[3], g[9].uppercase())
            val sign = when {
                g[4].isNotEmpty() || marks.any { it in listOf("-", "−", "–", "D", "DR", "DB") } -> -1
                marks.any { it in listOf("+", "C", "CR") } -> 1
                else -> 0
            }
            return Money(g[5] + g[6] + g[7], sign, words[i].x0, words[i].x1)
        }

        /** Takes a line apart. [dateX]: where the dates of this statement start (null = not known yet). */
        private fun parts(l: PdfLine, shortDates: Boolean, dateX: Double?): Parts {
            val w = joined(l.words)
            var from = 0
            var date = dateAt(w, 0)
            // A line number or a day of the week in front of the date.
            if (date == null && w.size > 1 && (w[0].text.all { it.isDigit() } || w[0].text.trimEnd('.', ',').let { t -> t.length in 2..9 && t.all { it.isLetter() } })) {
                dateAt(w, 1)?.takeIf { !it.short }?.let { date = it; from = 1 }
            }
            if (date != null && (date!!.short && !shortDates || dateX != null && abs(date!!.x0 - dateX) > 2.5 * l.size)) { date = null; from = 0 }
            var value: DateText? = null
            if (date != null) {
                from += date!!.words
                if (from < w.size && clock.matches(w[from].text) && ':' in w[from].text) from++
                dateAt(w, from)?.takeIf { it.short == date!!.short || !it.short }?.let { value = it; from += it.words }
            }
            if (place == Place.START) return amountsBefore(l, w, date, value, from)
            if (place == Place.MIDDLE) return amountsInside(l, w, date, value, from)
            // From the right: amounts, with their signs, currencies and D/C marks.
            val found = ArrayList<Money>()
            var i = w.size - 1
            while (i >= from) {
                val t = w[i].text
                var end = i
                var mark = 0
                if (i > from && markWord.matches(t)) {
                    val left = i - 1
                    val target = if (currencyWord.matches(w[left].text) && left > from) left - 1 else left
                    if (target >= from && amountAt(w, target) != null && w[i].x0 - w[left].x1 < 1.5 * l.size) {
                        mark = if (t in listOf("-", "−", "–", "D", "DR", "DB", "S")) -1 else 1
                        end = left
                    }
                }
                if (end >= from && currencyWord.matches(w[end].text) && end > from && amountAt(w, end - 1) != null) end--
                val m = if (end >= from) amountAt(w, end) else null
                if (m == null) {
                    // A second date between the text and the amounts (the value date).
                    val d = (1..5).firstNotNullOfOrNull { k -> if (i - k + 1 > from) dateAt(w, i - k + 1)?.takeIf { it.words == k } else null }
                    if (date != null && value == null && found.isNotEmpty() && d != null && d.short == date!!.short) { value = d; i -= d.words; continue }
                    break
                }
                var start = end
                var sign = if (mark != 0) mark else m.sign
                if (start > from && currencyWord.matches(w[start - 1].text)) start--
                if (start > from && signWord.matches(w[start - 1].text) && (start < 2 || w[start].x0 - w[start - 1].x1 < 1.2 * l.size)) { start--; if (sign == 0) sign = if (w[start].text == "+") 1 else -1 }
                if (start > from && currencyWord.matches(w[start - 1].text) && start < end) start--
                // "Withdrawal 100,00      -100,00": an amount right after a word belongs to the text.
                if (found.isNotEmpty() && start > from && w[start].x0 - w[start - 1].x1 < 0.7 * l.size && amountAt(w, start - 1) == null && dateAt(w, start - 1) == null) break
                found += Money(m.digits, sign, w[end].x0, w[end].x1)
                i = start - 1
            }
            return Parts(l, date, value, if (i >= from) w.subList(from, i + 1) else emptyList(), found.asReversed().toList())
        }

        /** The amounts right after the dates (or at the start of the line), then the description. */
        private fun amountsBefore(l: PdfLine, w: List<PdfWord>, date: DateText?, value: DateText?, start: Int): Parts {
            val found = ArrayList<Money>()
            var i = start
            while (i < w.size) {
                var k = i
                var sign = 0
                while (k < w.size && (signWord.matches(w[k].text) || currencyWord.matches(w[k].text))) { if (signWord.matches(w[k].text)) sign = if (w[k].text == "+") 1 else -1; k++ }
                val m = if (k < w.size) amountAt(w, k) else null
                if (m == null) break
                k++
                while (k < w.size && w[k].x0 - w[k - 1].x1 < 0.6 * l.size && (currencyWord.matches(w[k].text) || markWord.matches(w[k].text))) {
                    if (markWord.matches(w[k].text)) sign = if (w[k].text in listOf("-", "−", "–", "D", "DR", "DB", "S")) -1 else 1
                    k++
                }
                found += Money(m.digits, if (sign != 0) sign else m.sign, m.x0, m.x1)
                i = k
            }
            return Parts(l, date, value, w.subList(i, w.size), found)
        }

        /** Amounts standing in their own columns inside the line; everything else is text, before and after them. */
        private fun amountsInside(l: PdfLine, w: List<PdfWord>, date: DateText?, value: DateText?, start: Int): Parts {
            val found = ArrayList<Money>()
            val text = ArrayList<PdfWord>()
            var i = start
            while (i < w.size) {
                val m = if (alone(w, i, start, l.size) && edges.any { abs(it - w[i].x1) < 0.8 * l.size }) amountAt(w, i) else null
                if (m == null) { text += w[i++]; continue }
                var sign = m.sign
                // A sign or a currency on its own, before or after the number, belongs to it.
                while (text.isNotEmpty() && w[i].x0 - text.last().x1 < 1.2 * l.size && (signWord.matches(text.last().text) || currencyWord.matches(text.last().text))) {
                    val x = text.removeAt(text.size - 1)
                    if (sign == 0 && signWord.matches(x.text)) sign = if (x.text == "+") 1 else -1
                }
                i++
                while (i < w.size && w[i].x0 - w[i - 1].x1 < 0.6 * l.size && (currencyWord.matches(w[i].text) || markWord.matches(w[i].text))) {
                    if (markWord.matches(w[i].text)) sign = if (w[i].text in listOf("-", "−", "–", "D", "DR", "DB", "S")) -1 else 1
                    i++
                }
                found += Money(m.digits, sign, m.x0, m.x1)
            }
            return Parts(l, date, value, text, found)
        }

        /**
         * An amount with room before it: in a column of its own, not a number inside a sentence. (What follows it may be
         * very close: some banks leave a point or two before the next column.)
         */
        private fun alone(w: List<PdfWord>, i: Int, start: Int, size: Double): Boolean {
            if (amountAt(w, i) == null) return false
            fun attached(x: PdfWord) = signWord.matches(x.text) || currencyWord.matches(x.text)
            var a = i
            while (a > start && attached(w[a - 1]) && w[a].x0 - w[a - 1].x1 < 1.2 * size) a--
            return a == start || w[a].x0 - w[a - 1].x1 > 0.6 * size
        }

        /** Where most dated lines have their amounts. */
        private fun findPlace(): Place {
            val seen = HashMap<Place, Int>()
            val inside = ArrayList<Double>()
            fun letters(w: List<PdfWord>) = w.any { x -> x.text.count { it.isLetter() } > 3 }
            lines.forEach { l ->
                val w = joined(l.words)
                var i = dateAt(w, 0)?.words ?: return@forEach
                dateAt(w, i)?.let { i += it.words }
                val start = i
                while (i < w.size && (signWord.matches(w[i].text) || currencyWord.matches(w[i].text))) i++
                val last = (start until w.size).filter { alone(w, it, start, l.size) }
                val at = when {
                    i < w.size && amountAt(w, i) != null && letters(w.drop(i + 1)) -> Place.START
                    last.isNotEmpty() && letters(w.subList(start, last.first())) && letters(w.drop(last.last() + 1)) -> { last.forEach { inside += w[it].x1 }; Place.MIDDLE }
                    (start until w.size).any { amountAt(w, it) != null } -> Place.END
                    else -> return@forEach
                }
                seen.merge(at, 1, Int::plus)
            }
            edges = inside
            return seen.maxByOrNull { it.value }?.key ?: Place.END
        }

        /** "1 234,56": thousands written with a space are one number. */
        private fun joined(w: List<PdfWord>): List<PdfWord> {

            val out = ArrayList<PdfWord>()
            w.forEach { x ->
                val p = out.lastOrNull()
                if (p != null && upToThreeDigits.matches(p.text) && threeDigits.matches(x.text) && x.x0 - p.x1 < 0.35 * x.size && out.getOrNull(out.size - 2)?.let { p.x0 - it.x1 > 0.7 * p.size } != false) {
                    out[out.size - 1] = PdfWord(p.text + x.text, p.x0, x.x1, p.y, p.size)
                } else out += x
            }
            return out
        }

        // ------------------------------------------------------------ the balances

        private fun balances(): List<Pair<Long, Money>> {
            val dated = ArrayList<Pair<Long, Money>>()
            lines.forEachIndexed { n, l ->
                val w = l.words
                // Groups of words that belong together (a label, an amount).
                var i = 0
                while (i < w.size) {
                    var j = i
                    if (amountAt(w, i) == null) while (j + 1 < w.size && w[j + 1].x0 - w[j].x1 < 0.8 * l.size && amountAt(w, j + 1) == null) j++
                    val label = Values.plain(w.subList(i, j + 1).joinToString(" ") { it.text })
                    val isOpen = opening.containsMatchIn(label)
                    val isClose = closing.containsMatchIn(label) && !shop.containsMatchIn(label)
                    val date = if (!isOpen && !isClose && label.startsWith("saldo") || label.startsWith("balance") || label.startsWith("kontostand") || label.startsWith("solde")) {
                        (i + 1..j).firstNotNullOfOrNull { k -> dateAt(w.subList(0, j + 1), k)?.takeIf { !it.short && datedBalance.matches(Values.plain(w.subList(i, k).joinToString(" ") { it.text })) } }
                    } else null
                    if (isOpen || isClose || date != null) {
                        val same = (j + 1 until w.size).firstNotNullOfOrNull { k -> signed(w, k) } ?: if (amountsFirst) (i - 1 downTo 0).firstNotNullOfOrNull { k -> signed(w, k) } else null
                        val x0 = w[i].x0; val x1 = w[j].x1
                        val below = if (same != null) null else lines.drop(n + 1).takeWhile { it.page == l.page && it.y - l.y < 3.5 * l.size }.firstNotNullOfOrNull { b ->
                            b.words.indices.filter { b.words[it].x1 > x0 - l.size && b.words[it].x0 < x1 + l.size }.firstNotNullOfOrNull { signed(b.words, it) }
                        }
                        (same ?: below)?.let { x ->
                            // "Saldo finale a vostro debito": the account is overdrawn.
                            val m = if (x.sign == 0 && overdrawn.containsMatchIn(label)) Money(x.digits, -1, x.x0, x.x1) else x
                            if (isOpen) { if (openingBalance == null) openingBalance = m }
                            else if (isClose) {
                                closingBalance = m
                                closingDay = (i..j).firstNotNullOfOrNull { k -> dateAt(w.subList(0, j + 1), k)?.takeIf { !it.short } }?.let { StatementDates.parse(it.raw, format(it.raw)) }
                            }
                            else StatementDates.parse(date!!.raw, format(date.raw))?.let { dated += it to m }
                        }
                    }
                    i = j + 1
                }
            }
            return dated
        }

        /** The amount at [k] with a sign or a debit mark written next to it. */
        private fun signed(w: List<PdfWord>, k: Int): Money? {
            val m = amountAt(w, k) ?: return null
            if (m.sign != 0) return m
            val before = w.getOrNull(k - 1)?.text?.let { if (currencyWord.matches(it)) w.getOrNull(k - 2)?.text else it }
            val after = w.getOrNull(k + 1)?.text?.let { if (currencyWord.matches(it)) w.getOrNull(k + 2)?.text else it }
            val minus = listOf("-", "−", "–")
            return if (before in minus || after in minus || after in listOf("D", "DR", "DB")) Money(m.digits, -1, m.x0, m.x1) else m
        }

        private fun format(raw: String): String = StatementDates.detect(listOf(raw), monthFirst) ?: "dmy"

        // ------------------------------------------------------------ the movements

        /** The table, and whether its movements add up to the printed balances (null = nothing to compare with); null = no movements. */
        fun table(): Pair<StatementTable, Boolean?>? {
            place = findPlace()
            val dated = balances()
            // Do the lines start with full dates or with dates without the year?
            val full = lines.map { parts(it, false, null) }
            val loose = lines.map { parts(it, true, null) }
            val shortDates = loose.count { it.date != null && it.money.isNotEmpty() } > full.count { it.date != null && it.money.isNotEmpty() } * 1.5 ||
                full.none { it.date != null }
            val first = if (shortDates) loose else full
            val rowsWithDate = first.filter { it.date != null && (it.money.isNotEmpty() || first.none { p -> p.date != null && p.money.isNotEmpty() && !label(p, true) }) && !label(it, true) }.ifEmpty { first.filter { it.date != null } }
            if (rowsWithDate.isEmpty()) return null
            val dateX = common(rowsWithDate.map { it.date!!.x0 })
            val parts = lines.map { parts(it, shortDates, dateX) }

            val withBoth = parts.count { it.date != null && it.money.isNotEmpty() && !label(it, true) }
            val onlyMoney = parts.withIndex().filter { (_, p) -> p.date == null && p.money.isNotEmpty() && p.text.isNotEmpty() && !label(p, false) }
            val under = onlyMoney.count { (i, p) -> parts.getOrNull(i + 1)?.let { it.date != null && it.money.isEmpty() && it.line.page == p.line.page && it.line.y - p.line.y < 2.5 * p.line.size } == true }
            val headings = withBoth < 0.3 * onlyMoney.size
            val dateUnder = headings && under >= 0.6 * onlyMoney.size && under > 0

            val all = if (dateUnder) datesUnder(parts) else datesBefore(parts, headings)
            val complete = all.filter { it.money.isNotEmpty() }
            if (complete.isEmpty()) return null
            val built = build(complete, parts, dated)
            // Lines that took the day from the line above: kept unless the printed balances say otherwise.
            if (built.second == false && complete.any { it.inherited } && complete.any { !it.inherited }) {
                build(complete.filter { !it.inherited }, parts, dated).takeIf { it.second == true }?.let { return it }
            }
            return built
        }

        private fun common(xs: List<Double>): Double = xs.maxByOrNull { x -> xs.count { abs(it - x) < 4 } } ?: 0.0

        /** Not a movement: a balance, a total, a heading. */
        private fun label(p: Parts, hasDate: Boolean): Boolean {
            val t = p.plain
            if (shop.containsMatchIn(t)) return false
            if (opening.find(t)?.range?.first == 0 || closing.find(t)?.range?.first == 0) return true
            val undated = t.replace(dateInText, "").replace(Regex(" +"), " ").trim()
            if (anyBalance.matches(undated)) return true
            if (moneyIn.matches(t) || moneyOut.matches(t)) return true
            return if (hasDate) datedTotal.matches(t) else total.containsMatchIn(t)
        }

        private fun datesBefore(parts: List<Parts>, headings: Boolean): List<Row> {
            val rows = ArrayList<Row>()
            val own = parts.filter { if (headings) it.date == null && it.money.isNotEmpty() && it.text.isNotEmpty() && !label(it, false) else it.date != null && it.money.isNotEmpty() && it.text.isNotEmpty() }
            val textX = common(own.map { it.text.first().x0 })
            val moneyX = own.flatMap { it.money }.map { it.x1 }
            var cur: Row? = null
            var day: DateText? = null
            var open = false
            var section = 0
            parts.forEachIndexed { i, p ->
                val l = p.line
                val next = parts.getOrNull(i + 1)?.takeIf { it.line.page == l.page }
                when {
                    moneyIn.matches(p.plain) && (p.date == null || headings) -> { section = 1; cur = null; if (p.date != null) { day = p.date; open = true } }
                    moneyOut.matches(p.plain) && (p.date == null || headings) -> { section = -1; cur = null; if (p.date != null) { day = p.date; open = true } }
                    p.money.isNotEmpty() && label(p, p.date != null) -> { cur = null; if (headings && p.date != null) { day = p.date; open = true } else if (!headings) open = opening.containsMatchIn(p.plain) }
                    p.date != null -> {
                        day = p.date; open = true
                        val row = Row(p.date, p.value, p.text, p.money, l.page, false, section, l.y, l.size)
                        // A description on several lines with the date in the middle: its first line is above.
                        rows += row; cur = row
                        pending?.let { (t, y) -> if (l.y - y < 2.0 * l.size) row.text = t + row.text }
                    }
                    p.money.isNotEmpty() && cur != null && cur!!.money.isEmpty() && l.page == cur!!.page && l.y - cur!!.lastY < 2.6 * l.size -> {
                        val c = cur!!
                        c.money = p.money; c.text = c.text + p.text; c.lastY = l.y; if (c.sign == 0) c.sign = section
                    }
                    p.money.isNotEmpty() && open && day != null && p.text.isNotEmpty() && abs(p.text.first().x0 - textX) < 2 * l.size && p.money.all { m -> moneyX.any { abs(it - m.x1) < 0.8 * l.size } } -> {
                        val row = Row(day!!, null, p.text, p.money, l.page, true, section, l.y, l.size)
                        rows += row; cur = row
                        pending?.let { (t, y) -> if (l.y - y < 2.0 * l.size) row.text = t + row.text }
                    }
                    else -> {
                        val c = cur
                        val all = l.words
                        val here = all.first().x0 >= minOf(textX, own.minOfOrNull { it.text.first().x0 } ?: textX) - 1.2 * l.size
                        val gapNext = next?.takeIf { it.date != null || it.money.isNotEmpty() }?.let { it.line.y - l.y }
                        val gapBefore = if (c != null && c.page == l.page) l.y - c.lastY else null
                        // Nearer to the movement below than to the one above: it's the start of the one below.
                        if (here && gapNext != null && gapNext < 2.0 * l.size && (gapBefore == null || gapNext < 0.75 * gapBefore) && !label(p, false) && (next?.text?.isEmpty() == true || c != null && c.extra > 0 || gapNext < 1.0 * l.size)) {
                            pending = all to l.y
                            return@forEachIndexed
                        }
                        if (here && c != null && gapBefore != null && gapBefore < 2.2 * l.size && c.extra < 14) {
                            c.text = c.text + all; c.lastY = l.y; c.extra++
                        } else if (c != null) cur = null
                    }
                }
                pending = null
            }
            return rows
        }

        private var pending: Pair<List<PdfWord>, Double>? = null

        /** "Card payment …  -10,00" with "20 November 2026 …" on the line below. */
        private fun datesUnder(parts: List<Parts>): List<Row> {
            val rows = ArrayList<Row>()
            var i = 0
            while (i < parts.size) {
                val p = parts[i]
                if (p.date == null && p.money.isNotEmpty() && p.text.isNotEmpty() && !label(p, false)) {
                    var text = p.text
                    var j = i + 1
                    var y = p.line.y
                    while (j < parts.size && parts[j].money.isEmpty() && parts[j].line.page == p.line.page && parts[j].line.y - y < 2.5 * p.line.size) {
                        val q = parts[j]
                        text = text + q.text
                        y = q.line.y
                        if (q.date != null) { rows += Row(q.date, null, text, p.money, p.line.page, false, 0, y, p.line.size).also { it.top = p.line.y }; break }
                        j++
                    }
                }
                i++
            }
            return rows
        }

        // ------------------------------------------------------------ columns and names

        /** The table, and whether its movements add up to the printed balances (null = nothing to compare with). */
        private fun build(rows: List<Row>, parts: List<Parts>, dated: List<Pair<Long, Money>>): Pair<StatementTable, Boolean?> {
            val size = rows.map { it.size }.average()
            val columns = moneyColumns(rows, size)
            val hasValue = rows.count { it.value != null } >= rows.size * 0.5
            val textX = textColumns(rows, size)
            val names = names(rows, parts, columns, textX, hasValue, size)
            val textAt = if (hasValue) 2 else 1
            val fixed = textAt + textX.size
            val n = fixed + names.money.size

            val cells = rows.map { r ->
                val money = arrayOfNulls<Money>(names.money.size)
                r.money.forEach { m -> val k = names.money.indices.minByOrNull { distance(m, names.money[it]) }!!; money[k] = m }
                money
            }
            val roles = roles(names.money, cells)
            val signs = signs(rows, cells, roles)
            // The first movement's line: what is above it speaks of the whole statement.
            val top = parts.indexOfFirst { it.line.page == rows.first().page && it.line.y >= rows.first().top - 0.1 }.coerceAtLeast(0)
            val dates = years(rows.map { it.date }, top)
            val values = if (hasValue) years(rows.map { it.value ?: it.date }, top) else emptyList()

            // The balances: printed with their names, or as "balance on <day>".
            val days = dates.map { StatementDates.parse(it, StatementDates.detect(dates, monthFirst) ?: "dmy") }.filterNotNull()
            if (days.isNotEmpty()) {
                if (closingBalance == null) dated.filter { it.first >= days.max() }.maxByOrNull { it.first }?.let { closingBalance = it.second; closingDay = it.first }
                if (openingBalance == null) openingBalance = dated.filter { it.first <= days.min() && it.second !== closingBalance }.minByOrNull { it.first }?.second
            }
            fun signed(m: Money) = m.value * (if (m.sign < 0) -1 else 1)
            fun effect(i: Int, r: Roles, s: List<Int>) = r.amounts.sumOf { k -> (cells[i][k]?.value ?: 0L) * (if (r.amount != null) s[i] else if (k == r.credit) 1 else -1) }
            // Not printed, but every movement has its running balance: the oldest one tells where the statement started.
            fun start(r: Roles, s: List<Int>): Long? = openingBalance?.let(::signed) ?: r.balance?.takeIf { b -> rows.size > 1 && days.size == rows.size && cells.all { it[b] != null } }?.let { b ->
                val i = if (days.first() > days.last()) rows.size - 1 else 0
                signed(cells[i][b]!!) - effect(i, r, s)
            }
            fun fits(r: Roles, s: List<Int>): Boolean? = start(r, s)?.let { o -> closingBalance?.let { c -> cells.indices.sumOf { effect(it, r, s) } == signed(c) - o } }
            // Money in and out told apart only by a guess: the other way round, when that's what fits the balances.
            val ways = ArrayList<Pair<Roles, List<Int>>>().apply {
                add(roles to signs)
                if (roles.guessed) add(roles.swapped() to signs)
                if (roles.amount != null && cells.none { (it[roles.amount]?.sign ?: 0) != 0 }) add(roles to signs.map { -it })
            }
            val (finalRoles, finalSigns) = ways.firstOrNull { (r, s) -> fits(r, s) == true } ?: ways.first()
            // "TOTALE 1.000,00 -58,20" under the lines: when it's what was read, no line is missing, and the balance the
            // lines start from is worked out (some banks print an opening balance that isn't the one before their first line).
            val moneyInRead = cells.indices.sumOf { maxOf(0L, effect(it, finalRoles, finalSigns)) }
            val moneyOutRead = cells.indices.sumOf { minOf(0L, effect(it, finalRoles, finalSigns)) }
            val complete = parts.any { p ->
                total.containsMatchIn(Values.plain(p.line.text)) && p.line.words.indices.mapNotNull { amountAt(p.line.words, it)?.value }.let { v ->
                    v.isNotEmpty() && (if (v.size == 1) v[0] == abs(moneyInRead + moneyOutRead) && rows.size > 1 else moneyInRead in v && -moneyOutRead in v)
                }
            }
            val closingValue = closingBalance?.let(::signed)
            val counted = if (complete && closingValue != null) closingValue - moneyInRead - moneyOutRead else start(finalRoles, finalSigns)
            val start = counted?.let { Money(plainAmount(abs(it)), if (it < 0) -1 else 1, 0.0, 0.0) }

            val data = rows.indices.map { i ->
                ArrayList<Any?>(n).apply {
                    add(dates[i]); if (hasValue) add(values[i])
                    textX.indices.forEach { k -> add(rows[i].text.filter { w -> textX.indexOfLast { w.x0 > it - 0.3 * size }.coerceAtLeast(0) == k }.joinToString(" ") { it.text }) }
                    cells[i].forEachIndexed { k, m -> add(m?.text(if (k == finalRoles.amount) finalSigns[i] else if (k == finalRoles.balance) m.sign else 0)) }
                }
            }
            val header = ArrayList<Any?>(n).apply { add(names.date); if (hasValue) add(names.value); addAll(names.text); addAll(names.money.map { it.name }) }
            val above = listOfNotNull(start?.let { listOf<Any?>("Saldo iniziale", it.text()) }, closingBalance?.let { listOf<Any?>("Saldo finale", it.text()) })
            val guess = ColumnMapping(
                date = 0, dateFormat = StatementDates.detect(dates, monthFirst) ?: "dmy", description = listOf(textAt),
                status = (1 until textX.size).firstOrNull { k -> data.count { TableImport.isState(it[textAt + k]) } >= 0.6 * data.size }?.plus(textAt),
                amount = finalRoles.amount?.plus(fixed), credit = finalRoles.credit?.plus(fixed), debit = finalRoles.debit?.plus(fixed), balance = finalRoles.balance?.plus(fixed),
            )
            return StatementTable(
                above + listOf(header) + data, "PDF", above.size, guess,
                // No names in the PDF: where its columns are tells one bank's layout from another's.
                signature = "pdf:$n:" + header.joinToString("|") { Values.plain(TableImport.text(it)) }.ifBlankNames { names.money.joinToString(",") { "${(it.x1 / 10).toInt()}" } }, currency = currency(), asOf = asOf(days.maxOrNull()),
            ) to (if (complete) true else fits(finalRoles, finalSigns))
        }

        /**
         * Where the text columns start: the description, then columns like "Documento" that most movements have at
         * the same place, after a gap (words of a description that always starts the same way have no gap).
         */
        private fun textColumns(rows: List<Row>, size: Double): List<Double> {
            val start = rows.mapNotNull { r -> r.text.minOfOrNull { it.x0 } }.minOrNull() ?: 0.0
            if (rows.size < 2) return listOf(start)
            // With only a few movements, all of them must agree.
            val most = if (rows.size < 4) 1.0 else 0.6
            val many = if (rows.size < 4) 1.0 else 0.4
            val firstLines = rows.map { r -> r.text.filter { it.y == r.text.first().y } }
            val gaps = firstLines.flatMap { l -> l.zipWithNext().filter { (a, b) -> b.x0 - a.x1 > 0.7 * size }.map { it.second.x0 } }
            val found = ArrayList<Double>()
            gaps.sorted().forEach { x ->
                if (x < (found.lastOrNull() ?: start) + 3 * size) return@forEach
                val here = firstLines.count { l -> l.any { abs(it.x0 - x) < 2 } }
                val afterGap = gaps.count { abs(it - x) < 2 }
                val crossed = rows.sumOf { r -> r.text.count { it.x0 < x - 2 && it.x1 > x + 2 } }
                if (here >= most * rows.size && afterGap >= many * rows.size && crossed == 0) found += x
            }
            return listOf(start) + found
        }

        private fun String.ifBlankNames(other: () -> String) = if (all { it == '|' }) this + other() else this

        /** Cents written the way this statement writes amounts. */
        private fun plainAmount(cents: Long) = "${cents / 100}${if (comma) "," else "."}${(cents % 100).toString().padStart(2, '0')}"

        private fun distance(m: Money, c: Column): Double = minOf(abs(m.x1 - c.x1), abs((m.x0 + m.x1) / 2 - (c.x0 + c.x1) / 2), abs(m.x0 - c.x0))

        /** Amounts that line up (on the right, on the left, or mostly over each other) are one column. */
        private fun moneyColumns(rows: List<Row>, size: Double): List<Column> {
            val groups = ArrayList<MutableList<Money>>()
            rows.flatMap { it.money }.forEach { m ->
                val fits = groups.filter { g ->
                    g.any { o -> abs(o.x1 - m.x1) < 0.8 * size || abs(o.x0 - m.x0) < 0.4 * size || minOf(o.x1, m.x1) - maxOf(o.x0, m.x0) > 0.5 * minOf(o.x1 - o.x0, m.x1 - m.x0) }
                }
                val into = fits.firstOrNull() ?: ArrayList<Money>().also { groups += it }
                into += m
                fits.drop(1).forEach { into += it; groups.remove(it) }
            }
            return groups.map { g -> Column(g.minOf { it.x0 }, g.maxOf { it.x1 }) }.sortedBy { it.x1 }
        }

        private class Names(val date: String, val value: String, val text: List<String>, val money: List<Column>)

        /** The column names printed above the first movement, given to the column they stand over. */
        private fun names(rows: List<Row>, parts: List<Parts>, found: List<Column>, textX: List<Double>, hasValue: Boolean, size: Double): Names {
            val top = rows.first()
            val before = parts.map { it.line }.filter { it.page == top.page && it.y < top.top - 0.5 * size }.sortedBy { it.y }
            fun cells(l: PdfLine): List<List<PdfWord>> {
                val out = ArrayList<MutableList<PdfWord>>()
                l.words.forEach { w -> if (out.isNotEmpty() && w.x0 - out.last().last().x1 < 0.8 * l.size) out.last() += w else out += mutableListOf(w) }
                return out
            }
            fun roles(l: PdfLine) = l.words.map { Values.plain(it.text) }.flatMap { w -> TableImport.Role.entries.filter { TableImport.score(it, w) > 0 } }.toSet()
            fun hasMoney(l: PdfLine) = l.words.indices.any { amountAt(l.words, it) != null }
            // The nearest line of names; names with amounts right below are a box of totals, not the table.
            fun box(i: Int) = before.getOrNull(i + 1)?.let { b -> b.y - before[i].y < 3 * size && b.words.indices.count { amountAt(b.words, it) != null } >= 2 && dateAt(b.words, 0) == null && !label(parts(b, false, null), false) } == true
            val best = before.withIndex().lastOrNull { (i, l) -> !hasMoney(l) && l.words.size >= 2 && roles(l).size >= 2 && !box(i) }?.value
                ?: return Names("", "", textX.map { "" }, found)
            // Names on two lines ("Data" over "operazione").
            val at = before.indexOf(best)
            val block = arrayListOf(best)
            fun belongs(l: PdfLine?) = l != null && !hasMoney(l) && dateAt(l.words, 0) == null && l.words.none { w -> w.text.any { it.isDigit() } } && (roles(l).isNotEmpty() || l.words.all { w -> best.words.any { b -> w.x0 < b.x1 + size && w.x1 > b.x0 - size } })
            before.getOrNull(at - 1)?.takeIf { best.y - it.y < 1.6 * best.size && belongs(it) }?.let { block.add(0, it) }
            before.getOrNull(at + 1)?.takeIf { it.y - best.y < 1.6 * best.size && belongs(it) }?.let { block.add(it) }

            val dateEnd = rows.maxOf { it.date.x1 }
            val valueX = rows.mapNotNull { it.value }
            val dateName = StringBuilder(); val valueName = StringBuilder(); val textNames = textX.map { StringBuilder() }
            val extra = ArrayList<Column>()
            val moneyNames = found.map { StringBuilder() }
            block.forEach { l ->
                cells(l).forEach { cell ->
                    val x0 = cell.first().x0; val x1 = cell.last().x1
                    val title = cell.joinToString(" ") { it.text }
                    val over = found.indices.filter { x1 > found[it].x0 - 0.6 * size && x0 < found[it].x1 + 0.6 * size }
                    val role = moneyRole(Values.plain(title))
                    fun nearest(w: PdfWord) = over.minByOrNull { abs((w.x0 + w.x1) / 2 - (found[it].x0 + found[it].x1) / 2) }!!
                    val textColumn = (1 until textX.size).firstOrNull { abs(x0 - textX[it]) < 0.6 * size }
                    when {
                        textColumn != null -> textNames[textColumn].append(' ').append(title)
                        // The description stands right after the amounts: its name isn't part of theirs.
                        amountsFirst && over.isNotEmpty() -> cell.forEach { w ->
                            val k = textX.indexOfLast { w.x0 > it - 0.5 * size }
                            (if (k >= 0) textNames[k] else moneyNames[nearest(w)]).append(' ').append(w.text)
                        }
                        over.size == 1 -> moneyNames[over[0]].append(' ').append(title)
                        over.size > 1 -> cell.forEach { w -> moneyNames[nearest(w)].append(' ').append(w.text) }
                        role != null && x0 > dateEnd -> extra += Column(x0, x1, title) // an amount column with nothing in it this time
                        else -> cell.forEach { w ->
                            val c = (w.x0 + w.x1) / 2
                            val inValue = hasValue && valueX.isNotEmpty() && c > valueX.minOf { it.x0 } - size && c < valueX.maxOf { it.x1 } + size
                            when {
                                inValue -> valueName
                                x0 < dateEnd && x0 < textX.first() - 0.5 * size -> dateName
                                else -> textNames[textX.indexOfLast { w.x0 > it - size }.coerceAtLeast(0)]
                            }.append(' ').append(w.text)
                        }
                    }
                }
            }
            val money = (found.mapIndexed { i, c -> Column(c.x0, c.x1, moneyNames[i].toString().trim()) } + extra).sortedBy { it.x1 }
            return Names(dateName.toString().trim(), valueName.toString().trim(), textNames.map { it.toString().trim() }, money)
        }

        private fun moneyRole(name: String): TableImport.Role? =
            listOf(TableImport.Role.BALANCE, TableImport.Role.CREDIT, TableImport.Role.DEBIT, TableImport.Role.AMOUNT).map { it to TableImport.score(it, name) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first

        /** Which amount column is what. [guessed]: money in and out told apart only by their order. */
        private class Roles(val amount: Int?, val credit: Int?, val debit: Int?, val balance: Int?, val guessed: Boolean) {
            val amounts = listOfNotNull(amount, credit, debit)
            fun swapped() = Roles(amount, debit, credit, balance, guessed)
        }

        private fun roles(columns: List<Column>, cells: List<Array<Money?>>): Roles {
            val used = columns.indices.associateWith { k -> cells.count { it[k] != null } }
            val named = columns.map { moneyRole(Values.plain(it.name)) }
            fun one(r: TableImport.Role) = columns.indices.filter { named[it] == r }.maxWithOrNull(compareBy({ used[it] }, { it }))
            var credit = one(TableImport.Role.CREDIT)
            var debit = one(TableImport.Role.DEBIT)
            var balance = one(TableImport.Role.BALANCE)
            var amount = one(TableImport.Role.AMOUNT)
            if (listOfNotNull(credit, debit, amount).none { used.getValue(it) > 0 }) { credit = null; debit = null; amount = null }
            var guessed = false
            val free = columns.indices.filter { it !in listOf(credit, debit, balance, amount) && used.getValue(it) > 0 }.toMutableList()
            if (credit != null && debit != null) { if (balance == null) balance = amount; amount = null } // "Incoming · Outgoing · Amount" (= the balance)
            else if (credit != null || debit != null) {
                if (amount != null) { credit = null; debit = null }
                else free.firstOrNull()?.let { if (credit == null) credit = it else debit = it; free.remove(it) }
            }
            if (amount == null && credit == null && debit == null) {
                fun exclusive(a: Int, b: Int) = cells.none { it[a] != null && it[b] != null } && cells.any { it[a] != null } && cells.any { it[b] != null }
                when {
                    free.size >= 2 && exclusive(free[0], free[1]) -> { debit = free[0]; credit = free[1]; guessed = true; if (balance == null) balance = free.getOrNull(2) }
                    free.isNotEmpty() -> { amount = free[0]; if (balance == null) balance = free.getOrNull(1) }
                    else -> { amount = balance; balance = null }
                }
            }
            return Roles(amount, credit, debit, balance, guessed)
        }

        /** The sign of every movement in a single amount column. */
        private fun signs(rows: List<Row>, cells: List<Array<Money?>>, r: Roles): List<Int> {
            val a = r.amount ?: return rows.map { 0 }
            val own = cells.map { it[a]?.sign ?: 0 }
            if (own.any { it < 0 }) return own.map { if (it == 0) 1 else it }
            if (own.any { it > 0 }) return own.map { if (it == 0) -1 else it } // only money in is marked
            if (rows.all { it.sign != 0 }) return rows.map { it.sign }
            // No signs at all: the running balance says which way each one went.
            val b = r.balance
            val byBalance = if (b == null) null else {
                fun bal(i: Int) = cells[i][b]?.let { it.value * (if (it.sign < 0) -1 else 1) }
                val start = openingBalance?.let { it.value * (if (it.sign < 0) -1 else 1) }
                listOf(true, false).map { oldestFirst ->
                    rows.indices.map { i ->
                        val before = if (oldestFirst) (if (i == 0) start else bal(i - 1)) else (if (i == rows.size - 1) start else bal(i + 1))
                        val now = bal(i); val v = cells[i][a]?.value ?: 0
                        if (before == null || now == null) 0 else if (now - before == v) 1 else if (before - now == v) -1 else 0
                    }
                }.maxByOrNull { s -> s.count { it != 0 } }?.takeIf { s -> s.count { it != 0 } >= maxOf(1.0, (rows.size - 1) * 0.6) }
            }
            // Otherwise it's a list of spending (a card statement): the columns page has a switch to turn it around.
            return byBalance?.map { if (it == 0) -1 else it } ?: rows.map { if (it.sign != 0) it.sign else -1 }
        }

        // ------------------------------------------------------------ years and currency

        /** Dates without the year get it from the full dates written in the statement (its period). */
        private fun years(dates: List<DateText>, top: Int): List<String> {
            if (dates.none { it.short }) return dates.map { it.raw }
            val limit = today.toEpochDay() + 7
            val inText = lines.flatMap { l -> l.words.indices.mapNotNull { i -> dateAt(l.words, i)?.takeIf { !it.short }?.let { StatementDates.parse(it.raw, format(it.raw)) } } }.filter { it <= limit }
            // "novembre 2026", or a year next to nothing: the end of that month / year.
            val months = lines.flatMap { l ->
                l.words.zipWithNext().mapNotNull { (a, b) ->
                    val m = StatementDates.monthOf(a.text); val y = b.text.trim(',', '.').takeIf { it.matches(Regex("20\\d{2}")) }?.toInt()
                    if (m != null && y != null) LocalDate.of(y, m, 1).plusMonths(1).minusDays(1).toEpochDay() else null
                }
            }.map { minOf(it, limit) }
            val last = LocalDate.ofEpochDay((inText + months).maxOrNull() ?: today.toEpochDay())
            return withYears(dates, period(dates, last, inText + months, top) ?: last)
        }

        private val periodWord = Regex("\\b(estratto|periodo|movimenti|extrato|extracto|movimientos|releve|periode|mouvements|statement|period|kontoauszug|zeitraum|umsatze)\\b")

        /**
         * An old statement printed again has today's date on it too, and dates without a year would take today's. The period
         * it says it's about ("Estratto conto dal … al …", above the movements: line [top]) counts instead, when all the days
         * fall in it and no other date of the file is near the days as they'd be with the later year.
         */
        private fun period(dates: List<DateText>, last: LocalDate, printed: List<Long>, top: Int): LocalDate? {
            val periods = lines.take(top).filter { periodWord.containsMatchIn(Values.plain(it.text)) }.flatMap { l ->
                l.words.indices.mapNotNull { i -> dateAt(l.words, i)?.takeIf { !it.short }?.let { StatementDates.parse(it.raw, format(it.raw)) } }.distinct().zipWithNext().filter { (a, b) -> b - a in 1..100 }
            }.distinct()
            val (from, to) = periods.singleOrNull() ?: return null
            if (withYears(dates, LocalDate.ofEpochDay(to)).any { s -> day(s)?.let { it in from..to } != true }) return null
            val later = withYears(dates, last).mapNotNull(::day)
            if (later.isEmpty() || printed.any { it in (later.min() - 15)..(later.max() + 15) }) return null
            return LocalDate.ofEpochDay(to)
        }
        private fun day(s: String): Long? = StatementDates.parse(s, if (s.any { it.isLetter() }) "text" else if (monthFirst) "mdy" else "dmy")

        /** The dates as printed, those without a year with the last one that puts them before [end]. */
        private fun withYears(dates: List<DateText>, end: LocalDate): List<String> {
            return dates.map { d ->
                if (!d.short) return@map d.raw
                val word = d.raw.any { it.isLetter() }
                fun withYear(y: Int): String = when {
                    !word -> d.raw + d.raw.first { !it.isDigit() } + y
                    d.raw.first().isDigit() -> "${d.raw} $y"
                    else -> "${d.raw}, $y"
                }
                val f = if (word) "text" else if (monthFirst) "mdy" else "dmy"
                (end.year downTo end.year - 4).map(::withYear).firstOrNull { s -> StatementDates.parse(s, f)?.let { it <= end.toEpochDay() + 7 } == true } ?: withYear(end.year)
            }
        }

        /**
         * The day the statement's final balance is about: the latest date printed anywhere in it (its period, or the
         * day it was made), if it comes shortly after the last movement.
         */
        private fun asOf(last: Long?): Long? {
            if (last == null) return null
            closingDay?.takeIf { it in last..(today.toEpochDay() + 1) }?.let { return it }
            val limit = minOf(today.toEpochDay() + 1, last + 45)
            return lines.flatMap { l -> l.words.indices.mapNotNull { i -> dateAt(l.words, i)?.takeIf { !it.short }?.let { StatementDates.parse(it.raw, format(it.raw)) } } }
                .filter { it in last..limit }.maxOrNull()
        }

        private fun currency(): String? {
            val seen = HashMap<String, Int>()
            lines.forEach { l -> l.words.forEach { w ->
                val t = w.text.uppercase()
                val c = when {
                    "R$" in t || t == "BRL" || t == "REAIS" -> "BRL"
                    "US$" in t || t == "USD" -> "USD"
                    "€" in t || t.trim('(', ')') in listOf("EUR", "EURO") -> "EUR"
                    "£" in t || t == "GBP" -> "GBP"
                    t == "CHF" -> "CHF"
                    "$" in t -> "USD"
                    else -> null
                }
                if (c != null) seen.merge(c, 1, Int::plus)
            } }
            return seen.maxByOrNull { it.value }?.key
        }
    }
}
