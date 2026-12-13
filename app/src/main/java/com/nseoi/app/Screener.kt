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
)

val PRESET_QUALITY = Criteria()
val PRESET_VALUE = Criteria(
    maxPe = 18.0, minRoe = 12.0, maxDe = 1.0, minRevG = null, minEarnG = 0.0,
    above200 = false, trendUp = false, rsiMin = null, rsiMax = 60.0, macdBull = false, nearHighPct = null,
)
val PRESET_MOMENTUM = Criteria(
    maxPe = null, minRoe = null, maxDe = null, minRevG = null, minEarnG = 0.0,
    above200 = true, trendUp = true, rsiMin = 55.0, rsiMax = 75.0, macdBull = true, nearHighPct = 10.0,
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
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val lastScan: String = "—",
)

data class Check(val label: String, val pass: Boolean?, val value: String)

data class Scored(val stock: StockData, val checks: List<Check>) {
    val score: Int get() = checks.count { it.pass == true }
    val total: Int get() = checks.size
    val passAll: Boolean get() = total > 0 && score == total
}

private fun v1(x: Double?, suffix: String = ""): String =
    if (x == null) "n/a" else String.format(Locale.US, "%.1f", x) + suffix

private fun n0(x: Double): String =
    if (x % 1.0 == 0.0) String.format(Locale.US, "%.0f", x) else String.format(Locale.US, "%.1f", x)

fun evaluate(s: StockData, c: Criteria): Scored {
    val out = mutableListOf<Check>()
    c.maxPe?.let { lim -> out.add(Check("P/E at most ${n0(lim)}", s.pe?.let { it > 0 && it <= lim }, v1(s.pe))) }
    c.minRoe?.let { lim -> out.add(Check("ROE at least ${n0(lim)}%", s.roe?.let { it >= lim }, v1(s.roe, "%"))) }
    c.maxDe?.let { lim -> out.add(Check("Debt/Equity at most ${n0(lim)}x", s.de?.let { it <= lim }, v1(s.de, "x"))) }
    c.minRevG?.let { lim -> out.add(Check("Revenue growth at least ${n0(lim)}%", s.revG?.let { it >= lim }, v1(s.revG, "%"))) }
    c.minEarnG?.let { lim -> out.add(Check("Earnings growth at least ${n0(lim)}%", s.earnG?.let { it >= lim }, v1(s.earnG, "%"))) }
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
                "?modules=financialData,defaultKeyStatistics,summaryDetail&crumb=" + URLEncoder.encode(cr, "UTF-8")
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
                ),
                null,
            )
        }
        return Pair(null, "fundamentals blocked")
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
            val closes = nums(q?.optJSONArray("close"))
            if (closes.size < 60) return StockData(symbol, error = "too little price history")
            val highs = nums(q?.optJSONArray("high"))
            val price = meta?.optDouble("regularMarketPrice", Double.NaN)?.takeIf { !it.isNaN() } ?: closes.last()
            val high52 = meta?.optDouble("fiftyTwoWeekHigh", Double.NaN)?.takeIf { !it.isNaN() } ?: highs.maxOrNull()
            val m = macdOf(closes)
            val ret6m = if (closes.size > 126) (closes.last() / closes[closes.size - 127] - 1) * 100 else null
            val fr = fundamentals(y)
            val f = fr.first
            return StockData(
                symbol = symbol, price = price,
                sma50 = smaOf(closes, 50), sma200 = smaOf(closes, 200),
                rsi = rsiOf(closes), macd = m?.first, macdSignal = m?.second,
                high52 = high52, ret6m = ret6m,
                pe = f?.pe, roe = f?.roe, de = f?.de, revG = f?.revG, earnG = f?.earnG,
                divYield = f?.divYield, mcap = f?.mcap, pb = f?.pb,
                fundError = if (f == null) fr.second else null,
            )
        } catch (e: IOException) {
            return StockData(symbol, error = "network: ${e.message}")
        } catch (e: org.json.JSONException) {
            return StockData(symbol, error = "unreadable reply")
        }
    }
}
