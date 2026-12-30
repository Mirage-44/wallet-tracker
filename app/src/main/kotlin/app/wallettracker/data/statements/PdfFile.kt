package app.wallettracker.data.statements

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A PDF statement the app can't read, and why. */
class PdfProblem(val reason: Reason) : Exception(reason.name) {
    enum class Reason {
        /** Locked: it needs the password the bank gave the user. */
        PASSWORD,
        WRONG_PASSWORD,
        /** No text inside: a scan or a photo. */
        NO_TEXT,
        /** Text, but no lines with a date and an amount. */
        NO_LINES,
    }
}

internal data class PdfName(val v: String)
internal data class PdfRef(val num: Int)
internal class PdfString(val bytes: ByteArray)

/** An operator or keyword ("Tj", "obj", "endbfchar"). */
internal data class PdfWordOp(val v: String)
internal class PdfStream(val dict: Map<String, Any?>, val num: Int, val gen: Int, val start: Int, val roughEnd: Int)

/** Reads PDF values one after the other: numbers (Double), names, strings, lists, dictionaries, operators. */
internal class PdfLexer(private val b: ByteArray, var pos: Int = 0, private val refs: Boolean = true) {
    object End

    private fun at(i: Int): Int = if (i in b.indices) b[i].toInt() and 255 else -1
    private fun space(c: Int) = c == 32 || c == 10 || c == 13 || c == 9 || c == 12 || c == 0
    private fun delimiter(c: Int) = c == -1 || space(c) || c.toChar() in "()<>[]{}/%"

    fun skipSpace() {
        while (pos < b.size) {
            val c = at(pos)
            if (space(c)) pos++
            else if (c == '%'.code) while (pos < b.size && at(pos) != 10 && at(pos) != 13) pos++
            else return
        }
    }

    fun next(depth: Int = 0): Any? {
        require(depth < 100) { "too deep" }
        skipSpace()
        val c = at(pos)
        if (c == -1) return End
        return when (c.toChar()) {
            '/' -> name()
            '(' -> literal()
            '[' -> {
                pos++
                val out = ArrayList<Any?>()
                while (true) {
                    val v = next(depth + 1)
                    if (v === End || v == PdfWordOp("]")) break
                    out += v
                }
                out
            }
            ']' -> { pos++; PdfWordOp("]") }
            '<' -> if (at(pos + 1) == '<'.code) dictionary(depth) else hex()
            '>' -> { pos += if (at(pos + 1) == '>'.code) 2 else 1; PdfWordOp(">>") }
            '{', '}', ')' -> { pos++; PdfWordOp(c.toChar().toString()) }
            in '0'..'9', '+', '-', '.' -> number()
            else -> {
                val s = pos
                while (!delimiter(at(pos))) pos++
                when (val w = String(b, s, pos - s, Charsets.ISO_8859_1)) { "true" -> true; "false" -> false; "null" -> null; else -> PdfWordOp(w) }
            }
        }
    }

    private fun number(): Any {
        val s = pos
        while (!delimiter(at(pos))) pos++
        val t = String(b, s, pos - s, Charsets.ISO_8859_1)
        val v = t.toDoubleOrNull() ?: Regex("[+-]?\\d*\\.?\\d*").find(t.trimStart('-', '+').let { if (t.startsWith("-")) "-$it" else it })?.value?.toDoubleOrNull() ?: 0.0
        // "12 0 R": a reference to another object.
        if (refs && t.isNotEmpty() && t.all { it.isDigit() } && t.length < 10) {
            var p = pos
            while (space(at(p))) p++
            val g = p
            while (at(p) in '0'.code..'9'.code) p++
            if (p > g) {
                val afterGen = p
                while (space(at(p))) p++
                if (p > afterGen && at(p) == 'R'.code && delimiter(at(p + 1))) { pos = p + 1; return PdfRef(t.toInt()) }
            }
        }
        return v
    }

    private fun name(): PdfName {
        pos++
        val sb = StringBuilder()
        while (!delimiter(at(pos))) {
            val c = at(pos)
            val h = if (c == '#'.code) Character.digit(at(pos + 1), 16) * 16 + Character.digit(at(pos + 2), 16) else -1
            if (h >= 0) { sb.append(h.toChar()); pos += 3 } else { sb.append(c.toChar()); pos++ }
        }
        return PdfName(sb.toString())
    }

