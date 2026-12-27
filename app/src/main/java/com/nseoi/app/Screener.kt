package com.nseoi.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Nifty 100 (Nifty 50 + Nifty Next 50). Symbols that no longer exist are simply skipped. */
val SCREENER_UNIVERSE = listOf(
    "ADANIENT", "ADANIPORTS", "APOLLOHOSP", "ASIANPAINT", "AXISBANK", "BAJAJ-AUTO", "BAJFINANCE", "BAJAJFINSV",
    "BEL", "BHARTIARTL", "CIPLA", "COALINDIA", "DRREDDY", "EICHERMOT", "ETERNAL", "GRASIM", "HCLTECH", "HDFCBANK",
    "HDFCLIFE", "HEROMOTOCO", "HINDALCO", "HINDUNILVR", "ICICIBANK", "INDUSINDBK", "INFY", "ITC", "JSWSTEEL",
    "JIOFIN", "KOTAKBANK", "LT", "M&M", "MARUTI", "NESTLEIND", "NTPC", "ONGC", "POWERGRID", "RELIANCE", "SBILIFE",
    "SHRIRAMFIN", "SBIN", "SUNPHARMA", "TCS", "TATACONSUM", "TATAMOTORS", "TATASTEEL", "TECHM", "TITAN", "TRENT",
    "ULTRACEMCO", "WIPRO",
    "ABB", "ADANIENSOL", "ADANIGREEN", "ADANIPOWER", "AMBUJACEM", "BAJAJHLDNG", "BANKBARODA", "BOSCHLTD",
    "BRITANNIA", "BPCL", "CANBK", "CGPOWER", "CHOLAFIN", "DABUR", "DIVISLAB", "DLF", "DMART", "GAIL", "GODREJCP",
    "HAVELLS", "HAL", "HINDZINC", "ICICIGI", "ICICIPRULI", "INDHOTEL", "INDIGO", "IOC", "IRFC", "JINDALSTEL",
    "LICI", "LODHA", "LTIM", "MAZDOCK", "MOTHERSON", "NAUKRI", "PFC", "PIDILITIND", "PNB", "RECLTD", "SIEMENS",
    "SOLARINDS", "TORNTPHARM", "TVSMOTOR", "UNITDSPR", "VBL", "VEDL", "ZYDUSLIFE",
)

data class StockData(
    val symbol: String,
    val price: Double? = null, val sma50: Double? = null, val sma200: Double? = null,
    val rsi: Double? = null, val macd: Double? = null, val macdSignal: Double? = null,
    val high52: Double? = null, val ret6m: Double? = null,
    val vol: Double? = null, val maxDd: Double? = null,
    val sector: String? = null, val industry: String? = null,
    val relVol: Double? = null, val ret1m: Double? = null, val ret5d: Double? = null,
    val resistAbove: Boolean? = null, val earnDays: Int? = null, val instChg: Double? = null,
    val fibNear: String? = null, val poc: Double? = null, val vaHigh: Double? = null, val vaLow: Double? = null,
    val vwap: Double? = null, val fvg: String? = null, val sweep: String? = null, val flow: Double? = null,
    val dayChg: Double? = null,
    val pe: Double? = null, val roe: Double? = null, val de: Double? = null,
    val revG: Double? = null, val earnG: Double? = null, val divYield: Double? = null,
    val mcap: Double? = null, val pb: Double? = null,
    val error: String? = null, val fundError: String? = null,
)

data class Criteria(
    val maxPe: Double? = 30.0,
    val minRoe: Double? = 15.0,
    val maxDe: Double? = 1.0,
    val minRevG: Double? = 8.0,
    val minEarnG: Double? = 10.0,
    val above200: Boolean = true,
    val trendUp: Boolean = true,
    val rsiMin: Double? = 40.0,
    val rsiMax: Double? = 70.0,
    val macdBull: Boolean = true,
    val nearHighPct: Double? = 15.0,
    val pcrMin: Double? = 0.8,
    val pcrMax: Double? = 1.5,
    val relVolMin: Double? = null,
    val sectorStrong: Boolean = false,
    val sectorPick: String? = null,
    val skipEarningsDays: Int? = null,
    val instIncreasing: Boolean = false,
    val noResistance: Boolean = false,
    val rsMode: Int = 0,
    val fib382: Boolean = false,
    val fib50: Boolean = false,
    val fib618: Boolean = false,
    val vpMode: Int = 0,
    val deliveryRising: Boolean = false,
    val instParticipation: Boolean = false,
    val vwapMode: Int = 0,
    val fvgMode: Int = 0,
    val sweepMode: Int = 0,
    val flowMode: Int = 0,
)

val PRESET_QUALITY = Criteria()
val PRESET_VALUE = Criteria(
    maxPe = 18.0, minRoe = 12.0, maxDe = 1.0, minRevG = null, minEarnG = 0.0,
    above200 = false, trendUp = false, rsiMin = null, rsiMax = 60.0, macdBull = false, nearHighPct = null, pcrMin = null, pcrMax = null,
)
val PRESET_MOMENTUM = Criteria(
    maxPe = null, minRoe = null, maxDe = null, minRevG = null, minEarnG = 0.0,
    above200 = true, trendUp = true, rsiMin = 55.0, rsiMax = 75.0, macdBull = true, nearHighPct = 10.0, pcrMin = 1.0, pcrMax = null,
)
val PRESET_INTRADAY = Criteria(
    maxPe = null, minRoe = null, maxDe = null, minRevG = null, minEarnG = null,
    above200 = false, trendUp = false, rsiMin = 45.0, rsiMax = 75.0, macdBull = true, nearHighPct = null,
    pcrMin = null, pcrMax = null,
    relVolMin = 1.5, sectorStrong = true, skipEarningsDays = 5, rsMode = 1, vwapMode = 1,
)

