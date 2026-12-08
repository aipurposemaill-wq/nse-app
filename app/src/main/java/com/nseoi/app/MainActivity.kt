package com.nseoi.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import java.util.Locale

private val GREEN = Color(0xFF16A34A)
private val RED = Color(0xFFDC2626)
private val GRAY = Color(0xFF6B7280)
private val AMBER = Color(0xFFF59E0B)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { AppRoot() }
            }
        }
    }
}

// ----------------------------------------------------------- formatting
private fun f2(v: Double?) = if (v == null) "—" else String.format(Locale.US, "%,.2f", v)
private fun f0(v: Double?) = if (v == null) "—" else String.format(Locale.US, "%,.0f", v)
private fun lakh(v: Double) = String.format(Locale.US, "%,.2f L", v / 1e5)
private fun lakhS(v: Double) = String.format(Locale.US, "%+,.2f L", v / 1e5)

private fun biasColor(b: Bias) = when (b) { Bias.BULLISH -> GREEN; Bias.BEARISH -> RED; Bias.NEUTRAL -> GRAY }
private fun setupColor(s: String) = when (s) { "BULLISH SETUP" -> GREEN; "BEARISH SETUP" -> RED; else -> GRAY }
private fun statusColor(s: String) = when {
    s == "Live" -> GREEN
    s == "Market Closed" || s == "Auto-refresh off" -> GRAY
    else -> AMBER
}

// ------------------------------------------------------------- widgets
@Composable
private fun Pill(text: String, color: Color) {
    Text(
        text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(color, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label.uppercase(Locale.ROOT), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MetricGrid(items: List<Pair<String, String>>) {
    items.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            pair.forEach { (l, v) -> Metric(l, v, Modifier.weight(1f)) }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) Button(onClick = onClick, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) { Text(text) }
    else OutlinedButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) { Text(text) }
}

@Composable
private fun BreadthBox(label: String, value: Int, color: Color, modifier: Modifier) {
    Column(
        modifier.background(color.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .padding(vertical = 6.dp, horizontal = 10.dp),
    ) {
        Text(label, fontSize = 11.sp, color = color)
        Text("$value", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun BreadthRow(b: Breadth?, note: String? = null) {
    if (b == null) {
        if (note != null) {
            Text("Advances/Declines unavailable: $note", fontSize = 11.sp, color = RED, modifier = Modifier.padding(top = 8.dp))
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BreadthBox("Advances", b.advances, GREEN, Modifier.weight(1f))
        BreadthBox("Declines", b.declines, RED, Modifier.weight(1f))
        BreadthBox("Unchanged", b.unchanged, GRAY, Modifier.weight(1f))
    }
    if (b.source.isNotEmpty()) {
        Text("Source: ${b.source}", fontSize = 10.sp, color = GRAY, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun RankList(title: String, ranks: List<StrikeRank>, empty: String = "None.", color: Color = Color.Unspecified, mcx: Boolean = false) {
    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = color, modifier = Modifier.padding(top = 10.dp))
    if (ranks.isEmpty()) {
        Text(empty, fontSize = 12.sp)
    } else {
        ranks.forEach { r ->
            Text(
                "${f0(r.strike)}  ·  ${if (mcx) String.format(Locale.US, "%+,.0f", r.changeOi) else lakhS(r.changeOi)}  ·  OI ${if (mcx) String.format(Locale.US, "%,.0f", r.currentOi) else lakh(r.currentOi)}  ·  ${r.flow.label}",
                fontSize = 12.sp,
            )
        }
    }
}

// ---------------------------------------------------------------- root
@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val st by vm.state.collectAsState()
    val sec by vm.sectors.collectAsState()
    val mcxList by vm.mcxList.collectAsState()
    var market by rememberSaveable { mutableStateOf(if (isMarketOpen()) "NSE" else if (isMcxOpen()) "MCX" else "NSE") }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        Text(
            "📈 NSE Option Chain Analytics  v1.9", fontSize = 18.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp),
        )
        TabRow(selectedTabIndex = tab) {
            listOf("Dashboard", "Intraday", "Sectors", "Settings").forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
            }
        }
        when (tab) {
            0 -> DashboardScreen(st, vm::refreshNow, vm::setInstruments, market, { market = it }, mcxList, vm::loadMcxList)
            1 -> IntradayScreen(st)
            2 -> SectorsScreen(sec, vm::refreshSectorsNow, vm::setContractsCategory, vm::setContractsView)
            else -> SettingsScreen(st.settings, vm::applySettings)
        }
    }
}

// ----------------------------------------------------------- dashboard
private fun tokensOf(text: String): List<String> =
    text.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }

private fun tokenMatches(token: String, item: String) =
    token.equals(item, ignoreCase = true) || token.equals("NSE:$item", ignoreCase = true)

@Composable
private fun InstrumentPicker(tokens: List<String>, onChange: (List<String>) -> Unit) {
    var newText by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    val custom = tokens.filter { t -> SELECTABLE_INDICES.none { tokenMatches(t, it) } }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Select instruments", fontWeight = FontWeight.SemiBold)
            (SELECTABLE_INDICES + custom).forEach { item ->
                val checked = tokens.any { tokenMatches(it, item) }
                val toggle = {
                    if (checked) onChange(tokens.filterNot { tokenMatches(it, item) })
                    else onChange(tokens + item)
                }
                Row(
                    Modifier.fillMaxWidth().clickable { toggle() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = checked, onCheckedChange = { toggle() })
                    Text(item)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newText, onValueChange = { newText = it },
                    label = { Text("Add stock symbol") }, singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    try {
                        val added = tokensOf(newText.uppercase(Locale.ROOT))
                        val combined = (tokens + added).distinctBy { it.uppercase(Locale.ROOT) }
                        parseInstrumentList(combined.joinToString(", "))
                        onChange(combined)
                        newText = ""
                        err = ""
                    } catch (e: IllegalArgumentException) {
                        err = e.message ?: "Invalid symbol"
                    }
                }) { Text("Add") }
            }
            if (err.isNotEmpty()) Text(err, color = RED, fontSize = 12.sp)
        }
    }
}

