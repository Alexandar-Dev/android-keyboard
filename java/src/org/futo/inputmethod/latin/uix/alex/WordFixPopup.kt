package org.futo.inputmethod.latin.uix.alex

// alex: tap na svajpovanu rec u tekstu -> spojena lista: swipe alternative (i lanac), pa FUTO predlozi
// iz trake, pa sivi original. Gore = prozorcic iznad reci (traka prazna dok je otvoren);
// Dole = ista lista preko trake predloga (Swipe meni -> "Gde da budu ponude").
// Polozaj reci daje aplikacija (CursorAnchorInfo); ako ga ne da, prozorcic stoji iznad trake.
// Tap na predlog zamenjuje rec (isto kao tap u traci), tap na sivi original samo zatvara.

import android.graphics.RectF
import android.view.View
import android.view.inputmethod.CursorAnchorInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.futo.inputmethod.latin.Dictionary
import org.futo.inputmethod.latin.uix.withCustomFont
import org.futo.inputmethod.latin.SuggestedWords
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import kotlin.math.roundToInt

object WordFixPopup {
    data class Data(val word: String, val alts: List<String>, val id: Long, val bottom: Boolean, val prev: String? = null, val next: String? = null,
                    val merges: Map<String, Pair<String?, String?>> = emptyMap())

    /** InputLogic: reci levo i desno od tapnute (samo ako ih deli jedan razmak), za spajanje "ne moj" -> "nemoj" */
    @JvmStatic var neighborBefore: String? = null
    @JvmStatic var neighborAfter: String? = null
    /** InputLogic: spoji (rec levo ili null, rec desno ili null, spojena rec) */
    @JvmStatic var onMergeHook: ((String?, String?, String) -> Unit)? = null

    /** polozaj reci u prozoru tastature (px) */
    data class Anchor(val left: Float, val top: Float, val bottom: Float)

    val data = mutableStateOf<Data?>(null)
    val anchor = mutableStateOf<Anchor?>(null)

    /** gde je prozorcic nacrtan (koordinate prozora) - LatinIME ga dodaje u oblast koja prima tap */
    @Volatile @JvmStatic var rect: android.graphics.Rect? = null

    @Volatile private var waitingAnchor = false

    /** "rec" (iznad reci), "ispod reci", "traka" (aplikacija ne javlja polozaj) - za log */
    @Volatile var shownAt: String = "?"

    @JvmStatic
    val isShown: Boolean get() = data.value != null

    /** rec za koju je lista sada otvorena, ili null */
    @JvmStatic
    fun currentWord(): String? = data.value?.word

    /** kursor je usao u [word]: prikazi prozorcic ako za tu rec postoje swipe alternative */
    @JvmStatic
    fun show(word: String): Boolean {
        // svajpovana rec: sta je swipe jos ponudio; ostale (otkucane, izabrane iz predloga): reci
        // iz recnika blizu po tasterima
        // (svajpovana: swipe alternative i slicne reci zajedno po oceni - komisija -> komšija, cela -> čeka)
        val swipeAlts = SwipeAlternatives.altsForTapped(word).let { sw ->
            if (sw.isEmpty()) DictCandidates.nearWords(word).take(4) else DictCandidates.mixWithSwipe(word, sw)
        }
        // na pocetak: ista rec sa drugim kvacicama (Oče -> Oće), pa drugi oblici iste reci
        // (biću -> biće); samo reci koje postoje u recniku i nisu retke
        // spajanje sa susednom recju ("ne moj" -> "nemoj", "kad god" ne - kadgod nije cesta)
        val merges = LinkedHashMap<String, Pair<String?, String?>>()
        neighborBefore?.let { b -> DictCandidates.merged(b, word)?.let { merges[it] = Pair(b, null) } }
        neighborAfter?.let { a -> DictCandidates.merged(word, a)?.let { merges[it] = Pair(null, a) } }
        val alts = (merges.keys.toList() + DictCandidates.diacriticVariants(word) + DictCandidates.otherForms(word) + swipeAlts)
            .filter { !it.equals(word, ignoreCase = true) }
            .distinctBy { it.lowercase() }
        if (alts.isEmpty()) {
            hide()
            return false
        }
        val cur = data.value
        val bottom = SpaceMenu.wordFixBottom
        val prev = SwipeAlternatives.prevForTapped(word)
        val next = SwipeAlternatives.redoForTapped(word)
        if (cur != null && cur.word == word && cur.alts == alts && cur.bottom == bottom && cur.prev == prev && cur.next == next && cur.merges == merges) return true
        anchor.value = null
        waitingAnchor = !bottom
        shownAt = if (bottom) "dole" else "?"
        data.value = Data(word, alts, System.nanoTime(), bottom, prev, next, merges)
        return true
    }