/** One row of NSE's "Change in Open Interest" (OI spurts) list. */
data class OiSpurt(
    val symbol: String, val latestOI: Double, val prevOI: Double,
    val changeInOI: Double, val pct: Double, val volume: Double, val price: Double,
)

data class StockPcr(
    val expiry: java.time.LocalDate, val pcr: Double?, val callOi: Double, val putOi: Double,
    val callChg: Double, val putChg: Double,
)

data class ScreenerUi(
    val stocks: List<StockData> = emptyList(),
    val criteria: Criteria = Criteria(),
    val oi: Map<String, OiSpurt> = emptyMap(),
    val oiNote: String? = null,
    val oiAsOn: String = "",
    val pcr: Map<String, StockPcr> = emptyMap(),
    val pcrBusy: Set<String> = emptySet(),
    val pcrErr: Map<String, String> = emptyMap(),
    val phase: String = "",
    val nifty1m: Double? = null,
    val nifty5d: Double? = null,
    val delivery: Map<String, DeliveryInfo> = emptyMap(),
    val delivNote: String? = null,
    val news: Map<String, NewsSummary> = emptyMap(),
    val newsBusy: Set<String> = emptySet(),
    val newsErr: Map<String, String> = emptyMap(),
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val lastScan: String = "—",
)

data class Check(val label: String, val pass: Boolean?, val value: String, val fundamental: Boolean = false)

data class Env(
    val nifty1m: Double? = null,
    val strongSectors: Set<String> = emptySet(),
    val sectorAvg: Map<String, Double> = emptyMap(),
    val delivery: Map<String, DeliveryInfo> = emptyMap(),
)

data class Scored(val stock: StockData, val checks: List<Check>) {
    val score: Int get() = checks.count { it.pass == true }
    val total: Int get() = checks.size
    val passAll: Boolean get() = total > 0 && score == total
    val fundPass: Boolean get() = checks.filter { it.fundamental }.all { it.pass == true }
}

private fun v1(x: Double?, suffix: String = ""): String =
    if (x == null) "n/a" else String.format(Locale.US, "%.1f", x) + suffix

private fun n0(x: Double): String =
    if (x % 1.0 == 0.0) String.format(Locale.US, "%.0f", x) else String.format(Locale.US, "%.1f", x)

