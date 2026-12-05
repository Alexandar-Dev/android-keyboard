package org.futo.inputmethod.latin.uix.alex

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.settings.Settings
import org.futo.inputmethod.latin.uix.Action
import org.futo.inputmethod.latin.uix.actions.aicheck.AiCheckClient

// alex: inkognito. Dva izvora: (1) aplikacija posalje IME_FLAG_NO_PERSONALIZED_LEARNING (Chrome/Firefox
// inkognito) -> InputAttributes.mAlexAppIncognito; (2) rucni, dugme u Favorites, ostaje ukljucen dok ga
// korisnik ne ugasi (pamti se i posle restarta). Dok je aktivan: nema loga, ucenja (FUTO, parovi, glas),
// i SAV AI je iskljucen (provera, prevod, dopuna, tema, ispravka diktata).
object Incognito {
    private const val PREFS = "alex_incognito"
    private const val KEY = "manual"

    val manualState = mutableStateOf(false)
    val appState = mutableStateOf(false)

    @JvmStatic fun getManual(): Boolean = manualState.value

    /** inkognito iz bilo kog izvora */
    @JvmStatic fun isActive(): Boolean = manualState.value || appState.value

    private fun sync() { AiCheckClient.incognito = isActive() }

    fun init(ctx: Context) {
        manualState.value = try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
        } catch (_: Exception) { false }
        sync()
    }

    /** poziva GeneralIME.onStartInput: da li je ovo polje inkognito po aplikaciji */
    fun onStartInput(ei: android.view.inputmethod.EditorInfo?) {
        appState.value = try {
            ei != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
                && (ei.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
                && !org.futo.inputmethod.latin.utils.InputTypeUtils.isPasswordInputType(ei.inputType)
                && !org.futo.inputmethod.latin.utils.InputTypeUtils.isVisiblePasswordInputType(ei.inputType)
        } catch (_: Exception) { false }
        sync()
    }

    fun setManual(ctx: Context, on: Boolean) {
        manualState.value = on
        try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        } catch (_: Exception) {}
        try { Settings.getInstance().current?.mInputAttributes?.alexRefreshIncognito() } catch (_: Exception) {}
        sync()
        if (on) { AiTopic.clear(); AiCompose.clear() }
        Toast.makeText(ctx, if (on) R.string.alex_incognito_on else R.string.alex_incognito_off, Toast.LENGTH_SHORT).show()
    }
}

private val IncognitoBlue = Color(0xFF8DB2F9)
private val IncognitoBg = Color(0xFF2C3B57)

/** oznaka levo u traci predloga: bez pozadine = iz aplikacije, plava pozadina = rucni (tap gasi) */
@Composable
fun IncognitoChip() {
    val manual = Incognito.manualState.value
    val app = Incognito.appState.value
    if (!manual && !app) return
    val ctx = LocalContext.current
    val desc = stringResource(R.string.alex_incognito_title)
    Box(
        Modifier.fillMaxHeight().padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .then(if (manual) Modifier.background(IncognitoBg) else Modifier)
                .clickable {
                    if (manual) Incognito.setManual(ctx, false)
                    else Toast.makeText(ctx, R.string.alex_incognito_app, Toast.LENGTH_SHORT).show()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.alex_incognito),
                contentDescription = desc,
                tint = IncognitoBlue,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

val IncognitoAction = Action(
    icon = R.drawable.alex_incognito,
    name = R.string.alex_incognito_title,
    windowImpl = null,
    simplePressImpl = { manager, _ ->
        val ctx = manager.getContext()
        Incognito.setManual(ctx, !Incognito.getManual())
    },
)
