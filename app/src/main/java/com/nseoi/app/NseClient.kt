package com.nseoi.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class NseException(message: String) : Exception(message)

private class MemCookieJar : CookieJar {
    private val store = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (c in cookies) {
            store.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
            store.add(c)
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        store.removeAll { it.expiresAt < now }
        return store.filter { it.matches(url) }
    }

    @Synchronized
    fun clear() = store.clear()
}

val IST: ZoneId = ZoneId.of("Asia/Kolkata")

class NseClient {
    private val base = "https://www.nseindia.com"
    private val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    private val jar = MemCookieJar()
    private val http = OkHttpClient.Builder()
        .cookieJar(jar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
    private val mutex = Mutex()
    private var lastCall = 0L
    private var warmedAt = 0L

    private suspend fun throttle() {
        val wait = 1500L - (System.currentTimeMillis() - lastCall)
        if (wait > 0) delay(wait)
        lastCall = System.currentTimeMillis()
    }

    private fun pageRequest(url: String): Request = Request.Builder().url(url)
        .header("User-Agent", ua)
        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        .header("Accept-Language", "en-US,en;q=0.9")
        .build()

    private fun apiRequest(url: HttpUrl): Request = Request.Builder().url(url)
        .header("User-Agent", ua)
        .header("Accept", "application/json, text/plain, */*")
        .header("Accept-Language", "en-US,en;q=0.9")
        .header("Referer", "$base/option-chain")
        .header("X-Requested-With", "XMLHttpRequest")
        .build()

    private suspend fun warmUp() {
        jar.clear()
        for (u in listOf(base, "$base/option-chain")) {
            throttle()
            withContext(Dispatchers.IO) {
                http.newCall(pageRequest(u)).execute().use { it.body?.string() }
            }
        }
        warmedAt = System.currentTimeMillis()
    }

    private suspend fun safeWarmUp() {
        try { warmUp() } catch (e: IOException) { /* retry on next attempt */ }
    }

    private suspend fun getJson(path: String, params: Map<String, String>): JSONObject = mutex.withLock {
        if (warmedAt == 0L || System.currentTimeMillis() - warmedAt > 300_000L) safeWarmUp()
        val url = (base + path).toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        var last = "unknown error"
        for (attempt in 1..4) {
            throttle()
            try {
                val result = withContext(Dispatchers.IO) {
                    http.newCall(apiRequest(url)).execute().use { resp ->
                        Pair(resp.code, resp.body?.string() ?: "")
                    }
                }
                val code = result.first
                val body = result.second
                if (code == 200) {
                    try {
                        val trimmed = body.trim()
                        return@withLock if (trimmed.startsWith("[")) {
                            JSONObject().put("data", JSONArray(trimmed))
                        } else {
                            JSONObject(trimmed)
                        }
                    } catch (e: JSONException) {
                        last = "Non-JSON response (possible bot block)"
                        safeWarmUp()
                    }
                } else if (code == 401 || code == 403) {
                    last = "HTTP $code: session rejected"
                    safeWarmUp()
                } else if (code == 429 || code >= 500) {
                    last = "HTTP $code: server busy"
                } else {
                    throw NseException("HTTP $code for $path")
                }
            } catch (e: IOException) {
                last = "Network error: ${e.message}"
            }
            if (attempt < 4) delay(2000L * attempt)
        }
        throw NseException("NSE request failed after 4 attempts: $last")
    }

    private suspend fun listExpiries(symbol: String): List<LocalDate> {
        val json = getJson("/api/option-chain-contract-info", mapOf("symbol" to symbol))
        val arr = json.optJSONArray("expiryDates")
            ?: json.optJSONObject("records")?.optJSONArray("expiryDates")
        val out = sortedSetOf<LocalDate>()
        if (arr != null) {
            for (i in 0 until arr.length()) parseDate(arr.optString(i))?.let { out.add(it) }
        }
        return out.toList()
    }

    suspend fun getOptionChain(spec: InstrumentSpec, expiryMode: String): Snapshot {
        val expiries = listExpiries(spec.symbol)
        val local = ZonedDateTime.now(IST)
        val expiry = selectExpiry(expiries, spec, expiryMode, local.toLocalDate())
        val payload = getJson(
            "/api/option-chain-v3",
            mapOf(
                "type" to (if (spec.isIndex) "Indices" else "Equity"),
                "symbol" to spec.symbol,
                "expiry" to fmtDate(expiry),
            ),
        )
        return parseChain(payload, spec, expiry, expiries, local)
    }

    /** NSE "Change in Open Interest" (OI spurts) list for F&O stocks, keyed by symbol. */
    suspend fun getOiSpurts(): Pair<Map<String, OiSpurt>, String> {
        val json = getJson("/api/live-analysis-oi-spurts-underlyings", emptyMap())
        val arr = json.optJSONArray("data")
            ?: throw NseException("OI list has no 'data' (keys: ${json.keys().asSequence().take(6).toList()})")
        val out = LinkedHashMap<String, OiSpurt>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sym = o.optString("symbol", "").trim()
            if (sym.isEmpty()) continue
            val latest = num(o.opt("latestOI"))
            val prev = num(o.opt("prevOI"))
            val chg = if (o.has("changeInOI")) num(o.opt("changeInOI")) else latest - prev
            val pct = if (prev != 0.0) chg / prev * 100 else 0.0
            out[sym] = OiSpurt(sym, latest, prev, chg, pct, num(o.opt("volume")), num(o.opt("underlyingValue")))
        }
        if (out.isEmpty()) throw NseException("OI list was empty")
        return Pair(out, json.optString("timestamp", ""))
    }