fun evaluate(s: StockData, c: Criteria, pcr: Double? = null, env: Env = Env()): Scored {
    val out = mutableListOf<Check>()
    c.maxPe?.let { lim -> out.add(Check("P/E at most ${n0(lim)}", s.pe?.let { it > 0 && it <= lim }, v1(s.pe), true)) }
    c.minRoe?.let { lim -> out.add(Check("ROE at least ${n0(lim)}%", s.roe?.let { it >= lim }, v1(s.roe, "%"), true)) }
    c.maxDe?.let { lim -> out.add(Check("Debt/Equity at most ${n0(lim)}x", s.de?.let { it <= lim }, v1(s.de, "x"), true)) }
    c.minRevG?.let { lim -> out.add(Check("Revenue growth at least ${n0(lim)}%", s.revG?.let { it >= lim }, v1(s.revG, "%"), true)) }
    c.minEarnG?.let { lim -> out.add(Check("Earnings growth at least ${n0(lim)}%", s.earnG?.let { it >= lim }, v1(s.earnG, "%"), true)) }
    if (c.above200) {
        val p = s.price
        val m = s.sma200
        out.add(Check("Price above 200-day average", if (p != null && m != null) p > m else null, "${v1(p)} vs ${v1(m)}"))
    }
    if (c.trendUp) {
        val a = s.sma50
        val b = s.sma200
        out.add(Check("50-day above 200-day average", if (a != null && b != null) a > b else null, "${v1(a)} vs ${v1(b)}"))
    }
    if (c.rsiMin != null || c.rsiMax != null) {
        val lo = c.rsiMin ?: 0.0
        val hi = c.rsiMax ?: 100.0
        out.add(Check("RSI between ${n0(lo)} and ${n0(hi)}", s.rsi?.let { it in lo..hi }, v1(s.rsi)))
    }
    if (c.macdBull) {
        val m = s.macd
        val g = s.macdSignal
        out.add(Check("MACD above signal line", if (m != null && g != null) m > g else null, "${v1(m)} vs ${v1(g)}"))
    }
    c.nearHighPct?.let { lim ->
        val p = s.price
        val h = s.high52
        out.add(
            Check(
                "Within ${n0(lim)}% of 52-week high",
                if (p != null && h != null && h > 0) p >= h * (1 - lim / 100.0) else null,
                if (p != null && h != null && h > 0) v1((h - p) / h * 100, "% below") else "n/a",
            ),
        )
    }
    c.relVolMin?.let { lim ->
        out.add(Check("Relative volume at least ${n0(lim)}x", s.relVol?.let { it >= lim }, v1(s.relVol, "x")))
    }
    if (c.sectorStrong) {
        val sec = s.sector
        out.add(
            Check(
                "Strong sector (top third, 1 month)",
                if (sec == null || env.sectorAvg.isEmpty()) null else sec in env.strongSectors,
                if (sec == null) "n/a" else sec + (env.sectorAvg[sec]?.let { "  " + v1(it, "%") } ?: ""),
            ),
        )
    }
    c.skipEarningsDays?.let { lim ->
        val d = s.earnDays
        out.add(Check("No results within $lim days", if (d == null) true else d !in 0..lim, if (d == null) "no date found" else "in $d days"))
    }
    if (c.instIncreasing) {
        out.add(Check("Institutional holding rising", s.instChg?.let { it > 0 }, v1(s.instChg, "%")))
    }
    if (c.noResistance) {
        val r = s.resistAbove
        out.add(Check("No resistance within 5% above", r?.let { !it }, if (r == null) "n/a" else if (r) "swing high above" else "clear"))
    }
    if (c.rsMode != 0) {
        val a = s.ret1m
        val b = env.nifty1m
        val beat = c.rsMode == 1
        out.add(
            Check(
                if (beat) "Beats Nifty (1 month)" else "Lags Nifty (1 month)",
                if (a != null && b != null) (if (beat) a > b else a < b) else null,
                "${v1(a, "%")} vs Nifty ${v1(b, "%")}",
            ),
        )
    }
    if (c.fib382 || c.fib50 || c.fib618) {
        val want = listOfNotNull(if (c.fib382) "38.2" else null, if (c.fib50) "50" else null, if (c.fib618) "61.8" else null)
        out.add(
            Check(
                "Near Fibonacci ${want.joinToString(" / ")}%",
                s.fibNear?.let { it in want },
                s.fibNear?.let { if (it == "none") "no level near" else "$it% level" } ?: "n/a",
            ),
        )
    }
    if (c.vpMode != 0) {
        val p = s.price
        val poc = s.poc
        val vah = s.vaHigh
        val ok: Boolean? = if (p == null || poc == null || vah == null) null else when (c.vpMode) {
            1 -> p > poc
            2 -> p > vah
            else -> kotlin.math.abs(p - poc) / poc <= 0.015
        }
        val label = when (c.vpMode) {
            1 -> "Price above volume POC"
            2 -> "Price above value area high"
            else -> "Price near volume POC"
        }
        out.add(Check(label, ok, "POC ${v1(poc)}  value area ${v1(s.vaLow)} to ${v1(vah)}"))
    }
    val dl = env.delivery[s.symbol]
    if (c.deliveryRising) {
        out.add(
            Check(
                "Delivery % rising",
                dl?.increasing,
                if (dl == null) "n/a" else "${v1(dl.latest)}% (${if (dl.change >= 0) "+" else ""}${v1(dl.change)} vs earlier days)",
            ),
        )
    }
    if (c.instParticipation) {
        val rv = s.relVol
        out.add(
            Check(
                "Institutional participation (volume and delivery)",
                if (rv != null && dl != null) rv >= 1.5 && dl.increasing else null,
                "rel. volume ${v1(rv, "x")}, delivery " + (if (dl == null) "n/a" else if (dl.increasing) "rising" else "not rising"),
            ),
        )
    }
    if (c.vwapMode != 0) {
        val p = s.price
        val w = s.vwap
        val ok: Boolean? = if (p == null || w == null) null else when (c.vwapMode) {
            1 -> p > w
            2 -> p < w
            else -> kotlin.math.abs(p - w) / w <= 0.003
        }
        val label = when (c.vwapMode) {
            1 -> "Price above VWAP"
            2 -> "Price below VWAP"
            else -> "Price near VWAP (within 0.3%)"
        }
        out.add(Check(label, ok, "price ${v1(p)} vs VWAP ${v1(w)}"))
    }
    if (c.fvgMode != 0) {
        val want = if (c.fvgMode == 1) "bull" else "bear"
        out.add(Check("Open $want Fair Value Gap (5-minute)", s.fvg?.let { it == want }, s.fvg ?: "n/a"))
    }
    if (c.sweepMode != 0) {
        val want = if (c.sweepMode == 1) "bull" else "bear"
        out.add(Check("Liquidity sweep: $want (5-minute)", s.sweep?.let { it == want }, s.sweep ?: "n/a"))
    }
    if (c.flowMode != 0) {
        val f = s.flow
        out.add(
            Check(
                if (c.flowMode == 1) "Order flow (estimated): buying pressure" else "Order flow (estimated): selling pressure",
                f?.let { if (c.flowMode == 1) it > 10 else it < -10 },
                if (f == null) "n/a" else String.format(Locale.US, "%+.0f%%", f),
            ),
        )
    }
    if (c.pcrMin != null || c.pcrMax != null) {
        val lo = c.pcrMin ?: 0.0
        val hi = c.pcrMax ?: 100.0
        out.add(
            Check(
                "PCR between ${n0(lo)} and ${n0(hi)}",
                pcr?.let { it in lo..hi },
                if (pcr == null) "n/a" else String.format(Locale.US, "%.2f", pcr),
            ),
        )
    }
    return Scored(s, out)
}

// ------------------------------------------------------------ indicators
fun smaOf(c: List<Double>, n: Int): Double? = if (c.size < n) null else c.takeLast(n).average()

