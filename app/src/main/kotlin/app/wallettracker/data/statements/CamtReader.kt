package app.wallettracker.data.statements

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * CAMT.053 (ISO 20022 "bank to customer statement", the XML many European banks offer; camt.052 reports too).
 * The file is only read: no links inside it are ever followed.
 */
object CamtReader {
    fun read(bytes: ByteArray): Statement {
        require(!Values.tooDeep(bytes)) { "too deep" }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val root = factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes)).documentElement
        // A file with more than one account: the first one with movements (they can't be put on one account of the app).
        val every = (all(root, "Stmt") + all(root, "Rpt")).map { it to (it.text("Acct", "Id", "IBAN") ?: it.text("Acct", "Id", "Othr", "Id")) }
        val chosen = (every.firstOrNull { (s, id) -> id != null && s.kids("Ntry").isNotEmpty() } ?: every.firstOrNull())?.second
        val statements = every.filter { (_, id) -> id == null || id == chosen }.map { it.first }
        val reversals = HashSet<Int>()
        var account = ""
        var currency: String? = null
        var opening: Long? = null
        var closing: Long? = null
        val lines = ArrayList<StatementLine>()
        statements.forEach { st ->
            account = st.text("Acct", "Id", "IBAN") ?: st.text("Acct", "Id", "Othr", "Id") ?: account
            currency = st.text("Acct", "Ccy") ?: currency
            st.kids("Bal").forEach { b ->
                val code = b.text("Tp", "CdOrPrtry", "Cd")
                val amt = b.signedAmount() ?: return@forEach
                when (code) {
                    "OPBD", "PRCD" -> if (opening == null) opening = amt
                    "CLBD" -> closing = amt
                }
            }
            st.kids("Ntry").forEach { e ->
                // Of a reversal (<RvslInd>), <CdtDbtInd> says which way the money went this time.
                val amount = e.signedAmount() ?: return@forEach
                val date = listOf(e.text("BookgDt", "Dt"), e.text("BookgDt", "DtTm"), e.text("ValDt", "Dt"), e.text("ValDt", "DtTm"))
                    .firstNotNullOfOrNull { d -> d?.let { StatementDates.parse(it.take(10), "ymd") } } ?: return@forEach
                val status = e.text("Sts", "Cd") ?: e.text("Sts")
                val tx = all(e, "TxDtls").firstOrNull()
                val debit = amount < 0
                val party = tx?.let { t ->
                    if (debit) t.text("RltdPties", "Cdtr", "Nm") ?: t.text("RltdPties", "Cdtr", "Pty", "Nm")
                    else t.text("RltdPties", "Dbtr", "Nm") ?: t.text("RltdPties", "Dbtr", "Pty", "Nm")
                }
                val remittance = tx?.let { all(it, "Ustrd").mapNotNull { u -> u.textContent?.trim()?.takeIf { s -> s.isNotEmpty() } }.joinToString(" ") }
                val extra = e.text("AddtlNtryInf") ?: tx?.text("AddtlTxInf")
                val parts = listOfNotNull(party, remittance, extra).filter { it.isNotBlank() }
                val description = parts.filterIndexed { i, p -> parts.withIndex().none { (j, o) -> j != i && o.length > p.length && o.contains(p, true) } }.distinct().joinToString(" · ")
                val ref = e.text("AcctSvcrRef") ?: e.text("NtryRef") ?: tx?.text("Refs", "AcctSvcrRef") ?: tx?.text("Refs", "EndToEndId")?.takeIf { !it.equals("NOTPROVIDED", true) }
                if (e.text("RvslInd").equals("true", true)) reversals += lines.size
                lines += StatementLine(
                    date = date, amount = amount, description = description,
                    bankType = e.text("BkTxCd", "Prtry", "Cd") ?: e.text("BkTxCd", "Domn", "Fmly", "SubFmlyCd").orEmpty(),
                    pending = status == "PDNG" || status == "INFO", ref = ref,
                )
            }
        }
        val st = Statement("camt:" + Values.key(account), "CAMT.053", lines, opening, closing, currency, accountsInFile = maxOf(1, every.mapNotNull { it.second }.distinct().size))
        // Some banks leave there the way of the payment that was reversed: then the balances only add up with the opposite.
        if (reversals.isEmpty() || (st.unexplained ?: 0L) == 0L) return st
        return st.copy(lines = lines.mapIndexed { i, l -> if (i in reversals) l.copy(amount = -l.amount) else l }).takeIf { it.unexplained == 0L } ?: st
    }

    private fun Element.kids(name: String): List<Element> {
        val out = ArrayList<Element>()
        val nodes = childNodes
        for (i in 0 until nodes.length) (nodes.item(i) as? Element)?.takeIf { (it.localName ?: it.tagName.substringAfter(':')) == name }?.let(out::add)
        return out
    }

    private fun Element.path(vararg names: String): Element? = names.fold(this as Element?) { e, n -> e?.kids(n)?.firstOrNull() }

    private fun Element.text(vararg names: String): String? = path(*names)?.textContent?.trim()?.takeIf { it.isNotEmpty() }

    private fun all(e: Element, name: String): List<Element> {
        val list = e.getElementsByTagNameNS("*", name)
        return (0 until list.length).mapNotNull { list.item(it) as? Element }
    }

    /** The element's <Amt>, negative when <CdtDbtInd> says DBIT. */
    private fun Element.signedAmount(): Long? {
        val v = Values.number(text("Amt"), decimalComma = false) ?: return null
        val c = Values.cents(v)
        return if (text("CdtDbtInd") == "DBIT") -c else c
    }
}