    /** Put-call ratio of a stock's nearest-expiry option chain. */
    suspend fun getStockPcr(symbol: String): StockPcr {
        val snap = getOptionChain(InstrumentSpec(symbol, null), "nearest")
        val st = computeStats(snap.rows)
        return StockPcr(snap.expiry, st.pcr, st.callOi, st.putOi, st.callChg, st.putChg)
    }

    /** Downloads a text/CSV file from NSE (with the usual cookies). Returns null if it is not available. */
    suspend fun downloadText(url: String): String? = mutex.withLock {
        if (warmedAt == 0L || System.currentTimeMillis() - warmedAt > 300_000L) safeWarmUp()
        throttle()
        try {
            withContext(Dispatchers.IO) {
                http.newCall(pageRequest(url)).execute().use { r -> if (r.code == 200) r.body?.string() else null }
            }
        } catch (e: IOException) {
            null
        }
    }

    /** Delivery % per stock from the last few daily bhavcopy files, with the recent trend. */
    suspend fun getDelivery(): Map<String, DeliveryInfo> {
        val fmt = java.time.format.DateTimeFormatter.ofPattern("ddMMyyyy")
        val per = HashMap<String, MutableList<Double>>()
        var got = 0
        var tries = 0
        var day = ZonedDateTime.now(IST).toLocalDate()
        while (got < 6 && tries < 14) {
            if (day.dayOfWeek != java.time.DayOfWeek.SATURDAY && day.dayOfWeek != java.time.DayOfWeek.SUNDAY) {
                val csv = downloadText("https://nsearchives.nseindia.com/products/content/sec_bhavdata_full_${day.format(fmt)}.csv")
                if (csv != null) {
                    val lines = csv.lineSequence().toList()
                    val head = lines.firstOrNull()?.split(",")?.map { it.trim().uppercase() } ?: emptyList()
                    val iSym = head.indexOf("SYMBOL")
                    val iSer = head.indexOf("SERIES")
                    val iDel = head.indexOf("DELIV_PER")
                    if (iSym >= 0 && iSer >= 0 && iDel >= 0) {
                        for (k in 1 until lines.size) {
                            val cols = lines[k].split(",")
                            if (cols.size <= iDel || cols[iSer].trim() != "EQ") continue
                            val v = cols[iDel].trim().toDoubleOrNull() ?: continue
                            per.getOrPut(cols[iSym].trim()) { mutableListOf() }.add(v)
                        }
                        got++
                    }
                }
            }
            day = day.minusDays(1)
            tries++
        }
        if (got < 2) throw NseException("NSE delivery files not available ($got of 6 found)")
        val out = HashMap<String, DeliveryInfo>()
        for ((sym, newestFirst) in per) {
            val v = newestFirst.reversed()
            if (v.size < 3) continue
            val recent = v.takeLast(2).average()
            val earlier = v.dropLast(2).takeLast(3).average()
            out[sym] = DeliveryInfo(v.last(), recent - earlier, v.size, recent > earlier)
        }
        return out
    }