private fun emaSeries(c: List<Double>, n: Int): List<Double> {
    val k = 2.0 / (n + 1)
    val out = ArrayList<Double>(c.size)
    var e = c[0]
    for (x in c) {
        e = x * k + e * (1 - k)
        out.add(e)
    }
    return out
}

fun rsiOf(c: List<Double>, n: Int = 14): Double? {
    if (c.size < n + 1) return null
    var gain = 0.0
    var loss = 0.0
    for (i in 1..n) {
        val d = c[i] - c[i - 1]
        if (d >= 0) gain += d else loss -= d
    }
    var ag = gain / n
    var al = loss / n
    for (i in n + 1 until c.size) {
        val d = c[i] - c[i - 1]
        ag = (ag * (n - 1) + (if (d > 0) d else 0.0)) / n
        al = (al * (n - 1) + (if (d < 0) -d else 0.0)) / n
    }
    return if (al == 0.0) 100.0 else 100.0 - 100.0 / (1.0 + ag / al)
}

fun macdOf(c: List<Double>): Pair<Double, Double>? {
    if (c.size < 35) return null
    val e12 = emaSeries(c, 12)
    val e26 = emaSeries(c, 26)
    val m = c.indices.map { e12[it] - e26[it] }
    val s = emaSeries(m, 9)
    return Pair(m.last(), s.last())
}

// ----------------------------------------------------------- Yahoo client
private class YJar : CookieJar {
    private val store = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (c in cookies) {
            store.removeAll { it.name == c.name && it.domain == c.domain }
            store.add(c)
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        store.filter { it.matches(url) && it.expiresAt >= System.currentTimeMillis() }
}

private data class Fund(
    val pe: Double?, val roe: Double?, val de: Double?, val revG: Double?, val earnG: Double?,
    val divYield: Double?, val mcap: Double?, val pb: Double?,
    val sector: String?, val industry: String?, val earnDays: Int?, val instChg: Double?,
)

class YahooClient {
    private val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    private val http = OkHttpClient.Builder()
        .cookieJar(YJar())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val crumbMutex = Mutex()
    @Volatile private var crumb: String? = null

    private fun get(url: String): Pair<Int, String> {
        val req = Request.Builder().url(url).header("User-Agent", ua).header("Accept", "*/*").build()
        return http.newCall(req).execute().use { r -> Pair(r.code, r.body?.string() ?: "") }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private suspend fun ensureCrumb(force: Boolean = false): String? = crumbMutex.withLock {
        if (!force && crumb != null) return@withLock crumb
        try {
            io { get("https://fc.yahoo.com") }
            val r = io { get("https://query1.finance.yahoo.com/v1/test/getcrumb") }
            crumb = if (r.first == 200 && r.second.isNotBlank() && !r.second.contains("<")) r.second.trim() else null
        } catch (e: IOException) {
            crumb = null
        }
        crumb
    }

    private fun nums(a: JSONArray?): List<Double> =
        if (a == null) emptyList() else (0 until a.length()).map { a.optDouble(it, Double.NaN) }.filter { !it.isNaN() }

    private fun raw(o: JSONObject?, key: String): Double? {
        val v = o?.optJSONObject(key)?.optDouble("raw", Double.NaN) ?: return null
        return if (v.isNaN()) null else v
    }

    private suspend fun fundamentals(ysym: String): Pair<Fund?, String?> {
        var cr = ensureCrumb() ?: return Pair(null, "Yahoo crumb not available")
        for (attempt in 0..1) {
            val url = "https://query1.finance.yahoo.com/v10/finance/quoteSummary/$ysym" +
                "?modules=financialData,defaultKeyStatistics,summaryDetail,assetProfile,calendarEvents,institutionOwnership&crumb=" + URLEncoder.encode(cr, "UTF-8")
            val r = io { get(url) }
            if (r.first == 401 || r.first == 403) {
                cr = ensureCrumb(true) ?: return Pair(null, "Yahoo crumb refused (HTTP ${r.first})")
                continue
            }
            if (r.first != 200) return Pair(null, "fundamentals HTTP ${r.first}")
            val res = try {
                JSONObject(r.second).optJSONObject("quoteSummary")?.optJSONArray("result")?.optJSONObject(0)
            } catch (e: Exception) {
                null
            } ?: return Pair(null, "fundamentals reply empty")
            val fd = res.optJSONObject("financialData")
            val ks = res.optJSONObject("defaultKeyStatistics")
            val sd = res.optJSONObject("summaryDetail")
            val ap = res.optJSONObject("assetProfile")
            val sector = ap?.optString("sector", "")?.ifBlank { null }
            val industry = ap?.optString("industry", "")?.ifBlank { null }
            val nowSec = System.currentTimeMillis() / 1000.0
            val ed = res.optJSONObject("calendarEvents")?.optJSONObject("earnings")?.optJSONArray("earningsDate")
            var earnDays: Int? = null
            if (ed != null) {
                for (i in 0 until ed.length()) {
                    val t = ed.optJSONObject(i)?.optDouble("raw", Double.NaN) ?: Double.NaN
                    if (!t.isNaN() && t >= nowSec - 86400) {
                        val d = ((t - nowSec) / 86400.0).toInt()
                        val cur = earnDays
                        if (cur == null || d < cur) earnDays = d
                    }
                }
            }
            val owners = res.optJSONObject("institutionOwnership")?.optJSONArray("ownershipList")
            val chg = ArrayList<Double>()
            if (owners != null) {
                for (i in 0 until owners.length()) {
                    val v = raw(owners.optJSONObject(i), "pctChange")
                    if (v != null) chg.add(v)
                }
            }
            val instChg = if (chg.isEmpty()) null else chg.average() * 100
            return Pair(
                Fund(
                    pe = raw(sd, "trailingPE"),
                    roe = raw(fd, "returnOnEquity")?.times(100),
                    de = raw(fd, "debtToEquity")?.div(100),
                    revG = raw(fd, "revenueGrowth")?.times(100),
                    earnG = raw(fd, "earningsGrowth")?.times(100),
                    divYield = raw(sd, "dividendYield")?.times(100),
                    mcap = raw(sd, "marketCap"),
                    pb = raw(ks, "priceToBook"),
                    sector = sector, industry = industry, earnDays = earnDays, instChg = instChg,
                ),
                null,
            )
        }
        return Pair(null, "fundamentals blocked")
    }

    private suspend fun intraday(y: String): Intra? {
        val r = io { get("https://query1.finance.yahoo.com/v8/finance/chart/$y?range=1d&interval=5m") }
        if (r.first != 200) return null
        val res = JSONObject(r.second).optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0) ?: return null
        val bars = barsOf(res.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0))
        return analyzeIntraday(bars)
    }