    private fun dictionary(depth: Int): Map<String, Any?> {
        pos += 2
        val out = HashMap<String, Any?>()
        while (true) {
            val k = next(depth + 1)
            if (k === End || k == PdfWordOp(">>")) break
            if (k !is PdfName) continue
            val v = next(depth + 1)
            if (v === End || v == PdfWordOp(">>")) break
            out[k.v] = v
        }
        return out
    }

    private fun hex(): PdfString {
        pos++
        val out = ByteArrayOutputStream()
        var high = -1
        while (pos < b.size && at(pos) != '>'.code) {
            val d = Character.digit(at(pos++), 16)
            if (d < 0) continue
            if (high < 0) high = d else { out.write(high * 16 + d); high = -1 }
        }
        pos++
        if (high >= 0) out.write(high * 16)
        return PdfString(out.toByteArray())
    }

    private fun literal(): PdfString {
        pos++
        val out = ByteArrayOutputStream()
        var open = 1
        while (pos < b.size) {
            val c = at(pos++)
            when (c.toChar()) {
                '(' -> { open++; out.write(c) }
                ')' -> { if (--open == 0) break; out.write(c) }
                '\\' -> {
                    val e = at(pos++)
                    when (e.toChar()) {
                        'n' -> out.write(10); 'r' -> out.write(13); 't' -> out.write(9); 'b' -> out.write(8); 'f' -> out.write(12)
                        '\r' -> if (at(pos) == 10) pos++
                        '\n' -> Unit
                        in '0'..'7' -> {
                            var v = e - 48
                            repeat(2) { if (at(pos) in '0'.code..'7'.code) v = v * 8 + (at(pos++) - 48) }
                            out.write(v and 255)
                        }
                        else -> if (e >= 0) out.write(e)
                    }
                }
                else -> out.write(c)
            }
        }
        return PdfString(out.toByteArray())
    }
}

/**
 * The objects of a PDF file, without any library: just what's needed to get at the text of its pages.
 * Every object is found by going through the file from start to end (later copies win), so files with a
 * broken table of contents are read too. Locked files are opened with [password] ("" opens the many bank
 * PDFs that are only protected against changes).
 */
internal class PdfFile(private val b: ByteArray, password: String = "") {
    private class Entry(val value: Any?, val position: Int)

    private val objects = HashMap<Int, Entry>()
    private val trailer = HashMap<String, Any?>()
    private var crypt: PdfCrypt? = null

    init {
        scan()
        val enc = dict(trailer["Encrypt"])
        if (enc.isNotEmpty()) {
            val id = ((resolve(trailer["ID"]) as? List<*>)?.firstOrNull()?.let(::resolve) as? PdfString)?.bytes ?: ByteArray(0)
            crypt = PdfCrypt(enc.mapValues { resolve(it.value) }, id, password, ::dict)
        }
        unpackObjectStreams()
    }

    // ---------------------------------------------------------------- finding the objects

    private fun matches(i: Int, word: String): Boolean = i >= 0 && i + word.length <= b.size && word.indices.all { b[i + it].toInt() == word[it].code }

    private fun indexOf(word: String, from: Int): Int {
        var i = from
        while (i <= b.size - word.length) { if (matches(i, word)) return i; i++ }
        return -1
    }

    private fun scan() {
        var i = 0
        while (i < b.size - 3) {
            when (b[i].toInt()) {
                'o'.code -> if (matches(i, "obj") && i > 3 && b[i - 1].toInt() != 'd'.code) { i = maxOf(i + 3, objectAt(i)); continue }
                't'.code -> if (matches(i, "trailer")) {
                    runCatching { PdfLexer(b, i + 7).next() as? Map<*, *> }.getOrNull()?.let(::keepTrailer)
                    i += 7; continue
                }
            }
            i++
        }
    }

    private fun keepTrailer(t: Map<*, *>) = listOf("Root", "Encrypt", "ID").forEach { k -> t[k]?.let { trailer[k] = it } }