    /** Stock symbols in an NSE index, read from NSE's constituent list file. */
    suspend fun getIndexConstituents(file: String): List<String> {
        val csv = downloadText("https://nsearchives.nseindia.com/content/indices/$file")
            ?: throw NseException("Could not download the $file list from NSE")
        val lines = csv.lineSequence().toList()
        val head = lines.firstOrNull()?.replace("\uFEFF", "")?.split(",")?.map { it.trim().uppercase() } ?: emptyList()
        val iSym = head.indexOf("SYMBOL")
        if (iSym < 0) throw NseException("Unexpected format in $file")
        val out = lines.drop(1).mapNotNull { l -> l.split(",").getOrNull(iSym)?.trim()?.takeIf { it.isNotEmpty() } }
        if (out.isEmpty()) throw NseException("$file had no stocks")
        return out
    }

    suspend fun downloadBytes(url: String): ByteArray? = mutex.withLock {
        if (warmedAt == 0L || System.currentTimeMillis() - warmedAt > 300_000L) safeWarmUp()
        throttle()
        try {
            withContext(Dispatchers.IO) {
                http.newCall(pageRequest(url)).execute().use { r -> if (r.code == 200) r.body?.bytes() else null }
            }
        } catch (e: IOException) {
            null
        }
    }

    /** Looks for NSE's official daily F&O file (open interest for every contract) and reports what it contains. */
    suspend fun checkBhavcopy(): String {
        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")
        var day = ZonedDateTime.now(IST).toLocalDate().minusDays(1)
        val tried = ArrayList<String>()
        var tries = 0
        while (tries < 7) {
            if (day.dayOfWeek != java.time.DayOfWeek.SATURDAY && day.dayOfWeek != java.time.DayOfWeek.SUNDAY) {
                val url = "https://nsearchives.nseindia.com/content/fo/BhavCopy_NSE_FO_0_0_0_" + day.format(fmt) + "_F_0000.csv.zip"
                val bytes = downloadBytes(url)
                if (bytes != null) {
                    return "File for " + day + " found (" + (bytes.size / 1024) + " KB).\n" + summarizeBhav(bytes)
                }
                tried.add(day.toString())
            }
            day = day.minusDays(1)
            tries++
        }
        return "NSE's daily F&O file was not found at the expected address for: " + tried.joinToString(", ") +
            ". Daily history will be built from your own refreshes instead."
    }