@Composable
fun DashboardScreen(
    st: UiState, onRefresh: () -> Unit, onSelect: (List<String>) -> Unit,
    market: String, onMarket: (String) -> Unit,
    mcxList: McxList, onReloadMcx: () -> Unit,
) {
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val tokens = tokensOf(st.settings.instruments)
    val isMcx = market == "MCX"
    val nseTokens = tokens.filterNot { it.startsWith("MCX:", ignoreCase = true) }
    val mcxTokens = tokens.filter { it.startsWith("MCX:", ignoreCase = true) }
    val shown = st.results.filter { (it.spec.market == "MCX") == isMcx }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(st.status, statusColor(st.status))
                Spacer(Modifier.width(8.dp))
                Text("Last refresh:\n${st.lastRefresh}", fontSize = 12.sp, modifier = Modifier.weight(1f))
                Button(onClick = onRefresh, enabled = !st.loading) { Text(if (st.loading) "Loading…" else "Refresh") }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("NSE", !isMcx) { onMarket("NSE") }
                Choice("MCX", isMcx) { onMarket("MCX") }
            }
        }
        item {
            OutlinedButton(onClick = { pickerOpen = !pickerOpen }, modifier = Modifier.fillMaxWidth()) {
                val n = if (isMcx) mcxTokens.size else nseTokens.size
                Text(if (pickerOpen) "Hide instrument list" else "Select ${if (isMcx) "MCX commodities" else "instruments"} ($n selected)")
            }
        }
        if (pickerOpen) item {
            if (isMcx) McxPicker(mcxTokens, mcxList, onReloadMcx) { onSelect(nseTokens + it) }
            else InstrumentPicker(nseTokens) { onSelect(it + mcxTokens) }
        }
        if (st.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (st.status == "Market Closed") {
            item { Text("Market is closed. Showing the last collected data. Tap Refresh to fetch now.", fontSize = 13.sp) }
        }
        items(st.errors.entries.filter { it.key.startsWith("MCX:") == isMcx }) { e ->
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
            ) { Text("${e.key}: ${e.value}", Modifier.padding(12.dp), fontSize = 12.sp, color = Color(0xFF78350F)) }
        }
        if (shown.isNotEmpty()) item { SummaryCard(shown) }
        items(shown, key = { it.key }) { CardView(it) }
        if (shown.isEmpty() && !st.loading && st.errors.isEmpty()) {
            item { Text(if ((if (isMcx) mcxTokens else nseTokens).isEmpty()) "Use the button above to pick what to track." else "No data yet. Tap Refresh.") }
        }
        item {
            Text(
                "Data sourced from NSE India. May be delayed. For educational and personal use only. " +
                    "This app does not provide financial or trading advice.",
                fontSize = 11.sp, color = GRAY,
            )
        }
    }
}