    /** The object whose "obj" keyword is at [i]; returns where to go on from. */
    private fun objectAt(i: Int): Int {
        var p = i - 1
        fun digits(): Int? {
            while (p >= 0 && b[p].toInt() in listOf(32, 10, 13, 9)) p--
            val end = p
            while (p >= 0 && b[p].toInt() in 48..57) p--
            return if (p == end) null else String(b, p + 1, end - p, Charsets.ISO_8859_1).toIntOrNull()
        }
        val gen = digits() ?: return i + 3
        val num = digits() ?: return i + 3
        val lx = PdfLexer(b, i + 3)
        val value = try { lx.next() } catch (e: IllegalArgumentException) { return i + 3 }
        if (value === PdfLexer.End) return b.size
        val dict = value as? Map<*, *>
        lx.skipSpace()
        if (dict == null || !matches(lx.pos, "stream")) { objects[num] = Entry(value, i); return lx.pos }
        var start = lx.pos + 6
        if (start < b.size && b[start].toInt() == 13) start++
        if (start < b.size && b[start].toInt() == 10) start++
        @Suppress("UNCHECKED_CAST") val d = dict as Map<String, Any?>
        val given = (d["Length"] as? Double)?.toInt()?.takeIf { endsAt(start + it) }
        val end = if (given != null) start + given else indexOf("endstream", start).let { if (it < 0) b.size else it }
        objects[num] = Entry(PdfStream(d, num, gen, start, end), i)
        if (d["Type"] == PdfName("XRef")) keepTrailer(d)
        return end
    }

    private fun endsAt(i: Int): Boolean {
        var p = i
        while (p in b.indices && b[p].toInt() in listOf(32, 10, 13)) p++
        return i <= b.size && matches(p, "endstream")
    }

    /** Newer files keep most objects packed inside compressed streams. */
    private fun unpackObjectStreams() {
        val packed = objects.values.filter { ((it.value as? PdfStream)?.dict?.get("Type")) == PdfName("ObjStm") }.sortedBy { it.position }
        packed.forEach { e ->
            val s = e.value as PdfStream
            runCatching {
                val data = data(s)
                val n = number(s.dict["N"])?.toInt() ?: 0
                val first = number(s.dict["First"])?.toInt() ?: 0
                val head = PdfLexer(data)
                val index = (0 until n).map { (head.next() as Double).toInt() to (head.next() as Double).toInt() }
                index.forEach { (num, offset) ->
                    val old = objects[num]
                    if (old == null || old.position <= e.position) objects[num] = Entry(PdfLexer(data, first + offset).next(), e.position)
                }
            }
        }
    }

    // ---------------------------------------------------------------- values

    fun resolve(v: Any?): Any? {
        var o = v
        repeat(20) { if (o is PdfRef) o = objects[(o as PdfRef).num]?.value else return o }
        return null
    }

    @Suppress("UNCHECKED_CAST")
    fun dict(v: Any?): Map<String, Any?> = when (val o = resolve(v)) { is Map<*, *> -> o as Map<String, Any?>; is PdfStream -> o.dict; else -> emptyMap() }
    fun list(v: Any?): List<Any?> = resolve(v) as? List<Any?> ?: emptyList()
    fun number(v: Any?): Double? = resolve(v) as? Double
    fun name(v: Any?): String? = (resolve(v) as? PdfName)?.v

    /** The pages in order, each with what it inherits from its parents. */
    fun pages(): List<Map<String, Any?>> {
        val out = ArrayList<Map<String, Any?>>()
        val seen = HashSet<Any?>()
        fun visit(v: Any?, inherited: Map<String, Any?>) {
            if (v is PdfRef && !seen.add(v)) return
            val d = dict(v)
            val merged = inherited + listOf("Resources", "MediaBox", "CropBox", "Rotate").mapNotNull { k -> d[k]?.let { k to it } }
            if (d["Kids"] != null) list(d["Kids"]).forEach { visit(it, merged) } else if (d.isNotEmpty()) out += d + merged
        }
        visit(dict(trailer["Root"])["Pages"], emptyMap())
        return out.ifEmpty {
            objects.entries.sortedBy { it.value.position }.map { dict(it.value.value) }.filter { it["Type"] == PdfName("Page") }
        }
    }