    /** InputLogic: skida vidljivo podvlacenje reci (pre svake izmene teksta) */
    @JvmStatic var onHideHook: Runnable? = null

    @JvmStatic
    fun hide() {
        try { onHideHook?.run() } catch (_: Exception) { }
        waitingAnchor = false
        if (data.value != null) data.value = null
        if (anchor.value != null) anchor.value = null
        rect = null
    }

    /** iz LatinIME.onUpdateCursorAnchorInfo: polozaj reci na ekranu -> u prozor tastature */
    @JvmStatic
    fun onCursorAnchor(info: CursorAnchorInfo, view: View?) {
        if (!waitingAnchor || data.value == null || view == null) return
        waitingAnchor = false
        var r: RectF? = null
        val cs = info.composingTextStart
        if (cs >= 0) info.getCharacterBounds(cs)?.let { r = RectF(it) }
        if (r == null) {
            val x = info.insertionMarkerHorizontal
            if (!x.isNaN()) r = RectF(x, info.insertionMarkerTop, x, info.insertionMarkerBottom)
        }
        val rr = r ?: return
        info.matrix.mapRect(rr)
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        anchor.value = Anchor(rr.left - loc[0], rr.top - loc[1], rr.bottom - loc[1])
    }

    /** FUTO predlozi iz trake za [d] (samo ako su za tu rec, bez duplikata i bez emodzija) */
    fun futoWords(d: Data, sw: SuggestedWords?): List<String> {
        if (sw == null || sw.isPrediction) return emptyList()
        val list = sw.mSuggestedWordInfoList
        val forThisWord = (sw.mTypedWordInfo?.mWord?.equals(d.word, ignoreCase = true) == true) ||
            list.any { it.mWord.equals(d.word, ignoreCase = true) }
        if (!forThisWord) return emptyList()
        val seen = HashSet<String>()
        seen.add(d.word.lowercase())
        d.alts.forEach { seen.add(it.lowercase()) }
        val out = ArrayList<String>()
        for (info in list) {
            if (info.kind == SuggestedWordInfo.KIND_EMOJI_SUGGESTION) continue
            val w = info.mWord ?: continue
            if (w.isBlank() || !seen.add(w.lowercase())) continue
            out.add(w)
            if (out.size >= 6) break
        }
        return out
    }

    fun pickInfo(word: String) = SuggestedWordInfo(
        word, "", SuggestedWordInfo.MAX_SCORE, SuggestedWordInfo.KIND_CORRECTION,
        Dictionary.DICTIONARY_USER_TYPED, SuggestedWordInfo.NOT_AN_INDEX,
        SuggestedWordInfo.NOT_A_CONFIDENCE
    )
}

/**
 * [keyboardTop] = gornja ivica tastature (UixManager.floatingPreeditPosition), tu pocinje traka.
 * [suggested] = sta FUTO trenutno ima u traci, [stripHeight] = visina trake.
 * [onPick] zameni rec (isto kao tap u traci), [onLog] upis u swipe log.
 */
