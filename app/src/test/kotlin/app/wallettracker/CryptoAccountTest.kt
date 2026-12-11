package app.wallettracker

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import app.wallettracker.data.Account
import app.wallettracker.data.AccountType
import app.wallettracker.data.AppData
import app.wallettracker.data.Backup
import app.wallettracker.data.Coin
import app.wallettracker.data.CoinList
import app.wallettracker.data.CryptoPrices
import app.wallettracker.data.Holding
import app.wallettracker.data.TxKind
import app.wallettracker.data.Txn
import app.wallettracker.data.WalletDb
import app.wallettracker.domain.Calc
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CryptoAccountTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val bank = Account(id = 1, name = "Conto", startBalance = 100_000, color = 0)
    private val wallet = Account(id = 2, name = "Coins", type = AccountType.CRYPTO, color = 0)
    private val buy = Txn(id = 1, kind = TxKind.TRANSFER, date = 20_400, amount = 50_000, accountId = 1, toAccountId = 2)
    private val btc = Holding(2, "BTC", "0.015", "60000", 1_700_000_000_000, CryptoPrices.KRAKEN)
    private val xmr = Holding(2, "XMR", "3", "150.5")
    private val savedFetch = CryptoPrices.fetch

    @After
    fun restoreFetch() {
        CryptoPrices.fetch = savedFetch
    }

    @Test
    fun upgradeFromVersion9KeepsEverythingAndAddsNoHoldings() {
        val name = "crypto-migration-test.db"
        ctx.deleteDatabase(name)
        val schema = WalletDb(ctx, null)
        object : SQLiteOpenHelper(ctx, name, null, 9) {
            override fun onCreate(db: SQLiteDatabase) {
                schema.createV1(db)
                schema.upgradeToV2(db)
                schema.upgradeToV3(db)
                schema.upgradeToV4(db)
                schema.upgradeToV5(db)
                schema.upgradeToV6(db)
                schema.upgradeToV7(db)
                schema.upgradeToV8(db)
                schema.upgradeToV9(db)
            }
            override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) = Unit
        }.apply {
            val bankId = schema.upsertAccountIn(writableDatabase, bank.copy(id = 0))
            assertEquals(bank.id, bankId)
            // Written as a version-9 app would (today's code also writes columns added later, such as `shop` in v12).
            writableDatabase.insertOrThrow("transactions", null, android.content.ContentValues().apply {
                put("kind", TxKind.EXPENSE.name); put("date", buy.date); put("amount", buy.amount); put("account_id", bankId)
                put("fee", 0L); put("note", ""); put("created_at", 1L)
            })
            close()
        }

        val db = WalletDb(ctx, name)
        val after = db.loadAll()
        assertEquals(listOf(bank.name), after.accounts.map { it.name })
        assertEquals(1, after.transactions.size)
        assertEquals(emptyList<Holding>(), after.holdings)
        assertEquals(50_000L, Calc.balances(after)[bank.id])

        val walletId = db.saveCryptoAccount(wallet.copy(id = 0), listOf(btc, xmr))
        assertEquals(listOf("BTC", "XMR"), db.loadAll().holdingsOf[walletId]?.map { it.symbol })
        db.deleteAccount(walletId)
        assertEquals(emptyList<Holding>(), db.loadAll().holdings)
        db.close()
    }

    @Test
    fun backupKeepsHoldingsAndAnOlderBackupStillRestores() {
        val data = AppData(mainCurrency = "EUR", accounts = listOf(bank, wallet), transactions = listOf(buy), holdings = listOf(btc, xmr))
        val restored = Backup.import(Backup.export(data))
        assertEquals(listOf(btc, xmr), restored.holdings)
        assertEquals(Calc.balances(data), Calc.balances(restored))

        val old = JSONObject(Backup.export(data.copy(accounts = listOf(bank), transactions = emptyList(), holdings = emptyList())))
        old.remove("holdings")
        old.put("version", 8)
        val fromOld = Backup.import(old.toString())
        assertEquals(listOf(bank.name), fromOld.accounts.map { it.name })
        assertEquals(emptyList<Holding>(), fromOld.holdings)
    }

    @Test
    fun cryptoBalanceIsTheValueOfItsCoinsNotItsTransfers() {
        val data = AppData(mainCurrency = "EUR", accounts = listOf(bank, wallet), transactions = listOf(buy), holdings = listOf(btc, xmr))
        val balances = Calc.balances(data)
        assertEquals(50_000L, balances[bank.id])
        assertEquals(90_000L + 45_150L, balances[wallet.id])
        assertEquals("EUR", data.currencyOf(buy.copy(accountId = 2, toAccountId = 1)))
    }

    @Test
    fun upgradeFromVersion10KeepsTheCoinsAndRemembersWhichCoin() {
        val name = "crypto-v11-test.db"
        ctx.deleteDatabase(name)
        val schema = WalletDb(ctx, null)
        object : SQLiteOpenHelper(ctx, name, null, 10) {
            override fun onCreate(db: SQLiteDatabase) {
                schema.createV1(db); schema.upgradeToV2(db); schema.upgradeToV3(db); schema.upgradeToV4(db); schema.upgradeToV5(db)
                schema.upgradeToV6(db); schema.upgradeToV7(db); schema.upgradeToV8(db); schema.upgradeToV9(db)
                app.wallettracker.data.HoldingsDb.upgradeToV10(db)
            }
            override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) = Unit
        }.apply {
            val walletId = schema.upsertAccountIn(writableDatabase, wallet.copy(id = 0))
            writableDatabase.execSQL(
                "INSERT INTO holdings(account_id, symbol, amount, price_eur, priced_at, price_source) VALUES (?,?,?,?,?,?)",
                arrayOf<Any?>(walletId, "BTC", "0.015", "60000", 1_700_000_000_000L, CryptoPrices.KRAKEN),
            )
            close()
        }

        val db = WalletDb(ctx, name)
        val coin = db.loadAll().holdings.single()
        assertEquals(Holding(coin.accountId, "BTC", "0.015", "60000", 1_700_000_000_000L, CryptoPrices.KRAKEN), coin)
        assertEquals("bitcoin", coin.trackedId) // a 2.4.0 coin is still recognised by its symbol
        db.saveCryptoAccount(wallet.copy(id = coin.accountId), listOf(coin.copy(symbol = "NCX", coinId = "newcoin-x")))
        assertEquals("newcoin-x", db.loadAll().holdings.single().coinId)
        db.close()
    }

    @Test
    fun krakenPricesAreReadForEveryCoinIncludingDai() {
        val json = javaClass.getResource("/crypto/price-kraken-ticker.json")!!.readText()
        val eight = listOf("BTC", "ETH", "SOL", "XMR", "LINK", "USDC", "USDT", "DAI")
        val prices = CryptoPrices.parseKraken(json, eight)
        assertEquals(eight.toSet(), prices.keys)
        assertTrue(prices.values.all { it.toBigDecimal().signum() > 0 })
    }

    @Test
    fun coinGeckoFailureFallsBackToKrakenAndTypedPricesStay() {
        val ticker = javaClass.getResource("/crypto/price-kraken-ticker.json")!!.readText()
        val asked = mutableListOf<String>()
        CryptoPrices.fetch = { url -> asked += url; if ("kraken" in url) ticker else error("HTTP: 429 Too Many Requests") }
        val quote = CryptoPrices.quote(mapOf("bitcoin" to "BTC"))
        assertEquals(setOf("bitcoin"), quote.prices.keys)
        assertEquals(CryptoPrices.KRAKEN, quote.sources["bitcoin"])
        val priced = CryptoPrices.apply(listOf(btc, xmr), quote, 5)
        assertEquals(btc.copy(priceEur = quote.prices["bitcoin"], pricedAt = 5, priceSource = CryptoPrices.KRAKEN, coinId = "bitcoin"), priced[0])
        assertEquals(xmr, priced[1])
        // Even with CoinGecko down, a big coin is never asked for by name.
        assertTrue(asked.none { "simple/price" in it })
    }

    @Test
    fun theSharedRequestIsTheSameWhateverYouHold() {
        val markets = javaClass.getResource("/crypto/coingecko-markets.json")!!.readText()
        fun asked(wanted: Map<String, String>): List<String> {
            val urls = mutableListOf<String>()
            CryptoPrices.fetch = { url -> urls += url; markets }
            CryptoPrices.quote(wanted)
            return urls
        }
        assertEquals(CryptoPrices.topUrls, asked(mapOf("bitcoin" to "BTC")))
        assertEquals(CryptoPrices.topUrls, asked(mapOf("dai" to "DAI", "quiet-coin" to "QTC")))
    }

    @Test
    fun onlyACoinOutsideTheBiggestIsAskedForByName() {
        val markets = javaClass.getResource("/crypto/coingecko-markets.json")!!.readText()
        val urls = mutableListOf<String>()
        CryptoPrices.fetch = { url -> urls += url; if ("simple/price" in url) """{"newcoin-x":{"eur":0.0042}}""" else markets }
        val quote = CryptoPrices.quote(mapOf("bitcoin" to "BTC", "newcoin-x" to "NCX"))
        assertEquals(CryptoPrices.topUrls + CryptoPrices.extraUrl(listOf("newcoin-x")), urls)
        assertEquals(mapOf("bitcoin" to "45016", "newcoin-x" to "0.0042"), quote.prices)
        assertEquals(listOf("bitcoin", "dai", "quiet-coin"), quote.top.map { it.id })
    }

    @Test
    fun theBuiltInListSuggestsTheBiggestCoinsFirst() {
        val list = CoinList.parse(ctx.assets.open("crypto/coins.tsv").bufferedReader().use { it.readText() })
        assertEquals(500, list.size)
        assertTrue(list.map { it.symbol }.containsAll(listOf("BTC", "ETH", "SOL", "XMR", "LINK", "USDC", "USDT", "DAI")))
        assertEquals("bitcoin", CoinList.search(list, "bit").first().id)
        assertEquals("ethereum", CoinList.search(list, "eth").first().id)
        assertEquals("tether", CoinList.search(list, "usdt").first().id)
        assertEquals("monero", CoinList.search(list, "Monero").first().id)
        assertEquals(emptyList<Coin>(), CoinList.search(list, "zzqqxx"))
        CoinList.init(ctx)
        assertEquals("dai", Holding(2, "dai", "1").trackedId) // the biggest coin with that symbol
        assertEquals(null, Holding(2, "ZZQQXX", "1").trackedId)
    }

    @Test
    fun searchOnlineReadsCoinGeckoAndSkipsBrokenEntries() {
        val found = CryptoPrices.parseSearch(javaClass.getResource("/crypto/coingecko-search.json")!!.readText())
        assertEquals(listOf(Coin("newcoin-x", "NCX", "Newcoin X")), found)
        assertTrue(CryptoPrices.searchUrl("new coin").endsWith("query=new+coin"))
    }

    @Test
    fun backupKeepsWhichCoinAndIgnoresABrokenId() {
        val chosen = btc.copy(coinId = "bitcoin")
        val data = AppData(mainCurrency = "EUR", accounts = listOf(bank, wallet), holdings = listOf(chosen, xmr))
        assertEquals(listOf(chosen, xmr), Backup.import(Backup.export(data)).holdings)
        val broken = JSONObject(Backup.export(data))
        broken.getJSONArray("holdings").getJSONObject(0).put("coinId", "<script>")
        assertEquals(null, Backup.import(broken.toString()).holdings.first().coinId)
    }
}
