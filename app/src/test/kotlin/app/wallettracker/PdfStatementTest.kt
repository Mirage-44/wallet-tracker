package app.wallettracker

import app.wallettracker.data.statements.BankStatements
import app.wallettracker.data.statements.PdfProblem
import app.wallettracker.data.statements.PdfTable
import app.wallettracker.data.statements.Statement
import app.wallettracker.data.statements.StatementFile
import app.wallettracker.data.statements.StatementTable
import app.wallettracker.data.statements.TableImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.Deflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** PDF statements, with made-up data: how banks lay them out, pack them and lock them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdfStatementTest {

    private fun table(b: ByteArray, password: String = ""): StatementTable = (BankStatements.read("statement.pdf", b, password) as StatementFile.Table).table
    private fun read(b: ByteArray, password: String = ""): Statement = table(b, password).let { TableImport.apply(it, it.guess) }
    private fun Statement.short() = lines.map { "${LocalDate.ofEpochDay(it.date)} ${it.amount} ${it.description}" }

    /** Money out and money in in two columns; a description on two lines; balances with their names. */
    private fun italian(p: TestPdf = TestPdf()) = p.page {
        text(40, 60, "Estratto conto al 30/11/2026")
        text(40, 100, "Data"); text(110, 100, "Valuta"); text(180, 100, "Descrizione"); right(430, 100, "Uscite"); right(530, 100, "Entrate")
        text(180, 116, "Saldo iniziale"); right(530, 116, "1.250,00")
        text(40, 132, "18/11/2026"); text(110, 132, "19/11/2026"); text(180, 132, "PAGAMENTO POS SUPERMERCATO"); right(430, 132, "45,90")
        text(180, 143, "CENTRALE 18/11/2026")
        text(40, 159, "20/11/2026"); text(110, 159, "20/11/2026"); text(180, 159, "STIPENDIO NOVEMBRE"); right(530, 159, "1.800,00")
        text(40, 175, "21/11/2026"); text(110, 175, "22/11/2026"); text(180, 175, "FARMACIA DEL CORSO"); right(430, 175, "8,20")
        text(180, 191, "Saldo finale"); right(530, 191, "2.995,90")
        text(40, 780, "Pagina 1 di 1")
    }

    private val italianLines = listOf(
        "2026-11-18 -4590 PAGAMENTO POS SUPERMERCATO CENTRALE 18/11/2026", "2026-11-20 180000 STIPENDIO NOVEMBRE", "2026-11-21 -820 FARMACIA DEL CORSO",
    )

    @Test
    fun moneyInAndOutInTwoColumns() {
        val t = table(italian().bytes())
        assertEquals("PDF", t.format)
        assertEquals(listOf("Data", "Valuta", "Descrizione", "Uscite", "Entrate"), t.rows[t.header])
        assertEquals(3, t.guess.debit)
        assertEquals(4, t.guess.credit)
        val s = TableImport.apply(t, t.guess)
        assertEquals(italianLines, s.short())
        assertEquals(125_000L, s.openingBalance)
        assertEquals(299_590L, s.closingBalance)
        assertEquals(0L, s.unexplained)
    }

    /** The same page packed in the ways different programs do. */
    @Test
    fun everyWayOfPackingAPdf() {
        listOf(TestPdf(compress = true), TestPdf(compress = true, packed = true), TestPdf(coded = true), TestPdf(coded = true, compress = true, packed = true), TestPdf(rotate = 90), TestPdf(rotate = 270)).forEach {
            assertEquals(italianLines, read(italian(it).bytes()).short())
        }
        // A few bytes before the file, and a table of contents that points nowhere.
        val broken = "junk\n".toByteArray() + String(italian().bytes(), Charsets.ISO_8859_1).replace(Regex("startxref\\n\\d+"), "startxref\n7").toByteArray(Charsets.ISO_8859_1)
        assertEquals(italianLines, read(broken).short())
    }

    @Test
    fun lockedWithAPassword() {
        val out = File("build/pdf-check").apply { mkdirs() }
        Lock.Kind.entries.forEach { kind ->
            val locked = italian(TestPdf(compress = true, lock = Lock(kind, "segreta1", "padrone"))).bytes()
            File(out, "locked-$kind.pdf").writeBytes(locked)
            assertEquals("$kind", PdfProblem.Reason.PASSWORD, problem { read(locked) })
            assertEquals("$kind", PdfProblem.Reason.WRONG_PASSWORD, problem { read(locked, "sbagliata") })
            assertEquals("$kind", italianLines, read(locked, "segreta1").short())
            assertEquals("$kind", italianLines, read(locked, "padrone").short()) // the owner's password opens it too
            // Only protected against changes (many banks do this): opens without asking anything.
            assertEquals("$kind", italianLines, read(italian(TestPdf(lock = Lock(kind, "", "padrone"))).bytes()).short())
        }
    }

    private fun problem(f: () -> Unit): PdfProblem.Reason? = try { f(); null } catch (e: PdfProblem) { e.reason }

    @Test
    fun aScanOrALetterSaysSo() {
        assertEquals(PdfProblem.Reason.NO_TEXT, problem { read(TestPdf().page { }.bytes()) })
        assertEquals(PdfProblem.Reason.NO_LINES, problem { read(TestPdf().page { text(40, 60, "Gentile cliente, le condizioni del conto cambiano dal 01/01/2027.") }.bytes()) })
        try { read("%PDF-1.4 cut off".toByteArray()); fail() } catch (e: PdfProblem) { assertEquals(PdfProblem.Reason.NO_TEXT, e.reason) }
    }

    /** A line the app can't read (here: its amount is cut) must not go unnoticed. */
    @Test
    fun aMissingLineShowsInTheBalances() {
        val s = read(TestPdf().page {
            text(40, 60, "Saldo iniziale 100,00"); text(40, 100, "Data"); text(140, 100, "Descrizione"); right(500, 100, "Importo")
            text(40, 120, "03/11/2026"); text(140, 120, "BAR"); right(500, 120, "-10,00")
            text(40, 136, "04/11/2026"); text(140, 136, "LIBRERIA"); right(500, 136, "-2#")
            text(40, 152, "05/11/2026"); text(140, 152, "CINEMA"); right(500, 152, "-8,50")
            text(40, 200, "Saldo finale 56,50")
        }.bytes())
        assertEquals(listOf(-1_000L, -850L), s.lines.map { it.amount })
        assertEquals(-2_500L, s.unexplained)
    }

    @Test
    fun yearsAreFoundAcrossNewYear() {
        // Dates without the year, D and C after the amounts, a running balance; the statement's period says the year.
        val t = PdfTable.read(TestPdf().page {
            text(40, 60, "Extrato 30/12/2026 a 03/01/2027")
            text(40, 100, "Data"); text(120, 100, "Historico"); right(420, 100, "Valor"); right(540, 100, "Saldo")
            text(40, 116, "30/12"); text(120, 116, "SALDO ANTERIOR"); right(540, 116, "1.000,00 C")
            text(40, 132, "31/12"); text(120, 132, "PIX ENVIADO PADARIA"); right(420, 132, "20,00 D"); right(540, 132, "980,00 C")
            text(40, 148, "02/01"); text(120, 148, "PIX RECEBIDO"); right(420, 148, "50,00 C"); right(540, 148, "1.030,00 C")
        }.bytes(), today = LocalDate.of(2027, 1, 10))
        val s = TableImport.apply(t, t.guess)
        assertEquals(listOf("2026-12-31 -2000 PIX ENVIADO PADARIA", "2027-01-02 5000 PIX RECEBIDO"), s.short())
        assertEquals(100_000L, s.openingBalance)
        assertEquals(103_000L, s.closingBalance)
        assertEquals(0L, s.unexplained)
    }

    /** Some banks print the amounts between the dates and the description; here the account ends overdrawn. */
    @Test
    fun amountsBeforeTheDescription() {
        val s = read(TestPdf().page {
            text(40, 100, "Data"); text(100, 100, "Valuta"); right(230, 100, "Dare"); right(310, 100, "Avere"); text(330, 100, "Descrizione")
            text(40, 116, "01/11/26"); right(310, 116, "20,00"); text(330, 116, "SALDO INIZIALE")
            text(40, 132, "03/11/26"); text(100, 132, "04/11/26"); right(230, 132, "45,90"); text(330, 132, "PAGAMENTO POS LIBRERIA DEL")
            text(330, 143, "03/11 IMPORTO 45,90")
            text(40, 159, "05/11/26"); text(100, 159, "05/11/26"); right(310, 159, "10,00"); text(330, 159, "RIMBORSO")
            text(40, 175, "30/11/26"); right(230, 175, "15,90"); text(330, 175, "SALDO FINALE A VOSTRO DEBITO")
        }.bytes())
        assertEquals(listOf("2026-11-03 -4590 PAGAMENTO POS LIBRERIA DEL 03/11 IMPORTO 45,90", "2026-11-05 1000 RIMBORSO"), s.short())
        assertEquals(2_000L, s.openingBalance)
        assertEquals(-1_590L, s.closingBalance)
        assertEquals(0L, s.unexplained)
    }

    /**
     * The amounts in the middle, with other columns right after them, a TOTAL line, and an opening balance that isn't
     * the one before the first line (some banks print the one of months before): the total proves every line was read.
     */
    @Test
    fun amountsInTheMiddleOfTheLine() {
        val t = table(TestPdf().page {
            text(400, 40, "Milano, 28/11/2026"); text(40, 60, "Saldo iniziale"); text(200, 60, "Saldo finale"); text(40, 72, "10,00€"); text(200, 72, "1.180,00€")
            text(40, 100, "Data"); text(100, 100, "Valuta"); text(160, 100, "Descrizione"); text(330, 100, "Entrate"); text(400, 100, "Uscite"); text(446, 100, "Note"); text(530, 100, "Categorie")
            text(40, 116, "24/11/2026"); text(100, 116, "20/11/2026"); text(160, 116, "LIBRERIA LUME"); right(445, 116, "-54,20€"); text(447, 116, "Contabilizzato"); text(530, 116, "CARTA")
            text(160, 127, "del 20.11.2026 10:15")
            text(40, 143, "23/11/2026"); text(100, 143, "23/11/2026"); text(160, 143, "BONIFICO DA ANNA"); right(375, 143, "1.000,00€"); text(447, 143, "Contabilizzato"); text(530, 143, "BONIFICO")
            text(160, 154, "1.000,00 EUR Spese: 0,00 EUR")
            text(40, 170, "21/11/2026"); text(100, 170, "21/11/2026"); text(160, 170, "BAR"); right(445, 170, "-4,00€"); text(447, 170, "Contabilizzato"); text(530, 170, "CARTA")
            text(40, 186, "TOTALE"); right(375, 186, "1.000,00€"); right(445, 186, "-58,20€")
        }.bytes())
        assertEquals(listOf("Data", "Valuta", "Descrizione", "Note", "Categorie", "Entrate", "Uscite"), t.rows[t.header])
        val s = TableImport.apply(t, t.guess)
        assertEquals(listOf("2026-11-24 -5420 LIBRERIA LUME del 20.11.2026 10:15", "2026-11-23 100000 BONIFICO DA ANNA 1.000,00 EUR Spese: 0,00 EUR", "2026-11-21 -400 BAR"), s.short())
        assertEquals(0L, s.unexplained)
        assertEquals(118_000L, s.closingBalance)
        assertEquals(LocalDate.of(2026, 11, 28).toEpochDay(), s.asOf)
        assertEquals(listOf(LocalDate.of(2026, 11, 20).toEpochDay()), s.lines[0].otherDates)
    }

    @Test
    fun signsFromTheRunningBalanceWhenNonePrinted() {
        val s = read(TestPdf().page {
            text(40, 100, "Date"); text(140, 100, "Details"); right(420, 100, "Amount"); right(520, 100, "Balance")
            text(40, 116, "02 Nov 2026"); text(140, 116, "Opening balance"); right(520, 116, "500.00")
            text(40, 132, "03 Nov 2026"); text(140, 132, "BOOK SHOP"); right(420, 132, "15.50"); right(520, 132, "484.50")
            text(140, 148, "REFUND SHOES"); right(420, 148, "40.00"); right(520, 148, "524.50") // the day only on its first line
            text(40, 164, "05 Nov 2026"); text(140, 164, "CINEMA"); right(420, 164, "9.00"); right(520, 164, "515.50")
        }.bytes())
        assertEquals(listOf("2026-11-03 -1550 BOOK SHOP", "2026-11-03 4000 REFUND SHOES", "2026-11-05 -900 CINEMA"), s.short())
        assertEquals(0L, s.unexplained)
    }

    /** Two pages: the second goes on with the day of the first, after "carried forward" and "brought forward". */
    @Test
    fun aDayThatGoesOnOnTheNextPage() {
        val s = read(TestPdf().page {
            text(40, 100, "Date"); text(140, 100, "Details"); right(400, 100, "Paid out"); right(470, 100, "Paid in"); right(560, 100, "Balance")
            text(40, 116, "01 Nov 2026"); text(140, 116, "BALANCE BROUGHT FORWARD"); right(560, 116, "500.00")
            text(40, 132, "03 Nov 2026"); text(140, 132, "BOOK SHOP"); right(400, 132, "15.50")
            text(140, 148, "BALANCE CARRIED FORWARD"); right(560, 148, "484.50")
            text(140, 164, "PAGE 2 STARTS HERE"); text(140, 180, "BALANCE BROUGHT FORWARD"); right(560, 180, "484.50")
            text(140, 196, "CINEMA"); right(400, 196, "9.00")
            text(40, 212, "04 Nov 2026"); text(140, 212, "REFUND"); right(470, 212, "40.00"); right(560, 212, "515.50")
            text(140, 228, "BALANCE CARRIED FORWARD"); right(560, 228, "515.50")
        }.bytes())
        assertEquals(listOf("2026-11-03 -1550 BOOK SHOP", "2026-11-03 -900 CINEMA", "2026-11-04 4000 REFUND"), s.short())
        assertEquals(0L, s.unexplained)
    }

    /** The next statement of the same bank has the same layout (its columns were confirmed once), another bank's doesn't. */
    @Test
    fun theLayoutIsRecognised() {
        fun month(day: String, shop: String, name: String) = table(TestPdf().page {
            text(40, 100, "Data"); text(140, 100, name); right(500, 100, "Importo")
            text(40, 116, day); text(140, 116, shop); right(500, 116, "-10,00")
            text(40, 132, day); text(140, 132, "BAR"); right(500, 132, "-1.200,00")
        }.bytes()).signature
        assertEquals(month("03/11/2026", "FARMACIA", "Descrizione"), month("04/12/2026", "LIBRERIA LUME DI CITTA", "Descrizione"))
        assertFalse(month("03/11/2026", "FARMACIA", "Descrizione") == month("03/11/2026", "FARMACIA", "Causale"))
        assertTrue(month("03/11/2026", "FARMACIA", "Descrizione").startsWith("pdf:"))
    }

    @Test
    fun otherFilesAreReadAsBefore() {
        val csv = BankStatements.read("x.csv", "Data;Descrizione;Importo\n20/11/2026;Bar;-1,50\n".toByteArray())
        assertEquals("CSV", (csv as StatementFile.Table).table.format)
        assertNull(csv.table.currency)
    }
}

