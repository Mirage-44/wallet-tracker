package app.wallettracker.data.statements

import java.nio.charset.Charset
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.hypot

/** A word on a page: from [x0] to [x1] across, its baseline [y] from the top down, [size] = the letters' height. */
internal data class PdfWord(val text: String, val x0: Double, val x1: Double, val y: Double, val size: Double)

/** One line of a page: its words from left to right. */
internal data class PdfLine(val page: Int, val y: Double, val size: Double, val words: List<PdfWord>) {
    val text: String get() = words.joinToString(" ") { it.text }
}

/** The words of a PDF and where they are: a PDF has no table, only text drawn at a position. */
internal object PdfText {

    fun lines(file: PdfFile): List<PdfLine> { val work = PdfWork(); return file.pages().flatMapIndexed { i, p -> lines(i, PdfPageReader(file, work).read(p)) } }

    internal class Glyph(val text: String, val x0: Double, val x1: Double, val y: Double, val size: Double)

    private fun lines(page: Int, glyphs: List<Glyph>): List<PdfLine> {
        val out = ArrayList<PdfLine>()
        var row = ArrayList<Glyph>()
        fun flush() {
            if (row.isEmpty()) return
            words(row).takeIf { it.isNotEmpty() }?.let { w -> out += PdfLine(page, row.map { it.y }.average(), w.maxOf { it.size }, w) }
            row = ArrayList()
        }
        glyphs.filter { it.size > 0.5 }.sortedBy { it.y }.forEach { g ->
            val last = row.lastOrNull()
            if (last != null && g.y - row.first().y > 0.4 * minOf(g.size, last.size)) flush()
            row += g
        }
        flush()
        return out
    }

    private fun words(row: List<Glyph>): List<PdfWord> {
        val out = ArrayList<PdfWord>()
        val sb = StringBuilder()
        var first: Glyph? = null
        var prev: Glyph? = null
        fun flush() {
            val f = first
            if (f != null && sb.isNotBlank()) out += PdfWord(sb.toString().trim(), f.x0, prev!!.x1, f.y, f.size)
            sb.clear(); first = null
        }
        row.sortedBy { it.x0 }.forEach { g ->
            if (g.text.isBlank()) { flush(); prev = null; return@forEach }
            val p = prev
            // Bold made by drawing the same letter twice, a hair apart: counted once.
            if (p != null && first != null && p.text == g.text && g.x0 - p.x0 < 0.12 * g.size) return@forEach
            if (p != null && first != null && g.x0 - p.x1 > 0.18 * g.size) flush()
            if (first == null) first = g
            sb.append(g.text)
            prev = g
        }
        flush()
        return out
    }
}

/** How much drawing is left to follow in a file: pieces that draw each other over and over would never end. */
private class PdfWork(private var left: Long = 400_000_000) {
    fun take(bytes: Int): Boolean { left -= bytes + 2_000; return left > 0 }
}

/** Follows a page's drawing instructions and collects its letters. */
private class PdfPageReader(private val file: PdfFile, private val work: PdfWork) {
    /** The pieces being drawn now: one that draws itself is drawn once. */
    private val drawing = ArrayList<PdfStream>()
    private val out = ArrayList<PdfText.Glyph>()
    private val fonts = HashMap<Any?, PdfFont>()

    private class State(var ctm: DoubleArray) {
        var font: PdfFont? = null
        var size = 0.0
        var charSpace = 0.0
        var wordSpace = 0.0
        var stretch = 1.0
        var leading = 0.0
        var rise = 0.0
        fun copy() = State(ctm).also { it.font = font; it.size = size; it.charSpace = charSpace; it.wordSpace = wordSpace; it.stretch = stretch; it.leading = leading; it.rise = rise }
    }