    private fun summarizeBhav(bytes: ByteArray): String {
        val zis = java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes))
        val entry = zis.nextEntry ?: return "The zip file was empty."
        val reader = java.io.BufferedReader(java.io.InputStreamReader(zis, Charsets.UTF_8))
        val first = reader.readLine() ?: return "The file had no header line."
        val head = first.split(",").map { it.trim() }
        val iTp = head.indexOf("FinInstrmTp")
        val iSym = head.indexOf("TckrSymb")
        val iExp = head.indexOf("XpryDt")
        val iOpt = head.indexOf("OptnTp")
        val iOi = head.indexOf("OpnIntrst")
        val iLot = head.indexOf("NewBrdLotQty")
        if (listOf(iTp, iSym, iExp, iOpt, iOi).any { it < 0 }) {
            return "File " + entry.name + " found, but its columns differ from what I expected. First columns: " +
                head.take(14).joinToString(", ")
        }
        val agg = java.util.TreeMap<String, DoubleArray>()
        var lot = ""
        var rows = 0
        var line = reader.readLine()
        while (line != null) {
            rows++
            val c = line.split(",")
            if (c.size > iOi && c[iSym].trim() == "NIFTY" && c[iTp].trim() == "IDO") {
                val a = agg.getOrPut(c[iExp].trim()) { DoubleArray(2) }
                val oi = c[iOi].trim().toDoubleOrNull() ?: 0.0
                when (c[iOpt].trim()) {
                    "CE" -> { a[0] += oi }
                    "PE" -> { a[1] += oi }
                }
                if (lot.isEmpty() && iLot >= 0 && c.size > iLot) lot = c[iLot].trim()
            }
            line = reader.readLine()
        }
        val nearest = agg.firstEntry() ?: return "File read (" + rows + " rows) but no NIFTY index options were found in it."
        return "Rows in file: " + rows + ". NIFTY nearest expiry " + nearest.key + ": CE OI " +
            String.format("%,.0f", nearest.value[0]) + ", PE OI " + String.format("%,.0f", nearest.value[1]) +
            " (numbers exactly as in the file). Lot size column: " + (if (lot.isEmpty()) "not found" else lot) + "."
    }

    private var indexCache: Pair<Long, List<IndexRow>>? = null

    /** All NSE indices (name, last, change, %change, P/E, P/B, dividend yield, advances/declines). */
    suspend fun getAllIndices(maxAgeMs: Long = 0L): List<IndexRow> {
        indexCache?.let { c ->
            if (maxAgeMs > 0 && System.currentTimeMillis() - c.first < maxAgeMs) return c.second
        }
        val json = getJson("/api/allIndices", emptyMap())
        val arr = json.optJSONArray("data")
            ?: throw NseException("allIndices: no 'data' list (keys: ${json.keys().asSequence().take(8).toList()})")
        val out = mutableListOf<IndexRow>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("index", "").ifEmpty { o.optString("indexSymbol", "") }
            if (name.isEmpty()) continue
            out.add(
                IndexRow(
                    category = o.optString("key", ""),
                    name = name,
                    last = num(o.opt("last")),
                    change = num(o.opt("variation")),
                    pct = num(o.opt("percentChange")),
                    pe = num(o.opt("pe")),
                    pb = num(o.opt("pb")),
                    dy = num(o.opt("dy")),
                    advances = if (o.has("advances")) num(o.opt("advances")).toInt() else null,
                    declines = if (o.has("declines")) num(o.opt("declines")).toInt() else null,
                    unchanged = if (o.has("unchanged")) num(o.opt("unchanged")).toInt() else null,
                    open = num(o.opt("open")),
                    prevClose = num(o.opt("previousClose")),
                ),
            )
        }
        indexCache = Pair(System.currentTimeMillis(), out)
        return out
    }

    /** Most active contracts, nearest expiry only. Returns (rows, expiry text). */
    suspend fun getMostActive(commodity: Boolean, view: String): Pair<List<ContractRow>, String> {
        val path = if (commodity) "/api/snapshot-derivatives-commodity" else "/api/snapshot-derivatives-equity"
        val json = getJson(path, mapOf("index" to view))
        val arr = largestArray(json)
            ?: throw NseException("No contract list in NSE reply (keys: ${json.keys().asSequence().take(8).toList()})")
        val rows = mutableListOf<ContractRow>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sym = firstString(o, "underlying", "symbol", "identifier", "instrument")
            if (sym.isEmpty()) continue
            val opt = firstString(o, "optionType").let { if (it == "-" ) "" else it }
            val strike = toD(o.opt("strikePrice")) ?: 0.0
            val name = if (opt.isNotEmpty()) "$sym ${String.format(java.util.Locale.US, "%.0f", strike)} $opt" else sym
            rows.add(
                ContractRow(
                    name = name,
                    expiry = parseDate(firstString(o, "expiryDate", "expiry", "expiryDates")),
                    ltp = toD(o.opt("lastPrice")) ?: toD(o.opt("ltp")) ?: toD(o.opt("last")),
                    pChange = toD(o.opt("pChange")) ?: toD(o.opt("percentChange")) ?: toD(o.opt("pchange")),
                ),
            )
        }
        if (rows.isEmpty()) throw NseException("Contract list was empty")
        val today = ZonedDateTime.now(IST).toLocalDate()
        val dates = rows.mapNotNull { it.expiry }
        val nearest = dates.filter { !it.isBefore(today) }.minOrNull() ?: dates.minOrNull()
        val picked = rows.filter { nearest == null || it.expiry == null || it.expiry == nearest }
        return Pair(picked.take(15), if (nearest != null) fmtDate(nearest) else "")
    }

    /**
     * Advances / declines / unchanged for an index.
     * 1) Live market data behind NSE's live-equity-market page (index tracker API)
     * 2) Pre-open page API (NIFTY 50 / NIFTY BANK only, pre-open session numbers)
     */
    suspend fun getBreadth(symbol: String): Breadth? {
        val indexName = BREADTH_INDEX_NAMES[symbol] ?: return null
        val errors = mutableListOf<String>()

        try {
            val row = getAllIndices(60_000L).firstOrNull { it.name.equals(indexName, ignoreCase = true) }
            val a = row?.advances
            val d = row?.declines
            if (a != null && d != null) return Breadth(a, d, row?.unchanged ?: 0, "Live market (all indices)")
            errors.add("allIndices: no advance/decline for $indexName")
        } catch (e: NseException) {
            errors.add("allIndices: ${e.message}")
        }

        for (fn in listOf("getIndexData", "getConstituents")) {
            try {
                val json = getJson(
                    "/api/NextApi/apiClient/indexTrackerApi",
                    mapOf("functionName" to fn, "index" to indexName),
                )
                breadthFrom(json, "Live market")?.let { return it }
                errors.add("$fn: no advance/decline data")
            } catch (e: NseException) {
                errors.add("$fn: ${e.message}")
            }
        }

        PRE_OPEN_CATEGORIES[symbol]?.let { category ->
            try {
                val json = getJson(
                    "/api/NextApi/apiClient/cmPreOpenApi",
                    mapOf("functionName" to "getPreOpenData", "category" to category, "symbol" to ""),
                )
                breadthFrom(json, "Pre-open session")?.let { return it }
                errors.add("pre-open: no advance/decline data")
            } catch (e: NseException) {
                errors.add("pre-open: ${e.message}")
            }
        }
        throw NseException(errors.joinToString(" | "))
    }
}