    /** Free-float share count from Yahoo, used to estimate index weights. Null if unavailable. */
    suspend fun floatShares(symbol: String): Double? {
        val y = symbol.replace("&", "%26") + ".NS"
        var cr = ensureCrumb() ?: return null
        for (attempt in 0..1) {
            val url = "https://query1.finance.yahoo.com/v10/finance/quoteSummary/$y?modules=defaultKeyStatistics&crumb=" +
                URLEncoder.encode(cr, "UTF-8")
            val r = io { get(url) }
            if (r.first == 401 || r.first == 403) {
                cr = ensureCrumb(true) ?: return null
                continue
            }
            if (r.first != 200) return null
            val ks = try {
                JSONObject(r.second).optJSONObject("quoteSummary")?.optJSONArray("result")?.optJSONObject(0)
                    ?.optJSONObject("defaultKeyStatistics")
            } catch (e: Exception) {
                null
            } ?: return null
            return raw(ks, "floatShares") ?: raw(ks, "sharesOutstanding") ?: raw(ks, "impliedSharesOutstanding")
        }
        return null
    }

    /** Today's price and change for one stock (one light request). */
    suspend fun dayChange(symbol: String): ConstStock {
        val y = symbol.replace("&", "%26") + ".NS"
        try {
            val r = io { get("https://query1.finance.yahoo.com/v8/finance/chart/$y?range=1d&interval=1d") }
            if (r.first != 200) return ConstStock(symbol, null, null, null, "HTTP ${r.first}")
            val res = JSONObject(r.second).optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0)
                ?: return ConstStock(symbol, null, null, null, "empty reply")
            val meta = res.optJSONObject("meta")
            val price = meta?.optDouble("regularMarketPrice", Double.NaN) ?: Double.NaN
            var prev = meta?.optDouble("chartPreviousClose", Double.NaN) ?: Double.NaN
            if (prev.isNaN()) prev = meta?.optDouble("previousClose", Double.NaN) ?: Double.NaN
            if (price.isNaN() || prev.isNaN() || prev == 0.0) return ConstStock(symbol, null, null, null, "no price")
            return ConstStock(symbol, price, price - prev, (price / prev - 1) * 100)
        } catch (e: IOException) {
            return ConstStock(symbol, null, null, null, "network")
        } catch (e: org.json.JSONException) {
            return ConstStock(symbol, null, null, null, "unreadable reply")
        }
    }

    suspend fun nifty(): Pair<Double, Double>? {
        val r = io { get("https://query1.finance.yahoo.com/v8/finance/chart/%5ENSEI?range=3mo&interval=1d") }
        if (r.first != 200) return null
        val res = JSONObject(r.second).optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0) ?: return null
        val closes = nums(res.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)?.optJSONArray("close"))
        if (closes.size < 23) return null
        val n = closes.size
        return Pair((closes.last() / closes[n - 22] - 1) * 100, (closes.last() / closes[n - 6] - 1) * 100)
    }

    suspend fun load(symbol: String): StockData {
        val y = symbol.replace("&", "%26") + ".NS"
        try {
            val r = io { get("https://query1.finance.yahoo.com/v8/finance/chart/$y?range=1y&interval=1d") }
            if (r.first != 200) return StockData(symbol, error = "price data HTTP ${r.first}")
            val res = JSONObject(r.second).optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0)
                ?: return StockData(symbol, error = "price data empty")
            val meta = res.optJSONObject("meta")
            val q = res.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)
            val bars = barsOf(q)
            val closes = bars.map { it.c }
            if (closes.size < 60) return StockData(symbol, error = "too little price history")
            val highs = bars.map { it.h }
            val n = closes.size
            val price = meta?.optDouble("regularMarketPrice", Double.NaN)?.takeIf { !it.isNaN() } ?: closes.last()
            val high52 = meta?.optDouble("fiftyTwoWeekHigh", Double.NaN)?.takeIf { !it.isNaN() } ?: highs.maxOrNull()
            val m = macdOf(closes)
            val ret6m = if (n > 126) (closes.last() / closes[n - 127] - 1) * 100 else null
            val ret1m = if (n > 21) (closes.last() / closes[n - 22] - 1) * 100 else null
            val ret5d = if (n > 5) (closes.last() / closes[n - 6] - 1) * 100 else null
            val rets = (1 until n).map { closes[it] / closes[it - 1] - 1 }
            val vol = if (rets.size > 20) {
                val mean = rets.average()
                kotlin.math.sqrt(rets.sumOf { (it - mean) * (it - mean) } / (rets.size - 1)) * kotlin.math.sqrt(252.0) * 100
            } else null
            var peak = closes[0]
            var worst = 0.0
            for (x in closes) {
                if (x > peak) peak = x
                val d = x / peak - 1
                if (d < worst) worst = d
            }
            val avg20 = bars.dropLast(1).takeLast(20).map { it.v }.average()
            val relVol = if (avg20 > 0) bars.last().v / avg20 else null
            val recent = bars.takeLast(180)
            var resist = false
            for (i in 4 until recent.size - 4) {
                val h = recent[i].h
                if (h > price && h <= price * 1.05 && (i - 4..i + 4).all { recent[it].h <= h }) {
                    resist = true
                    break
                }
            }
            val fibNear = fibNearest(bars.takeLast(60), price)
            val prof = profile(bars.takeLast(60))
            val intra = try {
                intraday(y)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val fr = fundamentals(y)
            val f = fr.first
            return StockData(
                symbol = symbol, price = price,
                sma50 = smaOf(closes, 50), sma200 = smaOf(closes, 200),
                rsi = rsiOf(closes), macd = m?.first, macdSignal = m?.second,
                high52 = high52, ret6m = ret6m, vol = vol, maxDd = worst * 100,
                relVol = relVol, ret1m = ret1m, ret5d = ret5d, resistAbove = resist, fibNear = fibNear,
                poc = prof?.first, vaLow = prof?.second, vaHigh = prof?.third,
                vwap = intra?.vwap, fvg = intra?.fvg, sweep = intra?.sweep, flow = intra?.flow,
                dayChg = if (n > 1) (price / closes[n - 2] - 1) * 100 else null,
                pe = f?.pe, roe = f?.roe, de = f?.de, revG = f?.revG, earnG = f?.earnG,
                divYield = f?.divYield, mcap = f?.mcap, pb = f?.pb,
                sector = f?.sector, industry = f?.industry, earnDays = f?.earnDays, instChg = f?.instChg,
                fundError = if (f == null) fr.second else null,
            )
        } catch (e: IOException) {
            return StockData(symbol, error = "network: ${e.message}")
        } catch (e: org.json.JSONException) {
            return StockData(symbol, error = "unreadable reply")
        }
    }
}

