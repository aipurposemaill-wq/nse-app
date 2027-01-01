package com.nseoi.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class AppSettings(
    val instruments: String = DEFAULT_INSTRUMENTS,
    val refreshMinutes: Int = 5,
    val marketOnly: Boolean = true,
    val streaming: Boolean = true,
    val expiryMode: String = "nearest",
)

data class UiState(
    val results: List<Analysis> = emptyList(),
    val errors: Map<String, String> = emptyMap(),
    val lastRefresh: String = "—",
    val status: String = "Starting",
    val loading: Boolean = false,
    val settings: AppSettings = AppSettings(),
)

val REFRESH_CHOICES = listOf(1, 2, 5, 10, 15, 30, 60)

val ACTIVE_VIEWS = listOf(
    "Most Active Future Contracts" to "futures",
    "Most Active Call Options" to "calls",
    "Most Active Put Options" to "puts",
    "Most Active Contracts by OI" to "oi",
)

data class McxList(val items: List<McxContract> = emptyList(), val error: String? = null, val loading: Boolean = false)

data class SectorsUi(
    val sectoral: List<IndexRow> = emptyList(),
    val derivatives: List<IndexRow> = emptyList(),
    val contracts: List<ContractRow> = emptyList(),
    val contractsExpiry: String = "",
    val category: Int = 0,
    val view: Int = 0,
    val loading: Boolean = false,
    val lastRefresh: String = "—",
    val indicesError: String? = null,
    val contractsError: String? = null,
    val all: List<IndexRow> = emptyList(),
    val idxPick: String? = null,
    val idxStocks: List<ConstStock> = emptyList(),
    val idxBusy: Boolean = false,
    val idxDone: Int = 0,
    val idxTotal: Int = 0,
    val idxError: String? = null,
)

fun isMcxOpen(now: ZonedDateTime = ZonedDateTime.now(IST)): Boolean {
    if (now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY) return false
    val t = now.toLocalTime()
    return !t.isBefore(LocalTime.of(9, 0)) && !t.isAfter(LocalTime.of(23, 55))
}

