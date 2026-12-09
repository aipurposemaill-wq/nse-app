package com.nseoi.app

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private const val MCX_PAGE = "https://www.mcxindia.com/market-data/option-chain"

/**
 * Reads the public MCX option chain. MCX blocks plain app requests (HTTP 403), so the requests are
 * made from inside a hidden browser page (WebView) that has opened the MCX option-chain page first.
 */
class McxClient(private val appContext: Context) {
    private val desktopUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    private val mutex = Mutex()
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<Pair<Int, String>>>()
    private val counter = AtomicInteger(0)
    private var web: WebView? = null
    private var ready = false

    inner class Bridge {
        @JavascriptInterface
        fun done(id: Int, status: Int, body: String) {
            pending.remove(id)?.complete(Pair(status, body))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureLoaded(): WebView {
        val existing = web
        if (existing != null && ready) return existing
        val loaded = CompletableDeferred<Unit>()
        val view = withContext(Dispatchers.Main) {
            val v = web ?: WebView(appContext).also { w ->
                w.settings.javaScriptEnabled = true
                w.settings.domStorageEnabled = true
                w.settings.userAgentString = desktopUa
                w.addJavascriptInterface(Bridge(), "Android")
                web = w
            }
            v.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (!loaded.isCompleted) loaded.complete(Unit)
                }
            }
            v.loadUrl(MCX_PAGE)
            v
        }
        try {
            withTimeout(40_000L) { loaded.await() }
        } catch (e: TimeoutCancellationException) {
            throw NseException("MCX page did not load in time")
        }
        delay(1200L)
        ready = true
        return view
    }

    private suspend fun call(script: (Int) -> String): Pair<Int, String> = mutex.withLock {
        val w = ensureLoaded()
        val id = counter.incrementAndGet()
        val d = CompletableDeferred<Pair<Int, String>>()
        pending[id] = d
        try {
            withContext(Dispatchers.Main) { w.evaluateJavascript(script(id), null) }
            withTimeout(30_000L) { d.await() }
        } catch (e: TimeoutCancellationException) {
            throw NseException("MCX did not answer in time")
        } finally {
            pending.remove(id)
        }
    }

    /** Every commodity + expiry MCX lists for options (read from the option-chain page itself). */
    suspend fun getContracts(): List<McxContract> {
        val res = call { id ->
            "Android.done($id,200,(document.getElementById('symbol-data')||{value:''}).value);"
        }
        val raw = res.second.trim()
        if (raw.isEmpty()) {
            ready = false
            throw NseException("MCX page had no expiry list (the page may be blocking the app)")
        }
        val arr = try {
            JSONArray(raw)
        } catch (e: JSONException) {
            ready = false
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

        val res = call { id ->
            "fetch(${JSONObject.quote(url)},{credentials:'same-origin',headers:{'X-Requested-With':'XMLHttpRequest','Accept':'application/json, text/plain, */*'}})" +
                ".then(function(r){return r.text().then(function(t){Android.done($id,r.status,t);});})" +
                ".catch(function(e){Android.done($id,-1,String(e));});"
        }
        if (res.first != 200) {
            ready = false
            throw NseException(
                if (res.first < 0) "MCX network error: ${res.second.take(80)}"
                else "MCX request failed: HTTP ${res.first}",
            )
        }
        val body = res.second

        var json = try {
            JSONObject(body)
        } catch (e: JSONException) {
            ready = false
            throw NseException("MCX did not return data. Start of reply: ${body.take(60)}")
        }
        val wrapped = json.opt("d")
        if (wrapped is String) {
            json = try { JSONObject(wrapped) } catch (e: JSONException) { json }
        }
        val data = json.optJSONArray("Data")
            ?: throw NseException("MCX reply has no 'Data' list (keys: ${json.keys().asSequence().take(6).toList()})")
        if (data.length() == 0) {
            throw NseException("MCX returned no strikes for ${spec.symbol} ${fmtDate(expiry)}. Check the expiry date.")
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