fun riskLabel(vol: Double?): String = when {
    vol == null -> "n/a"
    vol < 25.0 -> "Low"
    vol < 40.0 -> "Medium"
    else -> "High"
}

data class NewsItem(val title: String, val link: String, val source: String, val sentiment: Int)

data class NewsSummary(val items: List<NewsItem>, val pos: Int, val neg: Int, val total: Int) {
    val label: String
        get() = when {
            total == 0 -> "No news"
            pos - neg >= 2 -> "Positive"
            neg - pos >= 2 -> "Negative"
            else -> "Mixed"
        }
}

/** Reads this month's Google News headlines for a stock and scores them by simple word lists. */
class NewsClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val posWords = setOf(
        "surge", "surges", "soar", "soars", "jump", "jumps", "rally", "rallies", "gain", "gains", "rise", "rises",
        "climb", "climbs", "record", "profit", "profits", "beat", "beats", "upgrade", "upgrades", "buy", "bullish",
        "strong", "growth", "wins", "win", "dividend", "outperform", "boost", "boosts", "positive", "recovers",
        "approval", "approved", "raises", "expands", "expansion", "highest", "rebound",
    )
    private val negWords = setOf(
        "fall", "falls", "drop", "drops", "plunge", "plunges", "slump", "slumps", "tumble", "tumbles", "loss",
        "losses", "miss", "misses", "downgrade", "downgrades", "sell", "bearish", "weak", "probe", "fraud",
        "penalty", "fine", "fined", "raid", "cuts", "cut", "decline", "declines", "crash", "lawsuit", "default",
        "resigns", "warning", "concern", "concerns", "slides", "sinks", "negative", "shortfall", "ban", "recall",
        "slowdown", "layoffs",
    )

    private fun sentiment(title: String): Int {
        val words = title.lowercase(Locale.ROOT).split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        val p = words.count { it in posWords }
        val n = words.count { it in negWords }
        return if (p > n) 1 else if (n > p) -1 else 0
    }

    suspend fun fetch(symbol: String): NewsSummary = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode("$symbol share price NSE when:31d", "UTF-8")
        val url = "https://news.google.com/rss/search?q=$q&hl=en-IN&gl=IN&ceid=IN:en"
        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
        val body = http.newCall(req).execute().use { r ->
            if (r.code != 200) throw IOException("news HTTP ${r.code}")
            r.body?.string() ?: ""
        }
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(org.xml.sax.InputSource(java.io.StringReader(body)))
        val nodes = doc.getElementsByTagName("item")
        val now = java.time.ZonedDateTime.now(IST)
        val items = mutableListOf<NewsItem>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as org.w3c.dom.Element
            fun tag(n: String): String = el.getElementsByTagName(n).item(0)?.textContent ?: ""
            val date = try {
                java.time.ZonedDateTime.parse(tag("pubDate"), java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                    .withZoneSameInstant(IST)
            } catch (e: Exception) {
                null
            }
            if (date == null || date.month != now.month || date.year != now.year) continue
            val title = tag("title")
            items.add(NewsItem(title, tag("link"), tag("source"), sentiment(title)))
        }
        NewsSummary(items.take(8), items.count { it.sentiment > 0 }, items.count { it.sentiment < 0 }, items.size)
    }
}


