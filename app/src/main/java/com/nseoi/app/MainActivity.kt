package com.nseoi.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import android.net.Uri
import android.graphics.Paint
import android.os.Bundle
import androidx.lifecycle.ViewModelProvider
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.KeyboardType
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
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale

private val GREEN = Color(0xFF16A34A)
private val RED = Color(0xFFDC2626)
private val GRAY = Color(0xFF6B7280)
private val AMBER = Color(0xFFF59E0B)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1D4ED8), onPrimary = Color.White,
    background = Color(0xFFF1F5F9), surface = Color.White, onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFF60A5FA), onPrimary = Color(0xFF0B1220),
    background = Color(0xFF0B1220), surface = Color(0xFF111A2E), onSurface = Color(0xFFE2E8F0),
    surfaceVariant = Color(0xFF1E293B),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { AppRoot() }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ViewModelProvider(this)[MainViewModel::class.java].setForeground(true)
    }

    override fun onStop() {
        super.onStop()
        ViewModelProvider(this)[MainViewModel::class.java].setForeground(false)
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
                buildAnnotatedString {
                    append("${f0(r.strike)}  ·  ${if (mcx) String.format(Locale.US, "%+,.0f", r.changeOi) else lakhS(r.changeOi)} ")
                    withStyle(SpanStyle(fontSize = 9.sp)) { append(pctText(pctOf(r.changeOi, r.currentOi))) }
                    append("  ·  OI ${if (mcx) String.format(Locale.US, "%,.0f", r.currentOi) else lakh(r.currentOi)}  ·  ${r.flow.label}")
                },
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
    val scr by vm.screener.collectAsState()
    val aiUi by vm.ai.collectAsState()
    val oih by vm.oih.collectAsState()
    val drivers by vm.drivers.collectAsState()
    var market by rememberSaveable { mutableStateOf(if (isMarketOpen()) "NSE" else if (isMcxOpen()) "MCX" else "NSE") }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        Text(
            "📈 NSE Option Chain Analytics  v5.1", fontSize = 18.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp),
        )
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
            listOf("Dashboard", "Intraday", "Sectors", "Screener", "OIH", "AI", "Settings").forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
            }
        }
        when (tab) {
            0 -> DashboardScreen(st, vm::refreshNow, vm::setInstruments, market, { market = it }, mcxList, vm::loadMcxList, sec.all)
            1 -> IntradayScreen(st, sec.all, drivers, vm::loadDrivers)
            2 -> SectorsScreen(sec, scr.oi, vm::refreshSectorsNow, vm::pickIndex)
            3 -> ScreenerScreen(scr, vm::scanStocks, vm::setCriteria, vm::loadPcr, vm::loadNews)
            4 -> OihScreen(oih, vm::refreshOihNow, vm::checkBhav)
            5 -> AiScreen(
                aiUi, vm::aiSaveConfig, vm::aiReview, vm::aiSecondOpinion, vm::aiSuggest, vm::aiPrepareFix,
                vm::aiToggle, vm::aiClearSelection, vm::aiSaveFixed,
                vm::adminSetPin, vm::adminUnlock, vm::adminLock,
                vm::aiSendChat, vm::aiClearChat, vm::aiSaveGoals, vm::aiSetAttach,
            )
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
    indices: List<IndexRow>,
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("NSE", !isMcx) { onMarket("NSE") }
                Choice("MCX", isMcx) { onMarket("MCX") }
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = { pickerOpen = !pickerOpen }) {
                    val n = if (isMcx) mcxTokens.size else nseTokens.size
                    Text(if (pickerOpen) "Close" else "Select ($n)")
                }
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
        if (shown.isNotEmpty()) {
            item { OiOverview(shown, indices) }
            item { SummaryCard(shown, indices) }
        }
        items(shown, key = { it.key }) { CardView(it, indices) }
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
private fun SummaryCard(results: List<Analysis>, idx: List<IndexRow>) {
    val withPcr = results.filter { it.stats.pcr != null }
    val hi = withPcr.maxByOrNull { it.stats.pcr ?: 0.0 }
    val lo = withPcr.minByOrNull { it.stats.pcr ?: 0.0 }
    fun score(r: Analysis) = r.stats.putChg - r.stats.callChg
    val bull = results.maxByOrNull { score(it) }
    val bear = results.minByOrNull { score(it) }
    fun line(t: String, r: Analysis?): AnnotatedString = buildAnnotatedString {
        if (r == null) {
            append("$t: —")
        } else {
            append("$t: ${r.label} ")
            val lv = liveOf(r, idx)
            if (lv != null) withStyle(SpanStyle(fontSize = 10.sp, color = lv.second)) { append("(${lv.first}) ") }
            append("·  PCR ${f2(r.stats.pcr)}")
        }
    }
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
private fun CardView(r: Analysis, indices: List<IndexRow>) {
    var details by rememberSaveable(r.key) { mutableStateOf(false) }
    var heat by rememberSaveable(r.key) { mutableStateOf(false) }
    val s = r.stats
    val mcx = r.spec.market == "MCX"
    fun o(v: Double) = if (mcx) String.format(Locale.US, "%,.0f", v) else lakh(v)
    val mp = r.maxPain
    val mpText = if (mp == null) "—" else "${f0(mp.strike)} (${String.format(Locale.US, "%+,.0f", mp.distance)} pts)"
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    val lv = liveOf(r, indices)
                    Text(nameWithValue(r.label, lv?.first, lv?.second ?: GRAY, 12.sp), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Expiry ${r.expiryText}  ·  Underlying ${f2(r.spot)}", fontSize = 12.sp, color = GRAY)
                }
                Pill(r.bias.name, biasColor(r.bias))
            }
            BreadthRow(r.breadth, r.breadthNote)
            OiChangeTable(r)
            MetricGrid(
                listOf(
                    "PCR" to f2(s.pcr),
                    "Max Pain" to mpText,
                    "Total Call OI" to o(s.callOi),
                    "Total Put OI" to o(s.putOi),
                ),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Supports: " + (r.supports.mapIndexed { i, p -> "S${i + 1} ${f0(p.first)}" }.joinToString(", ").ifEmpty { "—" }),
                fontSize = 13.sp,
            )
            Text(
                "Resistances: " + (r.resistances.mapIndexed { i, p -> "R${i + 1} ${f0(p.first)}" }.joinToString(", ").ifEmpty { "—" }),
                fontSize = 13.sp,
            )
            OutlinedButton(onClick = { heat = !heat }, modifier = Modifier.padding(top = 8.dp)) {
                Text(if (heat) "Hide OI heatmap" else "Show OI heatmap and PCR gauge")
            }
            if (heat) OiHeatmap(r)
            OutlinedButton(onClick = { details = !details }, modifier = Modifier.padding(top = 8.dp)) {
                Text(if (details) "Hide details" else "Show details (top 3 lists, strike table)")
            }
            if (details) {
                RankList("Top 3 CE OI additions (+)", r.ceAdds, "No positive CE OI change.", GREEN, mcx)
                RankList("Top 3 CE OI reductions (-)", r.ceCuts, "No negative CE OI change.", RED, mcx)
                RankList("Top 3 PE OI additions (+)", r.peAdds, "No positive PE OI change.", GREEN, mcx)
                RankList("Top 3 PE OI reductions (-)", r.peCuts, "No negative PE OI change.", RED, mcx)
                StrikeTable(r)
                Text("Data time: ${r.snapshot.nseTimestamp}", fontSize = 11.sp, color = GRAY, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
}

// ------------------------------------------------------------ intraday
@Composable
fun IntradayScreen(st: UiState, idx: List<IndexRow>, drv: DriversUi, onDrivers: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        DriversCard(drv, onDrivers)
        Spacer(Modifier.height(16.dp))
        if (st.results.isEmpty()) {
            Text("No analysis yet. Select instruments on the Dashboard and tap Refresh.", fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
        } else {
            st.results.forEach { r ->
                IntradaySection(r, idx)
                Spacer(Modifier.height(28.dp))
            }
        }
        Text("Not financial advice. For educational use only.", fontSize = 11.sp, color = GRAY)
    }
}

@Composable
private fun IntradaySection(r: Analysis, idx: List<IndexRow>) {
    val setup = r.setup
    Column(Modifier.fillMaxWidth()) {
        val lv = liveOf(r, idx)
        Text(
            buildAnnotatedString {
                append(r.label)
                if (lv != null) {
                    append(" ")
                    withStyle(SpanStyle(fontSize = 11.sp, color = lv.second, fontWeight = FontWeight.Normal)) { append("(${lv.first})") }
                }
                append("  ·  Expiry ${r.expiryText}")
            },
            fontSize = 18.sp, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Pill(setup.setup, setupColor(setup.setup))
        BreadthRow(r.breadth, r.breadthNote)
        OiChangeTable(r)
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
fun SectorsScreen(s: SectorsUi, oi: Map<String, OiSpurt>, onRefresh: () -> Unit, onPick: (String) -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(sessionLabel(), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("Last refresh: ${s.lastRefresh}", fontSize = 11.sp, color = GRAY)
                }
                Button(onClick = onRefresh, enabled = !s.loading) { Text(if (s.loading) "Loading…" else "Refresh") }
            }
        }
        if (s.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        item { SectoralChartCard(s.sectoral, s.indicesError) }
        item { AllIndicesCard(s.all, s.indicesError) }
        item { IndexLeadersCard(s, oi, s.all, onPick) }
        item {
            Text(
                "Data: NSE India (index feed, index stock lists, F&O OI list) and Yahoo Finance (stock prices). May be delayed. Not financial advice.",
                fontSize = 11.sp, color = GRAY,
            )
        }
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


// ------------------------------------------------- intraday OI change
private fun arrow(v: Double): String = when {
    v > 0 -> "▲"
    v < 0 -> "▼"
    else -> "•"
}

private fun arrowColor(v: Double): Color = when {
    v > 0 -> GREEN
    v < 0 -> RED
    else -> GRAY
}

private fun chgText(v: Double, mcx: Boolean): String =
    if (mcx) String.format(Locale.US, "%+,.0f", v) else lakhS(v)

@Composable
private fun OiSideRow(label: String, total: Double, totalOi: Double, tops: List<StrikeRank>, mcx: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(0.7f), fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Column(Modifier.weight(1.5f), horizontalAlignment = Alignment.End) {
            Text(arrow(total), color = arrowColor(total), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(withPct(chgText(total, mcx), pctOf(total, totalOi)), color = arrowColor(total), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        for (i in 0..1) {
            val t = tops.getOrNull(i)
            Column(Modifier.weight(1.5f), horizontalAlignment = Alignment.End) {
                if (t == null) {
                    Text("—", fontSize = 12.sp, color = GRAY)
                } else {
                    Text("${arrow(t.changeOi)} ${f0(t.strike)}", color = arrowColor(t.changeOi), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(withPct(chgText(t.changeOi, mcx), pctOf(t.changeOi, t.currentOi), 8.sp), color = arrowColor(t.changeOi), fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun OiChangeTable(r: Analysis) {
    val mcx = r.spec.market == "MCX"
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(
            "INTRADAY OI CHANGE  (▲ up  ▼ down)  ·  ${if (mcx) "lots" else "lakh"}",
            fontSize = 10.sp, fontWeight = FontWeight.Bold, color = GRAY,
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).background(Color(0x22808080)).padding(vertical = 3.dp, horizontal = 4.dp)) {
            Text("", Modifier.weight(0.7f))
            Text("TOTAL", Modifier.weight(1.5f), fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
            Text("TOP STRIKE 1", Modifier.weight(1.5f), fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
            Text("TOP STRIKE 2", Modifier.weight(1.5f), fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
        }
        OiSideRow("CE", r.stats.callChg, r.stats.callOi, r.ceTop2, mcx)
        OiSideRow("PE", r.stats.putChg, r.stats.putOi, r.peTop2, mcx)
    }
}

@Composable
private fun OiOverview(items: List<Analysis>, indices: List<IndexRow>) {
    val w = listOf(1.5f, 1.3f, 1.3f, 1.4f, 1.4f)
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("Intraday OI change at a glance", fontWeight = FontWeight.SemiBold)
            Text("▲ increase   ▼ decrease   ·   top 2 strikes = biggest changes", fontSize = 10.sp, color = GRAY)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().background(Color(0x22808080)).padding(vertical = 3.dp)) {
                listOf("NAME", "CE TOTAL", "PE TOTAL", "CE TOP 2", "PE TOP 2").forEachIndexed { i, t ->
                    Text(
                        t, Modifier.weight(w[i]), fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                    )
                }
            }
            items.forEach { r ->
                val mcx = r.spec.market == "MCX"
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                    val lv = liveOf(r, indices)
                    Text(nameWithValue(r.label, lv?.first, lv?.second ?: GRAY, 8.sp), Modifier.weight(w[0]), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Column(Modifier.weight(w[1]), horizontalAlignment = Alignment.End) {
                        Text(withPct("${arrow(r.stats.callChg)} ${chgText(r.stats.callChg, mcx)}", pctOf(r.stats.callChg, r.stats.callOi), 8.sp), fontSize = 11.sp, color = arrowColor(r.stats.callChg), fontWeight = FontWeight.SemiBold)
                    }
                    Column(Modifier.weight(w[2]), horizontalAlignment = Alignment.End) {
                        Text(withPct("${arrow(r.stats.putChg)} ${chgText(r.stats.putChg, mcx)}", pctOf(r.stats.putChg, r.stats.putOi), 8.sp), fontSize = 11.sp, color = arrowColor(r.stats.putChg), fontWeight = FontWeight.SemiBold)
                    }
                    Column(Modifier.weight(w[3]), horizontalAlignment = Alignment.End) {
                        if (r.ceTop2.isEmpty()) Text("—", fontSize = 10.sp, color = GRAY)
                        r.ceTop2.forEach { t -> Text("${arrow(t.changeOi)}${f0(t.strike)}", fontSize = 10.sp, color = arrowColor(t.changeOi)) }
                    }
                    Column(Modifier.weight(w[4]), horizontalAlignment = Alignment.End) {
                        if (r.peTop2.isEmpty()) Text("—", fontSize = 10.sp, color = GRAY)
                        r.peTop2.forEach { t -> Text("${arrow(t.changeOi)}${f0(t.strike)}", fontSize = 10.sp, color = arrowColor(t.changeOi)) }
                    }
                }
            }
        }
    }
}


// ------------------------------------------------ sectoral bar chart
private val BAR_COLORS = listOf(
    0xFF3B82F6, 0xFFD946EF, 0xFF14B8A6, 0xFF6366F1, 0xFFF97316, 0xFFEAB308, 0xFFEF4444, 0xFFA3E635,
    0xFF22C55E, 0xFF8B5CF6, 0xFF2563EB, 0xFF4ADE80, 0xFFFACC15, 0xFF9CA3AF, 0xFFEC4899, 0xFF2DD4BF,
    0xFFFB7185, 0xFF7C3AED,
).map { Color(it) }

@Composable
private fun SectoralChartCard(rows: List<IndexRow>, error: String?) {
    var usePct by rememberSaveable { mutableStateOf(true) }
    var table by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1F3D))) {
            Column(Modifier.padding(12.dp)) {
                Text("Sectoral Indices Performance", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Highest to lowest · all sectors", fontSize = 10.sp, color = Color(0xFF94A3B8))
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("% change", usePct) { usePct = true }
                    Choice("Points", !usePct) { usePct = false }
                }
                if (error != null) {
                    Text("Unavailable: $error", color = Color(0xFFFCA5A5), fontSize = 11.sp)
                } else if (rows.isEmpty()) {
                    Text("No data yet.", color = Color.White, fontSize = 12.sp)
                } else {
                    SectorBarChart(rows, usePct)
                }
                OutlinedButton(onClick = { table = !table }, modifier = Modifier.padding(top = 8.dp)) {
                    Text(if (table) "Hide full table" else "Show full table")
                }
            }
        }
        if (table && error == null && rows.isNotEmpty()) {
            IndexBox("Sectoral Indices (full table)", rows, null)
        }
    }
}

@Composable
private fun SectorBarChart(rows: List<IndexRow>, usePct: Boolean) {
    val sorted = rows.sortedByDescending { if (usePct) it.pct else it.change }
    val values = sorted.map { v -> (if (usePct) v.pct else v.change).let { if (it.isFinite()) it else 0.0 } }
    val names = sorted.map { it.name.removePrefix("NIFTY ").removeSuffix(" INDEX").trim().take(13) + " (" + String.format(Locale.US, "%,.0f", it.last) + ")" }
    val ups = sorted.map { idxUp(it) }
    Canvas(Modifier.fillMaxWidth().height(300.dp)) {
        val n = values.size
        val slot = size.width / n
        val topPad = 16.dp.toPx()
        val plotH = 130.dp.toPx()
        val bandBottom = size.height - 2.dp.toPx()
        val maxPos = maxOf(0.0, values.maxOrNull() ?: 0.0)
        val maxNeg = maxOf(0.0, -(values.minOrNull() ?: 0.0))
        val span = if (maxPos + maxNeg == 0.0) 1.0 else maxPos + maxNeg
        val scale = (plotH / span).toFloat()
        val zeroY = topPad + (maxPos * scale).toFloat()
        val barW = minOf(slot * 0.66f, 26.dp.toPx())

        fun fmt(v: Double): String = when {
            usePct -> String.format(Locale.US, "%.1f", v)
            kotlin.math.abs(v) >= 1000 -> String.format(Locale.US, "%.1fk", v / 1000)
            else -> String.format(Locale.US, "%.0f", v)
        }

        drawLine(Color(0xFF94A3B8), Offset(0f, zeroY), Offset(size.width, zeroY), strokeWidth = 1.dp.toPx())

        val valuePaint = Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 9.sp.toPx()
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }
        val labelPaint = Paint().apply {
            color = android.graphics.Color.parseColor("#CBD5E1")
            textSize = 9.sp.toPx()
            textAlign = Paint.Align.LEFT
            isAntiAlias = true
        }

        values.forEachIndexed { i, v ->
            val cx = slot * i + slot / 2
            val h = (kotlin.math.abs(v) * scale).toFloat().coerceAtLeast(2f)
            val top = if (v >= 0) zeroY - h else zeroY
            drawRect(BAR_COLORS[i % BAR_COLORS.size], Offset(cx - barW / 2, top), Size(barW, h))
        }
        drawIntoCanvas { c ->
            val cv = c.nativeCanvas
            values.forEachIndexed { i, v ->
                val cx = slot * i + slot / 2
                val h = (kotlin.math.abs(v) * scale).toFloat().coerceAtLeast(2f)
                val top = if (v >= 0) zeroY - h else zeroY
                val y = if (v >= 0) top - 4.dp.toPx() else top + h + 11.dp.toPx()
                cv.drawText(fmt(v), cx, y, valuePaint)

                cv.save()
                cv.translate(cx + 3.dp.toPx(), bandBottom)
                cv.rotate(-90f)
                labelPaint.color = android.graphics.Color.parseColor(if (ups[i]) "#4ADE80" else "#F87171")
                cv.drawText(names[i], 0f, 0f, labelPaint)
                cv.restore()
            }
        }
    }
}

// ------------------------------------------------------------ screener
private fun f1(v: Double?): String = if (v == null) "n/a" else String.format(Locale.US, "%.1f", v)

@Composable
private fun NumField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = onChange,
        label = { Text(label, fontSize = 11.sp) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontSize = 13.sp)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun FilterEditor(c: Criteria, onApply: (Criteria) -> Unit) {
    fun t(v: Double?): String =
        if (v == null) "" else if (v % 1.0 == 0.0) String.format(Locale.US, "%.0f", v) else v.toString()
    fun p(s: String): Double? = s.trim().replace(",", "").toDoubleOrNull()
    var pe by remember(c) { mutableStateOf(t(c.maxPe)) }
    var roe by remember(c) { mutableStateOf(t(c.minRoe)) }
    var de by remember(c) { mutableStateOf(t(c.maxDe)) }
    var rg by remember(c) { mutableStateOf(t(c.minRevG)) }
    var eg by remember(c) { mutableStateOf(t(c.minEarnG)) }
    var rmin by remember(c) { mutableStateOf(t(c.rsiMin)) }
    var rmax by remember(c) { mutableStateOf(t(c.rsiMax)) }
    var nh by remember(c) { mutableStateOf(t(c.nearHighPct)) }
    var pmin by remember(c) { mutableStateOf(t(c.pcrMin)) }
    var pmax by remember(c) { mutableStateOf(t(c.pcrMax)) }
    var a200 by remember(c) { mutableStateOf(c.above200) }
    var tr by remember(c) { mutableStateOf(c.trendUp) }
    var mc by remember(c) { mutableStateOf(c.macdBull) }
    var rv by remember(c) { mutableStateOf(t(c.relVolMin)) }
    var ed by remember(c) { mutableStateOf(c.skipEarningsDays?.toString() ?: "") }
    var ss by remember(c) { mutableStateOf(c.sectorStrong) }
    var inst by remember(c) { mutableStateOf(c.instIncreasing) }
    var nores by remember(c) { mutableStateOf(c.noResistance) }
    var rs by remember(c) { mutableIntStateOf(c.rsMode) }
    var f382 by remember(c) { mutableStateOf(c.fib382) }
    var f50 by remember(c) { mutableStateOf(c.fib50) }
    var f618 by remember(c) { mutableStateOf(c.fib618) }
    var vp by remember(c) { mutableIntStateOf(c.vpMode) }
    var dr by remember(c) { mutableStateOf(c.deliveryRising) }
    var ip by remember(c) { mutableStateOf(c.instParticipation) }
    var vw by remember(c) { mutableIntStateOf(c.vwapMode) }
    var fv by remember(c) { mutableIntStateOf(c.fvgMode) }
    var sw by remember(c) { mutableIntStateOf(c.sweepMode) }
    var fl by remember(c) { mutableIntStateOf(c.flowMode) }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Fundamental and technical filters (an empty box switches that filter off)", fontSize = 12.sp, color = GRAY)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("P/E max", pe, { pe = it }, Modifier.weight(1f))
                NumField("ROE min %", roe, { roe = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Debt/Equity max (x)", de, { de = it }, Modifier.weight(1f))
                NumField("Revenue growth min %", rg, { rg = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Earnings growth min %", eg, { eg = it }, Modifier.weight(1f))
                NumField("Within % of 52w high", nh, { nh = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("RSI min", rmin, { rmin = it }, Modifier.weight(1f))
                NumField("RSI max", rmax, { rmax = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("PCR min", pmin, { pmin = it }, Modifier.weight(1f))
                NumField("PCR max", pmax, { pmax = it }, Modifier.weight(1f))
            }
            SwitchRow("Price above 200-day average", a200) { a200 = it }
            SwitchRow("50-day above 200-day average", tr) { tr = it }
            SwitchRow("MACD above signal line", mc) { mc = it }

            Spacer(Modifier.height(6.dp))
            Text("Intraday filters", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Relative volume min (x)", rv, { rv = it }, Modifier.weight(1f))
                NumField("Skip results within (days)", ed, { ed = it }, Modifier.weight(1f))
            }
            SwitchRow("Strong sector only", ss) { ss = it }
            SwitchRow("Institutional holding rising", inst) { inst = it }
            SwitchRow("No resistance within 5% above", nores) { nores = it }
            Text("Relative strength vs Nifty (1 month)", fontSize = 12.sp, color = GRAY)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice("Off", rs == 0) { rs = 0 }
                Choice("Stock beats Nifty", rs == 1) { rs = 1 }
                Choice("Stock return below Nifty", rs == 2) { rs = 2 }
            }
            Text("Fibonacci retracement levels (price within 1.5%)", fontSize = 12.sp, color = GRAY)
            SwitchRow("Near 38.2% level", f382) { f382 = it }
            SwitchRow("Near 50% level", f50) { f50 = it }
            SwitchRow("Near 61.8% level", f618) { f618 = it }
            Text("Volume profile (last 60 days)", fontSize = 12.sp, color = GRAY)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice("Off", vp == 0) { vp = 0 }
                Choice("Above POC", vp == 1) { vp = 1 }
                Choice("Above value area", vp == 2) { vp = 2 }
                Choice("Near POC", vp == 3) { vp = 3 }
            }
            SwitchRow("Delivery % rising (NSE delivery files)", dr) { dr = it }
            SwitchRow("Institutional participation (volume + delivery)", ip) { ip = it }
            Text("VWAP (today, 5-minute candles)", fontSize = 12.sp, color = GRAY)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice("Off", vw == 0) { vw = 0 }
                Choice("Price above", vw == 1) { vw = 1 }
                Choice("Price below", vw == 2) { vw = 2 }
                Choice("Near VWAP", vw == 3) { vw = 3 }
            }
            Text("Fair Value Gap (open gap, last 30 candles)", fontSize = 12.sp, color = GRAY)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice("Off", fv == 0) { fv = 0 }
                Choice("Bullish", fv == 1) { fv = 1 }
                Choice("Bearish", fv == 2) { fv = 2 }
            }
            Text("Liquidity sweep (last 12 candles)", fontSize = 12.sp, color = GRAY)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice("Off", sw == 0) { sw = 0 }
                Choice("Lows swept (bullish)", sw == 1) { sw = 1 }
                Choice("Highs swept (bearish)", sw == 2) { sw = 2 }
            }
            Text("Order flow (estimated from candles, not real order-book data)", fontSize = 12.sp, color = GRAY)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice("Off", fl == 0) { fl = 0 }
                Choice("Buying pressure", fl == 1) { fl = 1 }
                Choice("Selling pressure", fl == 2) { fl = 2 }
            }
            Button(onClick = {
                onApply(
                    Criteria(
                        maxPe = p(pe), minRoe = p(roe), maxDe = p(de), minRevG = p(rg), minEarnG = p(eg),
                        above200 = a200, trendUp = tr, rsiMin = p(rmin), rsiMax = p(rmax),
                        macdBull = mc, nearHighPct = p(nh), pcrMin = p(pmin), pcrMax = p(pmax),
                        relVolMin = p(rv), sectorStrong = ss, sectorPick = c.sectorPick,
                        skipEarningsDays = p(ed)?.toInt(), instIncreasing = inst, noResistance = nores,
                        rsMode = rs, fib382 = f382, fib50 = f50, fib618 = f618, vpMode = vp,
                        deliveryRising = dr, instParticipation = ip, vwapMode = vw, fvgMode = fv, sweepMode = sw, flowMode = fl,
                    ),
                )
            }) { Text("Apply filters") }
        }
    }
}

@Composable
private fun SectorPicker(options: List<String>, selected: String?, onPick: (String?) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Sector / industry:", fontSize = 13.sp)
        Spacer(Modifier.width(8.dp))
        Box {
            OutlinedButton(onClick = { menu = true }) { Text((selected ?: "All") + "  ▾") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("All") }, onClick = { onPick(null); menu = false })
                options.forEach { o ->
                    DropdownMenuItem(text = { Text(o) }, onClick = { onPick(o); menu = false })
                }
            }
        }
    }
}

@Composable
private fun ScreenCard(
    sc: Scored, oi: OiSpurt?, pcr: StockPcr?, busy: Boolean, err: String?,
    news: NewsSummary?, newsBusy: Boolean, newsErr: String?, env: Env, onPcr: () -> Unit, onNews: () -> Unit,
) {
    var open by rememberSaveable(sc.stock.symbol) { mutableStateOf(false) }
    val ctx = LocalContext.current
    val s = sc.stock
    Card(
        Modifier.fillMaxWidth().clickable { open = !open },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        nameWithValue(
                            s.symbol,
                            s.price?.let { String.format(Locale.US, "%,.2f", it) },
                            s.dayChg?.let { if (it >= 0) GREEN else RED } ?: GRAY, 11.sp,
                        ),
                        fontSize = 17.sp, fontWeight = FontWeight.ExtraBold,
                    )
                    val r6 = if (s.ret6m == null) "n/a" else String.format(Locale.US, "%+.1f%%", s.ret6m)
                    Text("Price ${f2(s.price)}  ·  6-month $r6", fontSize = 12.sp, color = GRAY)
                }
                Pill(
                    "${sc.score}/${sc.total}",
                    if (sc.passAll) GREEN else if (sc.score * 2 >= sc.total) AMBER else GRAY,
                )
            }
            Text(
                "P/E ${f1(s.pe)}  ·  ROE ${f1(s.roe)}%  ·  D/E ${f1(s.de)}x  ·  RSI ${f1(s.rsi)}  ·  PCR ${f2(pcr?.pcr)}",
                fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
            )
            if (oi != null) {
                Text(
                    "Futures OI ${arrow(oi.changeInOI)} ${String.format(Locale.US, "%+.2f", oi.pct)}%  ·  OI ${fmtInt(oi.latestOI)}",
                    fontSize = 12.sp, color = arrowColor(oi.changeInOI), modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(
                "Risk ${riskLabel(s.vol)}  ·  volatility ${f1(s.vol)}%  ·  1-year max fall ${f1(s.maxDd)}%",
                fontSize = 11.sp, color = riskColor(s.vol), modifier = Modifier.padding(top = 2.dp),
            )
            val bits = mutableListOf<String>()
            if (s.relVol != null) bits.add("Rel. volume ${String.format(Locale.US, "%.1f", s.relVol)}x")
            if (s.ret1m != null) {
                bits.add(
                    "1M ${String.format(Locale.US, "%+.1f%%", s.ret1m)}" +
                        (if (env.nifty1m != null) " vs Nifty ${String.format(Locale.US, "%+.1f%%", env.nifty1m)}" else ""),
                )
            }
            if (bits.isNotEmpty()) Text(bits.joinToString("  ·  "), fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
            val dl = env.delivery[s.symbol]
            val adv = mutableListOf<String>()
            if (s.vwap != null && s.price != null) {
                adv.add("VWAP ${f1(s.vwap)} (price ${if (s.price > s.vwap) "above" else "below"})")
            }
            if (s.fvg != null && s.fvg != "none") adv.add("FVG ${s.fvg}")
            if (s.sweep != null && s.sweep != "none") adv.add("Sweep ${s.sweep}")
            if (s.flow != null) adv.add("Flow ${String.format(Locale.US, "%+.0f%%", s.flow)} (est.)")
            if (dl != null) adv.add("Delivery ${f1(dl.latest)}% ${if (dl.increasing) "▲" else "▼"}")
            if (adv.isNotEmpty()) Text(adv.joinToString("  ·  "), fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
            if (s.relVol != null && s.relVol >= 1.5 && dl != null && dl.increasing) {
                Text("Institutional participation likely (volume and delivery rising)", fontSize = 11.sp, color = GREEN, modifier = Modifier.padding(top = 2.dp))
            }
            val strong = s.sector != null && s.sector in env.strongSectors
            Text(
                "Sector: ${s.sector ?: "n/a"}${if (s.industry != null) " · ${s.industry}" else ""}${if (strong) "  (strong sector)" else ""}",
                fontSize = 11.sp, color = if (strong) GREEN else GRAY, modifier = Modifier.padding(top = 2.dp),
            )
            if (s.earnDays != null && s.earnDays in 0..14) {
                Text("Results due in ${s.earnDays} days", fontSize = 11.sp, color = AMBER, modifier = Modifier.padding(top = 2.dp))
            }
            if (s.resistAbove == true) {
                Text("Resistance (swing high) within 5% above price", fontSize = 11.sp, color = AMBER, modifier = Modifier.padding(top = 2.dp))
            }
            if (news != null) {
                Text(
                    "News this month: ${news.label}  (▲ ${news.pos}  ▼ ${news.neg}  of ${news.total})",
                    fontSize = 11.sp, color = newsColor(news.label), modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (sc.fundPass) {
                Text("✓ Passes all fundamental filters", fontSize = 11.sp, color = GREEN, modifier = Modifier.padding(top = 2.dp))
            }
            if (open) {
                Spacer(Modifier.height(6.dp))
                sc.checks.forEach { ck ->
                    val mark = when (ck.pass) { true -> "✓"; false -> "✗"; null -> "?" }
                    val col = when (ck.pass) { true -> GREEN; false -> RED; null -> GRAY }
                    Text("$mark  ${ck.label}  →  ${ck.value}", color = col, fontSize = 12.sp)
                }
                Text(
                    "Levels (60 days): POC ${f1(s.poc)}  ·  value area ${f1(s.vaLow)} to ${f1(s.vaHigh)}  ·  Fibonacci: " +
                        (if (s.fibNear == null) "n/a" else if (s.fibNear == "none") "no level near" else "near ${s.fibNear}%") +
                        "  ·  Institutions ${f1(s.instChg)}%",
                    fontSize = 11.sp, modifier = Modifier.padding(bottom = 4.dp),
                )
                val cap = if (s.mcap == null) "n/a" else String.format(Locale("en", "IN"), "%,.0f Cr", s.mcap / 1e7)
                Text(
                    "Market cap $cap  ·  P/B ${f1(s.pb)}  ·  Dividend yield ${f1(s.divYield)}%",
                    fontSize = 11.sp, color = GRAY, modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text("F&O data", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                if (oi == null) {
                    Text("No OI data for this stock (not in the F&O list, or the OI list did not load).", fontSize = 11.sp, color = GRAY)
                } else {
                    Text("Futures OI ${fmtInt(oi.latestOI)}  ·  previous ${fmtInt(oi.prevOI)}", fontSize = 12.sp)
                    Text(
                        "${arrow(oi.changeInOI)} change ${String.format(Locale.US, "%+,.0f", oi.changeInOI)} " +
                            "(${String.format(Locale.US, "%+.2f", oi.pct)}%)  ·  volume ${fmtInt(oi.volume)}",
                        color = arrowColor(oi.changeInOI), fontSize = 12.sp,
                    )
                }
                if (pcr != null) {
                    Text(
                        "PCR ${f2(pcr.pcr)}  ·  Call OI ${fmtInt(pcr.callOi)}  ·  Put OI ${fmtInt(pcr.putOi)}  ·  expiry ${fmtDate(pcr.expiry)}",
                        fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        "OI change today: calls ${String.format(Locale.US, "%+,.0f", pcr.callChg)}  ·  puts ${String.format(Locale.US, "%+,.0f", pcr.putChg)}",
                        fontSize = 11.sp, color = GRAY,
                    )
                }
                if (err != null) Text("PCR unavailable: $err", color = RED, fontSize = 11.sp)
                OutlinedButton(onClick = onPcr, enabled = !busy, modifier = Modifier.padding(top = 6.dp)) {
                    Text(if (busy) "Loading PCR…" else if (pcr == null) "Get PCR (option chain)" else "Refresh PCR")
                }
                Spacer(Modifier.height(8.dp))
                Text("News this month", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                if (news == null) {
                    Text("Not checked yet.", fontSize = 11.sp, color = GRAY)
                } else {
                    Text(
                        "${news.label}: ${news.pos} positive, ${news.neg} negative, ${news.total - news.pos - news.neg} neutral headlines",
                        fontSize = 12.sp, color = newsColor(news.label),
                    )
                    news.items.take(4).forEach { n ->
                        val mark = if (n.sentiment > 0) "▲ " else if (n.sentiment < 0) "▼ " else "• "
                        Text(
                            mark + n.title, fontSize = 11.sp,
                            color = if (n.sentiment > 0) GREEN else if (n.sentiment < 0) RED else GRAY,
                            modifier = Modifier.padding(top = 2.dp).clickable {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(n.link)))
                            },
                        )
                    }
                }
                if (newsErr != null) Text("News unavailable: $newsErr", color = RED, fontSize = 11.sp)
                OutlinedButton(onClick = onNews, enabled = !newsBusy, modifier = Modifier.padding(top = 6.dp)) {
                    Text(if (newsBusy) "Checking news…" else if (news == null) "Check news (this month)" else "Refresh news")
                }
                Text(
                    "The news check counts positive and negative words in headlines. It is a rough guide, not analysis.",
                    fontSize = 10.sp, color = GRAY,
                )
            } else {
                Text("Tap for details", fontSize = 10.sp, color = GRAY, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
fun ScreenerScreen(ui: ScreenerUi, onScan: () -> Unit, onCriteria: (Criteria) -> Unit, onPcr: (String) -> Unit, onNews: (String) -> Unit) {
    var edit by rememberSaveable { mutableStateOf(false) }
    var onlyPass by rememberSaveable { mutableStateOf(false) }
    var showRest by rememberSaveable { mutableStateOf(false) }
    var riskAdj by rememberSaveable { mutableStateOf(false) }
    val c = ui.criteria
    val loaded = ui.stocks.filter { it.error == null }
    val failed = ui.stocks.filter { it.error != null }
    val sectorAvg = loaded.filter { it.sector != null && it.ret1m != null }
        .groupBy { it.sector!! }
        .filter { it.value.size >= 3 }
        .mapValues { e -> e.value.mapNotNull { it.ret1m }.average() }
    val strongSectors = sectorAvg.entries.sortedByDescending { it.value }
        .take(maxOf(1, sectorAvg.size / 3)).map { it.key }.toSet()
    val env = Env(ui.nifty1m, strongSectors, sectorAvg, ui.delivery)
    val sectorOptions = loaded.flatMap { listOfNotNull(it.sector, it.industry) }.distinct().sorted()
    val perf: (Scored) -> Double = { sc ->
        val r = sc.stock.ret6m ?: -999.0
        if (riskAdj) {
            val v = sc.stock.vol
            if (v == null || v <= 0.0) -999.0 else r / v
        } else r
    }
    val scored = loaded.filter { st -> c.sectorPick == null || st.sector == c.sectorPick || st.industry == c.sectorPick }
        .map { evaluate(it, c, ui.pcr[it.symbol]?.pcr, env) }
        .sortedWith(
            compareByDescending<Scored> { it.fundPass }
                .thenByDescending { if (it.fundPass) 0 else it.score }
                .thenByDescending { perf(it) },
        )
    val fundCount = scored.count { it.fundPass }
    val passing = scored.count { it.passAll }
    val ranked = if (onlyPass) scored.filter { it.passAll } else scored
    val card: @Composable (Scored) -> Unit = { sc ->
        val sym = sc.stock.symbol
        ScreenCard(
            sc, ui.oi[sym], ui.pcr[sym], sym in ui.pcrBusy, ui.pcrErr[sym],
            ui.news[sym], sym in ui.newsBusy, ui.newsErr[sym], env, { onPcr(sym) }, { onNews(sym) },
        )
    }
    val noFund = loaded.count { it.pe == null && it.roe == null }
    val fundErr = loaded.firstOrNull { it.fundError != null }?.fundError

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Stock screener · F&O stocks", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (ui.running) "${ui.phase}: ${ui.done} of ${ui.total}…" else "Last scan: ${ui.lastScan}",
                        fontSize = 12.sp, color = GRAY,
                    )
                }
                Button(onClick = onScan, enabled = !ui.running) { Text(if (ui.stocks.isEmpty()) "Scan" else "Rescan") }
            }
        }
        if (ui.running) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (ui.oiNote != null) {
            item { Text("OI list unavailable: ${ui.oiNote}", fontSize = 11.sp, color = RED) }
        } else if (ui.oi.isNotEmpty()) {
            item { OiSpurtCard(ui.oi.values.toList(), ui.oiAsOn, ui.pcr, ui.pcrBusy, ui.pcrErr, onPcr) }
        }
        if (ui.delivNote != null && !ui.running) {
            item { Text("Delivery % unavailable: ${ui.delivNote}", fontSize = 11.sp, color = RED) }
        }
        if (failed.isNotEmpty() && !ui.running) {
            item {
                Text(
                    "${failed.size} of ${ui.stocks.size} stocks could not be loaded (for example ${failed.first().symbol}: ${failed.first().error}).",
                    fontSize = 11.sp, color = RED,
                )
            }
        }
        if (loaded.isNotEmpty() && noFund > loaded.size / 2) {
            item {
                Text(
                    "Fundamentals are missing for most stocks (${fundErr ?: "no data"}). Fundamental filters show '?' and cannot pass.",
                    fontSize = 11.sp, color = RED,
                )
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Quality + Trend", c == PRESET_QUALITY) { onCriteria(PRESET_QUALITY) }
                Choice("Value", c == PRESET_VALUE) { onCriteria(PRESET_VALUE) }
                Choice("Momentum", c == PRESET_MOMENTUM) { onCriteria(PRESET_MOMENTUM) }
                Choice("Intraday", c == PRESET_INTRADAY) { onCriteria(PRESET_INTRADAY) }
                OutlinedButton(onClick = { edit = !edit }) { Text(if (edit) "Close" else "Edit filters") }
            }
        }
        item { SectorPicker(sectorOptions, c.sectorPick) { onCriteria(c.copy(sectorPick = it)) } }
        if (edit) item { FilterEditor(c) { onCriteria(it) } }
        item {
            Column {
                Text("Order: stocks that pass all fundamental filters come first, then by", fontSize = 11.sp, color = GRAY)
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("Performance", !riskAdj) { riskAdj = false }
                    Choice("Return per risk", riskAdj) { riskAdj = true }
                }
            }
        }
        if (scored.isNotEmpty()) {
            item {
                Column {
                    Text(
                        "$fundCount of ${scored.size} stocks pass all fundamental filters (shown first, ranked by ${if (riskAdj) "6-month return per unit of risk" else "6-month performance"}). $passing pass every filter.",
                        fontSize = 12.sp,
                    )
                    SwitchRow("Show only stocks that pass all filters", onlyPass) { onlyPass = it }
                }
            }
        }
        items(ranked.take(5), key = { it.stock.symbol }) { card(it) }
        if (ranked.size > 5) {
            item {
                OutlinedButton(onClick = { showRest = !showRest }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (showRest) "Hide remaining ${ranked.size - 5} stocks ▴" else "Show remaining ${ranked.size - 5} stocks ▾")
                }
            }
        }
        if (showRest) items(ranked.drop(5), key = { it.stock.symbol }) { card(it) }
        if (ui.stocks.isEmpty() && !ui.running) {
            item { Text("Tap Scan to screen every F&O stock on the NSE OI list. A scan takes about 3 to 4 minutes.", fontSize = 13.sp) }
        }
        item {
            Text(
                "Data: NSE (F&O list, OI, option chains), Yahoo Finance (prices, fundamentals) and Google News headlines (scored by simple word lists). All unofficial, may be delayed or incomplete. A screener only builds a shortlist. " +
                    "It is not a recommendation: check each company's results and news first. Not financial advice.",
                fontSize = 11.sp, color = GRAY,
            )
        }
    }
}


private fun fmtInt(v: Double): String = String.format(Locale("en", "IN"), "%,.0f", v)

@Composable
private fun OiSpurtCard(
    all: List<OiSpurt>, asOn: String,
    pcr: Map<String, StockPcr>, busy: Set<String>, errs: Map<String, String>,
    onPcr: (String) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var sortMode by rememberSaveable { mutableIntStateOf(0) }
    val stocks = all.filter { it.symbol !in INDEX_SYMBOLS }.let { list ->
        when (sortMode) {
            0 -> list.sortedByDescending { x -> x.pct }
            1 -> list.sortedBy { x -> x.pct }
            else -> list.sortedByDescending { x -> kotlin.math.abs(x.pct) }
        }
    }
    val visible = if (expanded) stocks else stocks.take(5)
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("OI spurts · F&O stocks (${stocks.size})", fontWeight = FontWeight.SemiBold)
            Text(
                "Change in futures OI, sorted by % change${if (asOn.isNotEmpty()) " · as on $asOn" else ""}",
                fontSize = 10.sp, color = GRAY,
            )
            Text("Tap a stock to load its PCR from the option chain.", fontSize = 10.sp, color = GRAY)
            Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice("Highest %", sortMode == 0) { sortMode = 0 }
                Choice("Lowest %", sortMode == 1) { sortMode = 1 }
                Choice("Biggest move ±", sortMode == 2) { sortMode = 2 }
            }
            Spacer(Modifier.height(6.dp))
            IRow(listOf("STOCK", "OI CHG %", "OI CHANGE", "LATEST OI"), true, bg = Color(0x22808080))
            visible.forEach { o ->
                val c = arrowColor(o.changeInOI)
                val p = pcr[o.symbol]
                val err = errs[o.symbol]
                Column(Modifier.fillMaxWidth().clickable { onPcr(o.symbol) }) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(
                            nameWithValue(o.symbol, String.format(Locale.US, "%,.2f", o.price), GRAY, 8.sp),
                            Modifier.weight(2.4f), fontSize = 10.sp,
                        )
                        Text(
                            "${arrow(o.changeInOI)} ${String.format(Locale.US, "%+.2f", o.pct)}",
                            Modifier.weight(1f), fontSize = 10.sp, textAlign = TextAlign.End, color = c,
                        )
                        Text(
                            String.format(Locale.US, "%+,.0f", o.changeInOI),
                            Modifier.weight(1f), fontSize = 10.sp, textAlign = TextAlign.End, color = c,
                        )
                        Text(fmtInt(o.latestOI), Modifier.weight(1f), fontSize = 10.sp, textAlign = TextAlign.End)
                    }
                    if (o.symbol in busy) Text("Loading PCR…", fontSize = 10.sp, color = GRAY)
                    if (p != null) {
                        Text(
                            "PCR ${f2(p.pcr)}  ·  Call OI ${fmtInt(p.callOi)}  ·  Put OI ${fmtInt(p.putOi)}  ·  expiry ${fmtDate(p.expiry)}",
                            fontSize = 10.sp, color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (err != null) Text("PCR unavailable: $err", fontSize = 10.sp, color = RED)
                }
            }
            if (stocks.size > 5) {
                OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(top = 8.dp)) {
                    Text(if (expanded) "Hide remaining ${stocks.size - 5} ▴" else "Show remaining ${stocks.size - 5} ▾")
                }
            }
        }
    }
}


