package app.wallettracker.data

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom

/** Downloaded prices in euro by coin id, where each came from, and [top] = the current biggest coins (empty if not fetched). */
data class PriceQuote(val prices: Map<String, String>, val sources: Map<String, String>, val top: List<Coin> = emptyList())

/**
 * Coin prices, only through Tor (Orbot), never directly; each request with a fresh Tor login (its own circuit).
 *
 * Privacy (the user's choice, 10 Dec 2026): a price download always starts with the same request for everyone, the
 * 500 biggest coins in euro, so it never says which coins you hold. Only a coin outside those 500 that the user chose
 * (found with "Search online") gets one more small request with just its id. Prices typed by hand never go online.
 */
object CryptoPrices {
    const val KRAKEN = "Kraken"
    const val COINGECKO = "CoinGecko"

    /** The shared request: the 500 biggest coins by market value, in euro (two pages of 250). */
    val topUrls: List<String> = (1..2).map {
        "https://api.coingecko.com/api/v3/coins/markets?vs_currency=eur&order=market_cap_desc&per_page=250&page=$it"
    }

    /** If CoinGecko doesn't answer: every market on Kraken (also the same for everyone). */
    const val KRAKEN_URL = "https://api.kraken.com/0/public/Ticker"

    /** Only for chosen coins outside the 500. */
    fun extraUrl(ids: Collection<String>): String =
        "https://api.coingecko.com/api/v3/simple/price?ids=${ids.sorted().joinToString(",")}&vs_currencies=eur"

    fun searchUrl(query: String): String = "https://api.coingecko.com/api/v3/search?query=" + URLEncoder.encode(query.trim(), "UTF-8")

    fun validId(id: String): Boolean = id.matches(Regex("[a-z0-9][a-z0-9._-]{0,99}"))

    @Volatile var fetch: (String) -> String = ::torRequest

    /**
     * Prices for [wanted] (coin id → its symbol). Throws [RatesOnline.TorUnavailable] if Orbot isn't running (nothing
     * is sent), or the first error if no price at all could be downloaded.
     */
    fun quote(wanted: Map<String, String>): PriceQuote {
        val prices = mutableMapOf<String, String>()
        val sources = mutableMapOf<String, String>()
        var top = emptyList<Coin>()
        var failure: Exception? = null
        try {
            val pages = topUrls.map { parseMarkets(fetch(it)) }
            top = pages.flatMap { it.first }.distinctBy { it.id }
            pages.forEach { (_, p) -> p.forEach { (id, price) -> if (id in wanted) { prices[id] = price; sources[id] = COINGECKO } } }
        } catch (e: RatesOnline.TorUnavailable) {
            throw e
        } catch (e: Exception) {
            failure = e
            try {
                // Kraken knows coins only by symbol: used just for the biggest coin with that symbol.
                val bySymbol = wanted.filter { (id, sym) -> CoinList.idForSymbol(sym) == id }
                val k = parseKraken(fetch(KRAKEN_URL), bySymbol.values)
                bySymbol.forEach { (id, sym) -> k[sym.uppercase()]?.let { prices[id] = it; sources[id] = KRAKEN } }
            } catch (e2: RatesOnline.TorUnavailable) {
                throw e2
            } catch (e2: Exception) {
                // nothing from Kraken either
            }
        }
        // One small request only for chosen coins that aren't among the biggest (never for those, even if the shared
        // request failed: asking for them by name would say which ones you hold).
        val big = (top.ifEmpty { CoinList.all() }).map { it.id }.toSet()
        val rare = wanted.keys - prices.keys - big
        if (rare.isNotEmpty()) {
            try {
                parseSimple(fetch(extraUrl(rare))).forEach { (id, p) -> if (id in rare) { prices[id] = p; sources[id] = COINGECKO } }
            } catch (e: RatesOnline.TorUnavailable) {
                throw e
            } catch (e: Exception) {
                if (failure == null) failure = e
            }
        }
        if (prices.isEmpty() && failure != null) throw failure
        return PriceQuote(prices, sources, top)
    }

    /** CoinGecko /coins/markets: the coins in order and their prices (a coin without a price is left out of the prices). */
    fun parseMarkets(json: String): Pair<List<Coin>, Map<String, String>> {
        val a = JSONArray(json)
        val coins = mutableListOf<Coin>()
        val prices = mutableMapOf<String, String>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val sym = o.optString("symbol").trim().uppercase()
            val name = o.optString("name").trim()
            if (!validId(id) || sym.isEmpty() || name.isEmpty()) continue
            coins += Coin(id, sym, name)
            priceOf(o.opt("current_price"))?.let { prices[id] = it }
        }
        require(coins.isNotEmpty()) { "CoinGecko: no coins" }
        return coins to prices
    }

    /** Kraken /Ticker (all markets): the last price in euro for each of [symbols] it trades, by symbol. */
    fun parseKraken(json: String, symbols: Collection<String>): Map<String, String> {
        val o = JSONObject(json)
        val errors = o.optJSONArray("error")
        require(errors == null || errors.length() == 0) { "Kraken: $errors" }
        val result = o.getJSONObject("result")
        return symbols.map { it.uppercase() }.distinct().mapNotNull { sym ->
            val k = when (sym) { "BTC" -> "XBT"; "DOGE" -> "XDG"; else -> sym }
            val pair = listOf("X${k}ZEUR", "${k}EUR").firstOrNull { result.has(it) } ?: return@mapNotNull null
            priceOf(result.getJSONObject(pair).getJSONArray("c").getString(0))?.let { sym to it }
        }.toMap()
    }

    /** CoinGecko /simple/price: {"id":{"eur":1.23}} → id to price. */
    fun parseSimple(json: String): Map<String, String> {
        val o = JSONObject(json)
        return o.keys().asSequence().mapNotNull { id -> priceOf(o.optJSONObject(id)?.opt("eur"))?.let { id to it } }.toMap()
    }

    /** CoinGecko /search: the coins found (at most 10, as CoinGecko orders them: biggest first). */
    fun parseSearch(json: String): List<Coin> {
        val a = JSONObject(json).optJSONArray("coins") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").trim()
            val sym = o.optString("symbol").trim().uppercase()
            val name = o.optString("name").trim()
            if (validId(id) && sym.isNotEmpty() && name.isNotEmpty()) Coin(id, sym, name) else null
        }.take(10)
    }

    /** "Search online": sends only what was typed, through Tor. */
    fun search(query: String): List<Coin> = parseSearch(fetch(searchUrl(query)))

    fun apply(holdings: List<Holding>, quote: PriceQuote, at: Long): List<Holding> = holdings.map { h ->
        val id = h.trackedId
        val p = id?.let { quote.prices[it] }
        if (p == null || h.priceTyped) h else h.copy(priceEur = p, pricedAt = at, priceSource = quote.sources[id], coinId = h.coinId ?: id)
    }

    private fun priceOf(v: Any?): String? {
        if (v == null || v == JSONObject.NULL) return null
        val d = v.toString().toBigDecimalOrNull() ?: return null
        return if (d.signum() > 0) exact(d) else null
    }

    fun exact(d: BigDecimal): String = d.stripTrailingZeros().toPlainString()

    private val random = SecureRandom()

    private fun torRequest(url: String): String {
        var last: Exception? = null
        repeat(2) {
            try {
                val login = "wt" + random.nextLong().toULong().toString(16)
                return RatesOnline.getViaTor(URL(url), login to "x")
            } catch (e: RatesOnline.TorUnavailable) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw last!!
    }
}