private class Bar(val h: Double, val l: Double, val c: Double, val v: Double)

private fun barsOf(q: JSONObject?): List<Bar> {
    if (q == null) return emptyList()
    val cl = q.optJSONArray("close") ?: return emptyList()
    val hi = q.optJSONArray("high")
    val lo = q.optJSONArray("low")
    val vo = q.optJSONArray("volume")
    val out = ArrayList<Bar>()
    for (i in 0 until cl.length()) {
        val c = cl.optDouble(i, Double.NaN)
        val h = hi?.optDouble(i, Double.NaN) ?: Double.NaN
        val l = lo?.optDouble(i, Double.NaN) ?: Double.NaN
        val v = vo?.optDouble(i, Double.NaN) ?: Double.NaN
        if (c.isNaN() || h.isNaN() || l.isNaN()) continue
        out.add(Bar(h, l, c, if (v.isNaN()) 0.0 else v))
    }
    return out
}

/** Which of the 38.2 / 50 / 61.8 retracement levels of the last swing is within 1.5% of price ("none" if none). */
private fun fibNearest(bars: List<Bar>, price: Double): String? {
    if (bars.size < 20) return null
    val hi = bars.maxOf { it.h }
    val lo = bars.minOf { it.l }
    val range = hi - lo
    if (range <= 0.0) return null
    val up = bars.indexOfFirst { it.h == hi } > bars.indexOfFirst { it.l == lo }
    var best: String? = null
    var bestDist = 0.015
    for ((name, k) in listOf("38.2" to 0.382, "50" to 0.5, "61.8" to 0.618)) {
        val level = if (up) hi - range * k else lo + range * k
        val d = kotlin.math.abs(price - level) / price
        if (d <= bestDist) {
            bestDist = d
            best = name
        }
    }
    return best ?: "none"
}

/** Volume profile of the bars: (point of control, value area low, value area high). */
private fun profile(bars: List<Bar>): Triple<Double, Double, Double>? {
    if (bars.size < 20) return null
    val lo = bars.minOf { it.l }
    val hi = bars.maxOf { it.h }
    if (hi <= lo) return null
    val n = 40
    val step = (hi - lo) / n
    val vol = DoubleArray(n)
    for (b in bars) {
        val tp = (b.h + b.l + b.c) / 3
        vol[((tp - lo) / step).toInt().coerceIn(0, n - 1)] += b.v
    }
    val total = vol.sum()
    if (total <= 0.0) return null
    val p = vol.indices.maxByOrNull { vol[it] } ?: return null
    var l = p
    var h = p
    var acc = vol[p]
    while (acc < 0.7 * total && (l > 0 || h < n - 1)) {
        val down = if (l > 0) vol[l - 1] else -1.0
        val up = if (h < n - 1) vol[h + 1] else -1.0
        if (up >= down) {
            h++
            acc += vol[h]
        } else {
            l--
            acc += vol[l]
        }
    }
    return Triple(lo + step * (p + 0.5), lo + step * l, lo + step * (h + 1))
}


/** NSE delivery % history (from the daily bhavcopy files). */
data class DeliveryInfo(val latest: Double, val change: Double, val days: Int, val increasing: Boolean)

private class Intra(val vwap: Double?, val fvg: String, val sweep: String, val flow: Double?)

/** VWAP, latest open Fair Value Gap, recent liquidity sweep and an estimated buying/selling pressure from 5-minute candles. */
private fun analyzeIntraday(bars: List<Bar>): Intra? {
    if (bars.size < 12) return null
    var pv = 0.0
    var vv = 0.0
    for (b in bars) {
        pv += (b.h + b.l + b.c) / 3 * b.v
        vv += b.v
    }
    val vwap = if (vv > 0) pv / vv else null

    var fvg = "none"
    val start = maxOf(2, bars.size - 30)
    for (i in bars.size - 1 downTo start) {
        val a = bars[i - 2]
        val c = bars[i]
        if (c.l > a.h) {
            val filled = (i + 1 until bars.size).any { bars[it].l <= a.h }
            if (!filled) {
                fvg = "bull"
                break
            }
        } else if (c.h < a.l) {
            val filled = (i + 1 until bars.size).any { bars[it].h >= a.l }
            if (!filled) {
                fvg = "bear"
                break
            }
        }
    }

    var sweep = "none"
    for (i in bars.size - 1 downTo maxOf(20, bars.size - 12)) {
        val prior = bars.subList(i - 20, i)
        val lowP = prior.minOf { it.l }
        val highP = prior.maxOf { it.h }
        val b = bars[i]
        if (b.l < lowP && b.c > lowP) {
            sweep = "bull"
            break
        }
        if (b.h > highP && b.c < highP) {
            sweep = "bear"
            break
        }
    }

    var delta = 0.0
    var tot = 0.0
    for (b in bars) {
        val rng = b.h - b.l
        val k = if (rng > 0) 2 * (b.c - b.l) / rng - 1 else 0.0
        delta += k * b.v
        tot += b.v
    }
    return Intra(vwap, fvg, sweep, if (tot > 0) delta / tot * 100 else null)
}