// ------------------------------------------- OI change as % of day-start OI
/** OI at the start of the day = current OI minus today's change. Returns null if that was zero. */
private fun pctOf(change: Double, current: Double): Double? {
    val start = current - change
    return if (start > 0.0) change / start * 100 else null
}

private fun pctText(p: Double?): String =
    if (p == null) "(new)" else "(" + String.format(Locale.US, "%+.1f%%", p) + ")"

private fun withPct(main: String, pct: Double?, small: TextUnit = 9.sp) = buildAnnotatedString {
    append(main)
    append(" ")
    withStyle(SpanStyle(fontSize = small, fontWeight = FontWeight.Normal)) { append(pctText(pct)) }
}


private fun riskColor(vol: Double?): Color = when (riskLabel(vol)) {
    "Low" -> GREEN
    "Medium" -> AMBER
    "High" -> RED
    else -> GRAY
}

private fun newsColor(label: String): Color = when (label) {
    "Positive" -> GREEN
    "Negative" -> RED
    "Mixed" -> AMBER
    else -> GRAY
}


// --------------------------------------------------- all indices + leaders
private fun sessionLabel(): String {
    val now = ZonedDateTime.now(IST)
    if (now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY) return "Market closed (last close)"
    val t = now.toLocalTime()
    return when {
        t.isBefore(LocalTime.of(9, 0)) -> "Before pre-open (last close)"
        t.isBefore(LocalTime.of(9, 8)) -> "Pre-open session"
        t.isBefore(LocalTime.of(9, 15)) -> "Pre-open: order matching"
        !t.isAfter(LocalTime.of(15, 30)) -> "Live market"
        else -> "Market closed (today's close)"
    } + "  ·  auto-refresh " + (if (t.isBefore(LocalTime.of(9, 0)) || t.isAfter(LocalTime.of(15, 35))) "5 min" else "1 min")
}

