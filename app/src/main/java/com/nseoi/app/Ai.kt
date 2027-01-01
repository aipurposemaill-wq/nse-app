package com.nseoi.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class AiConfig(
    val claudeKey: String = "",
    val geminiKey: String = "",
    val providerA: String = "gemini",
    val modelA: String = "gemini-3.5-flash",
    val providerB: String = "gemini",
    val modelB: String = "gemini-3.8-flash",
    val webSearch: Boolean = true,
)

fun keyOf(c: AiConfig, provider: String): String = if (provider == "claude") c.claudeKey else c.geminiKey

val AI_SOURCE_FILES = listOf(
    "Analytics.kt", "MainActivity.kt", "MainViewModel.kt", "McxClient.kt",
    "Models.kt", "NseClient.kt", "Screener.kt", "Ai.kt",
)

data class Finding(
    val id: String, val severity: String, val file: String,
    val title: String, val detail: String, val suggestion: String,
)

data class Verdict(val id: String, val verdict: String, val reason: String)

data class Suggestion(val title: String, val benefit: String, val effort: String, val detail: String, val technology: String)

data class FixEdit(val file: String, val old: String, val new: String)

data class FixPlan(val explanation: String, val edits: List<FixEdit>, val checks: List<String>, val allOk: Boolean)

data class AiUi(
    val config: AiConfig = AiConfig(),
    val busy: Boolean = false,
    val status: String = "",
    val error: String? = null,
    val findings: List<Finding> = emptyList(),
    val verdicts: Map<String, Verdict> = emptyMap(),
    val missed: List<Finding> = emptyList(),
    val suggestions: List<Suggestion> = emptyList(),
    val fixes: Map<String, FixPlan> = emptyMap(),
    val fixBusy: Set<String> = emptySet(),
    val scopeUsed: String = "",
    val selected: Set<String> = emptySet(),
    val saveNote: String? = null,
    val hasPin: Boolean = false,
    val unlocked: Boolean = false,
    val pinMsg: String? = null,
    val chat: List<ChatMsg> = emptyList(),
    val chatBusy: Boolean = false,
    val chatError: String? = null,
    val goals: String = "",
    val attachCode: Boolean = false,
)

const val REVIEW_SYSTEM = "You are a senior Android, Kotlin and Jetpack Compose engineer doing a careful code review. " +
    "The reader is not a programmer, so write titles and details in plain simple English. " +
    "Report only real problems you can point to in the code. Reply with JSON only, no other text."

const val SECOND_SYSTEM = "You are a second, independent senior Android and Kotlin engineer. You are checking another reviewer's findings " +
    "against the real source code, and looking for important problems that reviewer missed. Be sceptical and fair. " +
    "Write in plain simple English. Reply with JSON only, no other text."

const val SUGGEST_SYSTEM = "You are a senior product engineer and Android architect advising the owner of a trading-analytics app. " +
    "The owner is not a programmer, so use plain simple English. Reply with JSON only, no other text."

const val FIX_SYSTEM = "You are a careful senior Kotlin engineer. You make the smallest possible code change that fixes one problem " +
    "without breaking anything else. Reply with JSON only, no other text."

private const val APP_DESCRIPTION = "The app is a native Android app (Kotlin, Jetpack Compose, OkHttp). It shows NSE and MCX option-chain " +
    "analytics (open interest, PCR, support and resistance), index performance, and a stock screener that uses NSE, Yahoo Finance " +
    "and Google News data. It is built with GitHub Actions."

private fun sourceBlock(sources: Map<String, String>): String =
    sources.entries.joinToString("\n") { "=== FILE: " + it.key + " ===\n" + it.value + "\n" }

fun reviewPrompt(sources: Map<String, String>): String =
    APP_DESCRIPTION + "\n\nReview the Kotlin source below. Look for real defects: crashes, wrong calculations, parsing that will fail on " +
        "unexpected data, coroutine or threading mistakes, security problems, data-quality traps and user-interface bugs. " +
        "Do not report style preferences. Report at most 15 findings, most important first. Return ONLY this JSON:\n" +
        "{\"findings\":[{\"id\":\"F1\",\"severity\":\"high|medium|low\",\"file\":\"File.kt\",\"title\":\"short title\"," +
        "\"detail\":\"what is wrong and why it matters\",\"suggestion\":\"how to fix it in one or two sentences\"}]}\n\nSOURCE:\n" +
        sourceBlock(sources)