@Composable
fun WordFixPopupView(
    keyboardTop: LayoutCoordinates?,
    suggested: SuggestedWords?,
    stripHeight: Dp,
    onPick: (String) -> Unit,
    onLog: (String) -> Unit
) {
    val d = WordFixPopup.data.value
    if (d == null || d.bottom) {
        // dole: lista je u samoj traci (WordFixStripLayer)
        WordFixPopup.rect = null
        return
    }
    val a = WordFixPopup.anchor.value
    var timedOut by remember(d.id) { mutableStateOf(false) }
    LaunchedEffect(d.id) {
        delay(200)
        timedOut = true
    }
    if (a == null && !timedOut) return

    val kbTop = keyboardTop?.takeIf { it.isAttached }?.positionInWindow()?.y ?: return
    val view = LocalView.current
    val density = LocalDensity.current
    val margin = with(density) { 8.dp.toPx() }
    var size by remember(d.id) { mutableStateOf(IntSize.Zero) }
    val rootW = view.width.toFloat()

    val futo = WordFixPopup.futoWords(d, suggested)
    val futoNow by rememberUpdatedState(futo)

    // polozaj: iznad reci, ako nema mesta - ispod reci, ako ne zna gde je rec - iznad trake
    var at = "traka"
    var px = margin
    var py = kbTop - size.height - margin
    if (a != null) {
        val x = (a.left - margin * 2).coerceIn(margin, (rootW - size.width - margin).coerceAtLeast(margin))
        val above = a.top - margin - size.height
        val below = a.bottom + margin
        if (above >= margin) {
            px = x; py = above; at = "rec"
        } else if (below + size.height <= kbTop - margin) {
            px = x; py = below; at = "ispod reci"
        }
    }
    WordFixPopup.shownAt = at
    LaunchedEffect(d.id) {
        delay(150) // posle merenja velicine i FUTO predloga, da u logu bude konacno
        val f = futoNow
        onLog("tap na rec: ${d.word} -> ponudjeno: ${d.alts.joinToString(", ")}" +
            (if (f.isNotEmpty()) " | futo: ${f.joinToString(", ")}" else "") +
            " (prozorcic: ${WordFixPopup.shownAt})")
    }

    DisposableEffect(d.id) {
        onDispose { WordFixPopup.rect = null; view.requestLayout() }
    }

    val onSurface = MaterialTheme.colorScheme.onSurface

    val positioned = Modifier
        .offset { IntOffset(px.roundToInt(), py.roundToInt()) }
        .onGloballyPositioned {
            size = it.size
            val b = it.boundsInWindow()
            val r = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.roundToInt(), b.bottom.roundToInt())
            if (r != WordFixPopup.rect) {
                WordFixPopup.rect = r
                view.post { view.requestLayout() }
            }
        }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = onSurface,
        shadowElevation = 8.dp,
        modifier = positioned
            .alpha(if (size == IntSize.Zero) 0f else 1f)
            .widthIn(max = with(density) { (rootW - 2 * margin).coerceAtLeast(200f).toDp() })
    ) {
        Row(
            Modifier.padding(4.dp).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) { WordFixItems(d, futo, onPick, onLog) }
    }
}

/**
 * Sloj u samoj traci predloga (UixManager ga crta preko trake, iste velicine):
 * Dole = spojena lista u traci; Gore = traka prazna dok je prozorcic otvoren.
 */
@Composable
fun WordFixStripLayer(
    modifier: Modifier,
    suggested: SuggestedWords?,
    onPick: (String) -> Unit,
    onLog: (String) -> Unit
) {
    val d = WordFixPopup.data.value ?: return
    val onSurface = MaterialTheme.colorScheme.onSurface
    val bg = org.futo.inputmethod.latin.uix.actionBarColor().let {
        // providna traka (gradijent/slika) -> neprovidna, da se FUTO predlozi ispod ne vide
        if (it.alpha < 1f) org.futo.inputmethod.latin.uix.LocalKeyboardScheme.current.keyboardSurface.copy(alpha = 1f) else it
    }
    // isto kao FUTO traka: linija od 1dp na vrhu (ActionSep), ispod predlozi
    if (!d.bottom) {
        androidx.compose.foundation.layout.Column(modifier) {
            org.futo.inputmethod.latin.uix.ActionSep()
            Surface(shape = RectangleShape, color = bg, modifier = Modifier.fillMaxWidth().weight(1f)) {}
        }
        return
    }
    val futo = WordFixPopup.futoWords(d, suggested)
    val futoNow by rememberUpdatedState(futo)
    LaunchedEffect(d.id) {
        WordFixPopup.shownAt = "dole"
        delay(150) // da stignu FUTO predlozi za tu rec
        val f = futoNow
        onLog("tap na rec: ${d.word} -> ponudjeno: ${d.alts.joinToString(", ")}" +
            (if (f.isNotEmpty()) " | futo: ${f.joinToString(", ")}" else "") + " (prozorcic: dole)")
    }
    androidx.compose.foundation.layout.Column(modifier) {
        org.futo.inputmethod.latin.uix.ActionSep()
        Surface(shape = RectangleShape, color = bg, contentColor = onSurface,
            modifier = Modifier.fillMaxWidth().weight(1f)) {
            Row(
                Modifier.fillMaxHeight().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) { WordFixItems(d, futo, onPick, onLog, strip = true) }
        }
    }
}

/**
 * spojena lista: swipe/lanac | FUTO | sivi original | undo/redo.
 * [strip] = u traci predloga: izgled kao FUTO traka (isti font, crte izmedju svih reci, bez plave).
 */
