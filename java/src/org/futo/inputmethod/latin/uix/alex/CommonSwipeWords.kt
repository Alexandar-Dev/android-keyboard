package org.futo.inputmethod.latin.uix.alex

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.getSetting

// alex: swipe - najcesce srpske reci (3.000, assets/alex/common_sr.txt, iz recnika; bez oblika bez kvacica kad
// je oblik sa kvacicom cesci) koje odgovaraju putanji ulaze medju kandidate, pa transformer bira po smislu.
// Povod: potez za "treba" pocinje na Z, dekoder nudi samo "zena" (-> žena), a "treba" ni ne ponudi.
val SwipeCommonWordsSetting = SettingsKey(booleanPreferencesKey("alex_swipe_common_words_v2"), false)

object CommonSwipeWords {
    @Volatile private var words: List<String>? = null

    fun enabled(ctx: Context): Boolean = try { ctx.getSetting(SwipeCommonWordsSetting) } catch (_: Exception) { false }

    fun words(ctx: Context): List<String> {
        words?.let { return it }
        val w = try {
            ctx.assets.open("alex/common_sr.txt").bufferedReader(Charsets.UTF_8).readLines()
                .map { it.trim() }.filter { it.isNotEmpty() }
        } catch (_: Exception) { emptyList() }
        words = w
        return w
    }
}