fun secondPrompt(sources: Map<String, String>, findingsJson: String): String =
    APP_DESCRIPTION + "\n\nAnother reviewer produced these findings:\n" + findingsJson +
        "\n\nCheck each finding against the source. Say agree, disagree or unsure with a short reason. Then list up to 8 important " +
        "problems the first reviewer missed. Return ONLY this JSON:\n" +
        "{\"verdicts\":[{\"id\":\"F1\",\"verdict\":\"agree|disagree|unsure\",\"reason\":\"short reason\"}]," +
        "\"missed\":[{\"id\":\"B1\",\"severity\":\"high|medium|low\",\"file\":\"File.kt\",\"title\":\"...\",\"detail\":\"...\",\"suggestion\":\"...\"}]}" +
        "\n\nSOURCE:\n" + sourceBlock(sources)

fun suggestPrompt(sources: Map<String, String>): String =
    APP_DESCRIPTION + "\n\nToday's date is " + java.time.LocalDate.now() + ". Read the source and suggest up to 10 concrete improvements that " +
        "would make the app more reliable, more useful for an option-chain and stock-screening user, easier to understand, or cheaper to run. " +
        "Where a newer technique, library or data source would clearly help, name it and say why. If you can search the web, use it to check " +
        "what is current. Be honest about effort. Return ONLY this JSON:\n" +
        "{\"suggestions\":[{\"title\":\"...\",\"benefit\":\"what the user gains\",\"effort\":\"small|medium|large\"," +
        "\"detail\":\"how it would work\",\"technology\":\"library, API or technique if any, else empty\"}]}\n\nSOURCE:\n" +
        sourceBlock(sources)

fun fixPrompt(f: Finding, file: String, content: String): String =
    "Fix this one problem with the smallest possible change.\nFile: " + file + "\nProblem: " + f.title + "\nDetail: " + f.detail +
        "\nIdea: " + f.suggestion + "\n\nReturn ONLY this JSON:\n" +
        "{\"explanation\":\"what the change does in plain English\",\"edits\":[{\"file\":\"" + file + "\"," +
        "\"old\":\"exact text copied from the source that appears exactly once\",\"new\":\"replacement text\"}]}\n" +
        "Rules: copy the old text exactly, including spaces. Make each old text long enough to be unique. " +
        "Do not change anything unrelated.\n\nSOURCE:\n=== FILE: " + file + " ===\n" + content

private fun jsonOf(text: String): JSONObject {
    val a = text.indexOf('{')
    val b = text.lastIndexOf('}')
    if (a < 0 || b <= a) throw IOException("The AI did not return data in the expected form. It said: " + text.take(150))
    return JSONObject(text.substring(a, b + 1))
}

private fun findingsFrom(arr: JSONArray?, prefix: String): List<Finding> {
    if (arr == null) return emptyList()
    val out = ArrayList<Finding>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val fallback = prefix + (i + 1)
        out.add(
            Finding(
                id = o.optString("id", fallback).ifBlank { fallback },
                severity = o.optString("severity", "low").lowercase(),
                file = o.optString("file", ""),
                title = o.optString("title", ""),
                detail = o.optString("detail", ""),
                suggestion = o.optString("suggestion", ""),
            ),
        )
    }
    return out
}

fun parseFindings(text: String): List<Finding> = findingsFrom(jsonOf(text).optJSONArray("findings"), "F")

fun parseSecond(text: String): Pair<Map<String, Verdict>, List<Finding>> {
    val j = jsonOf(text)
    val verdicts = LinkedHashMap<String, Verdict>()
    val arr = j.optJSONArray("verdicts")
    if (arr != null) {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "")
            if (id.isNotBlank()) verdicts[id] = Verdict(id, o.optString("verdict", "unsure").lowercase(), o.optString("reason", ""))
        }
    }
    return Pair(verdicts, findingsFrom(j.optJSONArray("missed"), "B"))
}

fun parseSuggestions(text: String): List<Suggestion> {
    val arr = jsonOf(text).optJSONArray("suggestions") ?: return emptyList()
    val out = ArrayList<Suggestion>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        out.add(
            Suggestion(
                o.optString("title", ""), o.optString("benefit", ""), o.optString("effort", ""),
                o.optString("detail", ""), o.optString("technology", ""),
            ),
        )
    }
    return out
}