@Composable
private fun ColoredRow(cols: List<String>, colors: List<Color>, weights: List<Float>, bold: Boolean = false, bg: Color = Color.Transparent) {
    Row(Modifier.fillMaxWidth().background(bg).padding(vertical = 3.dp)) {
        cols.forEachIndexed { i, t ->
            Text(
                t, modifier = Modifier.weight(weights[i]), fontSize = 10.sp,
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                color = colors[i],
            )
        }
    }
}

@Composable
private fun AllIndicesCard(all: List<IndexRow>, error: String?) {
    var byPct by rememberSaveable { mutableStateOf(true) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val sorted = all.sortedByDescending { if (byPct) it.pct else it.change }
    val shown = if (expanded) sorted else sorted.take(5)
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("All indices · daily performance (${all.size})", fontWeight = FontWeight.SemiBold)
            Text(
                "Top 5 by ${if (byPct) "% change" else "point change"}, highest first. Updates through pre-open and live market.",
                fontSize = 10.sp, color = GRAY,
            )
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("% change", byPct) { byPct = true }
                Choice("Change (points)", !byPct) { byPct = false }
            }
            if (error != null) {
                Text("Unavailable: $error", color = RED, fontSize = 11.sp)
            } else if (all.isEmpty()) {
                Text("No data yet.", fontSize = 12.sp)
            } else {
                IRow(listOf("INDEX (LIVE VALUE)", "CHANGE", "%CHG"), true, bg = Color(0x22808080))
                shown.forEach { r ->
                    val c = if (r.change >= 0) GREEN else RED
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(
                            nameWithValue(r.name, String.format(Locale.US, "%,.2f", r.last), if (idxUp(r)) GREEN else RED, 8.sp),
                            Modifier.weight(2.4f), fontSize = 10.sp,
                        )
                        Text(String.format(Locale.US, "%+.2f", r.change), Modifier.weight(1f), fontSize = 10.sp, textAlign = TextAlign.End, color = c)
                        Text(String.format(Locale.US, "%+.2f", r.pct), Modifier.weight(1f), fontSize = 10.sp, textAlign = TextAlign.End, color = c)
                    }
                }
                if (sorted.size > 5) {
                    OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(top = 8.dp)) {
                        Text(if (expanded) "Hide remaining ${sorted.size - 5} ▴" else "Show remaining ${sorted.size - 5} ▾")
                    }
                }
            }
        }
    }
}

