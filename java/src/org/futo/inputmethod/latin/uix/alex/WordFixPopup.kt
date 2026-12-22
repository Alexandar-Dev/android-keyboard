package org.futo.inputmethod.latin.uix.alex

// alex: tap na svajpovanu rec u tekstu -> prozorcic iznad reci sa onim sto je swipe jos ponudio.
// Polozaj reci daje aplikacija (CursorAnchorInfo); ako ga ne da, prozorcic stoji iznad trake.
// Tap na predlog zamenjuje rec (isto kao tap u traci), tap na sivi original samo zatvara.

import android.graphics.RectF
import android.view.View
import android.view.inputmethod.CursorAnchorInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.futo.inputmethod.latin.Dictionary
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import kotlin.math.roundToInt

object WordFixPopup {
    data class Data(val word: String, val alts: List<String>, val id: Long)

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

    /** kursor je usao u [word]: prikazi prozorcic ako za tu rec postoje swipe alternative */
    @JvmStatic
    fun show(word: String): Boolean {
        val alts = SwipeAlternatives.altsForTapped(word)
        if (alts.isEmpty()) {
            hide()
            return false
        }
        val cur = data.value
        if (cur != null && cur.word == word && cur.alts == alts) return true
        anchor.value = null
        waitingAnchor = true
        shownAt = "?"
        data.value = Data(word, alts, System.nanoTime())
        return true
    }

    @JvmStatic
    fun hide() {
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

    fun pickInfo(word: String) = SuggestedWordInfo(
        word, "", SuggestedWordInfo.MAX_SCORE, SuggestedWordInfo.KIND_CORRECTION,
        Dictionary.DICTIONARY_USER_TYPED, SuggestedWordInfo.NOT_AN_INDEX,
        SuggestedWordInfo.NOT_A_CONFIDENCE
    )
}

/**
 * [keyboardTop] = gornja ivica tastature (UixManager.floatingPreeditPosition).
 * [onPick] zameni rec (isto kao tap u traci), [onLog] upis u swipe log.
 */
@Composable
fun WordFixPopupView(keyboardTop: LayoutCoordinates?, onPick: (String) -> Unit, onLog: (String) -> Unit) {
    val d = WordFixPopup.data.value
    if (d == null) {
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

    // polozaj: iznad reci; ako nema mesta gore - ispod reci; ako ne zna gde je rec - iznad trake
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
        delay(100) // posle merenja velicine, da u logu bude konacan polozaj
        onLog("tap na rec: ${d.word} -> ponudjeno: ${d.alts.joinToString(", ")} (prozorcic: ${WordFixPopup.shownAt})")
    }

    DisposableEffect(d.id) {
        onDispose { WordFixPopup.rect = null; view.requestLayout() }
    }

    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val onSurface = MaterialTheme.colorScheme.onSurface

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = onSurface,
        shadowElevation = 8.dp,
        modifier = Modifier
            .offset { IntOffset(px.roundToInt(), py.roundToInt()) }
            .alpha(if (size == IntSize.Zero) 0f else 1f)
            .widthIn(max = with(density) { (rootW - 2 * margin).coerceAtLeast(200f).toDp() })
            .onGloballyPositioned {
                size = it.size
                val b = it.boundsInWindow()
                val r = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.roundToInt(), b.bottom.roundToInt())
                if (r != WordFixPopup.rect) {
                    WordFixPopup.rect = r
                    view.post { view.requestLayout() }
                }
            }
    ) {
        Row(
            Modifier.padding(4.dp).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            d.alts.forEachIndexed { i, w ->
                Box(
                    Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (i == 0) primary else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable {
                            onLog("tap na rec izabrano: ${d.word} -> $w (mesto ${i + 1}, prozorcic: ${WordFixPopup.shownAt})")
                            WordFixPopup.hide()
                            SwipeAlternatives.chainPick(d.word, w)
                            onPick(w)
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        w, fontSize = 17.sp,
                        fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (i == 0) onPrimary else onSurface
                    )
                }
            }
            // original: tap samo zatvara
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .clickable {
                        onLog("tap na rec zatvoreno: ${d.word}")
                        WordFixPopup.hide()
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(d.word, fontSize = 17.sp, fontStyle = FontStyle.Italic, color = onSurface.copy(alpha = 0.55f))
            }
        }
    }
}