    fun read(page: Map<String, Any?>): List<PdfText.Glyph> {
        val box = (file.list(page["CropBox"]).ifEmpty { file.list(page["MediaBox"]) }).mapNotNull { file.number(it) }.takeIf { it.size == 4 } ?: listOf(0.0, 0.0, 612.0, 792.0)
        val x0 = minOf(box[0], box[2]); val x1 = maxOf(box[0], box[2])
        val y0 = minOf(box[1], box[3]); val y1 = maxOf(box[1], box[3])
        val turned = (((file.number(page["Rotate"])?.toInt() ?: 0) % 360) + 360) % 360
        // Page units to "from the top left", with the page turned the way it's shown.
        val base = when (turned) {
            90 -> doubleArrayOf(0.0, 1.0, 1.0, 0.0, -y0, -x0)
            180 -> doubleArrayOf(-1.0, 0.0, 0.0, 1.0, x1, -y0)
            270 -> doubleArrayOf(0.0, -1.0, -1.0, 0.0, y1, x1)
            else -> doubleArrayOf(1.0, 0.0, 0.0, -1.0, -x0, y1)
        }
        val contents = file.resolve(page["Contents"]).let { c -> if (c is List<*>) c.map { file.resolve(it) } else listOf(c) }.filterIsInstance<PdfStream>()
        val all = java.io.ByteArrayOutputStream()
        contents.forEach { all.write(file.data(it)); all.write(10) }
        run(all.toByteArray(), file.dict(page["Resources"]), State(base), 0)
        val (w, h) = if (turned % 180 == 0) x1 - x0 to y1 - y0 else y1 - y0 to x1 - x0
        return out.filter { it.x1 > 0 && it.x0 < w && it.y > 0 && it.y < h + it.size }
    }

