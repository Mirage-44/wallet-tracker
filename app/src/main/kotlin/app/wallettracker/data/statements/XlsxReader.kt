package app.wallettracker.data.statements

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Reads the worksheets of an .xlsx file (zipped XML), e.g. a bank's statement export. No library. */
object XlsxReader {
    /** What a statement's sheets can unpack to at most, and how many cells they can hold: a few KB of zip can hide gigabytes. */
    private const val MAX_UNPACKED = 40_000_000
    private const val MAX_CELLS = 2_000_000
    private const val MAX_COLUMNS = 16_384
    private const val MAX_ROWS = 1_048_576

    /** The first worksheet. */
    fun read(bytes: ByteArray): List<List<Any?>> = sheets(bytes).first()

    /** Every worksheet, the first one first; each is read only when it's asked for. */
    fun sheets(bytes: ByteArray): Sequence<List<List<Any?>>> {
        val files = HashMap<String, ByteArray>()
        var left = MAX_UNPACKED
        fun keep(name: String, open: () -> java.io.InputStream) {
            if (name != "xl/sharedStrings.xml" && !(name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml"))) return
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(65_536)
            val input = open()
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                left -= n
                check(left >= 0) { "too big" }
                out.write(buf, 0, n)
            }
            files[name] = out.toByteArray()
        }
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                generateSequence { zip.nextEntry }.forEach { e -> keep(e.name) { zip } }
            }
        } catch (e: java.util.zip.ZipException) {
            // Some exporters write zip entries the streaming reader rejects; the central
            // directory reader (ZipFile) handles them, so go through a short-lived temp file.
            files.clear()
            left = MAX_UNPACKED
            val tmp = java.io.File.createTempFile("statement", ".xlsx")
            try {
                tmp.writeBytes(bytes)
                java.util.zip.ZipFile(tmp).use { z -> z.entries().asSequence().forEach { e -> keep(e.name) { z.getInputStream(e) } } }
            } finally {
                tmp.delete()
            }
        }
        val parser = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
        fun doc(name: String) = files[name]?.let { require(!Values.tooDeep(it)) { "too deep" }; parser.parse(ByteArrayInputStream(it)) }
        val strings = doc("xl/sharedStrings.xml")?.let { d ->
            val si = d.getElementsByTagNameNS("*", "si")
            (0 until si.length).map { i ->
                val ts = (si.item(i) as Element).getElementsByTagNameNS("*", "t")
                (0 until ts.length).joinToString("") { ts.item(it).textContent }
            }
        } ?: emptyList()

        val names = files.keys.filter { it.startsWith("xl/worksheets/sheet") }
        val first = names.minOrNull() ?: error("no worksheet")
        val others = names.filter { it != first }.sortedWith(compareBy({ it.length }, { it })) // sheet2 … sheet9, sheet10
        return (listOf(first) + others).asSequence().map { rows(doc(it) ?: error("no worksheet"), strings) }
    }

    private fun rows(sheet: org.w3c.dom.Document, strings: List<String>): List<List<Any?>> {
        val rows = sheet.getElementsByTagNameNS("*", "row")
        val out = ArrayList<List<Any?>>()
        var room = MAX_CELLS
        for (i in 0 until rows.length) {
            val row = rows.item(i) as Element
            val rIndex = (row.getAttribute("r").toIntOrNull() ?: (out.size + 1)) - 1
            require(rIndex < MAX_ROWS) { "damaged sheet" }
            while (out.size < rIndex) out += emptyList<Any?>()
            val cells = row.getElementsByTagNameNS("*", "c")
            val values = java.util.TreeMap<Int, Any?>()
            for (j in 0 until cells.length) {
                val c = cells.item(j) as Element
                val col = colIndex(c.getAttribute("r")) ?: values.size
                if (col !in 0 until MAX_COLUMNS) continue
                val t = c.getAttribute("t")
                val v = c.getElementsByTagNameNS("*", "v").item(0)?.textContent
                values[col] = when (t) {
                    "s" -> v?.toIntOrNull()?.let { strings.getOrNull(it) }
                    "inlineStr" -> c.getElementsByTagNameNS("*", "t").item(0)?.textContent
                    "str", "b" -> v
                    else -> v?.toDoubleOrNull() ?: v
                }
            }
            if (values.isNotEmpty()) room -= values.lastKey() + 1
            check(room >= 0) { "too big" }
            out += if (values.isEmpty()) emptyList() else (0..values.lastKey()).map { values[it] }
        }
        return out
    }

    /** "C12" → 2 */
    private fun colIndex(ref: String): Int? {
        val letters = ref.takeWhile { it.isLetter() }
        if (letters.isEmpty()) return null
        return letters.fold(0) { acc, ch -> acc * 26 + (ch.uppercaseChar() - 'A' + 1) } - 1
    }
}