@Composable
private fun IndexLeadersCard(s: SectorsUi, oi: Map<String, OiSpurt>, all: List<IndexRow>, onPick: (String) -> Unit) {
    fun valueOf(name: String): IndexRow? =
        all.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: all.firstOrNull { it.name.startsWith(name, ignoreCase = true) && !it.name.contains("25/50") }
    var menu by remember { mutableStateOf(false) }
    var byPct by rememberSaveable { mutableStateOf(true) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val rows = s.idxStocks.filter { it.pct != null }
        .sortedByDescending { if (byPct) it.pct ?: -999.0 else it.chg ?: -999.0 }
    val shown = if (expanded) rows else rows.take(5)
    val w = listOf(1.7f, 1.3f, 1.2f, 1.3f, 1.5f)
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("Top performers inside an index", fontWeight = FontWeight.SemiBold)
            Text(
                "Pick an index to see its best stocks today, with the change in futures OI (F&O stocks only).",
                fontSize = 10.sp, color = GRAY,
            )
            Box(Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = { menu = true }) {
                    val pr = s.idxPick?.let { valueOf(it) }
                    Text(
                        nameWithValue(
                            s.idxPick ?: "Choose index",
                            pr?.let { String.format(Locale.US, "%,.2f", it.last) },
                            if (pr != null && idxUp(pr)) GREEN else RED, 10.sp,
                        ),
                    )
                    Text("  ▾")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    INDEX_FILES.forEach { (name, _) ->
                        val iv = valueOf(name)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    nameWithValue(
                                        name,
                                        iv?.let { String.format(Locale.US, "%,.2f", it.last) },
                                        if (iv != null && idxUp(iv)) GREEN else RED, 10.sp,
                                    ),
                                )
                            },
                            onClick = { menu = false; expanded = false; onPick(name) },
                        )
                    }
                }
            }
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("% change", byPct) { byPct = true }
                Choice("Change (rupees)", !byPct) { byPct = false }
            }
            if (s.idxBusy) Text("Loading stocks ${s.idxDone} of ${s.idxTotal}…", fontSize = 11.sp, color = GRAY, modifier = Modifier.padding(top = 6.dp))
            if (s.idxError != null) Text("Unavailable: ${s.idxError}", color = RED, fontSize = 11.sp)
            if (rows.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                ColoredRow(
                    listOf("STOCK", "PRICE", "% CHG", "OI CHG %", "OI CHANGE"),
                    List(5) { Color.Unspecified }, w, true, Color(0x22808080),
                )
                shown.forEach { r ->
                    val o = oi[r.symbol]
                    val p = r.pct ?: 0.0
                    val c1 = arrowColor(p)
                    val c2 = if (o == null) GRAY else arrowColor(o.changeInOI)
                    ColoredRow(
                        listOf(
                            r.symbol,
                            f2(r.price),
                            "${arrow(p)} ${String.format(Locale.US, "%+.2f", p)}",
                            if (o == null) "-" else String.format(Locale.US, "%+.2f", o.pct),
                            if (o == null) "-" else String.format(Locale.US, "%+,.0f", o.changeInOI),
                        ),
                        listOf(Color.Unspecified, Color.Unspecified, c1, c2, c2), w,
                    )
                }
                if (rows.size > 5) {
                    OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(top = 8.dp)) {
                        Text(if (expanded) "Hide remaining ${rows.size - 5} ▴" else "Show remaining ${rows.size - 5} ▾")
                    }
                }
            }
            val noPrice = s.idxStocks.count { it.pct == null }
            if (noPrice > 0 && !s.idxBusy) Text("$noPrice stocks had no price data.", fontSize = 10.sp, color = GRAY)
            Text(
                "Before 9:15 the stock prices show the last session, because Yahoo has no pre-open prices. OI figures are for the futures contracts.",
                fontSize = 10.sp, color = GRAY, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}


