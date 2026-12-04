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
object VoiceAiFix {
    private const val MODEL = "claude-haiku-5-5"
    private const val TIMEOUT_MS = 6000L

    suspend fun fix(ctx: Context, text: String, before: String?, showPending: (String) -> Unit): String {
        val app = ctx.applicationContext
        if (text.isBlank()) return text
        if (text.trim().split(Regex("\\s+")).size < 2) {
            SwipeLog.event(app, true, "glas: (jedna rec, bez AI) \"$text\""); return text
        }
        val on = try { ctx.getSetting(VOICE_AI_FIX) } catch (_: Exception) { false }
        if (!on) { SwipeLog.event(app, true, "glas: (AI iskljucen) \"$text\""); return text }
        val key = try { ctx.getSetting(AiCheckApiKey) } catch (_: Exception) { "" }
        if (key.isBlank()) { SwipeLog.event(app, true, "glas: (nema AI kljuca) \"$text\""); return text }
        try { showPending(text) } catch (_: Exception) {}
        val t0 = System.currentTimeMillis()
        val res = try {
            withTimeoutOrNull(TIMEOUT_MS) {
                withContext(Dispatchers.IO) {
                    AiCheckClient.fixDictation(key, MODEL, before?.takeLast(300), text)
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            SwipeLog.event(app, true, "glas: AI greska ${e.javaClass.simpleName}: ${e.message?.take(100)} | \"$text\"")
            return text
        }
        val ms = System.currentTimeMillis() - t0
        if (res.isNullOrBlank()) {
            SwipeLog.event(app, true, "glas: AI bez odgovora ($ms ms) | \"$text\"")
            return text
        }
        val out = VoiceCleanup.toLatin(res)
        SwipeLog.event(app, true, if (out == text) "glas: AI bez promene ($ms ms) | \"$text\""
            else "glas: \"$text\" -> \"$out\" ($ms ms)")
        return out
    }
}