    // ---------------------------------------------------------------- streams

    /** A stream's content: unlocked and unpacked. Pictures and unknown packings give nothing. */
    fun data(s: PdfStream): ByteArray {
        val length = number(s.dict["Length"])?.toInt()?.takeIf { it >= 0 && endsAt(s.start + it) }
        var end = if (length != null) s.start + length else s.roughEnd
        if (length == null && end > s.start && b[end - 1].toInt() == 10) end--
        if (length == null && end > s.start && b[end - 1].toInt() == 13) end--
        var bytes = b.copyOfRange(s.start, maxOf(end, s.start))
        val filters = resolve(s.dict["Filter"] ?: s.dict["F"]).let { f -> if (f is List<*>) f.map { name(it) } else listOfNotNull(name(f)) }
        val parms = resolve(s.dict["DecodeParms"] ?: s.dict["DP"]).let { p -> if (p is List<*>) p.map { dict(it) } else listOf(dict(p)) }
        crypt?.takeIf { "Crypt" !in filters && s.dict["Type"] != PdfName("XRef") }?.let { bytes = it.open(bytes, s.num, s.gen) }
        filters.forEachIndexed { i, f ->
            bytes = when (f) {
                "FlateDecode", "Fl" -> unpredict(inflate(bytes), parms.getOrElse(i) { emptyMap() })
                "ASCIIHexDecode", "AHx" -> (PdfLexer(byteArrayOf('<'.code.toByte()) + bytes).next() as PdfString).bytes
                "ASCII85Decode", "A85" -> ascii85(bytes)
                "RunLengthDecode", "RL" -> runLength(bytes)
                "Crypt" -> bytes
                else -> return ByteArray(0)
            }
        }
        return bytes
    }

    private fun inflate(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size * 4)
        val z = Inflater()
        try {
            z.setInput(bytes)
            val buf = ByteArray(16_384)
            while (!z.finished() && out.size() < MAX_UNPACKED) {
                val n = z.inflate(buf)
                if (n == 0 && (z.needsInput() || z.needsDictionary())) break
                out.write(buf, 0, n)
            }
        } catch (e: java.util.zip.DataFormatException) {
            // A damaged end: what was unpacked so far is still good.
        } finally {
            z.end()
        }
        return out.toByteArray()
    }

    private fun unpredict(d: ByteArray, p: Map<String, Any?>): ByteArray {
        val predictor = number(p["Predictor"])?.toInt() ?: 1
        if (predictor < 10) return d
        val bpp = maxOf(1, (number(p["Colors"])?.toInt() ?: 1) * (number(p["BitsPerComponent"])?.toInt() ?: 8) / 8)
        val row = maxOf(1, ((number(p["Columns"])?.toInt() ?: 1) * (number(p["Colors"])?.toInt() ?: 1) * (number(p["BitsPerComponent"])?.toInt() ?: 8) + 7) / 8)
        val out = ByteArrayOutputStream(d.size)
        var prev = ByteArray(row)
        var i = 0
        while (i < d.size) {
            val type = d[i++].toInt()
            val cur = ByteArray(row)
            for (x in 0 until minOf(row, d.size - i)) {
                val left = if (x >= bpp) cur[x - bpp].toInt() and 255 else 0
                val up = prev[x].toInt() and 255
                val corner = if (x >= bpp) prev[x - bpp].toInt() and 255 else 0
                val add = when (type) {
                    1 -> left; 2 -> up; 3 -> (left + up) / 2
                    4 -> { val e = left + up - corner; val a = Math.abs(e - left); val u = Math.abs(e - up); val c = Math.abs(e - corner); if (a <= u && a <= c) left else if (u <= c) up else corner }
                    else -> 0
                }
                cur[x] = (d[i + x] + add).toByte()
            }
            i += row
            out.write(cur)
            prev = cur
        }
        return out.toByteArray()
    }

    private fun ascii85(d: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var v = 0L
        var n = 0
        for (x in d) {
            val c = x.toInt() and 255
            if (c == '~'.code) break
            if (c == 'z'.code && n == 0) { out.write(ByteArray(4)); continue }
            if (c !in 33..117) continue
            v = v * 85 + (c - 33); n++
            if (n == 5) { for (k in 3 downTo 0) out.write((v shr (8 * k)).toInt() and 255); v = 0; n = 0 }
        }
        if (n > 1) {
            repeat(5 - n) { v = v * 85 + 84 }
            for (k in 3 downTo 5 - n) out.write((v shr (8 * k)).toInt() and 255)
        }
        return out.toByteArray()
    }

    private fun runLength(d: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < d.size) {
            val n = d[i++].toInt() and 255
            if (n == 128) break
            if (n < 128) { val k = minOf(n + 1, d.size - i); out.write(d, i, k); i += k } else if (i < d.size) { repeat(257 - n) { out.write(d[i].toInt()) }; i++ }
        }
        return out.toByteArray()
    }

    private companion object { const val MAX_UNPACKED = 80_000_000 }
}