/** Password protection as PDF programs write it (independent from the app's reader, which only reads). */
internal class Lock(val kind: Kind, private val user: String, private val owner: String) {
    enum class Kind(val v: Int, val r: Int, val bytes: Int) { RC4_40(1, 2, 5), RC4_128(2, 3, 16), AES_128(4, 4, 16), AES_256(5, 6, 32) }

    val id = ByteArray(16) { (it * 7 + 1).toByte() }
    private val permissions = -1340
    private val pad = "28BF4E5E4E758A4164004E56FFFA01082E2E00B6D0683E802F0CA9FE6453697A".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun md5(d: ByteArray) = MessageDigest.getInstance("MD5").digest(d)
    private fun rc4(k: ByteArray, d: ByteArray) = Cipher.getInstance("RC4").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "RC4")) }.doFinal(d)
    private fun aes(k: ByteArray, iv: ByteArray, d: ByteArray, padding: String) = Cipher.getInstance("AES/CBC/$padding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(iv)) }.doFinal(d)
    private fun hex(d: ByteArray) = "<" + d.joinToString("") { "%02x".format(it) } + ">"
    private fun rounds(k: ByteArray, d: ByteArray) = (0..19).fold(d) { x, i -> rc4(ByteArray(k.size) { (k[it].toInt() xor i).toByte() }, x) }

    private val key: ByteArray
    /** The /Encrypt dictionary. */
    val dictionary: String

    init {
        if (kind != Kind.AES_256) {
            var ok = md5((owner.toByteArray() + pad).copyOf(32))
            if (kind.r >= 3) repeat(50) { ok = md5(ok) }
            ok = ok.copyOf(kind.bytes)
            val u32 = (user.toByteArray() + pad).copyOf(32)
            val o = if (kind.r == 2) rc4(ok, u32) else rounds(ok, u32)
            var k = md5(u32 + o + ByteArray(4) { (permissions shr (8 * it)).toByte() } + id)
            if (kind.r >= 3) repeat(50) { k = md5(k.copyOf(kind.bytes)) }
            key = k.copyOf(kind.bytes)
            val u = if (kind.r == 2) rc4(key, pad) else rounds(key, md5(pad + id)) + ByteArray(16)
            val filter = if (kind == Kind.AES_128) "/CF<</StdCF<</CFM/AESV2/AuthEvent/DocOpen/Length 16>>>>/StmF/StdCF/StrF/StdCF" else ""
            dictionary = "<</Filter/Standard/V ${kind.v}/R ${kind.r}/Length ${kind.bytes * 8}/P $permissions/O${hex(o)}/U${hex(u)}$filter>>"
        } else {
            key = ByteArray(32) { (it * 5 + 3).toByte() }
            val s = ByteArray(32) { (it * 11 + 9).toByte() }
            val u = hash(user, s.copyOfRange(0, 8), ByteArray(0)) + s.copyOfRange(0, 16)
            val ue = aes(hash(user, s.copyOfRange(8, 16), ByteArray(0)), ByteArray(16), key, "NoPadding")
            val o = hash(owner, s.copyOfRange(16, 24), u) + s.copyOfRange(16, 32)
            val oe = aes(hash(owner, s.copyOfRange(24, 32), u), ByteArray(16), key, "NoPadding")
            val perms = ByteArray(4) { (permissions shr (8 * it)).toByte() } + ByteArray(4) { -1 } + "Tadb1234".toByteArray()
            val sealed = Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")) }.doFinal(perms)
            dictionary = "<</Filter/Standard/V 5/R 6/Length 256/P $permissions/O${hex(o)}/U${hex(u)}/OE${hex(oe)}/UE${hex(ue)}/Perms${hex(sealed)}" +
                "/CF<</StdCF<</CFM/AESV3/AuthEvent/DocOpen/Length 32>>>>/StmF/StdCF/StrF/StdCF>>"
        }
    }

    private fun hash(password: String, salt: ByteArray, extra: ByteArray): ByteArray {
        val p = password.toByteArray()
        var k = MessageDigest.getInstance("SHA-256").digest(p + salt + extra)
        var round = 0
        while (true) {
            var block = ByteArray(0)
            repeat(64) { block += p + k + extra }
            val e = aes(k.copyOfRange(0, 16), k.copyOfRange(16, 32), block, "NoPadding")
            k = MessageDigest.getInstance(listOf("SHA-256", "SHA-384", "SHA-512")[java.math.BigInteger(1, e.copyOf(16)).mod(java.math.BigInteger.valueOf(3)).toInt()]).digest(e)
            round++
            if (round >= 64 && (e.last().toInt() and 255) <= round - 32) return k.copyOf(32)
        }
    }

    fun seal(d: ByteArray, num: Int): ByteArray {
        val salt = byteArrayOf(num.toByte(), (num shr 8).toByte(), 0, 0, 0)
        val iv = ByteArray(16) { (num + it).toByte() }
        return when (kind) {
            Kind.RC4_40, Kind.RC4_128 -> rc4(md5(key + salt).copyOf(minOf(key.size + 5, 16)), d)
            Kind.AES_128 -> iv + aes(md5(key + salt + "sAlT".toByteArray()), iv, d, "PKCS5Padding")
            Kind.AES_256 -> iv + aes(key, iv, d, "PKCS5Padding")
        }
    }
}

