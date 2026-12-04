package org.futo.inputmethod.latin.uix.alex

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.futo.inputmethod.latin.uix.VOICE_AI_FIX
import org.futo.inputmethod.latin.uix.actions.aicheck.AiCheckApiKey
import org.futo.inputmethod.latin.uix.actions.aicheck.AiCheckClient
import org.futo.inputmethod.latin.uix.getSetting

// alex: AI ispravka diktata. Whisper na srpskom cesto pogresno cuje reci ("Ajel dobeli" -> "A jel dobra");
// Haiku iz smisla vrati sta je receno. Ako AI ne odgovori za 6 s ili padne, ostaje tekst od Whisper-a.
// Pomocnici: (1) reci kojih nema u nasem recniku idu AI-ju kao sumnjive; (2) ucenje: AI ispravka koju
// korisnik zadrzi (jos je u tekstu pri sledecem diktatu) ide u SwipePairs (<glas>); posle 2 puta se
// primenjuje sama, i bez AI-ja. Uci se samo par gde je bar jedna cuta rec van recnika (ne "o" -> "u").
object VoiceAiFix {
    private const val MODEL = "claude-haiku-5-5"
    private const val TIMEOUT_MS = 6000L
    private const val MAX_PAIR_WORDS = 3

    /** da li rec postoji u recniku (postavlja GeneralIME) */
    @Volatile var isKnownWord: ((String) -> Boolean)? = null

    // ispravke iz poslednjeg diktata, cekaju potvrdu (da su ostale u tekstu)
    private var pending: List<Pair<String, String>> = emptyList()

    private val WORD = Regex("[\\p{L}\\d'-]+")

    private fun norm(w: String) = w.lowercase().trim { !it.isLetterOrDigit() }

    private fun known(w: String): Boolean {
        val f = isKnownWord ?: return true
        if (w.any { it.isDigit() }) return true
        return try { f(w) || f(w.lowercase()) } catch (_: Exception) { true }
    }

    fun unknownWords(text: String): List<String> =
        WORD.findAll(text).map { it.value.trim('-', '\'') }.filter { it.length > 1 && !known(it) }.distinct().toList()

    private fun confirmPending(app: Context, before: String?) {
        val p = pending
        if (p.isEmpty() || before == null) return
        pending = emptyList()
        val b = before.lowercase()
        for ((heard, fixed) in p) {
            if (!b.contains(fixed.lowercase())) continue
            SwipePairs.learnVoice(app, heard, fixed)?.let { SwipeLog.event(app, true, "glas: $it") }
        }
    }

    private fun applyLearned(app: Context, text: String): String {
        var t = text
        for ((from, to) in SwipePairs.voicePairs(app)) {
            val pat = from.split(' ').joinToString("\\s+") { Regex.escape(it) }
            val r = Regex("(?i)(?<![\\p{L}\\d])$pat(?![\\p{L}\\d])")
            t = r.replace(t) { m ->
                if (m.value.first().isUpperCase()) to.replaceFirstChar { it.uppercaseChar() } else to
            }
        }
        if (t != text) SwipeLog.event(app, true, "glas: nauceno primenjeno \"$text\" -> \"$t\"")
        return t
    }

    /** parovi zamenjenih reci (cuto -> ispravljeno), do 3 reci, samo kad je u cutom bar jedna rec van recnika */
    private fun diffPairs(heard: String, fixed: String): List<Pair<String, String>> {
        val a = WORD.findAll(heard).map { it.value }.toList()
        val b = WORD.findAll(fixed).map { it.value.trim('-', '\'') }.toList()
        val an = a.map { norm(it) }; val bn = b.map { norm(it) }
        val n = a.size; val m = b.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
            dp[i][j] = if (an[i] == bn[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        val out = ArrayList<Pair<String, String>>()
        var i = 0; var j = 0
        while (i < n || j < m) {
            if (i < n && j < m && an[i] == bn[j]) { i++; j++; continue }
            val i0 = i; val j0 = j
            while ((i < n || j < m) && !(i < n && j < m && an[i] == bn[j])) {
                if (j >= m || (i < n && dp[i + 1][j] >= dp[i][j + 1])) i++ else j++
            }
            val h = a.subList(i0, i); val f = b.subList(j0, j)
            if (h.isNotEmpty() && f.isNotEmpty() && h.size <= MAX_PAIR_WORDS && f.size <= MAX_PAIR_WORDS
                && h.any { !known(it) }) {
                out.add(h.joinToString(" ") { norm(it) } to f.joinToString(" "))
            }
        }
        return out
    }

    suspend fun fix(ctx: Context, text0: String, before: String?, showPending: (String) -> Unit): String {
        val app = ctx.applicationContext
        if (text0.isBlank()) return text0
        try { confirmPending(app, before) } catch (_: Exception) {}
        val text = try { applyLearned(app, text0) } catch (_: Exception) { text0 }
        if (text.trim().split(Regex("\\s+")).size < 2) {
            SwipeLog.event(app, true, "glas: (jedna rec, bez AI) \"$text\""); return text
        }
        val on = try { ctx.getSetting(VOICE_AI_FIX) } catch (_: Exception) { false }
        if (!on) { SwipeLog.event(app, true, "glas: (AI iskljucen) \"$text\""); return text }
        val key = try { ctx.getSetting(AiCheckApiKey) } catch (_: Exception) { "" }
        if (key.isBlank()) { SwipeLog.event(app, true, "glas: (nema AI kljuca) \"$text\""); return text }
        val unknown = try { unknownWords(text) } catch (_: Exception) { emptyList() }
        try { showPending(text) } catch (_: Exception) {}
        val t0 = System.currentTimeMillis()
        val res = try {
            withTimeoutOrNull(TIMEOUT_MS) {
                withContext(Dispatchers.IO) {
                    AiCheckClient.fixDictation(key, MODEL, before?.takeLast(300), text, unknown.joinToString(", "))
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            SwipeLog.event(app, true, "glas: AI greska ${e.javaClass.simpleName}: ${e.message?.take(100)} | \"$text\"")
            return text
        }
        val ms = System.currentTimeMillis() - t0
        val unk = if (unknown.isEmpty()) "" else " [van recnika: ${unknown.joinToString(", ")}]"
        if (res.isNullOrBlank()) {
            SwipeLog.event(app, true, "glas: AI bez odgovora ($ms ms) | \"$text\"$unk")
            return text
        }
        val out = VoiceCleanup.toLatin(res)
        SwipeLog.event(app, true, if (out == text) "glas: AI bez promene ($ms ms) | \"$text\"$unk"
            else "glas: \"$text\" -> \"$out\" ($ms ms)$unk")
        pending = try { diffPairs(text, out) } catch (_: Exception) { emptyList() }
        return out
    }
}