fun isMarketOpen(now: ZonedDateTime = ZonedDateTime.now(IST)): Boolean {
    if (now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY) return false
    val t = now.toLocalTime()
    return !t.isBefore(LocalTime.of(9, 15)) && !t.isAfter(LocalTime.of(15, 30))
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("nse_settings", Context.MODE_PRIVATE)
    private val client = NseClient()
    private val mcx = McxClient(app.applicationContext)
    private val yahoo = YahooClient()
    private val news = NewsClient()
    private val aiPrefs = app.getSharedPreferences("ai", android.content.Context.MODE_PRIVATE)
    private val aiClient = AiClient()
    private var aiSources: Map<String, String> = emptyMap()

    private val drvPrefs = app.getSharedPreferences("drivers", android.content.Context.MODE_PRIVATE)
    private val floatCache = java.util.concurrent.ConcurrentHashMap<String, Double>().also { m ->
        try {
            val o = org.json.JSONObject(drvPrefs.getString("float", "{}") ?: "{}")
            o.keys().forEach { k -> m[k] = o.optDouble(k) }
        } catch (e: Exception) {
            // start empty
        }
    }
    private val _drivers = MutableStateFlow(DriversUi())
    val drivers: StateFlow<DriversUi> = _drivers.asStateFlow()

    private fun loadAiConfig() = AiConfig(
        claudeKey = SecureStore.decrypt(aiPrefs.getString("claudeKey", "")),
        geminiKey = SecureStore.decrypt(aiPrefs.getString("geminiKey", "")),
        providerA = aiPrefs.getString("provA", "gemini") ?: "gemini",
        modelA = aiPrefs.getString("modelA", "gemini-3.5-flash") ?: "gemini-3.5-flash",
        providerB = aiPrefs.getString("provB", "gemini") ?: "gemini",
        modelB = aiPrefs.getString("modelB", "gemini-3.8-flash") ?: "gemini-3.8-flash",
        webSearch = aiPrefs.getBoolean("web", true),
    )

    /** One-time upgrade: keys and PIN data saved in plain text by older versions are re-saved encrypted. */
    private val secretsMigrated = run {
        listOf("claudeKey", "geminiKey", "pinSalt", "pinHash").forEach { name ->
            val v = aiPrefs.getString(name, "") ?: ""
            if (v.isNotEmpty() && !SecureStore.isEncrypted(v)) {
                val plain = SecureStore.decrypt(v)
                if (plain.isNotEmpty()) aiPrefs.edit().putString(name, SecureStore.encrypt(plain)).apply()
            }
        }
        true
    }

    private val _ai = MutableStateFlow(
        AiUi(
            config = loadAiConfig(), hasPin = aiPrefs.contains("pinHash"),
            chat = loadChat(), goals = aiPrefs.getString("goals", "") ?: "",
        ),
    )
    private var pinFails = 0
    @Volatile private var foreground = true
    private var pinBlockedUntil = 0L
    val ai: StateFlow<AiUi> = _ai.asStateFlow()
    private val _screener = MutableStateFlow(ScreenerUi())
    val screener: StateFlow<ScreenerUi> = _screener.asStateFlow()
    private val _mcxList = MutableStateFlow(McxList())
    val mcxList: StateFlow<McxList> = _mcxList.asStateFlow()
    private val refreshLock = Mutex()
    private val pcrHistory = mutableMapOf<String, MutableList<Pair<String, Double?>>>()
    private var loop: Job? = null

    private val _state = MutableStateFlow(UiState(settings = loadSettings()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _sectors = MutableStateFlow(SectorsUi())
    val sectors: StateFlow<SectorsUi> = _sectors.asStateFlow()
    private val sectorsLock = Mutex()
    private var sectorsLoop: Job? = null

    private val oiStore = OiStore(app)
    private val _oih = MutableStateFlow(OihUi())
    val oih: StateFlow<OihUi> = _oih.asStateFlow()
    private val oihLastRec = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val oihFails = java.util.concurrent.ConcurrentHashMap<String, Int>()

    init {
        startLoop()
        startSectorsLoop()
        loadMcxList()
        viewModelScope.launch { fetchOi() }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { loadOihState() }
    }

    private fun startSectorsLoop() {
        sectorsLoop = viewModelScope.launch {
            while (isActive) {
                if (foreground) loadSectors(indices = true, contracts = false)
                val now = ZonedDateTime.now(IST)
                val t = now.toLocalTime()
                val live = now.dayOfWeek != DayOfWeek.SATURDAY && now.dayOfWeek != DayOfWeek.SUNDAY &&
                    !t.isBefore(LocalTime.of(9, 0)) && !t.isAfter(LocalTime.of(15, 35))
                delay(if (live) 60_000L else 5 * 60_000L)
            }
        }
    }

    private var idxJob: Job? = null

    fun pickIndex(name: String) {
        val file = INDEX_FILES.firstOrNull { it.first == name }?.second ?: return
        idxJob?.cancel()
        _sectors.update { it.copy(idxPick = name, idxStocks = emptyList(), idxBusy = true, idxDone = 0, idxTotal = 0, idxError = null) }
        idxJob = viewModelScope.launch {
            try {
                val syms = client.getIndexConstituents(file)
                _sectors.update { it.copy(idxTotal = syms.size) }
                val out = java.util.Collections.synchronizedList(mutableListOf<ConstStock>())
                val sem = Semaphore(4)
                val cnt = AtomicInteger(0)
                coroutineScope {
                    for (sym in syms) {
                        launch {
                            sem.withPermit {
                                val d = try {
                                    yahoo.dayChange(sym)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    ConstStock(sym, null, null, null, e.message)
                                }
                                out.add(d)
                                val n = cnt.incrementAndGet()
                                _sectors.update { it.copy(idxStocks = out.toList(), idxDone = n) }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _sectors.update { it.copy(idxError = e.message ?: e.toString()) }
            } finally {
                _sectors.update { it.copy(idxBusy = false) }
            }
        }
    }

    fun refreshSectorsNow() {
        viewModelScope.launch { loadSectors(indices = true, contracts = false) }
        _sectors.value.idxPick?.let { pickIndex(it) }
    }

    fun setContractsCategory(c: Int) {
        _sectors.update { it.copy(category = c, contracts = emptyList(), contractsError = null) }
        viewModelScope.launch { loadSectors(indices = false, contracts = true) }
    }

    fun setContractsView(v: Int) {
        _sectors.update { it.copy(view = v, contracts = emptyList(), contractsError = null) }
        viewModelScope.launch { loadSectors(indices = false, contracts = true) }
    }

    private suspend fun loadSectors(indices: Boolean, contracts: Boolean) {
        sectorsLock.withLock {
            _sectors.update { it.copy(loading = true) }
            try {
                if (indices) {
                    try {
                        val all = client.getAllIndices(0L)
                        val sectoral = all.filter { it.category.contains("SECTORAL", ignoreCase = true) }
                            .sortedByDescending { it.change }
                        val deriv = all.filter { it.category.contains("DERIVATIVES", ignoreCase = true) }
                            .ifEmpty { all.filter { r -> DERIV_INDEX_NAMES.any { it.equals(r.name, ignoreCase = true) } } }
                            .sortedByDescending { it.change }
                        _sectors.update {
                            it.copy(
                                sectoral = sectoral,
                                derivatives = deriv,
                                all = all,
                                indicesError = if (all.isEmpty()) "NSE returned no indices" else null,
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _sectors.update { it.copy(indicesError = e.message ?: e.toString()) }
                    }
                }
                if (contracts) {
                    val cur = _sectors.value
                    try {
                        val res = client.getMostActive(cur.category == 1, ACTIVE_VIEWS[cur.view].second)
                        _sectors.update { it.copy(contracts = res.first, contractsExpiry = res.second, contractsError = null) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val msg = e.message ?: e.toString()
                        _sectors.update {
                            it.copy(
                                contracts = emptyList(),
                                contractsExpiry = "",
                                contractsError = if (cur.category == 1)
                                    "Commodity data source is not set up yet ($msg). Use the link below."
                                else msg,
                            )
                        }
                    }
                }
                val stamp = ZonedDateTime.now(IST).format(DateTimeFormatter.ofPattern("dd-MMM HH:mm:ss", Locale.ENGLISH))
                _sectors.update { it.copy(lastRefresh = "$stamp IST") }
            } finally {
                _sectors.update { it.copy(loading = false) }
            }
        }
    }

    private fun loadSettings() = AppSettings(
        instruments = prefs.getString("instruments", DEFAULT_INSTRUMENTS) ?: DEFAULT_INSTRUMENTS,
        refreshMinutes = prefs.getInt("refresh", 5),
        marketOnly = prefs.getBoolean("marketOnly", true),
        streaming = prefs.getBoolean("streaming", true),
        expiryMode = prefs.getString("expiryMode", "nearest") ?: "nearest",
    )

    private fun startLoop() {
        val old = loop
        old?.cancel()
        loop = viewModelScope.launch {
            old?.join()
            var first = true
            while (isActive) {
                val s = _state.value.settings
                if (!foreground && !first) {
                    // app is in the background: skip this round to save battery and data
                } else if (first || (s.streaming && (!s.marketOnly || isMarketOpen() || isMcxOpen()))) {
                    refreshAll(respectHours = !first && s.marketOnly)
                    refreshOih(respectHours = !first && s.marketOnly)
                } else {
                    _state.update { it.copy(status = if (!s.streaming) "Auto-refresh off" else "Market Closed") }
                }
                first = false
                delay(s.refreshMinutes * 60_000L)
            }
        }
    }

    private suspend fun fetchOi() {
        try {
            val r = client.getOiSpurts()
            _screener.update { it.copy(oi = r.first, oiNote = null, oiAsOn = r.second) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _screener.update { it.copy(oi = emptyMap(), oiNote = e.message ?: e.toString()) }
        }
    }

    fun loadPcr(symbol: String) {
        if (symbol in _screener.value.pcrBusy) return
        viewModelScope.launch {
            _screener.update { it.copy(pcrBusy = it.pcrBusy + symbol, pcrErr = it.pcrErr - symbol) }
            try {
                val p = client.getStockPcr(symbol)
                _screener.update { it.copy(pcr = it.pcr + (symbol to p)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _screener.update { it.copy(pcrErr = it.pcrErr + (symbol to (e.message ?: e.toString()))) }
            } finally {
                _screener.update { it.copy(pcrBusy = it.pcrBusy - symbol) }
            }
        }
    }

    fun aiToggle(id: String) {
        _ai.update { it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id) }
    }

    fun aiClearSelection() {
        _ai.update { it.copy(selected = emptySet(), saveNote = null) }
    }

    private fun saveToDownloads(folder: String, name: String, text: String) {
        if (android.os.Build.VERSION.SDK_INT < 29) {
            throw IllegalStateException("Saving to Downloads needs Android 10 or newer. Use the Claude option instead.")
        }
        val ctx = getApplication<Application>()
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/" + folder)
        }
        val uri = ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create the file in Downloads")
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /** Applies the selected, prepared fixes to the files read from GitHub and saves the corrected files to Downloads. */
    fun aiSaveFixed() {
        val cur = _ai.value
        val plans = cur.selected.mapNotNull { cur.fixes[it] }.filter { it.allOk }
        if (plans.isEmpty()) {
            _ai.update { it.copy(saveNote = "No prepared fix is ticked. Tick a finding and tap Prepare a fix first.") }
            return
        }
        viewModelScope.launch {
            try {
                val byFile = plans.flatMap { it.edits }.groupBy { it.file }
                val out = LinkedHashMap<String, String>()
                val skipped = ArrayList<String>()
                for ((file, list) in byFile) {
                    val src = aiSources[file]
                    val result = if (src == null) null else applyEdits(src, list)
                    if (result == null) skipped.add(file) else out[file] = result
                }
                if (out.isEmpty()) throw IllegalStateException("The ticked fixes could not be applied (they overlap or no longer match).")
                val ts = ZonedDateTime.now(IST).format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ENGLISH))
                val folder = "NSE-AI-fixes/" + ts
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    out.forEach { (name, text) -> saveToDownloads(folder, name, text) }
                }
                val note = "Saved " + out.size + " file(s) to Downloads/" + folder + ": " + out.keys.joinToString(", ") +
                    ". Upload them to the app folder on GitHub, then check the build." +
                    (if (skipped.isNotEmpty()) " Not saved (could not apply): " + skipped.joinToString(", ") + "." else "")
                _ai.update { it.copy(saveNote = note) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ai.update { it.copy(saveNote = "Could not save: " + (e.message ?: e.toString())) }
            }
        }
    }

    /** Called when the app goes to the background or comes back. Background polling pauses to save battery and data. */
    fun setForeground(f: Boolean) {
        val was = foreground
        foreground = f
        if (f && !was) {
            refreshNow()
            viewModelScope.launch { loadSectors(indices = true, contracts = false) }
        }
    }

    private fun hashPin(salt: String, pin: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest((salt + ":" + pin).toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** Top 5 companies by weight in Nifty 50 and Bank Nifty, with what each added to today's index move. */
    fun loadDrivers() {
        if (_drivers.value.busy) return
        viewModelScope.launch {
            _drivers.update { it.copy(busy = true, error = null, done = 0, total = 0) }
            try {
                val niftySyms = client.getIndexConstituents("ind_nifty50list.csv")
                val bankSyms = client.getIndexConstituents("ind_niftybanklist.csv")
                val all = (niftySyms + bankSyms).distinct()
                _drivers.update { it.copy(total = all.size) }
                val quotes = java.util.concurrent.ConcurrentHashMap<String, ConstStock>()
                val sem = Semaphore(4)
                val cnt = AtomicInteger(0)
                coroutineScope {
                    for (sym in all) {
                        launch {
                            sem.withPermit {
                                val q = try {
                                    yahoo.dayChange(sym)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    ConstStock(sym, null, null, null, e.message)
                                }
                                quotes[sym] = q
                                if (floatCache[sym] == null) {
                                    val f = try {
                                        yahoo.floatShares(sym)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        null
                                    }
                                    if (f != null && f > 0.0) floatCache[sym] = f
                                }
                                val n = cnt.incrementAndGet()
                                _drivers.update { it.copy(done = n) }
                            }
                        }
                    }
                }
                val saved = org.json.JSONObject()
                floatCache.forEach { (k, v) -> saved.put(k, v) }
                drvPrefs.edit().putString("float", saved.toString()).apply()
                val rows = _sectors.value.all
                val n50 = rows.firstOrNull { it.name.equals("NIFTY 50", ignoreCase = true) }
                val bk = rows.firstOrNull { it.name.equals("NIFTY BANK", ignoreCase = true) }
                val floats = HashMap<String, Double>(floatCache)
                val a = computeDrivers(
                    "NIFTY 50", niftySyms.mapNotNull { quotes[it] }, floats,
                    n50?.prevClose?.takeIf { it > 0.0 }, n50?.change, niftySyms.size,
                )
                val b = computeDrivers(
                    "BANK NIFTY", bankSyms.mapNotNull { quotes[it] }, floats,
                    bk?.prevClose?.takeIf { it > 0.0 }, bk?.change, bankSyms.size,
                )
                if (a == null && b == null) error("Could not read enough prices or share counts from Yahoo. Try again in a few minutes.")
                val ts = ZonedDateTime.now(IST).format(DateTimeFormatter.ofPattern("dd-MMM HH:mm", Locale.ENGLISH))
                _drivers.update { it.copy(nifty = a, bank = b, asOn = ts + " IST") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _drivers.update { it.copy(error = e.message ?: e.toString()) }
            } finally {
                _drivers.update { it.copy(busy = false) }
            }
        }
    }

    // ------------------------------------------------------------ OIH: daily OI history
    private fun loadOihState() {
        oiStore.purgeBefore(oiRetentionCutoff(ZonedDateTime.now(IST).toLocalDate()))
        val rows = oiStore.allRows()
        val series = reduceDaily(rows)
        val latest = series.mapValues { it.value.last() }
        val upd = rows.maxOfOrNull { it.updatedMs } ?: 0L
        _oih.update { it.copy(series = series, latest = latest, updatedMs = upd) }
    }

    /** Saves today's totals for an index. One record per day, index and expiry; the last refresh of the day is kept. */
    private suspend fun recordOih(snap: Snapshot) {
        val sym = snap.spec.symbol
        if (snap.spec.market != "NSE" || sym !in SELECTABLE_INDICES) return
        try {
            val st = computeStats(snap.rows)
            val day = parseDate(snap.nseTimestamp.take(11)) ?: run {
                val now = ZonedDateTime.now(IST)
                if (now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY) return
                now.toLocalDate()
            }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                oiStore.upsert(OiDay(day, sym, snap.expiry, st.callOi, st.putOi, st.callChg, st.putChg, System.currentTimeMillis()))
            }
            oihLastRec[sym] = System.currentTimeMillis()
            oihFails.remove(sym)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // a failed save must never disturb the dashboard
        }
    }

    private suspend fun refreshOih(respectHours: Boolean) {
        if (_oih.value.busy) return
        if (respectHours && !isMarketOpen()) return
        val now = System.currentTimeMillis()
        val syms = SELECTABLE_INDICES.filter { (oihFails[it] ?: 0) < 3 && now - (oihLastRec[it] ?: 0L) > 90_000L }
        if (syms.isEmpty()) return
        _oih.update { it.copy(busy = true, error = null, done = 0, total = syms.size) }
        val errs = ArrayList<String>()
        try {
            for ((i, sym) in syms.withIndex()) {
                try {
                    val snap = client.getOptionChain(InstrumentSpec(sym, null), "nearest")
                    recordOih(snap)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    oihFails[sym] = (oihFails[sym] ?: 0) + 1
                    errs.add(sym + ": " + (e.message ?: e.toString()))
                }
                _oih.update { it.copy(done = i + 1) }
            }
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) { loadOihState() }
            _oih.update { it.copy(busy = false, error = if (errs.isEmpty()) null else errs.joinToString("; ").take(300)) }
        }
    }

    fun refreshOihNow() {
        if (_oih.value.busy) return
        oihFails.clear()
        oihLastRec.clear()
        viewModelScope.launch { refreshOih(false) }
    }

    fun checkBhav() {
        if (_oih.value.checking) return
        viewModelScope.launch {
            _oih.update { it.copy(checking = true, check = null) }
            val r = try {
                client.checkBhavcopy()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Check failed: " + (e.message ?: e.toString())
            }
            _oih.update { it.copy(checking = false, check = r) }
        }
    }

    // ------------------------------------------------------------ AI assistant chat
    private fun loadChat(): List<ChatMsg> = try {
        val a = org.json.JSONArray(aiPrefs.getString("chat", "[]") ?: "[]")
        (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { o -> ChatMsg(o.optString("r"), o.optString("t"), o.optLong("ts")) }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun persistChat() {
        val arr = org.json.JSONArray()
        _ai.value.chat.takeLast(40).forEach {
            arr.put(org.json.JSONObject().put("r", it.role).put("t", it.text).put("ts", it.ts))
        }
        aiPrefs.edit().putString("chat", arr.toString()).apply()
    }

    fun aiSaveGoals(g: String) {
        aiPrefs.edit().putString("goals", g.trim()).apply()
        _ai.update { it.copy(goals = g.trim()) }
    }

    fun aiSetAttach(on: Boolean) {
        _ai.update { it.copy(attachCode = on) }
    }

    fun aiClearChat() {
        aiPrefs.edit().remove("chat").apply()
        _ai.update { it.copy(chat = emptyList(), chatError = null) }
    }

    fun aiSendChat(text: String, scope: String) {
        val msg = text.trim()
        val cur = _ai.value
        if (msg.isEmpty() || cur.chatBusy) return
        val cfg = cur.config
        if (keyOf(cfg, cfg.providerA).isBlank()) {
            _ai.update { it.copy(chatError = "Save the API key for " + cfg.providerA + " first (AI settings above).") }
            return
        }
        _ai.update { it.copy(chat = it.chat + ChatMsg("user", msg, System.currentTimeMillis()), chatBusy = true, chatError = null) }
        viewModelScope.launch {
            try {
                var system = chatSystem(_ai.value.goals)
                if (_ai.value.attachCode) {
                    _ai.update { it.copy(status = "Reading your app's code from GitHub…") }
                    val names = if (scope == "ALL") aiClient.files else listOf(scope)
                    aiSources = aiClient.fetchSources(names)
                    system += codeContext(aiSources)
                }
                val reply = aiClient.chat(
                    cfg, cfg.providerA, cfg.modelA, system, _ai.value.chat.takeLast(20),
                    if (cfg.providerB == cfg.providerA) cfg.modelB else null, { s -> aiStatus(s) },
                )
                _ai.update { it.copy(chat = it.chat + ChatMsg("ai", reply.trim(), System.currentTimeMillis()), attachCode = false) }
                persistChat()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ai.update { it.copy(chatError = e.message ?: e.toString()) }
                persistChat()
            } finally {
                _ai.update { it.copy(chatBusy = false, status = "") }
            }
        }
    }

    private fun aiStatus(s: String) {
        _ai.update { it.copy(status = s) }
    }

    fun adminSetPin(pin: String, again: String) {
        if (pin.length !in 4..8 || !pin.all { it.isDigit() }) {
            _ai.update { it.copy(pinMsg = "Use 4 to 8 digits.") }
            return
        }
        if (pin != again) {
            _ai.update { it.copy(pinMsg = "The two PINs do not match.") }
            return
        }
        val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val saltText = android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP)
        aiPrefs.edit().putString("pinSalt", SecureStore.encrypt(saltText))
            .putString("pinHash", SecureStore.encrypt(hashPin(saltText, pin))).apply()
        _ai.update { it.copy(hasPin = true, unlocked = true, pinMsg = null) }
    }

    fun adminUnlock(pin: String) {
        val now = System.currentTimeMillis()
        if (now < pinBlockedUntil) {
            _ai.update { it.copy(pinMsg = "Too many wrong tries. Wait " + ((pinBlockedUntil - now) / 1000 + 1) + " seconds.") }
            return
        }
        val salt = SecureStore.decrypt(aiPrefs.getString("pinSalt", ""))
        if (hashPin(salt, pin) == SecureStore.decrypt(aiPrefs.getString("pinHash", ""))) {
            pinFails = 0
            _ai.update { it.copy(unlocked = true, pinMsg = null) }
        } else {
            pinFails++
            if (pinFails >= 5) {
                pinFails = 0
                pinBlockedUntil = now + 60_000L
            }
            _ai.update { it.copy(pinMsg = "Wrong PIN.") }
        }
    }

    fun adminLock() {
        _ai.update { it.copy(unlocked = false, pinMsg = null) }
    }

    fun aiSaveConfig(c: AiConfig) {
        aiPrefs.edit()
            .putString("claudeKey", SecureStore.encrypt(c.claudeKey.trim()))
            .putString("geminiKey", SecureStore.encrypt(c.geminiKey.trim()))
            .putString("provA", c.providerA).putString("modelA", c.modelA.trim())
            .putString("provB", c.providerB).putString("modelB", c.modelB.trim())
            .putBoolean("web", c.webSearch).apply()
        _ai.update { it.copy(config = c.copy(claudeKey = c.claudeKey.trim(), geminiKey = c.geminiKey.trim()), error = null) }
    }

    private fun aiRun(label: String, needs: (AiConfig) -> String, block: suspend () -> Unit) {
        if (_ai.value.busy) return
        val cfg0 = _ai.value.config
        if (keyOf(cfg0, needs(cfg0)).isBlank()) {
            _ai.update { it.copy(error = "Save the API key for " + needs(cfg0) + " first (AI settings above).") }
            return
        }
        viewModelScope.launch {
            _ai.update { it.copy(busy = true, error = null, status = label) }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ai.update { it.copy(error = e.message ?: e.toString()) }
            } finally {
                _ai.update { it.copy(busy = false, status = "") }
            }
        }
    }

    fun aiReview(scope: String) = aiRun("Reading the code from GitHub…", { it.providerA }) {
        val names = if (scope == "ALL") aiClient.files else listOf(scope)
        aiSources = aiClient.fetchSources(names)
        val cfg = _ai.value.config
        _ai.update { it.copy(status = "AI A (${cfg.modelA}) is reviewing ${aiSources.size} file(s). This can take a few minutes…") }
        val reply = aiClient.call(
            cfg, cfg.providerA, cfg.modelA, REVIEW_SYSTEM, reviewPrompt(aiSources), false, 12000,
            if (cfg.providerB == cfg.providerA) cfg.modelB else null, { s -> aiStatus(s) },
        )
        val f = parseFindings(reply)
        _ai.update { it.copy(findings = f, verdicts = emptyMap(), missed = emptyList(), fixes = emptyMap(), scopeUsed = scope) }
    }

    fun aiSecondOpinion() = aiRun("Reading the code from GitHub…", { it.providerB }) {
        val cur = _ai.value
        if (cur.findings.isEmpty()) error("Run step 1 first.")
        if (aiSources.isEmpty()) {
            aiSources = aiClient.fetchSources(if (cur.scopeUsed == "ALL" || cur.scopeUsed.isEmpty()) aiClient.files else listOf(cur.scopeUsed))
        }
        val arr = org.json.JSONArray()
        cur.findings.forEach {
            arr.put(
                org.json.JSONObject().put("id", it.id).put("severity", it.severity).put("file", it.file)
                    .put("title", it.title).put("detail", it.detail),
            )
        }
        _ai.update { it.copy(status = "AI B (${cur.config.modelB}) is checking AI A's findings. This can take a few minutes…") }
        val reply = aiClient.call(
            cur.config, cur.config.providerB, cur.config.modelB, SECOND_SYSTEM, secondPrompt(aiSources, arr.toString()), false, 12000,
            if (cur.config.providerA == cur.config.providerB) cur.config.modelA else null, { s -> aiStatus(s) },
        )
        val r = parseSecond(reply)
        _ai.update { it.copy(verdicts = r.first, missed = r.second) }
    }

    fun aiSuggest(scope: String) = aiRun("Reading the code from GitHub…", { it.providerA }) {
        val names = if (scope == "ALL") aiClient.files else listOf(scope)
        aiSources = aiClient.fetchSources(names)
        val cfg = _ai.value.config
        _ai.update { it.copy(status = "AI is thinking about improvements" + (if (cfg.webSearch) " and checking the web" else "") + "…") }
        val reply = aiClient.call(
            cfg, cfg.providerA, cfg.modelA, SUGGEST_SYSTEM, suggestPrompt(aiSources), cfg.webSearch, 12000,
            if (cfg.providerB == cfg.providerA) cfg.modelB else null, { s -> aiStatus(s) },
        )
        _ai.update { it.copy(suggestions = parseSuggestions(reply), scopeUsed = scope) }
    }

    fun aiPrepareFix(id: String) {
        val cfg = _ai.value.config
        if (keyOf(cfg, cfg.providerA).isBlank()) {
            _ai.update { it.copy(error = "Save the API key for " + cfg.providerA + " first (AI settings above).") }
            return
        }
        val f = (_ai.value.findings + _ai.value.missed).firstOrNull { it.id == id } ?: return
        if (id in _ai.value.fixBusy) return
        viewModelScope.launch {
            _ai.update { it.copy(fixBusy = it.fixBusy + id, error = null) }
            try {
                if (!aiSources.containsKey(f.file)) aiSources = aiSources + aiClient.fetchSources(listOf(f.file))
                val text = aiSources[f.file] ?: error("File ${f.file} was not found on GitHub")
                val reply = aiClient.call(
                    cfg, cfg.providerA, cfg.modelA, FIX_SYSTEM, fixPrompt(f, f.file, text), false, 8000,
                    if (cfg.providerB == cfg.providerA) cfg.modelB else null,
                )
                val plan = parseFix(reply, aiSources)
                _ai.update { it.copy(fixes = it.fixes + (id to plan)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ai.update { it.copy(error = e.message ?: e.toString()) }
            } finally {
                _ai.update { it.copy(fixBusy = it.fixBusy - id) }
            }
        }
    }

    fun setCriteria(c: Criteria) {
        _screener.update { it.copy(criteria = c) }
    }

    private suspend fun doPcr(symbol: String) {
        try {
            val p = client.getStockPcr(symbol)
            _screener.update { it.copy(pcr = it.pcr + (symbol to p)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _screener.update { it.copy(pcrErr = it.pcrErr + (symbol to (e.message ?: e.toString()))) }
        }
    }

    private suspend fun doNews(symbol: String) {
        try {
            val n = news.fetch(symbol)
            _screener.update { it.copy(news = it.news + (symbol to n)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _screener.update { it.copy(newsErr = it.newsErr + (symbol to (e.message ?: e.toString()))) }
        }
    }

    fun loadNews(symbol: String) {
        if (symbol in _screener.value.newsBusy) return
        viewModelScope.launch {
            _screener.update { it.copy(newsBusy = it.newsBusy + symbol, newsErr = it.newsErr - symbol) }
            try {
                doNews(symbol)
            } finally {
                _screener.update { it.copy(newsBusy = it.newsBusy - symbol) }
            }
        }
    }

    fun scanStocks() {
        if (_screener.value.running) return
        viewModelScope.launch {
            _screener.update { it.copy(running = true, done = 0, total = 0, phase = "Loading F&O list", stocks = emptyList()) }
            try {
                fetchOi()
                try {
                    yahoo.nifty()?.let { nf -> _screener.update { it.copy(nifty1m = nf.first, nifty5d = nf.second) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Nifty comparison stays unavailable
                }
                try {
                    val dv = client.getDelivery()
                    _screener.update { it.copy(delivery = dv, delivNote = null) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _screener.update { it.copy(delivery = emptyMap(), delivNote = e.message ?: e.toString()) }
                }
                val oi = _screener.value.oi
                val syms = if (oi.isNotEmpty()) oi.keys.filter { it !in INDEX_SYMBOLS } else SCREENER_UNIVERSE
                _screener.update { it.copy(total = syms.size, phase = "Prices and fundamentals") }
                val results = java.util.Collections.synchronizedList(mutableListOf<StockData>())
                val sem = Semaphore(4)
                val counter = AtomicInteger(0)
                coroutineScope {
                    for (sym in syms) {
                        launch {
                            sem.withPermit {
                                val d = try {
                                    yahoo.load(sym)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    StockData(sym, error = e.message ?: "error")
                                }
                                results.add(d)
                                val n = counter.incrementAndGet()
                                _screener.update { it.copy(stocks = results.toList(), done = n) }
                            }
                        }
                    }
                }
                // stage 2: PCR and this month's news for the best candidates
                val crit = _screener.value.criteria
                val candidates = results.toList().filter { it.error == null }
                    .map { evaluate(it, crit) }
                    .sortedWith(
                        compareByDescending<Scored> { it.fundPass }
                            .thenByDescending { it.score }
                            .thenByDescending { it.stock.ret6m ?: -999.0 },
                    )
                    .take(12).map { it.stock.symbol }
                _screener.update { it.copy(done = 0, total = candidates.size, phase = "PCR and news for top candidates") }
                for ((i, sym) in candidates.withIndex()) {
                    doPcr(sym)
                    doNews(sym)
                    _screener.update { it.copy(done = i + 1) }
                }
            } finally {
                val stamp = ZonedDateTime.now(IST).format(DateTimeFormatter.ofPattern("dd-MMM HH:mm", Locale.ENGLISH))
                _screener.update { it.copy(running = false, phase = "", lastScan = "$stamp IST") }
            }
        }
    }

    fun loadMcxList() {
        viewModelScope.launch {
            _mcxList.update { it.copy(loading = true, error = null) }
            try {
                _mcxList.value = McxList(mcx.getContracts())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _mcxList.value = McxList(emptyList(), e.message ?: e.toString())
            }
        }
    }

    fun refreshNow() {
        viewModelScope.launch { refreshAll() }
    }

    fun setInstruments(tokens: List<String>) {
        val text = tokens.joinToString(", ")
        prefs.edit().putString("instruments", text).apply()
        val keep = try {
            parseInstrumentList(text).map { it.key }.toSet()
        } catch (e: IllegalArgumentException) {
            emptySet()
        }
        _state.update { st ->
            st.copy(
                settings = st.settings.copy(instruments = text),
                results = st.results.filter { it.key in keep },
                errors = st.errors.filterKeys { it in keep },
            )
        }
        startLoop()
    }

    fun applySettings(s: AppSettings): String? {
        try {
            if (s.instruments.isNotBlank()) parseInstrumentList(s.instruments)
        } catch (e: IllegalArgumentException) {
            return e.message ?: "Invalid instruments"
        }
        prefs.edit()
            .putString("instruments", s.instruments)
            .putInt("refresh", s.refreshMinutes)
            .putBoolean("marketOnly", s.marketOnly)
            .putBoolean("streaming", s.streaming)
            .putString("expiryMode", s.expiryMode)
            .apply()
        _state.update { it.copy(settings = s) }
        startLoop()
        return null
    }

    private suspend fun refreshAll(respectHours: Boolean = false) {
        if (!refreshLock.tryLock()) return
        try {
            val settings = _state.value.settings
            if (settings.instruments.isBlank()) {
                _state.update { it.copy(results = emptyList(), errors = emptyMap(), status = "Select instruments", loading = false) }
                return
            }
            val specs = try {
                parseInstrumentList(settings.instruments)
            } catch (e: IllegalArgumentException) {
                _state.update { it.copy(errors = mapOf("Settings" to (e.message ?: "Bad instruments"))) }
                return
            }
            _state.update { it.copy(loading = true) }
            val results = LinkedHashMap<String, Analysis>()
            _state.value.results.forEach { r -> if (specs.any { it.key == r.key }) results[r.key] = r }
            val errors = LinkedHashMap<String, String>()

            for (spec in specs.filter { !respectHours || (if (it.market == "MCX") isMcxOpen() else isMarketOpen()) }) {
                try {
                    val snap = if (spec.market == "MCX") mcx.getChain(spec) else client.getOptionChain(spec, settings.expiryMode)
                    if (spec.market == "NSE") recordOih(snap)
                    val histKey = "${spec.symbol} ${fmtDate(snap.expiry)}"
                    val hist = pcrHistory.getOrPut(histKey) { mutableListOf() }
                    val previous = hist.lastOrNull { it.first != snap.nseTimestamp }?.second
                    var breadthNote: String? = null
                    val breadth = try {
                        client.getBreadth(spec.symbol)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        breadthNote = e.message ?: e.toString()
                        null
                    }
                    val analysis = analyze(snap, previous).copy(
                        breadth = breadth ?: _state.value.results.firstOrNull { it.key == spec.key }?.breadth,
                        breadthNote = if (breadth != null) null else breadthNote,
                    )
                    if (hist.isEmpty() || hist.last().first != snap.nseTimestamp) {
                        hist.add(Pair(snap.nseTimestamp, analysis.stats.pcr))
                    }
                    results[spec.key] = analysis
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors[spec.key] = e.message ?: e.toString()
                }
                val ordered = specs.mapNotNull { results[it.key] }
                _state.update { it.copy(results = ordered, errors = LinkedHashMap(errors)) }
            }

            val stamp = ZonedDateTime.now(IST).format(DateTimeFormatter.ofPattern("dd-MMM HH:mm:ss", Locale.ENGLISH))
            _state.update {
                it.copy(
                    lastRefresh = "$stamp IST",
                    status = if (isMarketOpen() || isMcxOpen()) "Live" else "Live (off-hours)",
                    loading = false,
                )
            }
        } finally {
            _state.update { it.copy(loading = false) }
            refreshLock.unlock()
        }
    }

    override fun onCleared() {
        loop?.cancel()
        sectorsLoop?.cancel()
        super.onCleared()
    }
}