// ------------------------------------------- live index ticker (shown on every tab)
private val TICKER_FIRST = listOf(
    "NIFTY 50", "NIFTY BANK", "NIFTY FINANCIAL SERVICES", "NIFTY MIDCAP SELECT", "NIFTY NEXT 50", "INDIA VIX",
)

private fun tickerRank(r: IndexRow): Int {
    val i = TICKER_FIRST.indexOf(r.name.uppercase())
    return if (i < 0) 999 else i
}

/** Every NSE index: live value in small brackets, name below. Green if above the day's opening value, red if below. */
@Composable
private fun IndexTicker(all: List<IndexRow>) {
    if (all.isEmpty()) return
    val ordered = all.sortedWith(compareBy<IndexRow>({ tickerRank(it) }, { it.name }))
    Row(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ordered.forEach { r ->
            val ref = if (r.open > 0.0) r.open else if (r.prevClose > 0.0) r.prevClose else r.last - r.change
            val up = r.last >= ref
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "(" + String.format(Locale.US, "%,.2f", r.last) + ")",
                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    color = if (up) GREEN else RED,
                )
                Text(r.name, fontSize = 8.sp, color = GRAY, maxLines = 1, softWrap = false)
            }
        }
    }
}


// ------------------------------------------ live value shown in brackets beside names
private fun indexFor(symbol: String, all: List<IndexRow>): IndexRow? {
    val key = when (symbol) {
        "NIFTY" -> "NIFTY 50"
        "BANKNIFTY" -> "NIFTY BANK"
        "FINNIFTY" -> "NIFTY FINANCIAL SERVICES"
        "MIDCPNIFTY" -> "NIFTY MIDCAP SELECT"
        "NIFTYNXT50" -> "NIFTY NEXT 50"
        else -> return null
    }
    return all.firstOrNull { it.name.equals(key, ignoreCase = true) }
}

/** True when the index is at or above its day's opening value (previous close before the market opens). */
private fun idxUp(r: IndexRow): Boolean {
    val ref = if (r.open > 0.0) r.open else if (r.prevClose > 0.0) r.prevClose else r.last - r.change
    return r.last >= ref
}

private fun nameWithValue(name: String, value: String?, color: Color, valueSize: TextUnit = 11.sp) = buildAnnotatedString {
    append(name)
    if (value != null) {
        append(" ")
        withStyle(SpanStyle(fontSize = valueSize, color = color, fontWeight = FontWeight.Normal)) { append("($value)") }
    }
}

/** Live value text and colour for an instrument: index value (green/red vs day open) or the underlying value. */
private fun liveOf(a: Analysis, all: List<IndexRow>): Pair<String, Color>? {
    val ix = indexFor(a.spec.symbol, all)
    if (ix != null) return Pair(String.format(Locale.US, "%,.2f", ix.last), if (idxUp(ix)) GREEN else RED)
    return if (a.spot > 0.0) Pair(String.format(Locale.US, "%,.2f", a.spot), GRAY) else null
}


// ------------------------------------------------------------------ AI tab
private val AI_FILES = listOf(
    "Analytics.kt", "MainActivity.kt", "MainViewModel.kt", "McxClient.kt",
    "Models.kt", "NseClient.kt", "Screener.kt", "Ai.kt",
)

private fun copyRequest(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Request", text))
    Toast.makeText(ctx, "Copied. Paste it into the AI app.", Toast.LENGTH_LONG).show()
}

private fun openApp(ctx: Context, pkg: String, fallbackUrl: String) {
    try {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    } catch (e: ActivityNotFoundException) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e2: Exception) {
            Toast.makeText(ctx, "Could not open the app. Open it yourself and paste.", Toast.LENGTH_LONG).show()
        }
    }
}

private fun openClaude(ctx: Context) = openApp(ctx, "com.anthropic.claude", "https://claude.ai/new")

