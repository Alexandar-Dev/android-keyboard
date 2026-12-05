package org.futo.inputmethod.latin.uix.alex

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.futo.inputmethod.latin.common.Constants
import org.futo.inputmethod.latin.uix.KeyboardManagerForAction
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.actions.aicheck.AiCheckApiKey
import org.futo.inputmethod.latin.uix.actions.aicheck.AiCheckClient
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.uix.settings.useDataStoreValue

// alex: dopuna recenice. Kad korisnik zastane (~1 s), AI (Haiku) predlozi nastavak recenice;
// prikazuje se kao poseban red (drugi, ili treci ako je ukljucen red za sledecu rec) ili u traci
// predloga. Tap ubacuje ceo nastavak; svaki unos ga sklanja.
val AiComposeEnabledSetting = SettingsKey(booleanPreferencesKey("alex_ai_compose"), false)
// 0 = poseban red, 1 = u traci predloga
val AiComposePlacementSetting = SettingsKey(intPreferencesKey("alex_ai_compose_placement"), 0)

private const val PAUSE_MS = 800L
private const val MIN_WORDS = 3
private const val MAX_TEXT = 1500
private const val MODEL = "claude-haiku-5-5"
val AI_COMPOSE_ROW_HEIGHT = 40.dp

object AiCompose {
    /** do 3 opcije nastavka (null = nema predloga) */
    val suggestion = mutableStateOf<List<String>?>(null)

    /** postavlja GeneralIME: trenutni tekst pre kursora (na glavnoj niti) */
    @Volatile var currentText: (() -> String?)? = null
    /** postavlja GeneralIME: posle ubacivanja backspace brise slovo po slovo */
    @Volatile var forgetEnteredText: (() -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    fun clear() {
        job?.cancel(); job = null
        if (suggestion.value != null) suggestion.value = null
    }

    /**
     * poziva se posle svakog unosa (kucanje, swipe, pomeranje kursora). Sklanja stari predlog i,
     * ako je ukljuceno, posle pauze trazi novi. midTypedWord = korisnik je usred reci koju kuca.
     */
    fun onInput(ctx: Context, allowed: Boolean, midTypedWord: Boolean) {
        clear()
        if (!allowed || midTypedWord || Incognito.isActive()) return
        val on = try { ctx.getSetting(AiComposeEnabledSetting) } catch (_: Exception) { false }
        if (!on) return
        val app = ctx.applicationContext
        job = scope.launch {
            delay(PAUSE_MS)
            val text = currentText?.invoke()?.takeLast(MAX_TEXT) ?: return@launch
            if (text.isBlank() || text.trim().split(Regex("\\s+")).size < MIN_WORDS) return@launch
            val last = text.trimEnd().lastOrNull() ?: return@launch
            if (last == '.' || last == '!' || last == '?') return@launch   // recenica je zavrsena
            val key = try { app.getSetting(AiCheckApiKey) } catch (_: Exception) { "" }
            if (key.isBlank()) return@launch
            val tail = text.takeLast(40).replace('\n', '/')
            val t0 = System.currentTimeMillis()
            val cont = try {
                withContext(Dispatchers.IO) { AiCheckClient.complete(key, MODEL, text) }
            } catch (e: Exception) {
                // nastavio da kuca dok je AI radio -> nije greska, samo prekid
                if (e is kotlinx.coroutines.CancellationException) throw e
                SwipeLog.event(app, true, "dopuna: greska ${e.javaClass.simpleName}: ${e.message?.take(120)} | tekst [...$tail]")
                return@launch
            }
            val ms = System.currentTimeMillis() - t0
            val opts = cont.orEmpty().map { it.trim().trim('"', '„', '“') }.filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }.take(3)
            val c = opts.joinToString(" | ").ifBlank { null }
            if (c == null) {
                SwipeLog.event(app, true, "dopuna: prazno ($ms ms) | tekst [...$tail]")
                return@launch
            }
            // tekst se u medjuvremenu promenio -> predlog vise ne vazi
            if (currentText?.invoke()?.takeLast(MAX_TEXT) != text) {
                SwipeLog.event(app, true, "dopuna: zakasnelo \"$c\" ($ms ms, tekst se promenio)")
                return@launch
            }
            suggestion.value = opts
            SwipeLog.event(app, true, "dopuna: ponudjeno \"$c\" ($ms ms) | tekst [...$tail]")
        }
    }

    fun accept(manager: KeyboardManagerForAction, s: String) {
        val all = suggestion.value ?: return
        val idx = all.indexOf(s) + 1
        clear()
        val ime = manager.getLatinIMEForDebug()
        val prev = ime.currentInputConnection?.getTextBeforeCursor(1, 0)?.toString() ?: ""
        val needSpace = prev.isNotEmpty() && !prev[0].isWhitespace() && s.first().isLetterOrDigit()
        manager.typeText(if (needSpace) " $s" else s)
        try { forgetEnteredText?.invoke() } catch (_: Exception) {}
        SwipeLog.event(ime, true, "dopuna: prihvaceno \"$s\" (opcija $idx od ${all.size})")
    }
}

@Composable
private fun ComposeChip(manager: KeyboardManagerForAction, text: String, modifier: Modifier, fontSize: Int, showTag: Boolean = true) {
    val view = LocalView.current
    val acc = MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(acc.copy(alpha = 0.12f))
            .clickable {
                manager.performHapticAndAudioFeedback(Constants.CODE_TAB, view)
                AiCompose.accept(manager, text)
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showTag) Text("AI →", color = acc, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = fontSize.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** poseban red (drugi ili treci): mesto je uvek rezervisano dok je ukljuceno, da tastatura ne skace */
@Composable
fun AiComposeRow(manager: KeyboardManagerForAction) {
    if (!aiComposeRowReserved()) return
    val opts = AiCompose.suggestion.value
    Box(Modifier.fillMaxWidth().height(AI_COMPOSE_ROW_HEIGHT).padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.CenterStart) {
        if (opts != null && opts.size == 1) {
            ComposeChip(manager, opts[0], Modifier.fillMaxWidth().fillMaxHeight(), 15)
        } else if (opts != null) {
            // vise opcija: jedna pored druge, red se pomera prstom ako ne staju
            LazyRow(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                itemsIndexed(opts) { i, o ->
                    ComposeChip(manager, o, Modifier.fillMaxHeight().widthIn(max = 260.dp), 15, showTag = i == 0)
                }
            }
        }
    }
}

/** red za dopunu je ukljucen (prekidac + "poseban red") */
@Composable
fun aiComposeRowReserved(): Boolean =
    useDataStoreValue(AiComposeEnabledSetting) && useDataStoreValue(AiComposePlacementSetting) == 0

/** u traci predloga, posle predloga (opcija "U traci predloga") */
@Composable
fun RowScope.AiComposeStripChip(manager: KeyboardManagerForAction?) {
    if (manager == null) return
    if (!useDataStoreValue(AiComposeEnabledSetting)) return
    if (useDataStoreValue(AiComposePlacementSetting) != 1) return
    val s = AiCompose.suggestion.value?.firstOrNull() ?: return
    Box(Modifier.width(130.dp).fillMaxHeight().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        ComposeChip(manager, s, Modifier.fillMaxHeight(), 14)
    }
}

/** da li postoji red za dopunu (za racunanje visine) */
@Composable
fun aiComposeRowVisible(): Boolean =
    useDataStoreValue(AiComposeEnabledSetting) && useDataStoreValue(AiComposePlacementSetting) == 0 &&
        AiCompose.suggestion.value != null
