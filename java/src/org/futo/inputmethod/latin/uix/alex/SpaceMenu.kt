package org.futo.inputmethod.latin.uix.alex

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.core.content.ContextCompat
import org.futo.inputmethod.latin.uix.PreferenceUtils
import org.futo.inputmethod.latin.uix.actions.ActionRegistry
import org.futo.inputmethod.latin.uix.actions.AllActionsMap

// alex: meni na razmaknici (drzi razmaknicu i povuci gore -> akcije preko cele tastature, krug sa 3 prstena prati prst,
// akcija se oznaci kad spoljni prsten predje preko nje, pusti = izvrsi; prst vracen na red sa razmaknicom = nista).
// Uz to: brz potez preko reda sa brojevima (ulevo brise rec, udesno Undo) i prozorcic na drzanje Entera (iskljucen).
// Preview: https://claude.ai/artifact/LbryjzZXavAkQ5am413y1v
object SpaceMenu {
    const val PREF_ENABLED = "alex_space_menu"
    const val PREF_LAYOUT = "alex_space_menu_layout"
    const val PREF_NUMBER_FLICK = "alex_number_flick"
    const val PREF_ENTER_POPUP = "alex_enter_popup"
    const val PREF_TWO_HAND = "alex_two_hand_swipe" // swipe sa dve ruke: bez prozorcica na drzanje slova
    const val PREF_SWIPE_BACKSPACE_LETTERS = "alex_swipe_backspace_letters" // backspace posle swipe-a: slovo po slovo
    const val PREF_WORD_FIX_POPUP = "alex_word_fix_popup" // tap na svajpovanu rec -> prozorcic sa alternativama
    const val PREF_WORD_FIX_CURSOR_END = "alex_word_fix_cursor_end" // tap na rec: kursor na kraj reci (iskljuceno = gde je tapnuto)
    const val PREF_WORD_FIX_UNDERLINE = "alex_word_fix_underline" // tap na rec: rec podvucena dok je lista otvorena
    const val PREF_WORD_FIX_BOTTOM = "alex_word_fix_bottom" // ponude za tapnutu rec: false = gore (prozorcic), true = dole (traka)
    const val DEFAULT_LAYOUT = "select_all,cut,copy,paste,clipboard_history|ai_check,ai_translate,emoji,voice_input,settings"
    const val MAX_PER_ROW = 5

    @JvmField @Volatile var enabled = true
    @JvmField @Volatile var numberFlick = true
    @JvmField @Volatile var enterPopup = false
    @JvmField @Volatile var twoHandSwipe = false
    @JvmField @Volatile var swipeBackspaceLetters = true
    @JvmField @Volatile var wordFixPopup = true
    @JvmField @Volatile var wordFixBottom = false
    @JvmField @Volatile var wordFixCursorEnd = true
    @JvmField @Volatile var wordFixUnderline = true

    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    private fun read(p: SharedPreferences) {
        enabled = p.getBoolean(PREF_ENABLED, true)
        numberFlick = p.getBoolean(PREF_NUMBER_FLICK, true)
        enterPopup = p.getBoolean(PREF_ENTER_POPUP, false)
        twoHandSwipe = p.getBoolean(PREF_TWO_HAND, false)
        swipeBackspaceLetters = p.getBoolean(PREF_SWIPE_BACKSPACE_LETTERS, true)
        wordFixPopup = p.getBoolean(PREF_WORD_FIX_POPUP, true)
        wordFixBottom = p.getBoolean(PREF_WORD_FIX_BOTTOM, false)
        wordFixCursorEnd = p.getBoolean(PREF_WORD_FIX_CURSOR_END, true)
        wordFixUnderline = p.getBoolean(PREF_WORD_FIX_UNDERLINE, true)
    }

    /** Ucita podesavanja i prati promene (poziva se iz LatinIMELegacy.onCreate). */
    private var prefs: SharedPreferences? = null
    private var unlockReceiver: android.content.BroadcastReceiver? = null