fun selectExpiry(available: List<LocalDate>, spec: InstrumentSpec, mode: String, today: LocalDate): LocalDate {
    if (available.isEmpty()) throw NseException("NSE returned no expiries for ${spec.symbol}")
    spec.expiry?.let {
        if (it !in available) {
            val listed = available.take(10).joinToString(", ") { d -> fmtDate(d) }
            throw NseException("Expiry ${fmtDate(it)} is not listed for ${spec.symbol}. Listed: $listed")
        }
        return it
    }
    val sorted = available.sorted()
    val upcoming = sorted.filter { !it.isBefore(today) }.ifEmpty { sorted }
    return if (mode == "next" && upcoming.size > 1) upcoming[1] else upcoming[0]
}

private fun num(v: Any?): Double = when (v) {
    is Number -> v.toDouble()
    is String -> v.replace(",", "").toDoubleOrNull() ?: 0.0
    else -> 0.0
}

private fun leg(raw: JSONObject?): OptionLeg? {
    if (raw == null || raw.length() == 0) return null
    return OptionLeg(
        oi = num(raw.opt("openInterest")),
        chgOi = num(raw.opt("changeinOpenInterest")),
        volume = num(raw.opt("totalTradedVolume")),
        ltp = num(raw.opt("lastPrice")),
        priceChg = num(raw.opt("change")),
        iv = num(raw.opt("impliedVolatility")),
    )
}

private fun itemExpiry(item: JSONObject): LocalDate? {
    for (key in listOf("expiryDate", "expiryDates")) {
        parseDate(item.optString(key, ""))?.let { return it }
    }
    for (side in listOf("CE", "PE")) {
        parseDate(item.optJSONObject(side)?.optString("expiryDate", ""))?.let { return it }
    }
    return null
}

