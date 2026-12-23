package com.nseoi.app

import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

val INDEX_SYMBOLS = setOf("NIFTY", "BANKNIFTY", "FINNIFTY", "MIDCPNIFTY", "NIFTYNXT50", "NIFTYFPI")
const val DEFAULT_INSTRUMENTS = "NIFTY, BANKNIFTY, FINNIFTY"
val SELECTABLE_INDICES = listOf("NIFTY", "BANKNIFTY", "FINNIFTY", "MIDCPNIFTY", "NIFTYNXT50", "NIFTYFPI")
const val MAX_INSTRUMENTS = 20

val DATE_FMT: DateTimeFormatter = DateTimeFormatterBuilder()
    .parseCaseInsensitive().appendPattern("dd-MMM-yyyy").toFormatter(Locale.ENGLISH)

fun fmtDate(d: LocalDate): String = d.format(DATE_FMT)

fun parseDate(s: String?): LocalDate? {
    if (s.isNullOrBlank()) return null
    return try { LocalDate.parse(s.trim(), DATE_FMT) } catch (e: Exception) { null }
}

data class OptionLeg(
    val oi: Double, val chgOi: Double, val volume: Double,
    val ltp: Double, val priceChg: Double, val iv: Double,
)

data class StrikeRow(val strike: Double, val ce: OptionLeg?, val pe: OptionLeg?)

data class InstrumentSpec(val symbol: String, val expiry: LocalDate?, val market: String = "NSE") {
    val isIndex: Boolean get() = market == "NSE" && symbol in INDEX_SYMBOLS
    val key: String get() = if (expiry != null) "$market:$symbol@${fmtDate(expiry)}" else "$market:$symbol"
}

data class Breadth(val advances: Int, val declines: Int, val unchanged: Int, val source: String = "")

// NSE index names used for the advances / declines figures (NIFTYFPI has no such index)
val BREADTH_INDEX_NAMES = mapOf(
    "NIFTY" to "NIFTY 50",
    "BANKNIFTY" to "NIFTY BANK",
    "FINNIFTY" to "NIFTY FINANCIAL SERVICES",
    "MIDCPNIFTY" to "NIFTY MIDCAP SELECT",
    "NIFTYNXT50" to "NIFTY NEXT 50",
)

data class Snapshot(
    val spec: InstrumentSpec,
    val expiry: LocalDate,
    val expiries: List<LocalDate>,
    val spot: Double,
    val nseTimestamp: String,
    val localTime: ZonedDateTime,
    val rows: List<StrikeRow>,
)

private val SYMBOL_RE = Regex("^[A-Z0-9&\\-]{1,20}$")

fun parseInstrumentList(text: String, limit: Int = MAX_INSTRUMENTS): List<InstrumentSpec> {
    val tokens = text.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
    val out = LinkedHashMap<String, InstrumentSpec>()
    for (t in tokens) {
        var raw = t.uppercase(Locale.ROOT)
        var market = "NSE"
        if (raw.contains(":")) {
            val ex = raw.substringBefore(":")
            if (ex != "NSE" && ex != "MCX") throw IllegalArgumentException("Unsupported exchange '$ex'")
            market = ex
            raw = raw.substringAfter(":")
        }
        var expiry: LocalDate? = null
        if (raw.contains("@")) {
            val et = raw.substringAfter("@").trim()
            expiry = parseDate(et)
                ?: throw IllegalArgumentException("Bad expiry '$et'. Use DD-Mon-YYYY, e.g. 28-Nov-2026")
            raw = raw.substringBefore("@")
        }
        val sym = raw.trim()
        if (!SYMBOL_RE.matches(sym)) throw IllegalArgumentException("Invalid symbol '$sym'")
        if (market == "MCX" && expiry == null) {
            throw IllegalArgumentException("MCX needs an expiry, e.g. MCX:CRUDEOIL@16-Dec-2026")
        }
        val spec = InstrumentSpec(sym, expiry, market)
        out.putIfAbsent(spec.key, spec)
    }
    if (out.isEmpty()) throw IllegalArgumentException("At least one instrument is required")
    if (out.size > limit) throw IllegalArgumentException("Maximum $limit instruments allowed; got ${out.size}")
    return out.values.toList()
}

data class IndexRow(
    val category: String, val name: String,
    val last: Double, val change: Double, val pct: Double,
    val pe: Double, val pb: Double, val dy: Double,
    val advances: Int? = null, val declines: Int? = null, val unchanged: Int? = null,
    val open: Double = 0.0, val prevClose: Double = 0.0,
)

data class ContractRow(val name: String, val expiry: LocalDate?, val ltp: Double?, val pChange: Double?)

val DERIV_INDEX_NAMES = listOf(
    "NIFTY 50", "NIFTY BANK", "NIFTY FINANCIAL SERVICES", "NIFTY MIDCAP SELECT", "NIFTY NEXT 50",
)

val MCX_SYMBOLS = listOf(
    "CRUDEOIL", "CRUDEOILM", "NATURALGAS", "NATGASMINI", "GOLD", "GOLDM",
    "SILVER", "SILVERM", "SILVERMIC", "COPPER", "ZINC", "ALUMINIUM", "LEAD", "NICKEL",
)

private val MCX_EXP_FMT: DateTimeFormatter = DateTimeFormatterBuilder()
    .parseCaseInsensitive().appendPattern("dMMMyyyy").toFormatter(Locale.ENGLISH)

/** Accepts 16DEC2026, 16-Dec-2026 or 16 dec 2026. */
fun parseMcxExpiry(text: String): LocalDate? =
    try { LocalDate.parse(text.trim().replace("-", "").replace(" ", ""), MCX_EXP_FMT) } catch (e: Exception) { null }

data class McxContract(val symbol: String, val expiry: LocalDate, val instrument: String)