@Composable
private fun SummaryCard(results: List<Analysis>) {
    val withPcr = results.filter { it.stats.pcr != null }
    val hi = withPcr.maxByOrNull { it.stats.pcr ?: 0.0 }
    val lo = withPcr.minByOrNull { it.stats.pcr ?: 0.0 }
    fun score(r: Analysis) = r.stats.putChg - r.stats.callChg
    val bull = results.maxByOrNull { score(it) }
    val bear = results.minByOrNull { score(it) }
    fun line(t: String, r: Analysis?) = if (r == null) "$t: —" else "$t: ${r.label} (PCR ${f2(r.stats.pcr)})"
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(line("Highest PCR", hi), fontSize = 13.sp)
            Text(line("Lowest PCR", lo), fontSize = 13.sp)
            Text(line("Most Bullish", bull), fontSize = 13.sp)
            Text(line("Most Bearish", bear), fontSize = 13.sp)
        }
    }
}

@Composable
private fun TRow(cols: List<String>, bold: Boolean, bg: Color) {
    Row(Modifier.fillMaxWidth().background(bg).padding(vertical = 3.dp)) {
        cols.forEach { t ->
            Text(
                t, modifier = Modifier.weight(1f), fontSize = 11.sp, textAlign = TextAlign.End,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun StrikeTable(r: Analysis) {
    val rows = r.snapshot.rows
    if (rows.isEmpty()) return
    val atm = rows.indices.minByOrNull { kotlin.math.abs(rows[it].strike - r.spot) } ?: 0
    val from = (atm - 7).coerceAtLeast(0)
    val to = (atm + 7).coerceAtMost(rows.size - 1)
    val inr = Locale("en", "IN")
    fun n(v: Double?): String = if (v == null) "-" else String.format(inr, "%,.0f", v)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text("CALLS (left)  |  PUTS (right) - same layout as the NSE option-chain page", fontSize = 10.sp, color = GRAY)
        TRow(listOf("CE OI", "CE Chg OI", "STRIKE", "PE Chg OI", "PE OI"), true, Color(0x22808080))
        for (i in from..to) {
            val row = rows[i]
            TRow(
                listOf(n(row.ce?.oi), n(row.ce?.chgOi), n(row.strike), n(row.pe?.chgOi), n(row.pe?.oi)),
                i == atm,
                if (i == atm) Color(0x33F59E0B) else Color.Transparent,
            )
        }
        Text("Highlighted row = strike nearest to the underlying value.", fontSize = 10.sp, color = GRAY)
    }
}

@Composable
private fun CardView(r: Analysis) {
    var showTable by rememberSaveable(r.key) { mutableStateOf(false) }
    val s = r.stats
    val mcx = r.spec.market == "MCX"
    fun o(v: Double) = if (mcx) String.format(Locale.US, "%,.0f", v) else lakh(v)
    fun os(v: Double) = if (mcx) String.format(Locale.US, "%+,.0f", v) else lakhS(v)
    val mp = r.maxPain
    val mpText = if (mp == null) "—"
    else "${f0(mp.strike)} (${String.format(Locale.US, "%+,.0f", mp.distance)} pts)"
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(r.label, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Expiry ${r.expiryText}", fontSize = 12.sp, color = GRAY)
                }
                Pill(r.bias.name, biasColor(r.bias))
            }
            BreadthRow(r.breadth, r.breadthNote)
            MetricGrid(
                listOf(
                    "Underlying" to f2(r.spot),
                    "PCR" to f2(s.pcr),
                    "Total Call OI" to o(s.callOi),
                    "Total Put OI" to o(s.putOi),
                    "CE Change OI" to os(s.callChg),
                    "PE Change OI" to os(s.putChg),
                    "Max Pain" to mpText,
                ),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Supports: " + (r.supports.mapIndexed { i, p -> "S${i + 1} ${f0(p.first)}" }.joinToString(", ").ifEmpty { "—" }),
                fontSize = 13.sp,
            )
            Text(
                "Resistances: " + (r.resistances.mapIndexed { i, p -> "R${i + 1} ${f0(p.first)}" }.joinToString(", ").ifEmpty { "—" }),
                fontSize = 13.sp,
            )
            RankList("Top 3 CE OI additions (+)", r.ceAdds, "No positive CE OI change.", GREEN, r.spec.market == "MCX")
            RankList("Top 3 CE OI reductions (-)", r.ceCuts, "No negative CE OI change.", RED, r.spec.market == "MCX")
            RankList("Top 3 PE OI additions (+)", r.peAdds, "No positive PE OI change.", GREEN, r.spec.market == "MCX")
            RankList("Top 3 PE OI reductions (-)", r.peCuts, "No negative PE OI change.", RED, r.spec.market == "MCX")
            Text("NSE time: ${r.snapshot.nseTimestamp}", fontSize = 11.sp, color = GRAY, modifier = Modifier.padding(top = 10.dp))
            OutlinedButton(onClick = { showTable = !showTable }, modifier = Modifier.padding(top = 8.dp)) {
                Text(if (showTable) "Hide strike table" else "Show strike table (compare with NSE)")
            }
            if (showTable) StrikeTable(r)
        }
    }
}

