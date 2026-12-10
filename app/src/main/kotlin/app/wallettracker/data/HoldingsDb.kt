package app.wallettracker.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

object HoldingsDb {
    fun upgradeToV10(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE holdings(account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE, symbol TEXT NOT NULL,
                amount TEXT NOT NULL, price_eur TEXT, priced_at INTEGER NOT NULL DEFAULT 0, price_source TEXT,
                PRIMARY KEY(account_id, symbol))"""
        )
    }

    /** Version 11: which coin exactly (CoinGecko id), so two coins with the same symbol aren't mixed up. */
    fun upgradeToV11(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE holdings ADD COLUMN coin_id TEXT")
    }

    fun load(db: SQLiteDatabase): List<Holding> =
        db.rawQuery("SELECT account_id, symbol, amount, price_eur, priced_at, price_source, coin_id FROM holdings ORDER BY account_id, symbol", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        Holding(
                            accountId = c.getLong(0), symbol = c.getString(1), amount = c.getString(2),
                            priceEur = if (c.isNull(3)) null else c.getString(3), pricedAt = c.getLong(4),
                            priceSource = if (c.isNull(5)) null else c.getString(5),
                            coinId = if (c.isNull(6)) null else c.getString(6),
                        )
                    )
                }
            }
        }

    fun insert(db: SQLiteDatabase, h: Holding) {
        db.insertWithOnConflict(
            "holdings", null,
            ContentValues().apply {
                put("account_id", h.accountId); put("symbol", h.symbol); put("amount", h.amount)
                put("price_eur", h.priceEur); put("priced_at", h.pricedAt); put("price_source", h.priceSource)
                put("coin_id", h.coinId)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun replaceFor(db: SQLiteDatabase, accountId: Long, holdings: List<Holding>) {
        db.delete("holdings", "account_id=?", arrayOf(accountId.toString()))
        holdings.forEach { insert(db, it.copy(accountId = accountId)) }
    }
}