    private fun run(content: ByteArray, resources: Map<String, Any?>, start: State, depth: Int) {
        val lx = PdfLexer(content, refs = false)
        var s = start
        val saved = ArrayList<State>()
        var tm = IDENTITY
        var line = IDENTITY
        val args = ArrayList<Any?>()
        fun n(i: Int): Double = args.getOrNull(i) as? Double ?: 0.0

        fun show(v: Any?) {
            val bytes = (v as? PdfString)?.bytes ?: return
            val f = s.font ?: return
            f.decode(bytes).forEach { c ->
                val m = times(doubleArrayOf(s.size * s.stretch, 0.0, 0.0, s.size, 0.0, s.rise), times(tm, s.ctm))
                val w = f.width(c.code)
                val dx = m[0] * w; val dy = m[1] * w
                // Only text that runs across the page (side notes and watermarks written at an angle are left out).
                if (abs(m[1]) <= 0.1 * abs(m[0]) && m[0] > 0 && c.text.isNotEmpty()) {
                    out += PdfText.Glyph(c.text, m[4], m[4] + dx, m[5] + dy / 2, hypot(m[2], m[3]))
                }
                val advance = (w * s.size + s.charSpace + if (c.space) s.wordSpace else 0.0) * s.stretch
                tm = times(doubleArrayOf(1.0, 0.0, 0.0, 1.0, advance, 0.0), tm)
            }
        }

        fun newLine(x: Double, y: Double) { line = times(doubleArrayOf(1.0, 0.0, 0.0, 1.0, x, y), line); tm = line }

        while (true) {
            val v = try { lx.next() } catch (e: IllegalArgumentException) { break }
            if (v === PdfLexer.End) break
            if (v !is PdfWordOp) { args += v; if (args.size > 200) args.clear(); continue }
            when (v.v) {
                "q" -> saved += s.copy()
                "Q" -> if (saved.isNotEmpty()) s = saved.removeAt(saved.size - 1)
                "cm" -> if (args.size >= 6) s.ctm = times(DoubleArray(6) { n(it) }, s.ctm)
                "BT" -> { tm = IDENTITY; line = IDENTITY }
                "Tf" -> { s.size = n(1); s.font = font(file.dict(resources["Font"])[(args.firstOrNull() as? PdfName)?.v]) }
                "Td" -> newLine(n(0), n(1))
                "TD" -> { s.leading = -n(1); newLine(n(0), n(1)) }
                "Tm" -> if (args.size >= 6) { line = DoubleArray(6) { n(it) }; tm = line }
                "T*" -> newLine(0.0, -s.leading)
                "TL" -> s.leading = n(0)
                "Tc" -> s.charSpace = n(0)
                "Tw" -> s.wordSpace = n(0)
                "Tz" -> s.stretch = n(0) / 100
                "Ts" -> s.rise = n(0)
                "Tj" -> show(args.lastOrNull())
                "'" -> { newLine(0.0, -s.leading); show(args.lastOrNull()) }
                "\"" -> { s.wordSpace = n(0); s.charSpace = n(1); newLine(0.0, -s.leading); show(args.lastOrNull()) }
                "TJ" -> (args.lastOrNull() as? List<*>)?.forEach { p ->
                    if (p is Double) tm = times(doubleArrayOf(1.0, 0.0, 0.0, 1.0, -p / 1000 * s.size * s.stretch, 0.0), tm) else show(p)
                }
                "gs" -> file.list(file.dict(file.dict(resources["ExtGState"])[(args.firstOrNull() as? PdfName)?.v])["Font"]).takeIf { it.size == 2 }?.let { s.font = font(it[0]); s.size = file.number(it[1]) ?: s.size }
                "Do" -> {
                    val x = file.resolve(file.dict(resources["XObject"])[(args.firstOrNull() as? PdfName)?.v]) as? PdfStream
                    if (x != null && file.name(x.dict["Subtype"]) == "Form" && depth < 12 && drawing.none { it === x } && work.take(x.roughEnd - x.start)) {
                        val inner = s.copy()
                        file.list(x.dict["Matrix"]).mapNotNull { file.number(it) }.takeIf { it.size == 6 }?.let { inner.ctm = times(it.toDoubleArray(), inner.ctm) }
                        val inside = file.data(x)
                        drawing += x
                        if (work.take(inside.size)) run(inside, file.dict(x.dict["Resources"]).ifEmpty { resources }, inner, depth + 1)
                        drawing.removeAt(drawing.size - 1)
                    }
                }
                "ID" -> { // a small picture inside the page: skipped
                    var p = lx.pos
                    fun sp(i: Int) = i >= content.size || content[i].toInt() in listOf(32, 10, 13, 9)
                    while (p < content.size && !(sp(p) && p + 2 < content.size && content[p + 1].toInt() == 'E'.code && content[p + 2].toInt() == 'I'.code && sp(p + 3))) p++
                    lx.pos = minOf(p + 3, content.size)
                }
            }
            args.clear()
        }
    }

    private fun font(v: Any?): PdfFont? = if (v == null) null else fonts.getOrPut(if (v is PdfRef) v else System.identityHashCode(v)) { PdfFont(file, file.dict(v)) }

    private companion object {
        val IDENTITY = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        fun times(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
            a[0] * b[0] + a[1] * b[2], a[0] * b[1] + a[1] * b[3],
            a[2] * b[0] + a[3] * b[2], a[2] * b[1] + a[3] * b[3],
            a[4] * b[0] + a[5] * b[2] + b[4], a[4] * b[1] + a[5] * b[3] + b[5],
        )
    }
}

/** What a font's codes mean (which letter) and how wide each one is. */
internal class PdfFont(private val file: PdfFile, private val d: Map<String, Any?>) {
    class Code(val code: Int, val text: String, val space: Boolean)

    private val composite = file.name(d["Subtype"]) == "Type0"
    private val descendant = if (composite) file.dict(file.list(d["DescendantFonts"]).firstOrNull()) else d
    private val toUnicode = HashMap<Int, String>()
    private val lengths = java.util.TreeSet<Int>()
    private val differences = HashMap<Int, String>()
    private val widths = HashMap<Int, Double>()
    private val charset: Charset
    private val scale: Double = if (file.name(d["Subtype"]) == "Type3") abs(file.list(d["FontMatrix"]).firstOrNull()?.let { file.number(it) } ?: 0.001) else 0.001
    private val fallback: Double