// ------------------------------------------------------------ intraday
@Composable
fun IntradayScreen(st: UiState) {
    if (st.results.isEmpty()) {
        Text("No analysis yet. Select instruments on the Dashboard and tap Refresh.", Modifier.padding(16.dp))
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        st.results.forEach { r ->
            IntradaySection(r)
            Spacer(Modifier.height(28.dp))
        }
        Text("Not financial advice. For educational use only.", fontSize = 11.sp, color = GRAY)
    }
}

@Composable
private fun IntradaySection(r: Analysis) {
    val setup = r.setup
    Column(Modifier.fillMaxWidth()) {
        Text("${r.label} · Expiry ${r.expiryText}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Pill(setup.setup, setupColor(setup.setup))
        BreadthRow(r.breadth, r.breadthNote)
        Spacer(Modifier.height(8.dp))
        MetricGrid(
            listOf(
                "Support" to f0(setup.support),
                "Resistance" to f0(setup.resistance),
                "Expected range" to (if (setup.support == null || setup.resistance == null) "—"
                else "${f0(setup.support)} – ${f0(setup.resistance)}"),
                "Bias" to setup.biasText,
            ),
        )
        Spacer(Modifier.height(12.dp))
        Text("Setup conditions", fontWeight = FontWeight.SemiBold)
        setup.conditions.forEach { (name, ok) -> Text("${if (ok) "✅" else "⬜"} $name", fontSize = 14.sp) }
        RankList("Top 3 CE OI additions (+)", r.ceAdds, "No positive CE OI change.", GREEN, r.spec.market == "MCX")
        RankList("Top 3 CE OI reductions (-)", r.ceCuts, "No negative CE OI change.", RED, r.spec.market == "MCX")
        RankList("Top 3 PE OI additions (+)", r.peAdds, "No positive PE OI change.", GREEN, r.spec.market == "MCX")
        RankList("Top 3 PE OI reductions (-)", r.peCuts, "No negative PE OI change.", RED, r.spec.market == "MCX")
        Spacer(Modifier.height(12.dp))
        Text("Commentary", fontWeight = FontWeight.SemiBold)
        Text(setup.commentary, fontSize = 14.sp)
    }
}

// ------------------------------------------------------------ settings
@Composable
fun SettingsScreen(current: AppSettings, onApply: (AppSettings) -> String?) {
    var minutes by remember(current) { mutableIntStateOf(current.refreshMinutes) }
    var marketOnly by remember(current) { mutableStateOf(current.marketOnly) }
    var streaming by remember(current) { mutableStateOf(current.streaming) }
    var expiryMode by remember(current) { mutableStateOf(current.expiryMode) }
    var message by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Choose which instruments to track on the Dashboard tab.", fontSize = 13.sp, color = GRAY)
        Spacer(Modifier.height(16.dp))
        Text("Refresh interval (minutes)", fontWeight = FontWeight.SemiBold)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            REFRESH_CHOICES.forEach { m -> Choice("$m", minutes == m) { minutes = m } }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Market hours only (NSE 09:15–15:30, MCX 09:00–23:55 IST)", Modifier.weight(1f))
            Switch(checked = marketOnly, onCheckedChange = { marketOnly = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Automatic refresh ON", Modifier.weight(1f))
            Switch(checked = streaming, onCheckedChange = { streaming = it })
        }
        Spacer(Modifier.height(16.dp))
        Text("Expiry (when none is given)", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Nearest", expiryMode == "nearest") { expiryMode = "nearest" }
            Choice("Next", expiryMode == "next") { expiryMode = "next" }
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = {
            val err = onApply(AppSettings(current.instruments, minutes, marketOnly, streaming, expiryMode))
            message = err ?: "Settings applied."
        }, modifier = Modifier.fillMaxWidth()) { Text("Apply settings") }
        if (message.isNotEmpty()) Text(message, Modifier.padding(top = 8.dp), color = if (message == "Settings applied.") GREEN else RED)
    }
}


// ------------------------------------------------------------- sectors
@Composable
private fun IRow(
    cols: List<String>, bold: Boolean, color: Color = Color.Unspecified,
    colored: Set<Int> = emptySet(), bg: Color = Color.Transparent,
) {
    Row(Modifier.fillMaxWidth().background(bg).padding(vertical = 3.dp)) {
        cols.forEachIndexed { i, t ->
            Text(
                t,
                modifier = Modifier.weight(if (i == 0) 2.4f else 1f),
                fontSize = 10.sp,
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                color = if (i in colored) color else Color.Unspecified,
            )
        }
    }
}

private fun dash(v: Double): String = if (v == 0.0) "-" else String.format(Locale.US, "%,.2f", v)

@Composable
private fun IndexBox(title: String, rows: List<IndexRow>, error: String?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text("Sorted by change: largest to smallest", fontSize = 10.sp, color = GRAY)
            Spacer(Modifier.height(6.dp))
            if (error != null) {
                Text("Unavailable: $error", color = RED, fontSize = 11.sp)
            } else if (rows.isEmpty()) {
                Text("No data yet.", fontSize = 12.sp)
            } else {
                IRow(listOf("INDEX", "LAST", "CHANGE", "%CHG", "P/E", "P/B", "DIV YLD"), true, bg = Color(0x22808080))
                rows.forEach { r ->
                    val c = if (r.change >= 0) GREEN else RED
                    IRow(
                        listOf(
                            r.name, String.format(Locale.US, "%,.2f", r.last),
                            String.format(Locale.US, "%+,.2f", r.change), String.format(Locale.US, "%+,.2f", r.pct),
                            dash(r.pe), dash(r.pb), dash(r.dy),
                        ),
                        false, c, setOf(2, 3),
                    )
                }
            }
        }
    }
}

