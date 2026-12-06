package org.futo.inputmethod.latin.uix.actions.aicheck

// alex: AI provera pravopisa i gramatike (Claude API).
// Klik na AI: tekst iz polja ide Claude-u, greske se prikazu crveno u prozoru umesto tastature.
// Klik na crvenu rec: do 3 AI predloga + swipe alternative + original; tap menja samo tu rec. "Ispravi sve" menja sve.

import android.content.Context
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.uix.Action
import org.futo.inputmethod.latin.uix.ActionWindow
import org.futo.inputmethod.latin.uix.KeyboardManagerForAction
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.uix.settings.UserSetting
import org.futo.inputmethod.latin.uix.settings.UserSettingsMenu
import org.futo.inputmethod.latin.uix.settings.useDataStore

val AiCheckApiKey = SettingsKey(stringPreferencesKey("alex_ai_check_api_key"), "")
val AiCheckModel = SettingsKey(stringPreferencesKey("alex_ai_check_model"), AiCheckClient.DEFAULT_MODEL)

private val AI_MODELS = listOf(
    "claude-opus-5-5" to R.string.ai_check_model_opus,
    "claude-sonnet-5-5" to R.string.ai_check_model_sonnet,
    "claude-haiku-5-5" to R.string.ai_check_model_haiku,
)

private const val TAG = "AiCheck"
private const val MAX_CHARS = 4000

private val ErrRed = Color(0xFFFF6B6F)
private val OkGreen = Color(0xFF5FD39C)
private val PickBlue = Color(0xFF8DB2F9) // alex: izabrana rec koju AI nije oznacio
private val WORD_RE = Regex("[\\p{L}\\d']+")

// Deo teksta: obican tekst ili greska (sa indeksom u listi gresaka)
private data class Segment(val text: String, val issue: Int = -1)

private fun buildSegments(text: String, issues: List<AiCheckResult.Issue>): Pair<List<Segment>, List<AiCheckResult.Issue>> {
    val segs = mutableListOf<Segment>()
    val found = mutableListOf<AiCheckResult.Issue>()
    var pos = 0
    for (iss in issues) {
        val orig = iss.original ?: continue
        if (orig.isEmpty() || iss.replacement == null || iss.replacement == orig) continue
        val at = text.indexOf(orig, pos)
        if (at < 0) continue
        if (at > pos) segs.add(Segment(text.substring(pos, at)))
        segs.add(Segment(orig, found.size))
        found.add(iss)
        pos = at + orig.length
    }
    if (pos < text.length) segs.add(Segment(text.substring(pos)))
    return segs to found
}

private sealed class UiState {
    object Empty : UiState()
    object NoKey : UiState()
    object Incognito : UiState() // alex
    object Loading : UiState()
    data class Error(val kind: AiCheckClient.ErrorKind, val message: String?) : UiState()
    data class Result(val segments: List<Segment>, val issues: List<AiCheckResult.Issue>) : UiState()
}

private class AiCheckWindow(private val manager: KeyboardManagerForAction) : ActionWindow() {
    private var state by mutableStateOf<UiState>(UiState.Loading)
    private var fixed by mutableStateOf(setOf<Int>())
    // alex: reci koje je korisnik sam tapnuo (AI ih nije oznacio) - nisu greske, Fix all ih ne dira
    private var manual by mutableStateOf(setOf<Int>())
    private var selected by mutableStateOf(-1)
    // prvi AI predlog za svaku gresku (pre nego sto ga izbor promeni); mora pre init { start() }
    private val firstRepl = HashMap<Int, String>()

    init {
        start()
    }

    private fun readFieldText(): String? {
        val ic = manager.getLatinIMEForDebug().currentInputConnection ?: return null
        val before = ic.getTextBeforeCursor(MAX_CHARS, 0)?.toString() ?: ""
        val after = ic.getTextAfterCursor(MAX_CHARS, 0)?.toString() ?: ""
        return before + after
    }