data class ConstStock(val symbol: String, val price: Double?, val chg: Double?, val pct: Double?, val error: String? = null)

/** Index name to the NSE constituent-list file name. */
val INDEX_FILES = listOf(
    "NIFTY 50" to "ind_nifty50list.csv",
    "NIFTY NEXT 50" to "ind_niftynext50list.csv",
    "NIFTY 100" to "ind_nifty100list.csv",
    "NIFTY 200" to "ind_nifty200list.csv",
    "NIFTY 500" to "ind_nifty500list.csv",
    "NIFTY MIDCAP 50" to "ind_niftymidcap50list.csv",
    "NIFTY MIDCAP 100" to "ind_niftymidcap100list.csv",
    "NIFTY MIDCAP 150" to "ind_niftymidcap150list.csv",
    "NIFTY SMALLCAP 50" to "ind_niftysmallcap50list.csv",
    "NIFTY SMALLCAP 100" to "ind_niftysmallcap100list.csv",
    "NIFTY SMALLCAP 250" to "ind_niftysmallcap250list.csv",
    "NIFTY LARGEMIDCAP 250" to "ind_niftylargemidcap250list.csv",
    "NIFTY BANK" to "ind_niftybanklist.csv",
    "NIFTY PRIVATE BANK" to "ind_nifty_privatebanklist.csv",
    "NIFTY PSU BANK" to "ind_niftypsubanklist.csv",
    "NIFTY FINANCIAL SERVICES" to "ind_niftyfinancelist.csv",
    "NIFTY IT" to "ind_niftyitlist.csv",
    "NIFTY AUTO" to "ind_niftyautolist.csv",
    "NIFTY PHARMA" to "ind_niftypharmalist.csv",
    "NIFTY HEALTHCARE" to "ind_niftyhealthcarelist.csv",
    "NIFTY FMCG" to "ind_niftyfmcglist.csv",
    "NIFTY METAL" to "ind_niftymetallist.csv",
    "NIFTY REALTY" to "ind_niftyrealtylist.csv",
    "NIFTY ENERGY" to "ind_niftyenergylist.csv",
    "NIFTY OIL & GAS" to "ind_niftyoilgaslist.csv",
    "NIFTY INFRASTRUCTURE" to "ind_niftyinfralist.csv",
    "NIFTY MEDIA" to "ind_niftymedialist.csv",
    "NIFTY CONSUMER DURABLES" to "ind_niftyconsumerdurableslist.csv",
)


// ------------------------------------------------------------ index drivers
data class Driver(val symbol: String, val weight: Double, val pct: Double, val points: Double?, val price: Double)

data class IndexDrivers(
    val name: String,
    val top: List<Driver>,
    val indexChange: Double?,
    val topPoints: Double?,
    val allPoints: Double?,
    val used: Int,
    val total: Int,
)

data class DriversUi(
    val busy: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val error: String? = null,
    val nifty: IndexDrivers? = null,
    val bank: IndexDrivers? = null,
    val asOn: String = "",
)

/**
 * Estimates each company's weight (price x free-float shares) and what it added to the index today
 * (weight at yesterday's close x the stock's % move x yesterday's index level).
 */
fun computeDrivers(
    name: String, quotes: List<ConstStock>, floats: Map<String, Double>,
    indexPrev: Double?, indexChange: Double?, total: Int,
): IndexDrivers? {
    val rows = quotes.filter { it.price != null && it.chg != null && (floats[it.symbol] ?: 0.0) > 0.0 }
    if (rows.size < 3) return null
    val capNow = rows.map { (it.price ?: 0.0) * (floats[it.symbol] ?: 0.0) }
    val capPrev = rows.map { ((it.price ?: 0.0) - (it.chg ?: 0.0)) * (floats[it.symbol] ?: 0.0) }
    val sumNow = capNow.sum()
    val sumPrev = capPrev.sum()
    if (sumNow <= 0.0 || sumPrev <= 0.0) return null
    val drivers = rows.indices.map { i ->
        val q = rows[i]
        val price = q.price ?: 0.0
        val chg = q.chg ?: 0.0
        val prevPrice = price - chg
        val pct = if (prevPrice != 0.0) chg / prevPrice * 100 else 0.0
        val wPrev = capPrev[i] / sumPrev
        val pts = if (indexPrev == null) null else wPrev * pct / 100 * indexPrev
        Driver(q.symbol, capNow[i] / sumNow * 100, pct, pts, price)
    }
    val top = drivers.sortedByDescending { it.weight }.take(5)
    val topPts = if (indexPrev == null) null else top.sumOf { it.points ?: 0.0 }
    val allPts = if (indexPrev == null) null else drivers.sumOf { it.points ?: 0.0 }
    return IndexDrivers(name, top, indexChange, topPts, allPts, rows.size, total)
}
