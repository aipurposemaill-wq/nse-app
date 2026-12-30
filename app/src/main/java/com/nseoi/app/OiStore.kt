package com.nseoi.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

/** One saved record: the open interest of one index for one trading day and one expiry. */
data class OiDay(
    val date: LocalDate, val symbol: String, val expiry: LocalDate,
    val ceOi: Double, val peOi: Double, val ceChg: Double, val peChg: Double, val updatedMs: Long,
) {
    val totalOi: Double get() = ceOi + peOi
    val totalChg: Double get() = ceChg + peChg
    val pcr: Double? get() = if (ceOi > 0.0) peOi / ceOi else null
}

data class OihUi(
    val busy: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val error: String? = null,
    val latest: Map<String, OiDay> = emptyMap(),
    val series: Map<String, List<OiDay>> = emptyMap(),
    val updatedMs: Long = 0L,
    val symbols: List<String> = SELECTABLE_INDICES,
    val check: String? = null,
    val checking: Boolean = false,
)

/** Daily OI history kept in a small SQLite database on the phone. One row per day, index and expiry. */
class OiStore(context: Context) : SQLiteOpenHelper(context, "oi_history.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE oi_daily (d TEXT NOT NULL, sym TEXT NOT NULL, exp TEXT NOT NULL, " +
                "ce REAL, pe REAL, cechg REAL, pechg REAL, upd INTEGER, PRIMARY KEY (d, sym, exp))",
        )
        db.execSQL("CREATE INDEX idx_oi_sym_d ON oi_daily (sym, d)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // no changes yet
    }

    /** Inserts the record, or replaces the one already saved for the same day, index and expiry. */
    @Synchronized
    fun upsert(r: OiDay) {
        val cv = ContentValues()
        cv.put("d", r.date.toString())
        cv.put("sym", r.symbol)
        cv.put("exp", r.expiry.toString())
        cv.put("ce", r.ceOi)
        cv.put("pe", r.peOi)
        cv.put("cechg", r.ceChg)
        cv.put("pechg", r.peChg)
        cv.put("upd", r.updatedMs)
        writableDatabase.insertWithOnConflict("oi_daily", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun purgeBefore(cutoff: LocalDate) {
        writableDatabase.delete("oi_daily", "d < ?", arrayOf(cutoff.toString()))
    }

    @Synchronized
    fun allRows(): List<OiDay> {
        val out = ArrayList<OiDay>()
        readableDatabase.rawQuery("SELECT d, sym, exp, ce, pe, cechg, pechg, upd FROM oi_daily ORDER BY d, sym, exp", null).use { c ->
            while (c.moveToNext()) {
                out.add(
                    OiDay(
                        LocalDate.parse(c.getString(0)), c.getString(1), LocalDate.parse(c.getString(2)),
                        c.getDouble(3), c.getDouble(4), c.getDouble(5), c.getDouble(6), c.getLong(7),
                    ),
                )
            }
        }
        return out
    }
}

/** One record per index and day: if two expiries were saved for a day, the nearer expiry is used. */
fun reduceDaily(rows: List<OiDay>): Map<String, List<OiDay>> =
    rows.groupBy { it.symbol }.mapValues { entry ->
        entry.value.groupBy { it.date }
            .map { day -> day.value.minByOrNull { it.expiry } ?: day.value.first() }
            .sortedBy { it.date }
    }

/** History kept: the current month and the two months before it. */
fun oiRetentionCutoff(today: LocalDate): LocalDate = today.withDayOfMonth(1).minusMonths(2)

fun oiRangeStart(choice: String, today: LocalDate): LocalDate = when (choice) {
    "7D" -> today.minusDays(6)
    "15D" -> today.minusDays(14)
    "1M" -> today.minusMonths(1)
    "2M" -> today.minusMonths(2)
    "3M" -> today.minusMonths(3)
    else -> today.withDayOfMonth(1)
}