    private fun start() {
        val text = readFieldText()
        if (org.futo.inputmethod.latin.uix.alex.Incognito.isActive()) { state = UiState.Incognito; return }
        if (text.isNullOrBlank()) { state = UiState.Empty; return }
        val ctx = manager.getContext()
        val key = ctx.getSetting(AiCheckApiKey)
        if (key.isBlank()) { state = UiState.NoKey; return }
        val model = ctx.getSetting(AiCheckModel)
        state = UiState.Loading
        fixed = setOf(); manual = setOf(); selected = -1; firstRepl.clear()
        manager.getLifecycleScope().launch {
            state = try {
                val t0 = System.currentTimeMillis()
                val result = withContext(Dispatchers.IO) { AiCheckClient.check(key, model, text) }
                // alex: AI provera u typing log - tekst, sta je model oznacio i ponudio (za analizu)
                try {
                    val ms = System.currentTimeMillis() - t0
                    val iss = result.issues.joinToString(" | ") { i ->
                        "${i.original} -> ${i.replacement}" + (if (i.alternatives.isNullOrEmpty()) "" else " (${i.alternatives.joinToString(", ")})")
                    }
                    org.futo.inputmethod.latin.uix.alex.SwipeLog.event(ctx.applicationContext, true,
                        "ai provera: $model ${ms} ms | tekst [${text.takeLast(300).replace('\n', '/')}] | " +
                            (if (iss.isEmpty()) "bez gresaka" else iss))
                } catch (_: Exception) {}
                val (segs, found) = buildSegments(text, result.issues)
                UiState.Result(segs, found)
            } catch (e: AiCheckClient.AiCheckException) {
                Log.e(TAG, "AI check failed: ${e.kind}", e)
                UiState.Error(e.kind, e.message)
            }
        }
    }

    // Zameni ceo tekst u polju (sa vec primenjenim ispravkama)
    private fun applyToField(segments: List<Segment>, fixedSet: Set<Int>, issues: List<AiCheckResult.Issue>) {
        val newText = segments.joinToString("") {
            if (it.issue >= 0 && it.issue in fixedSet) issues[it.issue].replacement else it.text
        }
        val ic = manager.getLatinIMEForDebug().currentInputConnection ?: return
        val txn = try { manager.createInputTransaction() } catch (e: Exception) { null }
        try {
            ic.beginBatchEdit()
            ic.finishComposingText()
            val b = ic.getTextBeforeCursor(MAX_CHARS, 0)?.length ?: 0
            val a = ic.getTextAfterCursor(MAX_CHARS, 0)?.length ?: 0
            ic.deleteSurroundingText(b, a)
            ic.commitText(newText, 1)
        } finally {
            ic.endBatchEdit()
            txn?.commit("")
        }
    }

    private fun fix(indices: Collection<Int>) {
        val s = state as? UiState.Result ?: return
        fixed = fixed + indices
        selected = -1
        applyToField(s.segments, fixed, s.issues)
    }

    // izbor sa liste: ta rec postaje ispravka (original = ostavi kako je)
    private fun choose(index: Int, word: String) {
        val s = state as? UiState.Result ?: return
        if (index !in s.issues.indices) return
        if (index !in firstRepl) firstRepl[index] = s.issues[index].replacement ?: ""
        s.issues[index].replacement = word
        fix(listOf(index))
    }

    // alex: tap na rec koju AI nije oznacio: predlozi iz swipe-a (druge reci za isti potez) i iz recnika (blizu po tasterima)
    private fun pickWord(segI: Int, start: Int, end: Int) {
        val s = state as? UiState.Result ?: return
        val seg = s.segments.getOrNull(segI) ?: return
        if (seg.issue >= 0 || end > seg.text.length || start >= end) return
        val word = seg.text.substring(start, end)
        val opts = localOptions(word)
        val iss = AiCheckResult.Issue().apply {
            original = word; replacement = opts.firstOrNull() ?: word; explanation = ""
            alternatives = ArrayList(opts.drop(1))
        }
        val idx = s.issues.size
        val segs = ArrayList<Segment>()
        s.segments.forEachIndexed { i, g ->
            if (i != segI) { segs.add(g); return@forEachIndexed }
            if (start > 0) segs.add(Segment(g.text.substring(0, start)))
            segs.add(Segment(word, idx))
            if (end < g.text.length) segs.add(Segment(g.text.substring(end)))
        }
        manual = manual + idx
        state = UiState.Result(segs, s.issues + iss)
        selected = idx
    }

