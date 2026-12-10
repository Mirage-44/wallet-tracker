package app.wallettracker.data

import android.content.Context
import java.io.File

/** A cryptocurrency the app knows by name. [id] is CoinGecko's id (e.g. "bitcoin"), [symbol] in capitals. */
data class Coin(val id: String, val symbol: String, val name: String)

/**
 * The coins the app can suggest while typing, searched offline, biggest first.
 *
 * Built in: the 500 biggest coins (`assets/crypto/coins.tsv`, made with CoinGecko's public list). Every price download
 * fetches the current 500 biggest anyway (the same request for everyone), so that fresher list is saved on the phone
 * and used from then on: a new coin that becomes popular appears by itself. Coins outside the list can be found
 * with "Search online" (through Tor) or typed by hand.
 */
object CoinList {
    /** The coins of 2.4.0, so a coin saved then is still recognised before the list is loaded. */
    private val first = listOf(
        Coin("bitcoin", "BTC", "Bitcoin"), Coin("ethereum", "ETH", "Ethereum"), Coin("tether", "USDT", "Tether"),
        Coin("usd-coin", "USDC", "USDC"), Coin("solana", "SOL", "Solana"), Coin("chainlink", "LINK", "Chainlink"),
        Coin("dai", "DAI", "Dai"), Coin("monero", "XMR", "Monero"),
    )

    @Volatile private var coins: List<Coin> = first
    @Volatile private var cache: File? = null

    fun all(): List<Coin> = coins

    /** Loads the built-in list and the fresher one saved by the last price download. Once; cheap (~15 KB). */
    fun init(context: Context) {
        if (cache != null) return
        val file = File(context.filesDir, "coins-top.tsv")
        val saved = runCatching { if (file.exists()) parse(file.readText()) else emptyList() }.getOrDefault(emptyList())
        val builtIn = runCatching { context.assets.open("crypto/coins.tsv").bufferedReader().use { parse(it.readText()) } }.getOrDefault(emptyList())
        coins = (saved + builtIn + first).distinctBy { it.id }
        cache = file
    }

    /** After a price download: the newest list of the biggest coins first, then everything known before. */
    fun refresh(top: List<Coin>) {
        if (top.size < 50) return // a cut-off answer: keep what we have
        coins = (top + coins).distinctBy { it.id }
        cache?.let { f -> runCatching { f.writeText(format(top)) } }
    }

    fun byId(id: String?): Coin? = id?.let { i -> coins.firstOrNull { it.id == i } }

    /** The biggest known coin with exactly this symbol (a typed "BTC" means Bitcoin), or null. */
    fun idForSymbol(symbol: String): String? = coins.firstOrNull { it.symbol.equals(symbol.trim(), ignoreCase = true) }?.id

    fun search(query: String, limit: Int = 6): List<Coin> = search(coins, query, limit)

    /**
     * Coins matching what's typed, best first: the exact symbol or name, then names and symbols starting with it,
     * then a word of the name starting with it, then (3+ letters) names containing it. Ties: the bigger coin first.
     */
    fun search(list: List<Coin>, query: String, limit: Int = 6): List<Coin> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        fun score(c: Coin): Int? = when {
            c.symbol.equals(q, true) -> 0
            c.name.equals(q, true) -> 1
            c.name.startsWith(q, true) -> 2
            c.symbol.startsWith(q, true) -> 3
            c.name.split(' ', '-', '.').any { it.startsWith(q, true) } -> 4
            q.length >= 3 && c.name.contains(q, true) -> 5
            else -> null
        }
        return list.withIndex()
            .mapNotNull { (i, c) -> score(c)?.let { Triple(it, i, c) } }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .take(limit)
            .map { it.third }
    }

    fun parse(text: String): List<Coin> = text.lineSequence().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size < 3 || p[0].isBlank() || p[1].isBlank()) null else Coin(p[0].trim(), p[1].trim().uppercase(), p[2].trim())
    }.toList()

    fun format(list: List<Coin>): String = list.joinToString("") { c ->
        fun clean(s: String) = s.replace(Regex("[\\t\\r\\n]"), " ").trim()
        "${clean(c.id)}\t${clean(c.symbol).uppercase()}\t${clean(c.name)}\n"
    }
}