@Composable
private fun WordFixItems(
    d: WordFixPopup.Data,
    futo: List<String>,
    onPick: (String) -> Unit,
    onLog: (String) -> Unit,
    strip: Boolean = false
) {
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val onSurface = if (strip) org.futo.inputmethod.latin.uix.LocalKeyboardScheme.current.onSurface
        else MaterialTheme.colorScheme.onSurface
    val sepColor = if (strip) org.futo.inputmethod.latin.uix.LocalKeyboardScheme.current.outline.copy(alpha = 0.35f)
        else onSurface.copy(alpha = 0.25f)
    val stripStyle = org.futo.inputmethod.latin.uix.suggestionStylePrimary
        .copy(color = onSurface).withCustomFont()

    // jedan predlog: u traci kao FUTO (pun red visine, tekst u sredini), u prozorcicu dugme
    val item: @Composable (String, Boolean, Boolean, () -> Unit) -> Unit = { w, first, italic, click ->
        if (strip) {
            Box(
                Modifier.fillMaxHeight().clickable { click() }.padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    w,
                    style = if (italic) stripStyle.copy(fontStyle = FontStyle.Italic, color = onSurface.copy(alpha = 0.55f)) else stripStyle
                )
            }
        } else {
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (first) primary else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { click() }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    w, fontSize = 17.sp,
                    fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                    fontWeight = if (first) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        first -> onPrimary
                        italic -> onSurface.copy(alpha = 0.55f)
                        else -> onSurface
                    }
                )
            }
        }
    }
    val icon: @Composable (Int, String, () -> Unit) -> Unit = { res, desc, click ->
        Box(
            (if (strip) Modifier.fillMaxHeight() else Modifier.clip(RoundedCornerShape(9.dp)))
                .clickable { click() }
                .padding(horizontal = if (strip) 14.dp else 12.dp, vertical = if (strip) 0.dp else 10.dp),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(res),
                contentDescription = desc,
                tint = onSurface.copy(alpha = 0.8f),
                modifier = Modifier.size(22.dp)
            )
        }
    }
    val sep: @Composable () -> Unit = { if (strip) StripSep(sepColor) else Sep(sepColor) }

    val all = d.alts.map { it to true } + futo.map { it to false }
    all.forEachIndexed { i, (w, fromSwipe) ->
        if (strip) { if (i > 0) sep() }
        else if (i == d.alts.size && futo.isNotEmpty()) sep()
        item(w, i == 0 && !strip, false) {
            onLog("tap na rec izabrano: ${d.word} -> $w (mesto ${i + 1}, " +
                "${if (fromSwipe) "swipe" else "futo"}, prozorcic: ${WordFixPopup.shownAt})")
            WordFixPopup.hide()
            val m = d.merges[w]
            if (m != null) {
                // spajanje sa susednom recju: menja i rec levo/desno (ne ide kroz FUTO izbor predloga)
                try { WordFixPopup.onMergeHook?.invoke(m.first, m.second, w) } catch (_: Exception) { }
            } else {
                SwipeAlternatives.chainPick(d.word, w)
                onPick(w)
            }
        }
    }
    sep()
    // original: tap samo zatvara
    item(d.word, false, true) {
        onLog("tap na rec zatvoreno: ${d.word}")
        WordFixPopup.hide()
    }
    // undo: vrati rec koja je stajala pre poslednjeg izbora; redo: posle slucajnog undo-a
    val prev = d.prev
    val next = d.next
    if (prev != null || next != null) sep()
    if (prev != null) icon(org.futo.inputmethod.latin.R.drawable.undo, prev) {
        onLog("tap na rec vraceno: ${d.word} -> $prev (prozorcic: ${WordFixPopup.shownAt})")
        WordFixPopup.hide()
        SwipeAlternatives.undone(d.word, prev)
        onPick(prev)
    }
    if (next != null) icon(org.futo.inputmethod.latin.R.drawable.redo, next) {
        onLog("tap na rec redo: ${d.word} -> $next (prozorcic: ${WordFixPopup.shownAt})")
        WordFixPopup.hide()
        onPick(next)
    }
}

/** crta izmedju reci kao u FUTO traci (SuggestionSeparator) */
@Composable
private fun StripSep(color: androidx.compose.ui.graphics.Color) {
    Box(
        Modifier
            .fillMaxHeight(0.66f)
            .width(1.dp)
            .background(color)
    )
}

@Composable
private fun Sep(color: androidx.compose.ui.graphics.Color) {
    Box(
        Modifier
            .padding(horizontal = 3.dp)
            .width(1.dp)
            .height(22.dp)
            .background(color)
    )
}