    private fun localOptions(word: String): List<String> {
        val cap = word.first().isUpperCase()
        val sw = try { org.futo.inputmethod.latin.uix.alex.SwipeAlternatives.altsFor(word) } catch (_: Exception) { emptyList() }
        val dict = try { org.futo.inputmethod.latin.uix.alex.DictCandidates.nearWords(word) } catch (_: Exception) { emptyList() }
        return (sw + dict)
            .map { if (cap) it.replaceFirstChar { c -> c.uppercaseChar() } else it }
            .filter { !it.equals(word, ignoreCase = true) }
            .distinctBy { it.lowercase() }.take(6)
    }

    // alex: vrati original (pogresno izabrana ispravka) -> rec opet crvena
    private fun revert(index: Int) {
        val s = state as? UiState.Result ?: return
        fixed = fixed - index
        selected = -1
        applyToField(s.segments, fixed, s.issues)
    }

    // druge reci koje je swipe ponudio za tu rec (samo jedna rec), sa istim velikim pocetnim slovom
    private fun swipeOptions(orig: String): List<String> {
        if (orig.isBlank() || orig.contains(' ')) return emptyList()
        val cap = orig.first().isUpperCase()
        return org.futo.inputmethod.latin.uix.alex.SwipeAlternatives.altsFor(orig)
            .map { if (cap) it.replaceFirstChar { c -> c.uppercaseChar() } else it }
            .distinct().take(3)
    }

    @Composable
    override fun windowName(): String = stringResource(R.string.ai_check_title)

    // alex: bez strelice gore kad ima rezultat - zatvara se dugmetom Back u kutiji (greska/ucitavanje: strelica ostaje)
    override val showCloseButton: Boolean
        get() = state !is UiState.Result

