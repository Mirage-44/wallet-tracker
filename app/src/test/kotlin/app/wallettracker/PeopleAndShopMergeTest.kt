package app.wallettracker

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import app.wallettracker.data.Account
import app.wallettracker.data.AppData
import app.wallettracker.data.Backup
import app.wallettracker.data.Category
import app.wallettracker.data.CategoryKind
import app.wallettracker.data.Debt
import app.wallettracker.data.DebtDirection
import app.wallettracker.data.HoldingsDb
import app.wallettracker.data.Person
import app.wallettracker.data.Rate
import app.wallettracker.data.Subcategory
import app.wallettracker.data.TxKind
import app.wallettracker.data.Txn
import app.wallettracker.data.WalletDb
import app.wallettracker.domain.Calc
import app.wallettracker.domain.TxFilter
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 14 Dec 2026: "Pagato tramite" merged into the online shop (DB 13), a person on entries ("Inviato a / Ricevuto da")
 * where the category or sub-category asks for it, and how much went to / came from each person.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PeopleAndShopMergeTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val bank = Account(id = 1, name = "Conto", color = 0)

    @Test
    fun upgradeFromVersion12MergesPlatformsAndAddsWho() {
        val name = "people-migration-test.db"
        ctx.deleteDatabase(name)
        val schema = WalletDb(ctx, null)
        val ids = HashMap<String, Long>()
        object : SQLiteOpenHelper(ctx, name, null, 12) {
            override fun onCreate(db: SQLiteDatabase) {
                schema.createV1(db); schema.upgradeToV2(db); schema.upgradeToV3(db); schema.upgradeToV4(db)
                schema.upgradeToV5(db); schema.upgradeToV6(db); schema.upgradeToV7(db); schema.upgradeToV8(db)
                schema.upgradeToV9(db); HoldingsDb.upgradeToV10(db); HoldingsDb.upgradeToV11(db); schema.upgradeToV12(db)
            }
            override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) = Unit
        }.apply {
            val db = writableDatabase
            val acc = schema.upsertAccountIn(db, bank.copy(id = 0))
            fun cat(key: String, kind: CategoryKind) = db.insertOrThrow("categories", null, ContentValues().apply {
                put("kind", kind.name); put("key", key); put("name", ""); put("icon", "category"); put("color", 0); put("sort", 0); put("archived", 0)
            }).also { ids[key] = it }
            fun sub(cat: Long, n: String) = db.insertOrThrow("subcategories", null, ContentValues().apply {
                put("category_id", cat); put("name", n); put("sort", 0); put("emoji", ""); put("icon", "")
            }).also { ids[n] = it }
            val sent = cat("sent", CategoryKind.EXPENSE)
            val gifts = cat("gifts", CategoryKind.EXPENSE)
            cat("gifts_in", CategoryKind.INCOME)
            cat("food", CategoryKind.EXPENSE)
            sub(sent, "Famiglia"); sub(gifts, "Compleanni"); sub(gifts, "Donazioni")
            val ifood = db.insertOrThrow("platforms", null, ContentValues().apply { put("name", "iFood"); put("sort", 0) })
            fun tx(note: String, via: Long?, shop: String) = db.insertOrThrow("transactions", null, ContentValues().apply {
                put("kind", TxKind.EXPENSE.name); put("date", 20_400); put("amount", 3_000); put("account_id", acc)
                put("fee", 0L); put("note", note); put("created_at", 1L); put("place", "Pizzeria Esempio"); put("city", "Lyon"); put("country", "FR")
                if (via != null) put("via_id", via); put("shop", shop)
            })
            tx("a", ifood, ""); tx("b", ifood, "Esempio Store"); tx("c", null, "")
            close()
        }

        val db = WalletDb(ctx, name)
        val after = db.loadAll()
        val byNote = after.transactions.associateBy { it.note }
        // "Pagato tramite" became the online shop; store, city and country stay.
        assertTrue(byNote.getValue("a").online)
        assertEquals("iFood", byNote.getValue("a").shop)
        assertEquals("Pizzeria Esempio", byNote.getValue("a").place)
        assertEquals("Lyon", byNote.getValue("a").city)
        assertNull(byNote.getValue("a").viaId)
        assertTrue(byNote.getValue("b").online)
        assertEquals("Esempio Store", byNote.getValue("b").shop) // an online shop already there is kept
        assertFalse(byNote.getValue("c").online)
        assertTrue(after.transactions.all { it.personId == null })
        // Where entries ask "who" from the start, and the new "Ricevuti da altri".
        val cats = after.categories.associateBy { it.key }
        assertTrue(cats.getValue("sent").askPerson)
        assertTrue(cats.getValue("gifts_in").askPerson)
        assertFalse(cats.getValue("gifts").askPerson)
        assertFalse(cats.getValue("food").askPerson)
        val received = cats.getValue("received")
        assertEquals(CategoryKind.INCOME, received.kind)
        assertTrue(received.askPerson)
        assertEquals(listOf("Famiglia", "Amici"), after.subcategories.filter { it.categoryId == received.id }.map { it.name })
        val subs = after.subcategories.associateBy { it.name to it.categoryId }
        assertTrue(subs.getValue("Compleanni" to cats.getValue("gifts").id).askPerson)
        assertFalse(subs.getValue("Donazioni" to cats.getValue("gifts").id).askPerson)
        // A person can now be saved on an entry.
        val anna = db.upsertPerson(Person(name = "Anna"))
        db.upsertTxn(byNote.getValue("c").copy(personId = anna))
        assertEquals(anna, db.loadAll().transactions.first { it.note == "c" }.personId)
        db.close()
    }

    @Test
    fun moneyWithEachPerson() {
        val brl = Account(id = 2, name = "Conto in real", currency = "BRL", color = 0)
        val anna = Person(1, "Anna"); val luca = Person(2, "Luca")
        val debt = Debt(10, 2, DebtDirection.OWED_TO_ME, 5_000, "EUR")
        fun e(id: Long, kind: TxKind, cents: Long, person: Long? = null, acc: Long = 1, debtId: Long? = null) =
            Txn(id = id, kind = kind, date = 20_400, amount = cents, accountId = acc, personId = person, debtId = debtId)
        val txns = listOf(
            e(1, TxKind.EXPENSE, 5_000, person = 1), // sent to Anna
            e(2, TxKind.INCOME, 2_000, person = 1), // received from Anna
            e(3, TxKind.EXPENSE, 6_000, person = 2, acc = 2), // R$ 60 sent to Luca
            e(4, TxKind.INCOME, 1_500, debtId = 10), // Luca repays part of what he owes: received from him
            e(5, TxKind.EXPENSE, 9_999), // nobody
        )
        val data = AppData(
            mainCurrency = "EUR", accounts = listOf(bank, brl), people = listOf(anna, luca), debts = listOf(debt), transactions = txns,
            rates = mapOf("BRL" to Rate("BRL", 6.0)),
        )
        val m = Calc.moneyByPerson(data, txns)
        assertEquals(listOf(1L, 2L), m.map { it.personId }) // Anna 70 €, Luca 10 € + 15 €
        val a = m[0]
        assertEquals(5_000L, a.sent); assertEquals(2_000L, a.received); assertEquals(2, a.entries)
        assertEquals(mapOf("EUR" to 5_000L), a.sentPaid)
        val l = m[1]
        assertEquals(1_000L, l.sent); assertEquals(mapOf("BRL" to 6_000L), l.sentPaid)
        assertEquals(1_500L, l.received)
        // The people filter finds entries with that person, and their repayments.
        val names = { _: Long? -> "" }
        val debtPerson = mapOf(10L to 2L)
        assertEquals(listOf(3L, 4L), txns.filter { t ->
            TxFilter(people = setOf(2)).matches(t, names, names, peopleOf = { setOfNotNull(it.debtId?.let { d -> debtPerson[d] }) })
        }.map { it.id })
    }

    @Test
    fun backupsKeepWhoAndOldOnesGetTheDefaults() {
        val sent = Category(id = 5, kind = CategoryKind.EXPENSE, key = "sent", icon = "send", color = 0, askPerson = true)
        val food = Category(id = 6, kind = CategoryKind.EXPENSE, key = "food", icon = "restaurant", color = 0)
        val gifts = Category(id = 7, kind = CategoryKind.EXPENSE, key = "gifts", icon = "gift", color = 0)
        val bday = Subcategory(70, 7, "Compleanni", askPerson = true)
        val party = Subcategory(71, 7, "Feste")
        val anna = Person(1, "Anna")
        val t = Txn(id = 1, kind = TxKind.EXPENSE, date = 20_400, amount = 5_000, accountId = 1, categoryId = 5, personId = 1)
        val d = AppData(accounts = listOf(bank), categories = listOf(sent, food, gifts), subcategories = listOf(bday, party), people = listOf(anna), transactions = listOf(t))
        val back = Backup.import(Backup.export(d))
        assertEquals(1L, back.transactions.single().personId)
        assertEquals(setOf(5L), back.categories.filter { it.askPerson }.map { it.id }.toSet())
        assertEquals(setOf(70L), back.subcategories.filter { it.askPerson }.map { it.id }.toSet())

        // A file made before 2.6 has no "who" settings: the built-in categories get the defaults.
        val old = JSONObject(Backup.export(d.copy(categories = listOf(sent.copy(askPerson = false), food, gifts), subcategories = listOf(bday.copy(askPerson = false), party))))
        old.remove("askPersonSaved")
        val fromOld = Backup.import(old.toString())
        assertEquals(setOf(5L), fromOld.categories.filter { it.askPerson }.map { it.id }.toSet())
        assertEquals(setOf(70L), fromOld.subcategories.filter { it.askPerson }.map { it.id }.toSet())
        // A person missing from the file is simply dropped from the entry.
        val noPeople = JSONObject(Backup.export(d)).apply { remove("people") }
        assertNull(Backup.import(noPeople.toString()).transactions.single().personId)
    }
}