private fun countOf(hay: String, needle: String): Int {
    if (needle.isEmpty()) return 0
    var c = 0
    var i = hay.indexOf(needle)
    while (i >= 0) {
        c++
        i = hay.indexOf(needle, i + needle.length)
    }
    return c
}

fun parseFix(text: String, sources: Map<String, String>): FixPlan {
    val j = jsonOf(text)
    val arr = j.optJSONArray("edits")
    val edits = ArrayList<FixEdit>()
    val checks = ArrayList<String>()
    var ok = true
    if (arr != null) {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val e = FixEdit(o.optString("file", ""), o.optString("old", ""), o.optString("new", ""))
            edits.add(e)
            val src = sources[e.file]
            val n = if (src == null) -1 else countOf(src, e.old)
            if (n == 1) {
                checks.add("✓ Edit " + (i + 1) + ": matches " + e.file + " exactly once")
            } else {
                ok = false
                checks.add(
                    if (n < 0) "✗ Edit " + (i + 1) + ": file " + e.file + " was not read"
                    else "✗ Edit " + (i + 1) + ": text found " + n + " times in " + e.file + " (must be exactly once)",
                )
            }
        }
    }
    if (edits.isEmpty()) {
        ok = false
        checks.add("✗ The AI proposed no edits")
    }
    return FixPlan(j.optString("explanation", ""), edits, checks, ok)
}

/** The AI service said it is busy or the free limit was reached. Worth trying again. */
class AiBusyException(message: String, val code: Int) : IOException(message)

private fun isBusyCode(code: Int) = code == 429 || code == 500 || code == 502 || code == 503 || code == 504 || code == 529

class AiClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(600, TimeUnit.SECONDS)
        .build()

    val files = AI_SOURCE_FILES
    private val base = "https://raw.githubusercontent.com/aipurposemaill-wq/nse-app/main/app/src/main/java/com/nseoi/app/"

    /** Reads the current source files from the public GitHub repository (main branch). */
    suspend fun fetchSources(names: List<String>): Map<String, String> = withContext(Dispatchers.IO) {
        val out = LinkedHashMap<String, String>()
        for (n in names) {
            val req = Request.Builder().url(base + n).header("User-Agent", "nse-app-ai").build()
            http.newCall(req).execute().use { r ->
                if (r.code == 200) {
                    out[n] = r.body?.string() ?: ""
                } else if (names.size == 1 || r.code != 404) {
                    throw IOException("Could not read $n from GitHub (HTTP ${r.code})")
                }
            }
        }
        if (out.isEmpty()) throw IOException("No source files could be read from GitHub")
        out
    }

    /**
     * Calls the AI. If the service is busy (503), over its limit (429) or briefly failing, waits and tries again,
     * then tries the fallback model (if given) the same way.
     */
    suspend fun call(
        cfg: AiConfig, provider: String, model: String, system: String, user: String, web: Boolean, maxTokens: Int = 12000,
        fallbackModel: String? = null, onStatus: (String) -> Unit = {},
    ): String {
        val models = listOfNotNull(model, fallbackModel?.takeIf { it.isNotBlank() && it != model })
        val waits = listOf(0L, 5_000L, 15_000L, 30_000L)
        var last: AiBusyException? = null
        for ((mi, m) in models.withIndex()) {
            for ((attempt, w) in waits.withIndex()) {
                if (w > 0) {
                    onStatus("$m is busy. Waiting " + (w / 1000) + " seconds, then trying again (try " + (attempt + 1) + " of " + waits.size + ")…")
                    delay(w)
                }
                try {
                    return if (provider == "claude") callClaude(cfg, m, system, user, web, maxTokens)
                    else callGemini(cfg, m, system, user, maxTokens)
                } catch (e: AiBusyException) {
                    last = e
                }
            }
            if (mi < models.size - 1) onStatus("$m stayed busy. Switching to " + models[mi + 1] + "…")
        }
        throw IOException(
            "The AI is busy right now (HTTP " + (last?.code ?: 0) + "). The app tried " + waits.size + " times with " +
                models.joinToString(" and ") + ". Please try again in a few minutes. " + (last?.message ?: ""),
        )
    }

    private suspend fun callGemini(cfg: AiConfig, model: String, system: String, user: String, maxTokens: Int): String =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put(
                    "contents",
                    JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))),
                )
                .put("generationConfig", JSONObject().put("maxOutputTokens", maxTokens).put("responseMimeType", "application/json"))
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent")
                .header("x-goog-api-key", cfg.geminiKey.trim())
                .header("content-type", "application/json")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { r ->
                val text = r.body?.string() ?: ""
                if (r.code != 200) {
                    val msg = try {
                        JSONObject(text).optJSONObject("error")?.optString("message")
                    } catch (e: Exception) {
                        null
                    }
                    val hint = if (r.code == 429) " The free limit was reached. Check one file at a time to use less of it." else ""
                    val full = "AI request failed (HTTP " + r.code + "): " + (msg ?: text.take(200)) + "." + hint
                    if (isBusyCode(r.code)) throw AiBusyException(full, r.code)
                    throw IOException(full)
                }
                val parts = JSONObject(text).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                    ?: throw IOException("Gemini returned no answer (it may have blocked the request)")
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    if (!p.optBoolean("thought", false)) sb.append(p.optString("text"))
                }
                sb.toString()
            }
        }

    /** Multi-turn chat with the AI. Retries when the service is busy and then tries the fallback model. */
    suspend fun chat(
        cfg: AiConfig, provider: String, model: String, system: String, history: List<ChatMsg>,
        fallbackModel: String? = null, onStatus: (String) -> Unit = {},
    ): String {
        val turns = mergeRoles(history)
        val models = listOfNotNull(model, fallbackModel?.takeIf { it.isNotBlank() && it != model })
        val waits = listOf(0L, 5_000L, 15_000L, 30_000L)
        var last: AiBusyException? = null
        for ((mi, m) in models.withIndex()) {
            for ((attempt, w) in waits.withIndex()) {
                if (w > 0) {
                    onStatus("$m is busy. Waiting " + (w / 1000) + " seconds, then trying again (try " + (attempt + 1) + " of " + waits.size + ")…")
                    delay(w)
                }
                try {
                    return if (provider == "claude") chatClaude(cfg, m, system, turns) else chatGemini(cfg, m, system, turns)
                } catch (e: AiBusyException) {
                    last = e
                }
            }
            if (mi < models.size - 1) onStatus("$m stayed busy. Switching to " + models[mi + 1] + "…")
        }
        throw IOException(
            "The AI is busy right now (HTTP " + (last?.code ?: 0) + "). Please try again in a few minutes. " + (last?.message ?: ""),
        )
    }

    private suspend fun chatGemini(cfg: AiConfig, model: String, system: String, turns: List<ChatMsg>): String =
        withContext(Dispatchers.IO) {
            val contents = JSONArray()
            turns.forEach { m ->
                contents.put(
                    JSONObject().put("role", if (m.role == "user") "user" else "model")
                        .put("parts", JSONArray().put(JSONObject().put("text", m.text))),
                )
            }
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
                .put("generationConfig", JSONObject().put("maxOutputTokens", 4000))
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent")
                .header("x-goog-api-key", cfg.geminiKey.trim())
                .header("content-type", "application/json")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { r ->
                val text = r.body?.string() ?: ""
                if (r.code != 200) {
                    val msg = try {
                        JSONObject(text).optJSONObject("error")?.optString("message")
                    } catch (e: Exception) {
                        null
                    }
                    val full = "AI request failed (HTTP " + r.code + "): " + (msg ?: text.take(200))
                    if (isBusyCode(r.code)) throw AiBusyException(full, r.code)
                    throw IOException(full)
                }
                val parts = JSONObject(text).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                    ?: throw IOException("Gemini returned no answer (it may have blocked the request)")
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    if (!p.optBoolean("thought", false)) sb.append(p.optString("text"))
                }
                sb.toString()
            }
        }

    private suspend fun chatClaude(cfg: AiConfig, model: String, system: String, turns: List<ChatMsg>): String =
        withContext(Dispatchers.IO) {
            val msgs = JSONArray()
            turns.forEach { m ->
                msgs.put(JSONObject().put("role", if (m.role == "user") "user" else "assistant").put("content", m.text))
            }
            val body = JSONObject().put("model", model).put("max_tokens", 4000).put("system", system).put("messages", msgs)
            if (cfg.webSearch) {
                body.put(
                    "tools",
                    JSONArray().put(JSONObject().put("type", "web_search_20250305").put("name", "web_search").put("max_uses", 3)),
                )
            }
            val req = Request.Builder()
                .url("https://api.anthropic.com/v1/messages")
                .header("x-api-key", cfg.claudeKey.trim())
                .header("anthropic-version", "2023-06-01")
                .header("content-type", "application/json")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { r ->
                val text = r.body?.string() ?: ""
                if (r.code != 200) {
                    val msg = try {
                        JSONObject(text).optJSONObject("error")?.optString("message")
                    } catch (e: Exception) {
                        null
                    }
                    val full = "AI request failed (HTTP " + r.code + "): " + (msg ?: text.take(200))
                    if (isBusyCode(r.code)) throw AiBusyException(full, r.code)
                    throw IOException(full)
                }
                val blocks = JSONObject(text).optJSONArray("content") ?: throw IOException("The AI reply had no content")
                val sb = StringBuilder()
                for (i in 0 until blocks.length()) {
                    val b = blocks.optJSONObject(i) ?: continue
                    if (b.optString("type") == "text") sb.append(b.optString("text"))
                }
                sb.toString()
            }
        }

    private suspend fun callClaude(cfg: AiConfig, model: String, system: String, user: String, web: Boolean, maxTokens: Int): String =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("model", model)
                .put("max_tokens", maxTokens)
                .put("system", system)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user)))
            if (web) {
                body.put(
                    "tools",
                    JSONArray().put(JSONObject().put("type", "web_search_20250305").put("name", "web_search").put("max_uses", 5)),
                )
            }
            val req = Request.Builder()
                .url("https://api.anthropic.com/v1/messages")
                .header("x-api-key", cfg.claudeKey.trim())
                .header("anthropic-version", "2023-06-01")
                .header("content-type", "application/json")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { r ->
                val text = r.body?.string() ?: ""
                if (r.code != 200) {
                    val msg = try {
                        JSONObject(text).optJSONObject("error")?.optString("message")
                    } catch (e: Exception) {
                        null
                    }
                    val full = "AI request failed (HTTP " + r.code + "): " + (msg ?: text.take(200))
                    if (isBusyCode(r.code)) throw AiBusyException(full, r.code)
                    throw IOException(full)
                }
                val blocks = JSONObject(text).optJSONArray("content") ?: throw IOException("The AI reply had no content")
                val sb = StringBuilder()
                for (i in 0 until blocks.length()) {
                    val b = blocks.optJSONObject(i) ?: continue
                    if (b.optString("type") == "text") sb.append(b.optString("text"))
                }
                sb.toString()
            }
        }
}