    @Composable
    override fun WindowContents(keyboardShown: Boolean) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp, 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (val s = state) {
                UiState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(12.dp))
                    Text(stringResource(R.string.ai_check_loading))
                }
                UiState.Empty -> Text(stringResource(R.string.ai_check_empty))
                UiState.NoKey -> Text(stringResource(R.string.ai_check_no_key))
                UiState.Incognito -> Text(stringResource(R.string.alex_incognito_ai_off))
                is UiState.Error -> {
                    Text(stringResource(when (s.kind) {
                        AiCheckClient.ErrorKind.BAD_KEY -> R.string.ai_check_err_key
                        AiCheckClient.ErrorKind.RATE_LIMIT -> R.string.ai_check_err_rate
                        AiCheckClient.ErrorKind.NETWORK -> R.string.ai_check_err_network
                        AiCheckClient.ErrorKind.REFUSED -> R.string.ai_check_err_refused
                        AiCheckClient.ErrorKind.NO_KEY -> R.string.ai_check_no_key
                        AiCheckClient.ErrorKind.OTHER -> R.string.ai_check_err_other
                    }))
                    if (s.kind == AiCheckClient.ErrorKind.OTHER && !s.message.isNullOrBlank()) {
                        Text(s.message.take(200), style = MaterialTheme.typography.bodySmall)
                    }
                    FilledTonalButton(shape = RoundedCornerShape(9.dp), onClick = { start() }) { Text(stringResource(R.string.ai_check_retry)) }
                }
                is UiState.Result -> ResultView(s)
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun ColumnScope.ResultView(s: UiState.Result) {
        val left = s.issues.indices.count { it !in fixed && it !in manual }
        Text(
            if (s.issues.isEmpty()) stringResource(R.string.ai_check_no_mistakes)
            else if (left == 0) stringResource(R.string.ai_check_all_fixed)
            else stringResource(R.string.ai_check_count, left),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val onSurface = MaterialTheme.colorScheme.onSurface
        val annotated = buildAnnotatedString {
            s.segments.forEachIndexed { segI, seg ->
                if (seg.issue < 0) {
                    // alex: obicne reci se mogu tapnuti -> predlozi iz swipe-a i recnika
                    var p = 0
                    for (m in WORD_RE.findAll(seg.text)) {
                        if (m.range.first > p) withStyle(SpanStyle(color = onSurface)) { append(seg.text.substring(p, m.range.first)) }
                        pushStringAnnotation("word", "$segI:${m.range.first}:${m.range.last + 1}")
                        withStyle(SpanStyle(color = onSurface)) { append(m.value) }
                        pop()
                        p = m.range.last + 1
                    }
                    if (p < seg.text.length) withStyle(SpanStyle(color = onSurface)) { append(seg.text.substring(p)) }
                } else if (seg.issue in manual && seg.issue !in fixed) {
                    pushStringAnnotation("issue", seg.issue.toString())
                    withStyle(SpanStyle(
                        color = onSurface,
                        background = if (seg.issue == selected) PickBlue.copy(alpha = 0.25f) else Color.Transparent
                    )) { append(seg.text) }
                    pop()
                } else if (seg.issue in fixed) {
                    // alex: i ispravljena (zelena) rec se moze tapnuti - druga ispravka ili vrati original
                    pushStringAnnotation("issue", seg.issue.toString())
                    withStyle(SpanStyle(
                        color = OkGreen,
                        background = if (seg.issue == selected) OkGreen.copy(alpha = 0.25f) else Color.Transparent
                    )) { append(s.issues[seg.issue].replacement) }
                    pop()
                } else {
                    pushStringAnnotation("issue", seg.issue.toString())
                    withStyle(SpanStyle(
                        color = ErrRed,
                        textDecoration = TextDecoration.Underline,
                        background = if (seg.issue == selected) ErrRed.copy(alpha = 0.25f) else ErrRed.copy(alpha = 0.12f)
                    )) { append(seg.text) }
                    pop()
                }
            }
        }

        // alex: sve u jednoj sivoj kutiji - recenica, predlozi za izabranu rec, pa Fix all / Back (kompaktno)
        val small = androidx.compose.foundation.layout.PaddingValues(horizontal = 9.dp, vertical = 0.dp)
        val btnH = 32.dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = true) // siva kutija do dna prozora, dugmad na dnu kutije
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(9.dp))
                .padding(12.dp)
        ) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
            ) {
                @Suppress("DEPRECATION")
                ClickableText(
                    text = annotated,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 26.sp),
                    onClick = { offset ->
                        val hit = annotated.getStringAnnotations("issue", offset, offset).firstOrNull()
                        if (hit != null) {
                            val i = hit.item.toInt()
                            selected = if (selected == i) -1 else i // ponovni tap na istu rec zatvara predloge
                        } else {
                            annotated.getStringAnnotations("word", offset, offset).firstOrNull()?.let {
                                val (a, b, c) = it.item.split(":").map { x -> x.toInt() }
                                pickWord(a, b, c)
                            }
                        }
                    }
                )
            }

            val sel = selected
            if (sel >= 0 && sel < s.issues.size) {
                val iss = s.issues[sel]
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Spacer(Modifier.height(8.dp))
                if (!iss.explanation.isNullOrBlank()) {
                    Text(iss.explanation, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                }
                val orig = iss.original ?: ""
                val isFixed = sel in fixed
                val current = if (isFixed) (iss.replacement ?: "") else ""
                val aiOpts = (listOf(firstRepl[sel] ?: iss.replacement ?: "") + (iss.alternatives ?: emptyList()))
                    .map { it.trim() }.filter { it.isNotEmpty() && it != orig && it != current }.distinct().take(5)
                if (aiOpts.isEmpty() && !isFixed) {
                    Text(stringResource(R.string.alex_ai_no_options), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // jedan red; ako ih ima vise, povlaci se levo-desno
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    aiOpts.forEachIndexed { i, w ->
                        if (i == 0 && !isFixed && sel !in manual) Button(shape = RoundedCornerShape(9.dp), contentPadding = small,
                            modifier = Modifier.height(btnH), onClick = { choose(sel, w) }) { Text(w) }
                        else FilledTonalButton(shape = RoundedCornerShape(9.dp), contentPadding = small,
                            modifier = Modifier.height(btnH), onClick = { choose(sel, w) }) { Text(w) }
                    }
                    // vec ispravljeno: vrati kako je bilo napisano (rec opet crvena)
                    if (isFixed && orig.isNotEmpty()) {
                        OutlinedButton(shape = RoundedCornerShape(9.dp), contentPadding = small,
                            modifier = Modifier.height(btnH), onClick = { revert(sel) }) { Text(orig) }
                    }
                }
            }
            } // kraj skrol kolone

            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = small,
                    onClick = { fix(s.issues.indices.filter { it !in manual }) },
                    enabled = left > 0,
                    modifier = Modifier.weight(1f).height(btnH)
                ) {
                    androidx.compose.material3.Icon(
                        painter = androidx.compose.ui.res.painterResource(R.drawable.alex_check_all),
                        contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.ai_check_fix_all))
                }
                FilledTonalButton(
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = small,
                    onClick = { manager.closeActionWindow() },
                    modifier = Modifier.weight(1f).height(btnH)
                ) {
                    androidx.compose.material3.Icon(
                        painter = androidx.compose.ui.res.painterResource(R.drawable.arrow_left),
                        contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.alex_ai_back))
                }
            }
        }
    }
}