private fun shareRequest(ctx: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(send, "Send the change request to").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
private fun AdminGate(ui: AiUi, onSetPin: (String, String) -> Unit, onUnlock: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("AI assistant  ·  admin only", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (!ui.hasPin) {
            Text("Set an admin PIN (4 to 8 digits). Only a person who knows it can open this tab.", fontSize = 13.sp)
            OutlinedTextField(
                value = pin, onValueChange = { pin = it.filter { c -> c.isDigit() }.take(8) }, label = { Text("New PIN") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = pin2, onValueChange = { pin2 = it.filter { c -> c.isDigit() }.take(8) }, label = { Text("Repeat PIN") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { onSetPin(pin, pin2) }) { Text("Save PIN and open") }
        } else {
            Text("Enter the admin PIN to open the AI tools.", fontSize = 13.sp)
            OutlinedTextField(
                value = pin, onValueChange = { pin = it.filter { c -> c.isDigit() }.take(8) }, label = { Text("PIN") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { onUnlock(pin); pin = "" }) { Text("Unlock") }
        }
        if (ui.pinMsg != null) Text(ui.pinMsg, color = RED, fontSize = 12.sp)
        Text(
            "This lock keeps other people who use your phone out of the AI tools. It is a convenience lock, not bank-level security. " +
                "If you forget the PIN, clear the app's data in Android settings.",
            fontSize = 11.sp, color = GRAY,
        )
    }
}

@Composable
private fun NoKeyCard() {
    val ctx = LocalContext.current
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("No key? Use a free AI app", fontWeight = FontWeight.SemiBold)
            Text(
                "Copies a ready-made review request (with links to your code on GitHub) and opens the app. Paste it there. " +
                    "Results appear in that app, not here.",
                fontSize = 11.sp, color = GRAY,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { copyRequest(ctx, appReviewPrompt()); openApp(ctx, "com.anthropic.claude", "https://claude.ai/new") }) { Text("Claude") }
                OutlinedButton(onClick = { copyRequest(ctx, appReviewPrompt()); openApp(ctx, "com.google.android.apps.bard", "https://gemini.google.com/app") }) { Text("Gemini") }
                OutlinedButton(onClick = { copyRequest(ctx, appReviewPrompt()); openApp(ctx, "com.openai.chatgpt", "https://chatgpt.com/") }) { Text("ChatGPT") }
            }
            OutlinedButton(onClick = { copyRequest(ctx, appSecondPrompt()) }) { Text("Copy second-opinion request") }
            Text(
                "For a second opinion: copy the first AI's answer, open a different AI app, paste this request, then paste the first answer under it.",
                fontSize = 10.sp, color = GRAY,
            )
        }
    }
}

@Composable
fun AiScreen(
    ui: AiUi,
    onSave: (AiConfig) -> Unit,
    onReview: (String) -> Unit,
    onSecond: () -> Unit,
    onSuggest: (String) -> Unit,
    onFix: (String) -> Unit,
    onToggle: (String) -> Unit,
    onClear: () -> Unit,
    onSaveFixed: () -> Unit,
    onSetPin: (String, String) -> Unit,
    onUnlock: (String) -> Unit,
    onLock: () -> Unit,
    onChat: (String, String) -> Unit,
    onClearChat: () -> Unit,
    onSaveGoals: (String) -> Unit,
    onAttach: (Boolean) -> Unit,
) {
    if (!ui.unlocked) {
        AdminGate(ui, onSetPin, onUnlock)
        return
    }
    var scope by rememberSaveable { mutableStateOf("ALL") }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var input by rememberSaveable { mutableStateOf("") }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("AI assistant  ·  admin", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                OutlinedButton(onClick = onLock) { Text("Lock") }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Assistant chat", mode == 0) { mode = 0 }
                Choice("Code review & ideas", mode == 1) { mode = 1 }
            }
        }
        if (mode == 1) item { NoKeyCard() }
        item { AiSetup(ui.config, onSave) }
        item {
            Column {
                Text("Which code to check (one file uses less of the free limit)", fontSize = 11.sp, color = GRAY)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Choice("All files", scope == "ALL") { scope = "ALL" }
                    AI_FILES.forEach { f -> Choice(f.removeSuffix(".kt"), scope == f) { scope = f } }
                }
            }
        }
        if (mode == 0) {
            item { GoalsCard(ui.goals, onSaveGoals) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Quick starts (tap one to fill the box, then edit it and send)", fontSize = 11.sp, color = GRAY)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CHAT_STARTS.forEach { (label, prompt) -> Choice(label, false) { input = prompt } }
                    }
                    OutlinedTextField(
                        value = input, onValueChange = { input = it },
                        label = { Text("Tell me your idea or question") },
                        singleLine = false, maxLines = 6, modifier = Modifier.fillMaxWidth(),
                    )
                    SwitchRow("Include my app code in the next message (uses more of the free limit)", ui.attachCode, onAttach)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onChat(input, scope); input = "" },
                            enabled = input.isNotBlank() && !ui.chatBusy,
                        ) { Text(if (ui.chatBusy) "Thinking…" else "Send") }
                        OutlinedButton(onClick = onClearChat, enabled = ui.chat.isNotEmpty() && !ui.chatBusy) { Text("Clear chat") }
                    }
                    if (ui.chatBusy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (ui.status.isNotEmpty()) Text(ui.status, fontSize = 11.sp, color = GRAY)
                    }
                    if (ui.chatError != null) Text(ui.chatError, fontSize = 12.sp, color = RED)
                }
            }
            val shown = ui.chat.reversed()
            itemsIndexed(shown) { i, m ->
                val note = shown.drop(i + 1).firstOrNull { it.role == "user" }?.text ?: ""
                ChatBubble(m, note)
            }
            if (ui.chat.isEmpty()) {
                item {
                    Text(
                        "Start with a quick start above, or type your own idea. I know every tab of the app, so ask about any of them. " +
                            "Newest replies appear first, right under the box.",
                        fontSize = 12.sp, color = GRAY,
                    )
                }
            }
        }
        if (mode == 1) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onReview(scope) }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) {
                    Text("1  Review the code (AI A)")
                }
                OutlinedButton(
                    onClick = onSecond, enabled = !ui.busy && ui.findings.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("2  Second opinion: compare with AI B") }
                OutlinedButton(onClick = { onSuggest(scope) }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) {
                    Text("3  Suggest improvements and new technology")
                }
            }
        }
        if (ui.busy) {
            item {
                Column {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(ui.status, fontSize = 11.sp, color = GRAY, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        if (ui.error != null) item { Text(ui.error, fontSize = 12.sp, color = RED) }
        if (ui.selected.isNotEmpty() || ui.saveNote != null) {
            item { ApprovalCard(ui, onClear, onSaveFixed) }
        }

        if (ui.findings.isNotEmpty()) {
            item {
                val agree = ui.verdicts.values.count { it.verdict == "agree" }
                val dis = ui.verdicts.values.count { it.verdict == "disagree" }
                Column {
                    Text("Findings from AI A (${ui.findings.size})", fontWeight = FontWeight.SemiBold)
                    Text("Tick the ones you want fixed, then approve.", fontSize = 11.sp, color = GRAY)
                    if (ui.verdicts.isNotEmpty()) {
                        Text(
                            "AI B agrees with $agree, disagrees with $dis, and found ${ui.missed.size} more. " +
                                "Problems both AIs agree on are the most likely to be real.",
                            fontSize = 11.sp, color = GRAY,
                        )
                    }
                }
            }
            items(ui.findings, key = { "A" + it.id }) { f ->
                FindingCard(f, ui.verdicts[f.id], ui.fixes[f.id], f.id in ui.fixBusy, f.id in ui.selected, { onToggle(f.id) }) { onFix(f.id) }
            }
        }
        if (ui.missed.isNotEmpty()) {
            item { Text("Extra problems found only by AI B (${ui.missed.size})", fontWeight = FontWeight.SemiBold) }
            items(ui.missed, key = { "B" + it.id }) { f ->
                FindingCard(f, null, ui.fixes[f.id], f.id in ui.fixBusy, f.id in ui.selected, { onToggle(f.id) }) { onFix(f.id) }
            }
        }
        if (ui.suggestions.isNotEmpty()) {
            item { Text("Suggestions for further development (${ui.suggestions.size})", fontWeight = FontWeight.SemiBold) }
            itemsIndexed(ui.suggestions) { i, sg ->
                val id = "S" + (i + 1)
                SuggestionCard(sg, id in ui.selected) { onToggle(id) }
            }
        }
        item {
            Text(
                "AI can be wrong, so treat every result as a second opinion, not proof. The code is read from your GitHub repository " +
                    "(main branch). Nothing is changed on GitHub or in this app by this screen. You decide what goes to an AI, " +
                    "and you upload the result yourself.",
                fontSize = 11.sp, color = GRAY,
            )
        }
        }
    }
}

@Composable
private fun ApprovalCard(ui: AiUi, onClear: () -> Unit, onSaveFixed: () -> Unit) {
    val ctx = LocalContext.current
    var approved by rememberSaveable { mutableStateOf(false) }
    val request = if (ui.selected.isEmpty()) "" else buildChangeRequest(ui)
    val fixable = ui.selected.count { ui.fixes[it]?.allOk == true }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Approval  ·  ${ui.selected.size} item(s) ticked", fontWeight = FontWeight.SemiBold)
            if (ui.selected.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { approved = true }) { Text("Approve") }
                    OutlinedButton(onClick = { approved = false; onClear() }) { Text("Clear ticks") }
                }
            }
            if (approved && ui.selected.isNotEmpty()) {
                Text("Approved. Choose where the code gets written:", fontSize = 12.sp)
                Text("A.  Send to an AI app (best for most changes)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { copyRequest(ctx, request); openClaude(ctx) }) { Text("Copy and open Claude") }
                    OutlinedButton(onClick = { copyRequest(ctx, request) }) { Text("Copy only") }
                    OutlinedButton(onClick = { shareRequest(ctx, request) }) { Text("Share…") }
                }
                Text(
                    "Paste the request in the AI app. It reads the latest files from GitHub and gives you finished files to upload.",
                    fontSize = 11.sp, color = GRAY,
                )
                Text("B.  Make the corrected file here (small fixes only)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                OutlinedButton(onClick = onSaveFixed, enabled = fixable > 0) {
                    Text("Save corrected file(s) to Downloads ($fixable ready)")
                }
                if (fixable == 0) {
                    Text(
                        "Needs a ticked finding with a prepared fix that matches the code exactly. Tap Prepare a fix on that finding first.",
                        fontSize = 11.sp, color = GRAY,
                    )
                }
                Text("Request preview", fontSize = 11.sp, color = GRAY)
                Text(
                    request.take(700) + if (request.length > 700) "…" else "",
                    fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                )
            }
            if (ui.saveNote != null) Text(ui.saveNote, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun AiSetup(cfg: AiConfig, onSave: (AiConfig) -> Unit) {
    val ctx = LocalContext.current
    var ck by remember(cfg) { mutableStateOf(cfg.claudeKey) }
    var gk by remember(cfg) { mutableStateOf(cfg.geminiKey) }
    var pa by remember(cfg) { mutableStateOf(cfg.providerA) }
    var ma by remember(cfg) { mutableStateOf(cfg.modelA) }
    var pb by remember(cfg) { mutableStateOf(cfg.providerB) }
    var mb by remember(cfg) { mutableStateOf(cfg.modelB) }
    var web by remember(cfg) { mutableStateOf(cfg.webSearch) }
    val readyA = keyOf(cfg, cfg.providerA).isNotBlank()
    val readyB = keyOf(cfg, cfg.providerB).isNotBlank()
    var open by rememberSaveable { mutableStateOf(!readyA) }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("AI settings (needs an API key)", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (!readyA) "No key saved for AI A (${cfg.providerA})"
                        else "AI A: ${cfg.modelA} ✓" + (if (readyB) "  ·  AI B: ${cfg.modelB} ✓" else "  ·  AI B: no key"),
                        fontSize = 11.sp, color = if (readyA) GREEN else RED,
                    )
                }
                OutlinedButton(onClick = { open = !open }) { Text(if (open) "Close" else "Edit") }
            }
            if (open) {
                Text("Free key: Google Gemini (no card needed).", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                OutlinedButton(onClick = {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Open Google AI Studio to get a free key") }
                OutlinedTextField(
                    value = gk, onValueChange = { gk = it }, label = { Text("Gemini API key (free)") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = ck, onValueChange = { ck = it }, label = { Text("Claude API key (paid, optional)") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                )
                Text("AI A (reviews, suggestions, fixes)", fontSize = 12.sp, color = GRAY)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Choice("Gemini (free)", pa == "gemini") { pa = "gemini" }
                    Choice("Claude (paid)", pa == "claude") { pa = "claude" }
                }
                OutlinedTextField(
                    value = ma, onValueChange = { ma = it }, label = { Text("AI A model name") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Text("AI B (second opinion)", fontSize = 12.sp, color = GRAY)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Choice("Gemini (free)", pb == "gemini") { pb = "gemini" }
                    Choice("Claude (paid)", pb == "claude") { pb = "claude" }
                }
                OutlinedTextField(
                    value = mb, onValueChange = { mb = it }, label = { Text("AI B model name") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                SwitchRow("Search the web for the latest technology (Claude only)", web) { web = it }
                Text(
                    "Keys stay on this phone. Free Gemini has daily and per-minute limits, and Google may use free-tier prompts to improve its products. " +
                        "Only your public code is sent. If a model name is rejected, check AI Studio for the current free model names. " +
                        "Claude keys cost money per use.",
                    fontSize = 10.sp, color = GRAY,
                )
                Button(onClick = {
                    onSave(
                        AiConfig(
                            claudeKey = ck.trim(), geminiKey = gk.trim(), providerA = pa, modelA = ma.trim(),
                            providerB = pb, modelB = mb.trim(), webSearch = web,
                        ),
                    )
                    open = false
                }) { Text("Save") }
            }
        }
    }
}

@Composable
private fun FindingCard(
    f: Finding, v: Verdict?, fix: FixPlan?, busy: Boolean,
    checked: Boolean, onCheck: () -> Unit, onFix: () -> Unit,
) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = { onCheck() })
                Pill(f.severity.uppercase(), when (f.severity) { "high" -> RED; "medium" -> AMBER; else -> GRAY })
                Spacer(Modifier.width(8.dp))
                Text(f.file, fontSize = 11.sp, color = GRAY)
            }
            Text(f.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
            Text(f.detail, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            if (f.suggestion.isNotBlank()) {
                Text("Suggested fix: ${f.suggestion}", fontSize = 12.sp, color = GRAY, modifier = Modifier.padding(top = 4.dp))
            }
            if (v != null) {
                val text = when (v.verdict) {
                    "agree" -> "AI B agrees ✓"
                    "disagree" -> "AI B disagrees ✗"
                    else -> "AI B is unsure ?"
                } + (if (v.reason.isNotBlank()) ": ${v.reason}" else "")
                val col = when (v.verdict) { "agree" -> GREEN; "disagree" -> RED; else -> AMBER }
                Text(text, fontSize = 12.sp, color = col, modifier = Modifier.padding(top = 4.dp))
            }
            OutlinedButton(onClick = onFix, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) {
                Text(if (busy) "Preparing fix…" else if (fix == null) "Prepare a fix (preview only)" else "Prepare again")
            }
            if (fix != null) FixPreview(fix)
        }
    }
}

@Composable
private fun FixPreview(p: FixPlan) {
    Column(Modifier.padding(top = 8.dp)) {
        if (p.explanation.isNotBlank()) Text(p.explanation, fontSize = 12.sp)
        p.checks.forEach { Text(it, fontSize = 11.sp, color = if (it.startsWith("✓")) GREEN else RED) }
        p.edits.forEach { e ->
            Text(
                "- " + e.old.take(240), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = RED,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text("+ " + e.new.take(240), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = GREEN)
        }
        Text(
            if (p.allOk) "This fix matches the code exactly. Tick the finding and approve to save the corrected file."
            else "This fix does not match the code exactly, so it cannot be saved here. Send it to an AI app instead.",
            fontSize = 11.sp, color = GRAY, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun SuggestionCard(sg: Suggestion, checked: Boolean, onCheck: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = { onCheck() })
                Text(sg.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Pill(
                    sg.effort.uppercase().ifBlank { "?" },
                    when (sg.effort.lowercase()) { "small" -> GREEN; "medium" -> AMBER; else -> RED },
                )
            }
            Text(sg.benefit, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            Text(sg.detail, fontSize = 12.sp, color = GRAY, modifier = Modifier.padding(top = 2.dp))
            if (sg.technology.isNotBlank()) {
                Text("Technology: ${sg.technology}", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}


// ------------------------------------------------------ OI heatmap and PCR gauge
private const val HEAT_PCR_BEAR = 0.80
private const val HEAT_PCR_BULL = 1.10

@Composable
private fun PcrGauge(rawPcr: Double?) {
    val pcr = rawPcr?.takeIf { it.isFinite() }
    Column {
        Text(
            if (pcr == null) "PCR: n/a"
            else "PCR " + String.format(Locale.US, "%.2f", pcr) + "  ·  " + when {
                pcr < HEAT_PCR_BEAR -> "more calls than puts (bearish tilt)"
                pcr > HEAT_PCR_BULL -> "more puts than calls (bullish tilt)"
                else -> "balanced (neutral)"
            },
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp),
        )
        Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(22.dp)) {
            val w = size.width
            val h = size.height * 0.55f
            fun x(v: Double): Float = (minOf(maxOf(v, 0.0), 2.0) / 2.0 * w).toFloat()
            drawRect(Color(0x55DC2626), Offset(0f, 0f), Size(x(HEAT_PCR_BEAR), h))
            drawRect(Color(0x55F59E0B), Offset(x(HEAT_PCR_BEAR), 0f), Size(x(HEAT_PCR_BULL) - x(HEAT_PCR_BEAR), h))
            drawRect(Color(0x5516A34A), Offset(x(HEAT_PCR_BULL), 0f), Size(w - x(HEAT_PCR_BULL), h))
            if (pcr != null) {
                drawRect(Color(0xFF6B7280), Offset(x(pcr) - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height))
            }
        }
        Text("0            0.8            1.1            2.0+", fontSize = 9.sp, color = GRAY)
    }
}

/** Put OI (green, left) against call OI (red, right) for the strikes around the current price. */
@Composable
private fun OiHeatmap(r: Analysis) {
    val rows = r.snapshot.rows.sortedBy { it.strike }
    if (rows.size < 3) return
    val mcx = r.spec.market == "MCX"
    if (!r.spot.isFinite()) return
    val atm = rows.indices.minByOrNull { kotlin.math.abs(rows[it].strike - r.spot) } ?: return
    val win = rows.subList(maxOf(0, atm - 8), minOf(rows.size, atm + 9))
    val maxOi = win.maxOf { maxOf(it.ce?.oi.fin(), it.pe?.oi.fin()) }.coerceAtLeast(1.0)
    val maxAdd = win.maxOf { maxOf(it.ce?.chgOi.fin(), it.pe?.chgOi.fin()) }.coerceAtLeast(1.0)
    val topCe = win.maxByOrNull { it.ce?.oi.fin() }?.strike
    val topPe = win.maxByOrNull { it.pe?.oi.fin() }?.strike
    val spotStrike = rows[atm].strike
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val rowH = 22.dp
    Column(Modifier.padding(top = 8.dp)) {
        Text("OI heatmap around the current price", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(
            "Left, green: put OI (support). Right, red: call OI (resistance). A strong colour means OI was added today; " +
                "a faint colour means it was reduced or unchanged. S and R mark the strongest levels.",
            fontSize = 10.sp, color = GRAY,
        )
        PcrGauge(r.stats.pcr)
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(rowH * win.size)) {
            val rh = rowH.toPx()
            val w = size.width
            val mid = w / 2
            val labelW = 76.dp.toPx()
            val half = mid - labelW / 2
            val pad = 3.dp.toPx()
            val normal = Paint().apply {
                color = textColor
                textSize = 10.sp.toPx()
                textAlign = Paint.Align.CENTER
                isAntiAlias = true
            }
            val bold = Paint(normal).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD }
            win.forEachIndexed { i, row ->
                val top = i * rh
                if (row.strike == spotStrike) drawRect(Color(0x22808080), Offset(0f, top), Size(w, rh))
                val peOi = row.pe?.oi.fin()
                val ceOi = row.ce?.oi.fin()
                val peLen = (peOi / maxOi * half).toFloat()
                val ceLen = (ceOi / maxOi * half).toFloat()
                val peHeat = (row.pe?.chgOi.fin().coerceAtLeast(0.0) / maxAdd).toFloat().coerceIn(0f, 1f)
                val ceHeat = (row.ce?.chgOi.fin().coerceAtLeast(0.0) / maxAdd).toFloat().coerceIn(0f, 1f)
                drawRect(
                    Color(0xFF16A34A).copy(alpha = 0.25f + 0.75f * peHeat),
                    Offset(mid - labelW / 2 - peLen, top + pad), Size(peLen, rh - 2 * pad),
                )
                drawRect(
                    Color(0xFFDC2626).copy(alpha = 0.25f + 0.75f * ceHeat),
                    Offset(mid + labelW / 2, top + pad), Size(ceLen, rh - 2 * pad),
                )
            }
            drawIntoCanvas { c ->
                val cv = c.nativeCanvas
                win.forEachIndexed { i, row ->
                    val txt = (if (row.strike == topPe) "S " else "") + f0(row.strike) + (if (row.strike == topCe) " R" else "")
                    cv.drawText(txt, mid, i * rh + rh / 2 + 4.dp.toPx(), if (row.strike == spotStrike) bold else normal)
                }
            }
        }
        Text(
            "Longest bar = " + (if (mcx) fmtInt(maxOi) else lakh(maxOi)) + (if (mcx) " lots" else "") +
                ".  Highlighted row = strike nearest the current price.",
            fontSize = 10.sp, color = GRAY,
        )
    }
}


// ------------------------------------------------------ what is driving the index
@Composable
private fun DriversCard(d: DriversUi, onLoad: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("What is driving the index today", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Top 5 companies by weight in Nifty 50 and Bank Nifty, with their move today and the index points each one added or took away.",
                        fontSize = 10.sp, color = GRAY,
                    )
                }
                Button(onClick = onLoad, enabled = !d.busy) {
                    Text(if (d.busy) "Loading…" else if (d.nifty == null && d.bank == null) "Load" else "Refresh")
                }
            }
            if (d.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Reading prices ${d.done} of ${d.total}. The first load also reads share counts, so it takes longer.", fontSize = 11.sp, color = GRAY)
            }
            if (d.error != null) Text("Unavailable: ${d.error}", fontSize = 12.sp, color = RED)
            d.nifty?.let { DriversTable(it) }
            d.bank?.let { DriversTable(it) }
            if (d.asOn.isNotEmpty()) Text("As on ${d.asOn}", fontSize = 10.sp, color = GRAY)
            Text(
                "Weights are estimated from price times free-float shares (Yahoo), so they can differ a little from NSE's official monthly weights. " +
                    "Points = the company's weight at yesterday's close times its % move times yesterday's index level. " +
                    "The check line compares all stocks' points with the real index move.",
                fontSize = 10.sp, color = GRAY,
            )
        }
    }
}

