package org.futo.inputmethod.latin.uix.alex

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import org.futo.inputmethod.latin.R

// alex: diktat koji je zavrsen posle zatvaranja tastature (npr. skrol u chat aplikaciji sakrije tastaturu).
// Tekst ide u clipboard i upise se sam kad se tastatura vrati u istu aplikaciju (do 3 min).
object PendingDictation {
    private const val MAX_AGE_MS = 3 * 60 * 1000L

    private var text: String? = null
    private var pkg: String? = null
    private var time = 0L

    @Synchronized
    fun save(ctx: Context, value: String, packageName: String?) {
        if (value.isBlank()) return
        text = value; pkg = packageName; time = System.currentTimeMillis()
        val app = ctx.applicationContext
        try {
            val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("dictation", value))
        } catch (_: Exception) {}
        try { Toast.makeText(app, R.string.alex_voice_saved, Toast.LENGTH_LONG).show() } catch (_: Exception) {}
        SwipeLog.event(app, true, "glas: tastatura zatvorena, sacuvano \"$value\" ($packageName)")
    }

    /** tekst za upis ako je polje u istoj aplikaciji i nije lozinka; posle toga se brise */
    @Synchronized
    fun take(editorInfo: EditorInfo?): String? {
        val t = text ?: return null
        if (System.currentTimeMillis() - time > MAX_AGE_MS) { text = null; return null }
        val ei = editorInfo ?: return null
        if (pkg != null && ei.packageName != pkg) return null
        val type = ei.inputType
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return null
        val variation = type and InputType.TYPE_MASK_VARIATION
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
            || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) return null
        text = null
        return t
    }
}