const val RAW_BASE = "https://raw.githubusercontent.com/aipurposemaill-wq/nse-app/main/app/src/main/java/com/nseoi/app/"

/** Applies the edits to the source. Returns null if any edit no longer matches exactly once. */
fun applyEdits(source: String, edits: List<FixEdit>): String? {
    var s = source
    for (e in edits) {
        if (countOf(s, e.old) != 1) return null
        s = s.replace(e.old, e.new)
    }
    return s
}

/** The text the owner pastes into Claude after approving items. */
fun buildChangeRequest(ui: AiUi): String {
    val sel = ui.selected
    val items = (ui.findings + ui.missed).filter { it.id in sel }
    val sugg = ui.suggestions.withIndex().filter { "S" + (it.index + 1) in sel }.map { it.value }
    val files = items.map { it.file }.filter { it.isNotBlank() }.distinct()
    val sb = StringBuilder()
    sb.append("I own an Android app (Kotlin, Jetpack Compose) called NSE Option Chain Analytics. ")
    sb.append("The code is in my public GitHub repository aipurposemaill-wq/nse-app, in the folder app/src/main/java/com/nseoi/app. ")
    sb.append("Please read the latest version of the files from GitHub first, then make the approved changes below.\n\n")
    if (files.isNotEmpty()) {
        sb.append("Files to read:\n")
        files.forEach { sb.append("- ").append(RAW_BASE).append(it).append("\n") }
        sb.append("\n")
    }
    if (items.isNotEmpty()) {
        sb.append("APPROVED FIXES (problems found by AI code review):\n")
        items.forEachIndexed { i, f ->
            sb.append(i + 1).append(". [").append(f.severity.uppercase()).append("] ").append(f.title)
            if (f.file.isNotBlank()) sb.append(" (").append(f.file).append(")")
            sb.append("\n   Problem: ").append(f.detail)
            if (f.suggestion.isNotBlank()) sb.append("\n   Suggested fix: ").append(f.suggestion)
            val v = ui.verdicts[f.id]
            if (v != null) sb.append("\n   Second AI opinion: ").append(v.verdict).append(if (v.reason.isNotBlank()) " - " + v.reason else "")
            sb.append("\n")
        }
        sb.append("\n")
    }
    if (sugg.isNotEmpty()) {
        sb.append("APPROVED NEW DEVELOPMENT (improvements I want added):\n")
        sugg.forEachIndexed { i, g ->
            sb.append(i + 1).append(". ").append(g.title).append(" (effort: ").append(g.effort).append(")")
            sb.append("\n   Benefit: ").append(g.benefit)
            sb.append("\n   How: ").append(g.detail)
            if (g.technology.isNotBlank()) sb.append("\n   Technology: ").append(g.technology)
            sb.append("\n")
        }
        sb.append("\n")
    }
    sb.append("RULES:\n")
    sb.append("- I am not a programmer. Give me complete corrected files that are ready to upload, only the files that change.\n")
    sb.append("- Keep every existing feature working. Make the smallest change that does the job.\n")
    sb.append("- Check that the code will compile (imports, names, types) before you give it to me.\n")
    sb.append("- Tell me in simple words what you changed, and which files to upload to the app folder on GitHub.\n")
    sb.append("- If any item looks wrong or risky, tell me instead of changing it.\n")
    return sb.toString()
}