/** The PDF standard's password protection (40 to 256 bits), for reading: works out the key from the password. */
internal class PdfCrypt(enc: Map<String, Any?>, private val id: ByteArray, password: String, dict: (Any?) -> Map<String, Any?>) {
    private enum class Method { NONE, RC4, AES }

    private val version = (enc["V"] as? Double)?.toInt() ?: 0
    private val revision = (enc["R"] as? Double)?.toInt() ?: 2
    private val o = (enc["O"] as? PdfString)?.bytes ?: ByteArray(0)
    private val u = (enc["U"] as? PdfString)?.bytes ?: ByteArray(0)
    private val permissions = (enc["P"] as? Double)?.toLong()?.toInt() ?: 0
    private val metadata = enc["EncryptMetadata"] != false
    private val keySize = if (version == 1) 5 else if (version >= 4) 16 else (((enc["Length"] as? Double)?.toInt() ?: 40) / 8).coerceIn(5, 16)
    private val method: Method = if (version < 4) Method.RC4 else {
        val filter = dict(dict(enc["CF"])[(enc["StmF"] as? PdfName)?.v ?: "Identity"])
        when ((filter["CFM"] as? PdfName)?.v) { "V2" -> Method.RC4; "AESV2", "AESV3" -> Method.AES; else -> Method.NONE }
    }
    private val key: ByteArray = when {
        version >= 5 -> modernKey(password.toByteArray(Charsets.UTF_8).let { it.copyOf(minOf(it.size, 127)) }, enc)
        else -> password.toByteArray(Charsets.ISO_8859_1).let { p -> classicKey(p) ?: classicKey(userPasswordFromOwner(p)) }
    } ?: throw PdfProblem(if (password.isEmpty()) PdfProblem.Reason.PASSWORD else PdfProblem.Reason.WRONG_PASSWORD)

    fun open(d: ByteArray, num: Int, gen: Int): ByteArray {
        if (method == Method.NONE) return d
        val k = if (version >= 5) key else {
            val salt = byteArrayOf(num.toByte(), (num shr 8).toByte(), (num shr 16).toByte(), gen.toByte(), (gen shr 8).toByte())
            md5(key + salt + (if (method == Method.AES) "sAlT".toByteArray() else ByteArray(0))).copyOf(minOf(key.size + 5, 16))
        }
        if (method == Method.RC4) return rc4(k, d)
        if (d.size < 32) return ByteArray(0)
        val whole = (d.size - 16) / 16 * 16
        val plain = aes(Cipher.DECRYPT_MODE, k, d.copyOf(16), d.copyOfRange(16, 16 + whole))
        val pad = plain.last().toInt()
        return if (pad in 1..16) plain.copyOf(plain.size - pad) else plain
    }

    // ----- up to 128 bits (revisions 2 to 4)

    private fun padded(p: ByteArray) = (p + PAD).copyOf(32)