fun parseChain(
    payload: JSONObject,
    spec: InstrumentSpec,
    expiry: LocalDate,
    expiries: List<LocalDate>,
    local: ZonedDateTime,
): Snapshot {
    val records = payload.optJSONObject("records")
    val data = records?.optJSONArray("data")
    if (records == null || data == null || data.length() == 0) {
        val keys = payload.keys().asSequence().take(8).toList()
        throw NseException("NSE returned no option-chain rows for ${spec.symbol} (response keys: $keys)")
    }
    var underlying = num(records.opt("underlyingValue"))
    val rows = mutableListOf<StrikeRow>()
    for (i in 0 until data.length()) {
        val item = data.optJSONObject(i) ?: continue
        val ie = itemExpiry(item)
        if (ie != null && ie != expiry) continue
        val ce = item.optJSONObject("CE")
        val pe = item.optJSONObject("PE")
        if (underlying == 0.0) {
            underlying = num(ce?.opt("underlyingValue")).takeIf { it != 0.0 }
                ?: num(pe?.opt("underlyingValue"))
        }
        rows.add(StrikeRow(num(item.opt("strikePrice")), leg(ce), leg(pe)))
    }
    if (rows.isEmpty()) throw NseException("No strikes found for ${spec.symbol} expiry ${fmtDate(expiry)}")
    rows.sortBy { it.strike }
    val ts = records.optString("timestamp", "").ifEmpty { local.toString() }
    return Snapshot(spec, expiry, expiries, underlying, ts, local, rows)
}

private val PRE_OPEN_CATEGORIES = mapOf("NIFTY" to "NIFTY 50", "BANKNIFTY" to "NIFTY BANK")
private val CHANGE_NAMES = setOf("pchange", "perchange", "percentchange", "pchangepercent")

private fun toD(v: Any?): Double? = when (v) {
    is Number -> v.toDouble()
    is String -> v.replace(",", "").trim().toDoubleOrNull()
    else -> null
}

/** Finds the first numeric value stored under any of the given key names, at any depth. */
private fun findNumber(node: Any?, names: Set<String>): Double? {
    when (node) {
        is JSONObject -> {
            for (k in node.keys()) {
                if (k.lowercase() in names) {
                    val d = toD(node.opt(k))
                    if (d != null) return d
                }
                val inner = findNumber(node.opt(k), names)
                if (inner != null) return inner
            }
        }
        is JSONArray -> {
            for (i in 0 until node.length()) {
                val inner = findNumber(node.opt(i), names)
                if (inner != null) return inner
            }
        }
    }
    return null
}

private fun largestArray(root: Any?): JSONArray? {
    var best: JSONArray? = null
    fun visit(n: Any?) {
        if (n is JSONArray) {
            if (n.length() > (best?.length() ?: 0)) best = n
            for (i in 0 until n.length()) visit(n.opt(i))
        } else if (n is JSONObject) {
            for (k in n.keys()) visit(n.opt(k))
        }
    }
    visit(root)
    return best
}

private fun breadthFrom(json: JSONObject, source: String): Breadth? {
    val adv = findNumber(json, setOf("advances", "advance", "advancing"))
    val dec = findNumber(json, setOf("declines", "decline", "declining"))
    if (adv != null && dec != null) {
        val unch = findNumber(json, setOf("unchanged")) ?: 0.0
        return Breadth(adv.toInt(), dec.toInt(), unch.toInt(), source)
    }
    val arr = largestArray(json) ?: return null
    var a = 0
    var d = 0
    var u = 0
    var counted = 0
    for (i in 0 until arr.length()) {
        val item = arr.optJSONObject(i) ?: continue
        val c = findNumber(item, CHANGE_NAMES) ?: continue
        counted++
        if (c > 0) a++ else if (c < 0) d++ else u++
    }
    return if (counted >= 2) Breadth(a, d, u, "$source (counted from $counted stocks)") else null
}

private fun firstString(o: JSONObject, vararg keys: String): String {
    for (k in keys) {
        val v = o.optString(k, "")
        if (v.isNotBlank() && v != "null") return v
    }
    return ""
}