    @JvmStatic
    fun init(context: Context) {
        val p = PreferenceUtils.getDefaultSharedPreferences(context)
        read(p)
        if(listener == null) {
            listener = SharedPreferences.OnSharedPreferenceChangeListener { sp, _ -> read(sp) }
        }
        if(prefs !== p) {
            prefs?.unregisterOnSharedPreferenceChangeListener(listener)
            p.registerOnSharedPreferenceChangeListener(listener)
            prefs = p
        }
        // pokrenuta pre prvog otkljucavanja (posle restarta telefona): tada se cita prazna zasticena
        // memorija -> posle otkljucavanja procitati prava podesavanja (inace npr. Dole ostaje Gore)
        val um = context.getSystemService(Context.USER_SERVICE) as android.os.UserManager
        if(!um.isUserUnlocked && unlockReceiver == null) {
            val app = context.applicationContext
            unlockReceiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context, i: android.content.Intent) {
                    try { app.unregisterReceiver(this) } catch (_: Exception) { }
                    unlockReceiver = null
                    init(app)
                }
            }
            app.registerReceiver(unlockReceiver, android.content.IntentFilter(android.content.Intent.ACTION_USER_UNLOCKED))
        }
    }

    fun rows(context: Context): List<List<String>> =
        parse(PreferenceUtils.getDefaultSharedPreferences(context).getString(PREF_LAYOUT, DEFAULT_LAYOUT) ?: DEFAULT_LAYOUT)

    fun parse(s: String): List<List<String>> {
        val parts = s.split("|").map { r -> r.split(",").map { it.trim() }.filter { it in AllActionsMap }.take(MAX_PER_ROW) }
        return listOf(parts.getOrElse(0) { emptyList() }, parts.getOrElse(1) { emptyList() })
    }

    fun save(context: Context, rows: List<List<String>>) {
        PreferenceUtils.getDefaultSharedPreferences(context).edit()
            .putString(PREF_LAYOUT, rows.joinToString("|") { it.take(MAX_PER_ROW).joinToString(",") }).apply()
    }

    // kratka imena za meni (FUTO imena su dugacka: "Cut to Clipboard"...)
    private val SHORT = mapOf(
        "select_all" to "Select", "cut" to "Cut", "copy" to "Copy", "paste" to "Paste",
        "clipboard_history" to "Clipboard", "ai_check" to "AI", "ai_quick_check" to "AI",
        "ai_translate" to "EN", "emoji" to "Emoji", "voice_input" to "Voice", "system_voice_input" to "Voice",
        "settings" to "Settings", "undo" to "Undo", "redo" to "Redo", "alex_incognito" to "Incognito",
        "themes" to "Themes", "switch_language" to "Language", "text_edit" to "Edit",
        "keyboard_modes" to "Modes", "font_typer" to "Fonts", "up" to "Up", "down" to "Down",
        "left" to "Left", "right" to "Right",
    )

    fun shortLabel(id: String, full: String): String = SHORT[id] ?: full.split(" ").first()

    @JvmStatic
    fun actionCode(id: String): Int = try { ActionRegistry.parseAction(id) } catch(e: Exception) { -1 }
}

/** Crta meni preko MainKeyboardView i bira akciju. */
class SpaceMenuOverlay(private val view: View) {
    private class Item(val id: String, val icon: Drawable?, val label: String, var cx: Float = 0f, var cy: Float = 0f)

    private var items: List<Item> = emptyList()
    private var active = false
    private var fx = 0f
    private var fy = 0f
    private var selected = -1