@Composable
private fun ContractsBox(s: SectorsUi, onCategory: (Int) -> Unit, onView: (Int) -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Most Active Contracts (nearest expiry)", fontWeight = FontWeight.SemiBold)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Equity", s.category == 0) { onCategory(0) }
                Choice("Commodity", s.category == 1) { onCategory(1) }
            }
            Box(Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = { menu = true }) { Text("View: ${ACTIVE_VIEWS[s.view].first}  ▾") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    ACTIVE_VIEWS.forEachIndexed { i, v ->
                        DropdownMenuItem(text = { Text(v.first) }, onClick = { menu = false; onView(i) })
                    }
                }
            }
            if (s.contractsExpiry.isNotEmpty()) {
                Text("Expiry: ${s.contractsExpiry}", fontSize = 12.sp, color = GRAY, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(6.dp))
            if (s.contractsError != null) {
                Text("Unavailable: ${s.contractsError}", color = RED, fontSize = 11.sp)
            } else if (s.contracts.isEmpty()) {
                Text("No data yet.", fontSize = 12.sp)
            } else {
                IRow(listOf("INSTRUMENT", "LTP", "% CHANGE"), true, bg = Color(0x22808080))
                s.contracts.forEach { r ->
                    val p = r.pChange
                    val c = if (p != null && p < 0) RED else GREEN
                    IRow(
                        listOf(
                            r.name,
                            if (r.ltp == null) "-" else String.format(Locale.US, "%,.2f", r.ltp),
                            if (p == null) "-" else String.format(Locale.US, "%+,.2f", p),
                        ),
                        false, c, setOf(2),
                    )
                }
            }
            Text(
                "More details: Click here",
                color = Color(0xFF2563EB), fontSize = 13.sp, textDecoration = TextDecoration.Underline,
                modifier = Modifier.padding(top = 10.dp).clickable {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.nseindia.com/market-data/most-active-contracts")))
                },
            )
        }
    }
}