@Composable
private fun DriversTable(ix: IndexDrivers) {
    val move = ix.indexChange
    val w = listOf(1.8f, 1.1f, 1.1f, 1.2f)
    Column(Modifier.padding(top = 8.dp)) {
        Text(
            buildAnnotatedString {
                append(ix.name + "   ")
                if (move != null) {
                    withStyle(SpanStyle(color = arrowColor(move), fontSize = 12.sp)) {
                        append(arrow(move) + " " + String.format(Locale.US, "%+.1f", move) + " pts today")
                    }
                }
            },
            fontWeight = FontWeight.SemiBold,
        )
        ColoredRow(
            listOf("COMPANY", "WEIGHT %", "MOVE %", "POINTS"),
            List(4) { Color.Unspecified }, w, true, Color(0x22808080),
        )
        ix.top.forEach { d ->
            val pts = d.points
            ColoredRow(
                listOf(
                    d.symbol,
                    String.format(Locale.US, "%.2f", d.weight),
                    arrow(d.pct) + " " + String.format(Locale.US, "%+.2f", d.pct),
                    if (pts == null) "-" else String.format(Locale.US, "%+.1f", pts),
                ),
                listOf(Color.Unspecified, Color.Unspecified, arrowColor(d.pct), if (pts == null) GRAY else arrowColor(pts)),
                w,
            )
        }
        var line = "Top 5 = " + String.format(Locale.US, "%.1f", ix.top.sumOf { it.weight }) + "% of the index."
        val tp = ix.topPoints
        if (tp != null) line += " Together they moved it " + String.format(Locale.US, "%+.1f", tp) + " pts."
        val ap = ix.allPoints
        if (ap != null && move != null && move != 0.0) {
            line += " Check: all stocks add up to " + String.format(Locale.US, "%+.1f", ap) + " pts, " +
                String.format(Locale.US, "%.0f", ap / move * 100) + "% of the real move."
        }
        Text(line, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        if (ix.used < ix.total) {
            Text(
                "Only ${ix.used} of ${ix.total} stocks had data, so these weights may be off.",
                fontSize = 10.sp, color = AMBER,
            )
        }
    }
}


/** A safe number for drawing: missing, NaN or infinite values become 0. */
private fun Double?.fin(): Double = if (this != null && this.isFinite()) this else 0.0


// ------------------------------------------------------------------ OIH tab (daily OI history)
private val OIH_RANGES = listOf("MONTH" to "This month", "7D" to "7D", "15D" to "15D", "1M" to "1M", "2M" to "2M", "3M" to "3M")
private val OIH_BLUE = Color(0xFF2563EB)

private fun fmtUpdated(ms: Long): String =
    if (ms <= 0L) "never"
    else java.time.ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), IST)
        .format(java.time.format.DateTimeFormatter.ofPattern("dd-MMM HH:mm", Locale.ENGLISH)) + " IST"

@Composable
fun OihScreen(ui: OihUi, onRefresh: () -> Unit, onCheck: () -> Unit) {
    var sym by rememberSaveable { mutableStateOf("NIFTY") }
    var range by rememberSaveable { mutableStateOf("MONTH") }
    var showTable by rememberSaveable { mutableStateOf(false) }
    val today = ZonedDateTime.now(IST).toLocalDate()
    val start = oiRangeStart(range, today)
    val rows = (ui.series[sym] ?: emptyList()).filter { !it.date.isBefore(start) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("OI history  ·  NSE indices", fontWeight = FontWeight.SemiBold)
                    Text("Last updated: ${fmtUpdated(ui.updatedMs)}", fontSize = 11.sp, color = GRAY)
                }
                Button(onClick = onRefresh, enabled = !ui.busy) { Text(if (ui.busy) "Loading…" else "Refresh Now") }
            }
        }
        if (ui.busy) {
            item {
                Column {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Reading option chains ${ui.done} of ${ui.total}…", fontSize = 11.sp, color = GRAY, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        if (ui.error != null) item { Text("Could not read: ${ui.error}", fontSize = 11.sp, color = RED) }
        item { OihSummary(ui) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ui.symbols.forEach { s -> Choice(s, sym == s) { sym = s } }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OIH_RANGES.forEach { (k, label) -> Choice(label, range == k) { range = k } }
                }
            }
        }
        item { OihChartCard(sym, rows) }
        if (rows.isNotEmpty()) {
            item {
                OutlinedButton(onClick = { showTable = !showTable }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (showTable) "Hide daily table" else "Show daily table (${rows.size} days)")
                }
            }
            if (showTable) item { OihTable(rows) }
        }
        item {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("NSE history check", fontWeight = FontWeight.SemiBold)
                    Text(
                        "NSE publishes a daily file with the open interest of every contract. This button looks for it and shows what it " +
                            "contains, without saving anything. Until it is confirmed, history is built from your own refreshes.",
                        fontSize = 10.sp, color = GRAY,
                    )
                    OutlinedButton(onClick = onCheck, enabled = !ui.checking) {
                        Text(if (ui.checking) "Checking…" else "Check NSE history availability")
                    }
                    if (ui.check != null) Text(ui.check, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
        item {
            Text(
                "Saved on this phone in a small database, so it works offline. The current month and the two months before it are kept; " +
                    "older days are deleted automatically. One record is kept per day, index and expiry. It is updated at each refresh, so the " +
                    "last refresh of the day is what stays. OI is for the nearest expiry, in contracts as shown on the Dashboard. " +
                    "Automatic refresh follows your Settings. All times are IST. Not financial advice.",
                fontSize = 10.sp, color = GRAY,
            )
        }
    }
}