    private val dp = view.resources.displayMetrics.density
    private val bgPaint = Paint().apply { color = Color.argb(245, 30, 26, 48) }
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0xE9, 0xE4, 0xFF) }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 10f * view.resources.displayMetrics.scaledDensity
    }

    private val fg = Color.rgb(0xF1, 0xEF, 0xFA)
    private val fgSel = Color.rgb(0x2A, 0x1F, 0x5C)

    fun isActive() = active

    fun start(x: Float, y: Float) {
        val ctx = view.context
        val rows = SpaceMenu.rows(ctx).filter { it.isNotEmpty() }
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val rowY = if(rows.size == 1) listOf(h / 2 - 30 * dp) else listOf(h / 2 - 78 * dp, h / 2 + 12 * dp)
        val list = ArrayList<Item>()
        rows.forEachIndexed { ri, row ->
            val n = row.size
            val sp = when { n >= 5 -> 0.92f / n; n == 4 -> 0.22f; n == 3 -> 0.28f; n == 2 -> 0.34f; else -> 0f }
            row.forEachIndexed { j, id ->
                val a = AllActionsMap[id] ?: return@forEachIndexed
                val d = try { ContextCompat.getDrawable(ctx, a.icon)?.mutate() } catch(e: Exception) { null }
                val label = SpaceMenu.shortLabel(id, try { ctx.getString(a.name) } catch(e: Exception) { id })
                list.add(Item(id, d, label, w * (0.5f + (j - (n - 1) / 2f) * sp), rowY[ri]))
            }
        }
        items = list
        selected = -1
        active = true
        move(x, y)
    }

    private fun ringRadius() = view.width * 0.35f / 2f

    fun move(x: Float, y: Float) {
        if(!active) return
        fx = x; fy = y
        var best = -1
        var bd = Float.MAX_VALUE
        items.forEachIndexed { i, it ->
            val d = Math.hypot((it.cx - x).toDouble(), (it.cy - y).toDouble()).toFloat()
            if(d < bd) { bd = d; best = i }
        }
        val dole = y > view.height - 48 * dp
        val nov = if(!dole && best >= 0 && bd < ringRadius() + 15 * dp) best else -1
        if(nov != selected) {
            selected = nov
            if(nov >= 0) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        view.invalidate()
    }

    /** Zatvori meni; vraca id akcije koju treba izvrsiti ili null. */
    fun end(cancel: Boolean): String? {
        if(!active) return null
        active = false
        val r = if(!cancel && selected >= 0) items[selected].id else null
        selected = -1
        view.invalidate()
        return r
    }

    fun draw(canvas: Canvas) {
        if(!active) return
        canvas.drawRect(0f, 0f, view.width.toFloat(), view.height.toFloat(), bgPaint)

        // krug sa 3 prstena ispod ikonica (kao Fleksy): sredina, srednji i spoljni prsten
        val r = ringRadius()
        ringPaint.shader = RadialGradient(fx, fy, r,
            intArrayOf(0xEB352B5E.toInt(), 0xEB352B5E.toInt(), 0xEB686080.toInt(), 0xEB686080.toInt(), 0xEBAAA6C0.toInt(), 0xEBAAA6C0.toInt()),
            floatArrayOf(0f, 0.5f, 0.5f, 0.75f, 0.75f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(fx, fy, r, ringPaint)

        val iconSize = (26 * dp).toInt()
        items.forEachIndexed { i, it ->
            val sel = i == selected
            if(sel) canvas.drawCircle(it.cx, it.cy, 32 * dp, selPaint)
            val col = if(sel) fgSel else fg
            it.icon?.let { d ->
                d.setTint(col)
                val l = (it.cx - iconSize / 2).toInt()
                val t = (it.cy - iconSize / 2 - 7 * dp).toInt()
                d.setBounds(l, t, l + iconSize, t + iconSize)
                d.draw(canvas)
            }
            textPaint.color = if(sel) col else Color.argb(190, Color.red(col), Color.green(col), Color.blue(col))
            canvas.drawText(ellipsize(it.label), it.cx, it.cy + 17 * dp, textPaint)
        }
    }

    private fun ellipsize(s: String): String {
        val max = view.width / 5.5f
        if(textPaint.measureText(s) <= max) return s
        var t = s
        while(t.length > 1 && textPaint.measureText("$t…") > max) t = t.dropLast(1)
        return "$t…"
    }
}