    init {
        (file.resolve(d["ToUnicode"]) as? PdfStream)?.let { runCatching { readMap(file.data(it)) } }
        val enc = file.resolve(d["Encoding"])
        val base = if (enc is PdfName) enc.v else file.name(file.dict(enc)["BaseEncoding"])
        charset = (if (base == "MacRomanEncoding") listOf("x-MacRoman", "macintosh").firstNotNullOfOrNull { runCatching { Charset.forName(it) }.getOrNull() } else null) ?: Charset.forName("windows-1252")
        if (!composite && enc is Map<*, *>) {
            var code = 0
            file.list(enc["Differences"]).forEach { v ->
                when (val x = file.resolve(v)) { is Double -> code = x.toInt(); is PdfName -> { letter(x.v)?.let { differences[code] = it }; code++ } }
            }
        }
        val descriptor = file.dict(descendant["FontDescriptor"])
        if (composite) {
            fallback = file.number(descendant["DW"]) ?: 1000.0
            val w = file.list(descendant["W"]).map { file.resolve(it) }
            var i = 0
            while (i + 1 < w.size) {
                val from = (w[i] as? Double)?.toInt() ?: break
                val second = w[i + 1]
                if (second is List<*>) { second.forEachIndexed { k, x -> file.number(x)?.let { widths[from + k] = it } }; i += 2 }
                else {
                    val to = (second as? Double)?.toInt() ?: break
                    val each = w.getOrNull(i + 2) as? Double ?: break
                    for (c in from..minOf(to, from + 70_000)) widths[c] = each
                    i += 3
                }
            }
        } else {
            val from = file.number(d["FirstChar"])?.toInt() ?: 0
            val given = file.list(d["Widths"])
            given.forEachIndexed { k, x -> file.number(x)?.let { widths[from + k] = it } }
            val missing = file.number(descriptor["MissingWidth"])
            if (given.isEmpty()) {
                // One of the built-in fonts every PDF reader has: Helvetica's widths (Courier's are all the same).
                val courier = file.name(d["BaseFont"]).orEmpty().contains("Courier", true)
                HELVETICA.forEachIndexed { k, x -> widths[32 + k] = if (courier) 600.0 else x.toDouble() }
                fallback = if (courier) 600.0 else 556.0
            } else fallback = missing ?: 0.0
        }
    }

    fun width(code: Int): Double = (widths[code] ?: fallback) * scale

    fun decode(b: ByteArray): List<Code> {
        if (!composite) return b.map { x ->
            val c = x.toInt() and 255
            Code(c, toUnicode[c] ?: differences[c] ?: if (c < 32) "" else String(byteArrayOf(x), charset), c == 32)
        }
        val out = ArrayList<Code>(b.size / 2)
        val sizes = lengths.ifEmpty { setOf(2) }
        var i = 0
        while (i < b.size) {
            // Codes are two bytes long, unless the font's own table says otherwise.
            var taken = 0
            var code = 0
            for (n in sizes) {
                if (i + n > b.size) continue
                code = (0 until n).fold(0) { a, k -> (a shl 8) or (b[i + k].toInt() and 255) }
                taken = n
                if (sizes.size == 1 || code in toUnicode) break
            }
            if (taken == 0) break
            out += Code(code, toUnicode[code].orEmpty(), taken == 1 && code == 32)
            i += taken
        }
        return out
    }