@Composable
private fun OihSummary(ui: OihUi) {
    val w = listOf(1.9f, 1.1f, 1.1f, 1.2f, 0.8f)
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("Latest saved OI  ·  all indices", fontWeight = FontWeight.SemiBold)
            Text("CE = calls, PE = puts, change = today's change in OI (lakh)", fontSize = 10.sp, color = GRAY)
            Spacer(Modifier.height(6.dp))
            ColoredRow(
                listOf("INDEX", "CE OI", "PE OI", "OI CHG", "PCR"),
                List(5) { Color.Unspecified }, w, true, Color(0x22808080),
            )
            ui.symbols.forEach { s ->
                val d = ui.latest[s]
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(
                        nameWithValue(s, d?.let { fmtDate(it.date) }, GRAY, 8.sp),
                        Modifier.weight(w[0]), fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Text(if (d == null) "-" else lakh(d.ceOi), Modifier.weight(w[1]), fontSize = 10.sp, textAlign = TextAlign.End, color = RED)
                    Text(if (d == null) "-" else lakh(d.peOi), Modifier.weight(w[2]), fontSize = 10.sp, textAlign = TextAlign.End, color = GREEN)
                    Text(
                        if (d == null) "-" else arrow(d.totalChg) + " " + lakhS(d.totalChg), Modifier.weight(w[3]),
                        fontSize = 10.sp, textAlign = TextAlign.End, color = if (d == null) GRAY else arrowColor(d.totalChg),
                    )
                    Text(if (d == null) "-" else f2(d.pcr), Modifier.weight(w[4]), fontSize = 10.sp, textAlign = TextAlign.End)
                }
            }
        }
    }
}

@Composable
private fun OihChartCard(sym: String, rows: List<OiDay>) {
    var sel by remember(rows) { mutableIntStateOf(rows.lastIndex.coerceAtLeast(0)) }
    val textArgb = MaterialTheme.colorScheme.onSurface.toArgb()
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("$sym  ·  daily open interest", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                Text("■ CE OI", fontSize = 11.sp, color = RED)
                Text("■ PE OI", fontSize = 11.sp, color = GREEN)
                Text("● PCR", fontSize = 11.sp, color = OIH_BLUE)
            }
            if (rows.isEmpty()) {
                Text(
                    "No saved data for $sym in this range yet. A record is saved at every refresh while the app runs on trading days, " +
                        "so the chart fills up day by day. Tap Refresh Now to save today's values.",
                    fontSize = 12.sp, color = GRAY, modifier = Modifier.padding(top = 8.dp),
                )
            } else {
                val n = rows.size
                val chartW = maxOf(320.dp, 26.dp * n)
                Box(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState())) {
                    Canvas(
                        Modifier.width(chartW).height(360.dp).pointerInput(n) {
                            detectTapGestures { off ->
                                sel = (off.x / (size.width.toFloat() / n)).toInt().coerceIn(0, n - 1)
                            }
                        },
                    ) {
                        val gw = size.width / n
                        val barW = gw * 0.34f
                        val y1 = 16.dp.toPx()
                        val h1 = 134.dp.toPx()
                        val base1 = y1 + h1
                        val top2 = base1 + 24.dp.toPx()
                        val h2 = 70.dp.toPx()
                        val base2 = top2 + h2
                        val top3 = base2 + 24.dp.toPx()
                        val h3 = 70.dp.toPx()
                        val axis = Color(0x66808080)
                        val picked = sel.coerceIn(0, n - 1)
                        drawRect(Color(0x22808080), Offset(picked * gw, 0f), Size(gw, size.height))

                        // panel 1: CE OI (red) and PE OI (green)
                        val maxOi = rows.maxOf { maxOf(it.ceOi.fin(), it.peOi.fin()) }.coerceAtLeast(1.0)
                        drawLine(axis, Offset(0f, base1), Offset(size.width, base1), 1.dp.toPx())
                        rows.forEachIndexed { i, r ->
                            val x0 = i * gw + gw / 2
                            val ch = (r.ceOi.fin() / maxOi * h1).toFloat()
                            val ph = (r.peOi.fin() / maxOi * h1).toFloat()
                            drawRect(RED, Offset(x0 - barW, base1 - ch), Size(barW, ch))
                            drawRect(GREEN, Offset(x0, base1 - ph), Size(barW, ph))
                        }

                        // panel 2: change in OI (up = added, down = reduced)
                        val mid2 = top2 + h2 / 2
                        val maxChg = rows.maxOf { maxOf(kotlin.math.abs(it.ceChg.fin()), kotlin.math.abs(it.peChg.fin())) }.coerceAtLeast(1.0)
                        drawLine(axis, Offset(0f, mid2), Offset(size.width, mid2), 1.dp.toPx())
                        rows.forEachIndexed { i, r ->
                            val x0 = i * gw + gw / 2
                            val ch = (r.ceChg.fin() / maxChg * (h2 / 2)).toFloat()
                            val ph = (r.peChg.fin() / maxChg * (h2 / 2)).toFloat()
                            drawRect(RED, Offset(x0 - barW, if (ch >= 0f) mid2 - ch else mid2), Size(barW, kotlin.math.abs(ch)))
                            drawRect(GREEN, Offset(x0, if (ph >= 0f) mid2 - ph else mid2), Size(barW, kotlin.math.abs(ph)))
                        }

                        // panel 3: PCR trend, grey line = 1.0
                        val pcrs = rows.map { r -> r.pcr?.takeIf { it.isFinite() } }
                        val vals = pcrs.filterNotNull()
                        if (vals.isNotEmpty()) {
                            val lo = minOf(vals.minOrNull() ?: 1.0, 1.0)
                            val hi = maxOf(vals.maxOrNull() ?: 1.0, 1.0)
                            val span = (hi - lo).coerceAtLeast(0.01)
                            fun py(v: Double): Float = (top3 + h3 - ((v - lo) / span * h3)).toFloat()
                            drawLine(axis, Offset(0f, py(1.0)), Offset(size.width, py(1.0)), 1.dp.toPx())
                            var prev: Offset? = null
                            pcrs.forEachIndexed { i, v ->
                                if (v == null) {
                                    prev = null
                                } else {
                                    val p = Offset(i * gw + gw / 2, py(v))
                                    val q = prev
                                    if (q != null) drawLine(OIH_BLUE, q, p, 2.dp.toPx())
                                    drawCircle(OIH_BLUE, 3.dp.toPx(), p)
                                    prev = p
                                }
                            }
                        }

                        drawIntoCanvas { c ->
                            val cv = c.nativeCanvas
                            val title = Paint().apply {
                                color = textArgb; textSize = 10.sp.toPx(); isAntiAlias = true
                                typeface = android.graphics.Typeface.DEFAULT_BOLD
                            }
                            val small = Paint().apply {
                                color = textArgb; textSize = 9.sp.toPx(); textAlign = Paint.Align.CENTER; isAntiAlias = true
                            }
                            cv.drawText("Open interest (red = calls, green = puts)", 4.dp.toPx(), 11.dp.toPx(), title)
                            cv.drawText("Change in OI (up = added, down = reduced)", 4.dp.toPx(), base1 + 16.dp.toPx(), title)
                            cv.drawText("PCR (grey line = 1.0)", 4.dp.toPx(), base2 + 16.dp.toPx(), title)
                            val step = maxOf(1, n / 10)
                            rows.forEachIndexed { i, r ->
                                if (i % step == 0 || i == n - 1) {
                                    val d = r.date
                                    val firstOfMonth = i == 0 || rows[i - 1].date.month != d.month
                                    val label = if (firstOfMonth) d.dayOfMonth.toString() + " " + d.month.name.take(3) else d.dayOfMonth.toString()
                                    cv.drawText(label, i * gw + gw / 2, top3 + h3 + 14.dp.toPx(), small)
                                }
                            }
                        }
                    }
                }
                val d = rows[sel.coerceIn(0, n - 1)]
                Text("Tap a day on the chart to see its numbers. Swipe sideways to scroll.", fontSize = 10.sp, color = GRAY, modifier = Modifier.padding(top = 4.dp))
                Text(fmtDate(d.date) + "  ·  expiry " + fmtDate(d.expiry), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                Text("CE OI ${lakh(d.ceOi)}  ·  PE OI ${lakh(d.peOi)}  ·  Total ${lakh(d.totalOi)}", fontSize = 12.sp)
                Text("OI change: CE ${lakhS(d.ceChg)}  ·  PE ${lakhS(d.peChg)}  ·  Total ${lakhS(d.totalChg)}  ·  PCR ${f2(d.pcr)}", fontSize = 12.sp)
                Text("Saved ${fmtUpdated(d.updatedMs)}", fontSize = 10.sp, color = GRAY)
            }
        }
    }
}

@Composable
private fun OihTable(rows: List<OiDay>) {
    val w = listOf(1.3f, 1f, 1f, 1f, 1.1f, 0.7f)
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            ColoredRow(
                listOf("DATE", "CE OI", "PE OI", "TOTAL", "OI CHG", "PCR"),
                List(6) { Color.Unspecified }, w, true, Color(0x22808080),
            )
            rows.reversed().forEach { d ->
                ColoredRow(
                    listOf(fmtDate(d.date), lakh(d.ceOi), lakh(d.peOi), lakh(d.totalOi), lakhS(d.totalChg), f2(d.pcr)),
                    listOf(Color.Unspecified, RED, GREEN, Color.Unspecified, arrowColor(d.totalChg), Color.Unspecified),
                    w,
                )
            }
        }
    }
}

// ------------------------------------------------------------------ AI assistant chat
private val CHAT_STARTS = listOf(
    "Ideas for every tab" to "Look at every tab of my app (Dashboard, Intraday, Sectors, Screener, OIH, AI, Settings) and suggest the 5 best improvements for my goals. Ask me one question if you need to know more.",
    "What to build next?" to "Given my goals, what should I build or improve next in this app, in priority order? Be honest about effort and about what free data can really support.",
    "Pre-trade checklist" to "Help me design a simple pre-trade checklist using what this app shows (OI, PCR, sector strength, news, risk). Ask me about my trading rules first.",
    "Use OI and PCR better" to "Explain in simple words how I should and should not use OI, PCR and max pain from this app when planning an intraday trade, and what mistakes beginners make.",
    "Check my idea" to "Here is my idea for the app: ",
    "Dashboard" to "Think about the Dashboard tab. What would make it clearer and more useful for my goals?",
    "Intraday" to "Think about the Intraday tab. What would make it clearer and more useful for my goals?",
    "Sectors" to "Think about the Sectors tab. What would make it clearer and more useful for my goals?",
    "Screener" to "Think about the Screener tab. Which filters matter most, which are noise, and what is missing for my goals?",
    "OIH" to "Think about the OIH tab (daily OI history). What should I look for in it, and what else should it show?",
    "Settings" to "Think about the Settings tab. What options would help me and what would be clutter?",
)

private fun cleanMd(t: String): String =
    t.replace("**", "").replace("__", "").lines().joinToString("\n") { l ->
        val s = l.trimStart()
        when {
            s.startsWith("* ") || s.startsWith("- ") -> "• " + s.drop(2)
            s.startsWith("#") -> s.trimStart('#').trim()
            else -> l
        }
    }

@Composable
private fun GoalsCard(goals: String, onSave: (String) -> Unit) {
    var text by remember(goals) { mutableStateOf(goals) }
    var open by rememberSaveable { mutableStateOf(goals.isBlank()) }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("My goals and notes", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (goals.isBlank()) "Tell the AI what you want to achieve. It reads this with every message."
                        else "Saved. The AI reads this with every message.",
                        fontSize = 10.sp, color = if (goals.isBlank()) RED else GREEN,
                    )
                }
                OutlinedButton(onClick = { open = !open }) { Text(if (open) "Close" else "Edit") }
            }
            if (open) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text("For example: stop losing money, max 3 trades a day, 1% risk per trade") },
                    singleLine = false, maxLines = 8, modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "This text is sent to the AI company (Google or Anthropic) together with your messages. " +
                        "Do not put account numbers or other personal details here.",
                    fontSize = 10.sp, color = GRAY,
                )
                Button(onClick = { onSave(text); open = false }) { Text("Save") }
            }
        }
    }
}

@Composable
private fun ChatBubble(m: ChatMsg, userNote: String) {
    val ctx = LocalContext.current
    val mine = m.role == "user"
    Card(
        Modifier.fillMaxWidth().padding(start = if (mine) 28.dp else 0.dp, end = if (mine) 0.dp else 28.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(if (mine) "You" else "AI assistant", fontSize = 10.sp, color = GRAY)
            SelectionContainer {
                Text(cleanMd(m.text), fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
            if (!mine) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { copyRequest(ctx, buildIdeaRequest(m.text, userNote)); openClaude(ctx) }) {
                        Text("Use as change request")
                    }
                }
            }
        }
    }
}
