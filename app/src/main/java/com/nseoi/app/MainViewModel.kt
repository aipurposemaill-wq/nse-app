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

    init {
        startLoop()
        startSectorsLoop()
        loadMcxList()
        viewModelScope.launch { fetchOi() }
    }

    private fun startSectorsLoop() {
        sectorsLoop = viewModelScope.launch {
            while (isActive) {
                loadSectors(indices = true, contracts = false)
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
                if (first || (s.streaming && (!s.marketOnly || isMarketOpen() || isMcxOpen()))) {
                    refreshAll(respectHours = !first && s.marketOnly)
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