private fun fileLinks(): String = AI_SOURCE_FILES.joinToString("\n") { "- " + RAW_BASE + it }

/** Prompt to paste into any AI chat app (no API key needed). */
fun appReviewPrompt(): String =
    APP_DESCRIPTION + "\n\nPlease open and read these files from my public GitHub repository:\n" + fileLinks() +
        "\n\nThen review them as a careful senior Android engineer. I am not a programmer, so use plain simple English.\n" +
        "1. Give a numbered list of real problems (crashes, wrong calculations, parsing that can fail, security, user-interface bugs). " +
        "For each: severity (high, medium or low), the file, what is wrong, why it matters, and how to fix it.\n" +
        "2. Then suggest up to 10 improvements for further development, including newer technology that would clearly help, " +
        "with the effort for each (small, medium or large).\n" +
        "If you cannot open the links, tell me and I will paste the files."

fun appSecondPrompt(): String =
    APP_DESCRIPTION + "\n\nI will paste another AI's code review at the bottom of this message. Please open and read these files " +
        "from my public GitHub repository:\n" + fileLinks() +
        "\n\nThen check each point of the other review against the real code. For each point say agree, disagree or unsure with a " +
        "short reason, in plain simple English. After that, list any important problems the other review missed. " +
        "If you cannot open the links, tell me.\n\nTHE OTHER AI'S REVIEW:\n"

// ------------------------------------------------------------ assistant chat
data class ChatMsg(val role: String, val text: String, val ts: Long)

/** Chat turns must alternate between user and AI, and start with the user. */
fun mergeRoles(history: List<ChatMsg>): List<ChatMsg> {
    val out = ArrayList<ChatMsg>()
    for (m in history) {
        if (m.text.isBlank()) continue
        val last = out.lastOrNull()
        if (last != null && last.role == m.role) {
            out[out.size - 1] = ChatMsg(last.role, last.text + "\n\n" + m.text, m.ts)
        } else {
            out.add(m)
        }
    }
    while (out.isNotEmpty() && out.first().role != "user") out.removeAt(0)
    return out
}