@Composable
fun SectorsScreen(s: SectorsUi, onRefresh: () -> Unit, onCategory: (Int) -> Unit, onView: (Int) -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Auto-refresh every 5 min\nLast refresh: ${s.lastRefresh}", fontSize = 12.sp, modifier = Modifier.weight(1f))
                Button(onClick = onRefresh, enabled = !s.loading) { Text(if (s.loading) "Loading…" else "Refresh") }
            }
        }
        if (s.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        item { IndexBox("Sectoral Indices", s.sectoral, s.indicesError) }
        item { IndexBox("Indices Eligible in Derivatives", s.derivatives, s.indicesError) }
        item { ContractsBox(s, onCategory, onView) }
        item { Text("Data from NSE India. May be delayed. Not financial advice.", fontSize = 11.sp, color = GRAY) }
    }
}


// ----------------------------------------------------------- MCX picker
@Composable
private fun McxPicker(
    mcxTokens: List<String>, list: McxList, onReload: () -> Unit, onChange: (List<String>) -> Unit,
) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var expMenu by remember { mutableStateOf(false) }
    var symbol by remember { mutableStateOf("") }
    var pickedExpiry by remember { mutableStateOf<LocalDate?>(null) }
    var expiryText by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }

    val haveList = list.items.isNotEmpty()
    val symbols = if (haveList) list.items.map { it.symbol }.distinct().sorted() else MCX_SYMBOLS
    val sym = if (symbol in symbols) symbol else symbols.first()
    val expiries = list.items.filter { it.symbol == sym }.map { it.expiry }.distinct().sorted()
    val expiry = pickedExpiry?.takeIf { it in expiries } ?: expiries.firstOrNull()

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("MCX commodity options", fontWeight = FontWeight.SemiBold)
            mcxTokens.forEach { t ->
                Row(
                    Modifier.fillMaxWidth().clickable { onChange(mcxTokens.filterNot { it == t }) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = true, onCheckedChange = { onChange(mcxTokens.filterNot { x -> x == t }) })
                    Text(t.removePrefix("MCX:").removePrefix("mcx:"))
                }
            }
            if (mcxTokens.isEmpty()) Text("Nothing added yet.", fontSize = 12.sp, color = GRAY)
            Spacer(Modifier.height(8.dp))

            Box {
                OutlinedButton(onClick = { menu = true }) { Text("Commodity: $sym  ▾") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    symbols.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(s) },
                            onClick = { symbol = s; pickedExpiry = null; menu = false },
                        )
                    }
                }
            }
            if (haveList) {
                Box(Modifier.padding(top = 6.dp)) {
                    OutlinedButton(onClick = { expMenu = true }) {
                        Text("Expiry: ${if (expiry == null) "-" else fmtDate(expiry)}  ▾")
                    }
                    DropdownMenu(expanded = expMenu, onDismissRequest = { expMenu = false }) {
                        expiries.forEach { d ->
                            DropdownMenuItem(
                                text = { Text(fmtDate(d)) },
                                onClick = { pickedExpiry = d; expMenu = false },
                            )
                        }
                    }
                }
            } else {
                Text(
                    if (list.loading) "Loading MCX expiry list…" else "Expiry list not loaded (${list.error ?: "waiting"}). Type the date instead.",
                    fontSize = 12.sp, color = GRAY, modifier = Modifier.padding(top = 6.dp),
                )
                OutlinedButton(onClick = onReload) { Text("Reload list") }
                OutlinedTextField(
                    value = expiryText, onValueChange = { expiryText = it },
                    label = { Text("Expiry date, e.g. 16DEC2026") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
            Button(
                onClick = {
                    val d = if (haveList) expiry else parseMcxExpiry(expiryText)
                    if (d == null) {
                        err = "Choose or type an expiry date"
                    } else {
                        val tok = "MCX:$sym@${fmtDate(d)}"
                        if (mcxTokens.any { it.equals(tok, ignoreCase = true) }) {
                            err = "Already added"
                        } else {
                            onChange(mcxTokens + tok)
                            expiryText = ""
                            err = ""
                        }
                    }
                },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("Add") }
            if (err.isNotEmpty()) Text(err, color = RED, fontSize = 12.sp)
            Text(
                "MCX page: Click here",
                color = Color(0xFF2563EB), fontSize = 13.sp, textDecoration = TextDecoration.Underline,
                modifier = Modifier.padding(top = 10.dp).clickable {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.mcxindia.com/market-data/option-chain")))
                },
            )
        }
    }
}