/**
 * Writes a small PDF: text at a place counted from the top left, in points. [compress] packs the pages, [packed]
 * puts the other objects in a compressed stream, [coded] uses a font whose codes only its own table explains.
 */
internal class TestPdf(private val compress: Boolean = false, private val packed: Boolean = false, private val coded: Boolean = false, private val rotate: Int = 0, private val lock: Lock? = null) {
    private val content = StringBuilder()
    private val size = 9.0

    fun page(draw: TestPdf.() -> Unit): TestPdf { draw(); return this }

    fun text(x: Int, y: Int, t: String) = draw(x.toDouble(), y, t)
    fun right(x: Int, y: Int, t: String) = draw(x - t.length * 0.6 * size, y, t)

    private fun draw(x: Double, y: Int, t: String) {
        val matrix = when (rotate) { 90 -> "0 1 -1 0 $y $x"; 270 -> "0 -1 1 0 ${595 - y} ${842 - x}"; else -> "1 0 0 1 $x ${842 - y}" }
        val shown = if (coded) "<" + t.map { "%04X".format(it.code + 3) }.joinToString("") + ">" else "(" + t.replace("(", "\\(").replace(")", "\\)").replace('€', '\u0080') + ")"
        content.append("BT /F1 $size Tf $matrix Tm $shown Tj ET\n")
    }