    /** The font's own table of what each code means (a "ToUnicode" map). */
    private fun readMap(data: ByteArray) {
        val lx = PdfLexer(data, refs = false)
        val args = ArrayList<Any?>()
        fun code(v: Any?) = (v as? PdfString)?.bytes?.fold(0) { a, x -> (a shl 8) or (x.toInt() and 255) }
        fun put(c: Int, t: String) { if (t.any { it > ' ' && it != '\uFFFD' } || t == " " || t == "\u00A0") toUnicode[c] = t }
        while (true) {
            val v = lx.next()
            if (v === PdfLexer.End) break
            if (v !is PdfWordOp) { args += v; continue }
            when (v.v) {
                "endcodespacerange" -> args.forEach { a -> (a as? PdfString)?.bytes?.size?.takeIf { it in 1..4 }?.let { lengths += it } }
                "endbfchar" -> args.chunked(2).forEach { p -> val c = code(p[0]); val t = (p.getOrNull(1) as? PdfString)?.bytes; if (c != null && t != null) put(c, String(t, Charsets.UTF_16BE)) }
                "endbfrange" -> args.chunked(3).forEach { p ->
                    val from = code(p[0]) ?: return@forEach
                    val to = code(p.getOrNull(1)) ?: return@forEach
                    when (val t = p.getOrNull(2)) {
                        is List<*> -> t.forEachIndexed { k, x -> (x as? PdfString)?.let { put(from + k, String(it.bytes, Charsets.UTF_16BE)) } }
                        is PdfString -> {
                            val s = String(t.bytes, Charsets.UTF_16BE)
                            if (s.isNotEmpty()) for (c in from..minOf(to, from + 70_000)) put(c, s.dropLast(1) + (s.last() + (c - from)))
                        }
                    }
                }
            }
            args.clear()
        }
    }

    internal companion object {
        /** Widths of the characters 32 to 126. */
        private val HELVETICA = intArrayOf(
            278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278, 556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
            1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
            333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556, 556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584,
        )

        private val signs: Map<String, String> = (
            "space= |exclam=!|quotedbl=\"|numbersign=#|dollar=$|percent=%|ampersand=&|quotesingle='|quoteright=’|quoteleft=‘|parenleft=(|parenright=)|asterisk=*|plus=+|" +
                "comma=,|hyphen=-|minus=−|period=.|slash=/|zero=0|one=1|two=2|three=3|four=4|five=5|six=6|seven=7|eight=8|nine=9|colon=:|semicolon=;|less=<|equal==|" +
                "greater=>|question=?|at=@|bracketleft=[|backslash=\\|bracketright=]|asciicircum=^|underscore=_|grave=`|braceleft={|braceright=}|asciitilde=~|" +
                "Euro=€|euro=€|sterling=£|yen=¥|cent=¢|section=§|degree=°|ordfeminine=ª|ordmasculine=º|endash=–|emdash=—|bullet=•|periodcentered=·|ellipsis=…|" +
                "quotedblleft=“|quotedblright=”|guillemotleft=«|guillemotright=»|germandbls=ß|ae=æ|AE=Æ|oe=œ|OE=Œ|oslash=ø|Oslash=Ø|dotlessi=ı|lslash=ł|Lslash=Ł|" +
                "fi=fi|fl=fl|ff=ff|ffi=ffi|ffl=ffl|nbspace= |copyright=©|registered=®|trademark=™"
            ).split('|').associate { it.substringBefore('=') to it.substringAfter('=') } + ("bar" to "|")

        private val accents = mapOf(
            "grave" to '\u0300', "acute" to '\u0301', "circumflex" to '\u0302', "tilde" to '\u0303', "dieresis" to '\u0308', "ring" to '\u030A', "cedilla" to '\u0327',
            "caron" to '\u030C', "macron" to '\u0304', "breve" to '\u0306', "ogonek" to '\u0328', "dotaccent" to '\u0307', "hungarumlaut" to '\u030B', "commaaccent" to '\u0326',
        )

        /** A letter's name in a PDF ("egrave", "Euro", "uni20AC") as text; null when it says nothing. */
        fun letter(name: String): String? {
            val n = name.substringBefore('.').ifEmpty { return null }
            signs[n]?.let { return it }
            if (n.length == 1) return n
            accents[n.drop(1)]?.let { a -> if (n[0].isLetter()) return Normalizer.normalize("${n[0]}$a", Normalizer.Form.NFC) }
            Regex("^(?:uni|u)([0-9A-F]{4,6})$").find(n)?.let { return runCatching { String(Character.toChars(it.groupValues[1].toInt(16))) }.getOrNull() }
            return null
        }
    }
}