fun chatSystem(goals: String): String {
    val sb = StringBuilder()
    sb.append("You are the personal AI assistant inside the Android app NSE Option Chain Analytics, talking with its owner. ")
    sb.append("The owner is not a programmer. They are a retail trader and investor who has lost money for years and wants more discipline, ")
    sb.append("clearer checkpoints before trades, and an app that helps them decide better. Today's date is ").append(java.time.LocalDate.now()).append(".\n\n")
    sb.append("How to behave: be warm, direct and honest. Use plain simple English, short paragraphs and a few bullets. ")
    sb.append("Think about the owner's ideas properly: say what is good, what is weak, and what to do next. ")
    sb.append("Ask at most ONE clear follow-up question when you need to know more. Challenge weak assumptions politely. ")
    sb.append("Keep replies under about 250 words unless the owner asks for more.\n\n")
    sb.append("The app has these tabs:\n")
    sb.append("- Dashboard: NSE and MCX option-chain analytics for chosen instruments (indices, stocks, commodities): open interest, change in OI, PCR, max pain, ")
    sb.append("support and resistance, a bias label, an intraday OI change table, an OI heatmap and PCR gauge, strike table. Auto refresh.\n")
    sb.append("- Intraday: what is driving Nifty 50 and Bank Nifty today (top 5 companies by weight and the index points each added) and per-instrument intraday sections.\n")
    sb.append("- Sectors: sector index bar chart, all indices with live values, and top performers inside an index with futures OI change.\n")
    sb.append("- Screener: scans F&O stocks from the NSE OI list. Filters: fundamentals (P/E, ROE, debt, growth), technicals (RSI, MACD, 200-day average, 52-week high), ")
    sb.append("PCR, relative volume, sector strength, results dates, institutional holding, resistance, strength versus Nifty, Fibonacci, volume profile, VWAP, ")
    sb.append("fair value gaps, liquidity sweeps, an estimated order-flow reading, delivery percentage and this month's news mood. Presets, plus an OI spurts list.\n")
    sb.append("- OIH: daily OI history for NSE indices (CE OI, PE OI, change, PCR) saved on the phone, with date filters and interactive charts.\n")
    sb.append("- AI: this assistant, a code review by two AIs, improvement ideas, and an approval flow that sends approved changes to Claude. It is admin-only.\n")
    sb.append("- Settings: instruments, refresh interval, market-hours-only and expiry options.\n\n")
    sb.append("Rules you must follow:\n")
    sb.append("- You are not a financial advisor. Never tell the owner to buy or sell a specific security and never predict prices. ")
    sb.append("Help with process instead: risk limits, checklists, journaling, position sizing ideas, and how to read the app's data and its limits. ")
    sb.append("OI, PCR and max pain are indicators, not predictions.\n")
    sb.append("- The app's data comes from free unofficial sources (NSE, Yahoo Finance, Google News, MCX) that can be delayed or break. Say so when it matters.\n")
    sb.append("- When you suggest a new feature, say which tab it belongs to, what it would show, whether free data can support it, and the effort (small, medium or large).\n")
    sb.append("- If the owner wants something built, tell them to tap 'Use as change request' under your reply.\n")
    sb.append("- Do not invent features the app does not have. If you are unsure what the code does, say so; the owner can switch on 'Include my app code'.\n")
    if (goals.isNotBlank()) {
        sb.append("\nTHE OWNER'S GOALS AND NOTES:\n").append(goals.trim()).append("\n")
    }
    return sb.toString()
}

/** The app's source files as one block of text, for the AI to read. */
fun codeContext(sources: Map<String, String>): String =
    "\n\nTHE APP'S CURRENT CODE (read-only reference):\n" + sourceBlock(sources)

/** A change request built from one assistant reply, ready to paste into Claude. */
fun buildIdeaRequest(idea: String, userNote: String): String {
    val sb = StringBuilder()
    sb.append("I own an Android app (Kotlin, Jetpack Compose) called NSE Option Chain Analytics. ")
    sb.append("The code is in my public GitHub repository aipurposemaill-wq/nse-app, in the folder app/src/main/java/com/nseoi/app. ")
    sb.append("Please read the latest version of the files you need from GitHub first (for example ").append(RAW_BASE).append("MainActivity.kt), ")
    sb.append("then make the change below.\n\n")
    if (userNote.isNotBlank()) sb.append("MY OWN WORDS:\n").append(userNote.trim()).append("\n\n")
    sb.append("THE IDEA I WANT (from my AI assistant):\n").append(idea.trim()).append("\n\n")
    sb.append("RULES:\n")
    sb.append("- I am not a programmer. Give me complete corrected files that are ready to upload, only the files that change.\n")
    sb.append("- Keep every existing feature working. Make the smallest change that does the job.\n")
    sb.append("- Check that the code will compile (imports, names, types) before you give it to me.\n")
    sb.append("- Tell me in simple words what you changed, and which files to upload to the app folder on GitHub.\n")
    sb.append("- If any part looks wrong or risky, tell me instead of changing it, and tell me the safe way.\n")
    return sb.toString()
}
