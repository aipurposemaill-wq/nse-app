package com.nseoi.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Reads the public MCX option chain (the same data the MCX option-chain page shows). */
class McxClient {
    private val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val mutex = Mutex()
    private var lastCall = 0L

    private suspend fun fetch(url: String, html: Boolean = false): String {
        var last = "unknown error"
        for (attempt in 1..3) {
            val wait = 1000L - (System.currentTimeMillis() - lastCall)
            if (wait > 0) delay(wait)
            lastCall = System.currentTimeMillis()
            try {
                val req = Request.Builder().url(url)
                    .header("User-Agent", ua)
                    .header("Accept", if (html) "text/html,application/xhtml+xml,*/*;q=0.8" else "application/json, text/plain, */*")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Referer", "https://www.mcxindia.com/market-data/option-chain")
                    .header("X-Requested-With", "XMLHttpRequest")
                    .build()
                val result = withContext(Dispatchers.IO) {
                    http.newCall(req).execute().use { resp -> Pair(resp.code, resp.body?.string() ?: "") }
                }
                if (result.first == 200) return result.second
                last = "HTTP ${result.first}"
            } catch (e: IOException) {
                last = "Network error: ${e.message}"
            }
            if (attempt < 3) delay(1500L * attempt)
        }
        throw NseException("MCX request failed: $last")
    }

    /** Every commodity + expiry MCX lists for options (read from the option-chain page itself). */
    suspend fun getContracts(): List<McxContract> {
        val html = mutex.withLock { fetch("https://www.mcxindia.com/market-data/option-chain", html = true) }
        val m = Regex("id=\"symbol-data\"\\s+value='(.*?)'", RegexOption.DOT_MATCHES_ALL).find(html)
            ?: throw NseException("MCX page did not contain the expiry list")
        val arr = try {
            JSONArray(m.groupValues[1].replace("&quot;", "\""))
        } catch (e: JSONException) {
            throw NseException("Could not read the MCX expiry list")
        }
        val out = mutableListOf<McxContract>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sym = o.optString("Symbol", "").trim()
            val d = parseMcxExpiry(o.optString("ExpiryDate", ""))
            if (sym.isEmpty() || d == null) continue
            out.add(McxContract(sym, d, o.optString("InstrumentName", "OPTFUT")))
        }
        if (out.isEmpty()) throw NseException("MCX expiry list was empty")
        return out
    }

    suspend fun getChain(spec: InstrumentSpec): Snapshot {
        val expiry = spec.expiry ?: throw NseException("MCX needs an expiry date")
        val exp = fmtDate(expiry).replace("-", "").lowercase(Locale.ROOT)
        val type = if (spec.symbol == "MCXBULLDEX") "optidx" else "optfut"
        val url = "https://www.mcxindia.com/GetOptionChain?InstrumentType=$type&Symbol=${spec.symbol}&Expiry=$exp"
        val body = mutex.withLock { fetch(url) }

        var json = try {
            JSONObject(body)
        } catch (e: JSONException) {
            throw NseException("MCX did not return data (possible block). Start of reply: ${body.take(60)}")
        }
        val wrapped = json.opt("d")
        if (wrapped is String) {
            json = try { JSONObject(wrapped) } catch (e: JSONException) { json }
        }
        val data = json.optJSONArray("Data")
            ?: throw NseException("MCX reply has no 'Data' list (keys: ${json.keys().asSequence().take(6).toList()})")
        if (data.length() == 0) {
            throw NseException("MCX returned no strikes for ${spec.symbol} ${fmtDate(expiry)}. Check the expiry date on the MCX page.")
        }

        fun leg(o: JSONObject, p: String) = OptionLeg(
            oi = o.optDouble("${p}_OpenInterest", 0.0),
            chgOi = o.optDouble("${p}_ChangeInOI", 0.0),
            volume = o.optDouble("${p}_Volume", 0.0),
            ltp = o.optDouble("${p}_LTP", 0.0),
            priceChg = o.optDouble("${p}_AbsoluteChange", 0.0),
            iv = 0.0,
        )

        val rows = mutableListOf<StrikeRow>()
        var spot = 0.0
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val strike = o.optDouble("CE_StrikePrice", 0.0)
            if (strike <= 0.0) continue
            if (spot == 0.0) spot = o.optDouble("UnderlyingValue", 0.0)
            rows.add(StrikeRow(strike, leg(o, "CE"), leg(o, "PE")))
        }
        if (rows.isEmpty()) throw NseException("MCX strikes could not be read for ${spec.symbol}")
        rows.sortBy { it.strike }

        val local = ZonedDateTime.now(IST)
        val asOnMs = Regex("-?\\d+").find(json.optJSONObject("Summary")?.optString("AsOn", "") ?: "")
            ?.value?.toLongOrNull()
        val stamp = if (asOnMs != null && asOnMs > 0) {
            Instant.ofEpochMilli(asOnMs).atZone(IST)
                .format(DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm", Locale.ENGLISH))
        } else local.toString()
        return Snapshot(spec, expiry, listOf(expiry), spot, stamp, local, rows)
    }
}