    private fun classicKey(p: ByteArray): ByteArray? {
        val perms = ByteArray(4) { (permissions shr (8 * it)).toByte() }
        var k = md5(padded(p) + o.copyOf(32) + perms + id + (if (revision >= 4 && !metadata) ByteArray(4) { -1 } else ByteArray(0)))
        if (revision >= 3) repeat(50) { k = md5(k.copyOf(keySize)) }
        k = k.copyOf(keySize)
        val check = if (revision == 2) rc4(k, PAD) else (0..19).fold(md5(PAD + id)) { d, i -> rc4(k.xor(i), d) }
        return k.takeIf { check.copyOf(16).contentEquals(u.copyOf(16)) }
    }

    /** The user may type the owner's password: it opens the file too. */
    private fun userPasswordFromOwner(p: ByteArray): ByteArray {
        var k = md5(padded(p))
        if (revision >= 3) repeat(50) { k = md5(k) }
        k = k.copyOf(keySize)
        return if (revision == 2) rc4(k, o.copyOf(32)) else (19 downTo 0).fold(o.copyOf(32)) { d, i -> rc4(k.xor(i), d) }
    }

    // ----- 256 bits (revisions 5 and 6)

    private fun modernKey(p: ByteArray, enc: Map<String, Any?>): ByteArray? {
        if (u.size < 48 || o.size < 48) return null
        fun unlock(from: ByteArray, wrapped: Any?, extra: ByteArray): ByteArray? {
            if (!hash(p, from.copyOfRange(32, 40), extra).contentEquals(from.copyOf(32))) return null
            val w = (wrapped as? PdfString)?.bytes?.takeIf { it.size >= 32 } ?: return null
            return aes(Cipher.DECRYPT_MODE, hash(p, from.copyOfRange(40, 48), extra), ByteArray(16), w.copyOf(32))
        }
        return unlock(u, enc["UE"], ByteArray(0)) ?: unlock(o, enc["OE"], u.copyOf(48))
    }

    private fun hash(p: ByteArray, salt: ByteArray, extra: ByteArray): ByteArray {
        var k = sha(256, p + salt + extra)
        if (revision < 6) return k
        var i = 0
        var last = 0
        while (i < 64 || last > i - 32) {
            val block = p + k + extra
            val many = ByteArray(block.size * 64) { block[it % block.size] }
            val e = aes(Cipher.ENCRYPT_MODE, k.copyOf(16), k.copyOfRange(16, 32), many)
            k = sha(intArrayOf(256, 384, 512)[(0 until 16).sumOf { e[it].toInt() and 255 } % 3], e)
            last = e.last().toInt() and 255
            i++
        }
        return k.copyOf(32)
    }

    private fun ByteArray.xor(i: Int) = ByteArray(size) { (this[it].toInt() xor i).toByte() }
    private fun md5(d: ByteArray) = MessageDigest.getInstance("MD5").digest(d)
    private fun sha(bits: Int, d: ByteArray) = MessageDigest.getInstance("SHA-$bits").digest(d)

    private fun aes(mode: Int, k: ByteArray, iv: ByteArray, d: ByteArray): ByteArray =
        Cipher.getInstance("AES/CBC/NoPadding").apply { init(mode, SecretKeySpec(k, "AES"), IvParameterSpec(iv)) }.doFinal(d)

    private fun rc4(k: ByteArray, d: ByteArray): ByteArray {
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0..255) { j = (j + s[i] + (k[i % k.size].toInt() and 255)) and 255; val t = s[i]; s[i] = s[j]; s[j] = t }
        var a = 0
        var c = 0
        return ByteArray(d.size) {
            a = (a + 1) and 255; c = (c + s[a]) and 255
            val t = s[a]; s[a] = s[c]; s[c] = t
            (d[it].toInt() xor s[(s[a] + s[c]) and 255]).toByte()
        }
    }

    private companion object {
        val PAD = intArrayOf(
            0x28, 0xBF, 0x4E, 0x5E, 0x4E, 0x75, 0x8A, 0x41, 0x64, 0x00, 0x4E, 0x56, 0xFF, 0xFA, 0x01, 0x08,
            0x2E, 0x2E, 0x00, 0xB6, 0xD0, 0x68, 0x3E, 0x80, 0x2F, 0x0C, 0xA9, 0xFE, 0x64, 0x53, 0x69, 0x7A,
        ).map { it.toByte() }.toByteArray()
    }
}
