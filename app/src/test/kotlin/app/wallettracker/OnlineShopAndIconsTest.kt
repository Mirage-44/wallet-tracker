package app.wallettracker

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import app.wallettracker.data.Account
import app.wallettracker.data.AppData
import app.wallettracker.data.Backup
import app.wallettracker.data.HoldingsDb
import app.wallettracker.data.Rate
import app.wallettracker.data.TxKind
import app.wallettracker.data.Txn
import app.wallettracker.data.WalletDb
import app.wallettracker.domain.Calc
import app.wallettracker.domain.TxFilter
import app.wallettracker.ui.CategoryIcons
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The online shop of an entry (DB 12), the icon suggestions and the "≈" amounts of the category chart (11 Dec 2026). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnlineShopAndIconsTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val bank = Account(id = 1, name = "Conto", startBalance = 100_000, color = 0)
    private val ticket = Txn(
        id = 1, kind = TxKind.EXPENSE, date = 20_400, amount = 3_500, accountId = 1,
        place = "Teatro Esempio", city = "Lyon", country = "FR", online = true, shop = "Biglietti Esempio",
    )

    @Test
    fun upgradeFromVersion11KeepsEntriesAndAddsAnEmptyShop() {
        val name = "shop-migration-test.db"
        ctx.deleteDatabase(name)
        val schema = WalletDb(ctx, null)
        object : SQLiteOpenHelper(ctx, name, null, 11) {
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
                HoldingsDb.upgradeToV10(db)
                HoldingsDb.upgradeToV11(db)
            }
            override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) = Unit
        }.apply {
            val bankId = schema.upsertAccountIn(writableDatabase, bank.copy(id = 0))
            // An online purchase as version 11 saved it: no shop column yet.
            writableDatabase.insertOrThrow("transactions", null, ContentValues().apply {
                put("kind", TxKind.EXPENSE.name); put("date", ticket.date); put("amount", ticket.amount); put("account_id", bankId)
                put("fee", 0L); put("note", ""); put("created_at", 1L); put("place", "Libreria Esempio"); put("online", 1)
            })
            close()
        }

        val db = WalletDb(ctx, name)
        val t = db.loadAll().transactions.single()
        assertEquals("Libreria Esempio", t.place)
        assertTrue(t.online)
        assertEquals("", t.shop)
        db.upsertTxn(t.copy(shop = "Esempio Store"))
        assertEquals("Esempio Store", db.loadAll().transactions.single().shop)
        db.close()
    }

    @Test
    fun theShopIsSavedAndKeptInBackups() {
        val db = WalletDb(ctx, null)
        val bankId = db.upsertAccount(bank.copy(id = 0))
        db.upsertTxn(ticket.copy(id = 0, accountId = bankId))
        assertEquals("Biglietti Esempio", db.loadAll().transactions.single().shop)
        db.close()

        val data = AppData(mainCurrency = "EUR", accounts = listOf(bank), transactions = listOf(ticket))
        assertEquals("Biglietti Esempio", Backup.import(Backup.export(data)).transactions.single().shop)
        // A backup without the key (older versions) restores with no shop; the format stays 9.
        val json = JSONObject(Backup.export(data))
        assertEquals(9, json.getInt("version"))
        json.getJSONArray("transactions").getJSONObject(0).remove("shop")
        assertEquals("", Backup.import(json.toString()).transactions.single().shop)
    }

    @Test
    fun theIconFollowsTheName() {
        assertEquals("taxi", CategoryIcons.suggest("Uber").first())
        assertEquals("taxi", CategoryIcons.suggest("Tax").first()) // still typing
        assertEquals("fitness", CategoryIcons.suggest("Palestra").first())
        assertEquals("receipt", CategoryIcons.suggest("Bollette").first())
        assertEquals("movie", CategoryIcons.suggest("Netflix").first())
        assertEquals("cafe", CategoryIcons.suggest("Caffè").first())
        assertEquals(emptyList<String>(), CategoryIcons.suggest("qwzx"))
        assertEquals(emptyList<String>(), CategoryIcons.suggest("u"))
    }

    @Test
    fun everyIconKeyAlreadyInUseIsStillThere() {
        // Keys stored in users' databases before 11 Dec 2026: none may disappear.
        val old = listOf(
            "restaurant", "cart", "home", "house", "receipt", "bus", "health", "spa", "clothes", "school", "renew", "games", "fitness",
            "flight", "gift", "handshake", "warning", "send", "more", "work", "handyman", "savings", "sell", "undo", "trending", "money",
            "cafe", "bar", "pizza", "fuel", "car", "bike", "train", "phone", "wifi", "bolt", "water", "movie", "music", "headphones",
            "book", "pets", "child", "medication", "beauty", "shopping", "laptop", "tools", "party", "beach", "hotel", "bank", "card",
            "wallet", "coins", "star", "heart", "category", "taxi", "subway", "parking", "road", "fastfood", "delivery", "lunch", "fire",
            "trash", "pharmacy", "doctor", "healing", "emergency", "haircut", "shoes", "watch", "ai", "nightlife", "palette", "backpack",
            "scuba", "trophy", "ticket", "cake", "volunteer", "gavel", "family", "group", "piano",
        )
        assertEquals(emptyList<String>(), old.filter { it !in CategoryIcons.all })
        val inGroups = CategoryIcons.groups.flatMap { it.keys }
        assertEquals(inGroups.size, inGroups.toSet().size) // no icon twice
        assertTrue(CategoryIcons.all.size >= 200)
    }

    @Test
    fun aWholeCountryCountsItsOnlinePurchasesToo() {
        fun e(id: Long, cents: Long, city: String, cc: String, online: Boolean = false) =
            Txn(id = id, kind = TxKind.EXPENSE, date = 20_400, amount = cents, accountId = 1, city = city, country = cc, online = online)
        val txns = listOf(
            e(1, 3_000, "Lyon", "FR"), e(2, 9_500, "Paris", "FR"),
            e(3, 2_000, "", "FR", online = true), // bought online from a shop in France: no city
            e(4, 1_000, "", "", online = true), // bought online, anywhere
            e(5, 4_500, "Milano", "IT"),
        )
        val data = AppData(mainCurrency = "EUR", accounts = listOf(bank), transactions = txns)
        val fr = Calc.spendingInCountry(data, txns, "FR")!!
        assertEquals(14_500L, fr.total.amount)
        assertEquals(3, fr.total.entries)
        assertEquals(listOf("Paris", "Lyon"), fr.cities.map { it.city })
        assertEquals("nocity", fr.noCity?.key)
        assertEquals(2_000L, fr.noCity?.amount)
        // The rows under the country add up to its total.
        assertEquals(fr.total.amount, fr.cities.sumOf { it.amount } + (fr.noCity?.amount ?: 0L))
        assertEquals(4_500L, Calc.spendingInCountry(data, txns, "IT")!!.total.amount)
        assertEquals(null, Calc.spendingInCountry(data, txns, "DE"))
        assertEquals(null, Calc.spendingInCountry(data, txns, ""))

        // Opening the country shows all three; its "Online" row only the one with no city.
        val names = { _: Long? -> "" }
        assertEquals(listOf(1L, 2L, 3L), txns.filter { TxFilter(countries = setOf("FR")).matches(it, names, names) }.map { it.id })
        assertEquals(listOf(3L), txns.filter { TxFilter(countries = setOf("FR"), cities = setOf("online", "")).matches(it, names, names) }.map { it.id })

        // "Ovunque" (anywhere): only what was bought online with no country; the French online purchase is not in it.
        val anywhere = Calc.spendingAnywhere(data, txns)!!
        assertEquals(1_000L, anywhere.amount)
        assertEquals(1, anywhere.entries)
        assertEquals(listOf(4L), txns.filter { TxFilter(countries = setOf(""), cities = setOf("online")).matches(it, names, names) }.map { it.id })
        assertEquals(null, Calc.spendingAnywhere(data, txns.filter { it.id != 4L }))
    }

    @Test
    fun amountsInOneCurrencySayWhenTheyWereConverted() {
        val data = AppData(mainCurrency = "EUR", rates = mapOf("BRL" to Rate("BRL", 6.0)))
        assertEquals(2_000L to true, Calc.inCurrency(data, mapOf("EUR" to 1_000L, "BRL" to 6_000L), "EUR"))
        assertEquals(12_000L to true, Calc.inCurrency(data, mapOf("EUR" to 1_000L, "BRL" to 6_000L), "BRL"))
        assertEquals(1_000L to false, Calc.inCurrency(data, mapOf("EUR" to 1_000L), "EUR"))
        assertEquals(6_000L to false, Calc.inCurrency(data, mapOf("BRL" to 6_000L), "BRL"))
        // A currency with no rate counts 0 but still marks the total as converted.
        assertEquals(1_000L to true, Calc.inCurrency(data, mapOf("EUR" to 1_000L, "CHF" to 500L), "EUR"))
    }
}