    private fun deflate(d: ByteArray): ByteArray {
        val z = Deflater(); z.setInput(d); z.finish()
        val out = ByteArrayOutputStream(); val buf = ByteArray(4096)
        while (!z.finished()) out.write(buf, 0, z.deflate(buf))
        return out.toByteArray()
    }

    fun bytes(): ByteArray {
        val plain = LinkedHashMap<Int, String>()
        plain[1] = "<</Type/Catalog/Pages 2 0 R>>"
        plain[2] = "<</Type/Pages/Kids[3 0 R]/Count 1/MediaBox[0 0 595 842]>>"
        plain[3] = "<</Type/Page/Parent 2 0 R/Rotate $rotate/Resources<</Font<</F1 5 0 R>>>>/Contents 4 0 R>>"
        plain[5] = if (coded) "<</Type/Font/Subtype/Type0/BaseFont/AAAAAA+Test/Encoding/Identity-H/DescendantFonts[6 0 R]/ToUnicode 7 0 R>>" else "<</Type/Font/Subtype/Type1/BaseFont/Courier/Encoding/WinAnsiEncoding>>"
        val streams = LinkedHashMap<Int, Pair<String, ByteArray>>()
        fun packing(d: ByteArray, extra: String = "") = if (compress) "$extra/Filter/FlateDecode" to deflate(d) else extra to d
        streams[4] = packing(content.toString().toByteArray(Charsets.ISO_8859_1))
        if (coded) {
            plain[6] = "<</Type/Font/Subtype/CIDFontType2/BaseFont/AAAAAA+Test/CIDSystemInfo<</Registry(Adobe)/Ordering(Identity)/Supplement 0>>/DW 600>>"
            streams[7] = packing("1 begincodespacerange <0000> <FFFF> endcodespacerange 1 beginbfrange <0023> <0082> <0020> endbfrange".toByteArray())
        }
        lock?.let { plain[9] = it.dictionary }
        val out = ByteArrayOutputStream()
        val at = java.util.TreeMap<Int, Int>()
        fun put(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        put("%PDF-1.7\n")
        if (packed) {
            val index = StringBuilder(); val body = StringBuilder()
            plain.forEach { (n, v) -> index.append("$n ${body.length} "); body.append(v).append(' ') }
            streams[8] = packing((index.toString() + body).toByteArray(), "/Type/ObjStm/N ${plain.size}/First ${index.length}")
        } else plain.forEach { (n, v) -> at[n] = out.size(); put("$n 0 obj\n$v\nendobj\n") }
        streams.forEach { (n, s) ->
            val d = lock?.seal(s.second, n) ?: s.second
            at[n] = out.size(); put("$n 0 obj\n<<${s.first}/Length ${d.size}>>\nstream\n"); out.write(d); put("\nendstream\nendobj\n")
        }
        val security = lock?.let { l -> "/Encrypt 9 0 R/ID[<${l.id.joinToString("") { "%02x".format(it) }}><00>]" }.orEmpty()
        val start = out.size()
        put("xref\n0 1\n0000000000 65535 f \n")
        at.forEach { (n, p) -> put("$n 1\n${p.toString().padStart(10, '0')} 00000 n \n") }
        put("trailer\n<</Size 10/Root 1 0 R$security>>\nstartxref\n$start\n%%EOF\n")
        return out.toByteArray()
    }
}