@Composable
internal fun ApiKeySetting() {
    val (key, setKey) = useDataStore(AiCheckApiKey)
    var text by remember { mutableStateOf(key) }
    var status by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = useDataStore(AiCheckModel).value
    val okText = stringResource(R.string.ai_check_key_ok)
    val testing = stringResource(R.string.ai_check_key_testing)

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.ai_check_key_title), style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; setKey(it.trim()); status = null },
            singleLine = true,
            placeholder = { Text("sk-ant-...") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        Text(stringResource(R.string.ai_check_key_hint), style = MaterialTheme.typography.bodySmall)
        FilledTonalButton(shape = RoundedCornerShape(9.dp), onClick = {
            status = testing
            scope.launch {
                status = try {
                    withContext(Dispatchers.IO) { AiCheckClient.testKey(text.trim(), model) }
                    okText
                } catch (e: AiCheckClient.AiCheckException) {
                    context.getString(when (e.kind) {
                        AiCheckClient.ErrorKind.BAD_KEY -> R.string.ai_check_err_key
                        AiCheckClient.ErrorKind.NO_KEY -> R.string.ai_check_no_key
                        AiCheckClient.ErrorKind.RATE_LIMIT -> R.string.ai_check_err_rate
                        AiCheckClient.ErrorKind.NETWORK -> R.string.ai_check_err_network
                        else -> R.string.ai_check_err_other
                    }) + (if (e.kind == AiCheckClient.ErrorKind.OTHER) " ${e.message ?: ""}".take(200) else "")
                }
            }
        }) { Text(stringResource(R.string.ai_check_key_test)) }
        status?.let { Text(it, color = if (it == okText) OkGreen else MaterialTheme.colorScheme.error) }
    }
}

@Composable
internal fun ModelSetting() {
    val (model, setModel) = useDataStore(AiCheckModel)
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp)) {
        Text(stringResource(R.string.ai_check_model_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        AI_MODELS.forEach { (id, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().selectable(selected = model == id, onClick = { setModel(id) }).padding(start = 52.dp, top = 4.dp, bottom = 4.dp) // alex: padding, ne offset (offset je secao tekst desno)
            ) {
                RadioButton(selected = model == id, onClick = { setModel(id) })
                Text(stringResource(label))
            }
        }
        Text(stringResource(R.string.ai_check_privacy), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 64.dp, top = 4.dp)) // u liniji sa tekstom opcija (80dp)
    }
}

val AiCheckAction = Action(
    icon = R.drawable.ai_check,
    name = R.string.ai_check_title,
    simplePressImpl = null,
    windowImpl = { manager, _ -> AiCheckWindow(manager) },
    // alex: podesavanja su sada u glavnom meniju "AI" (isti meni)
    settingsMenu = org.futo.inputmethod.latin.uix.alex.AiSettingsMenu
)
