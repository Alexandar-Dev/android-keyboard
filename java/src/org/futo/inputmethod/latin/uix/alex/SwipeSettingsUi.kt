package org.futo.inputmethod.latin.uix.alex

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.uix.settings.SettingSlider
import org.futo.inputmethod.latin.uix.settings.SettingToggleDataStore
import org.futo.inputmethod.latin.xlm.SwipeLmWeightSetting

// alex: nase swipe opcije, premestene iz Advanced Parameters u Swipe meni
// ("Transformer swipe" i "Diagnostics")

@Composable
fun SwipeTransformerWeightSetting() {
    val resources = LocalResources.current
    // alex: jacina transformera kod swipe-a
        SettingSlider(
            title = stringResource(R.string.alex_swipe_lm_weight),
            subtitle = stringResource(R.string.alex_swipe_lm_weight_subtitle),
            setting = SwipeLmWeightSetting,
            range = 0.0f .. 1.0f,
            transform = { it },
            indicator = {
                if(it <= 0.01f) resources.getString(R.string.alex_swipe_lm_weight_off)
                else String.format("%.2f", it)
            },
            steps = 19
        )
}

@Composable
fun SwipeCandidatesSliderSetting() {
        // alex: broj swipe kandidata koje transformer vidi
        SettingSlider(
            title = stringResource(R.string.alex_swipe_candidates),
            subtitle = stringResource(R.string.alex_swipe_candidates_subtitle),
            setting = org.futo.inputmethod.latin.xlm.SwipeCandidatesSetting,
            range = 4.0f .. 16.0f,
            hardRange = 4.0f .. 16.0f,
            transform = { kotlin.math.round(it) },
            indicator = { "${kotlin.math.round(it).toInt()}" },
            steps = 11
        )
}

@Composable
fun SwipeBeamSliderSetting() {
        // alex: koliko reci dekoder proba (beam)
        SettingSlider(
            title = stringResource(R.string.alex_swipe_beam),
            subtitle = stringResource(R.string.alex_swipe_beam_subtitle),
            setting = org.futo.inputmethod.latin.xlm.SwipeBeamSetting,
            range = 300.0f .. 1500.0f,
            hardRange = 300.0f .. 1500.0f,
            transform = { kotlin.math.round(it / 100f) * 100f },
            indicator = { "${(kotlin.math.round(it / 100f) * 100).toInt()}" },
            steps = 11
        )
}

@Composable
fun SwipeLineSettings() {
        SettingToggleDataStore(
            title = stringResource(R.string.alex_next_word_row),
            subtitle = stringResource(R.string.alex_next_word_row_subtitle),
            setting = ShowNextWordRowSetting
        )

        SettingToggleDataStore(
            title = stringResource(R.string.alex_indicator_swipe),
            setting = org.futo.inputmethod.latin.uix.alex.ShowSwipeIndicatorSetting
        )

        SettingToggleDataStore(
            title = stringResource(R.string.alex_indicator_transformer),
            setting = org.futo.inputmethod.latin.uix.alex.ShowTransformerIndicatorSetting
        )
}

@Composable
fun SwipeLogSettings() {
        // alex: dijagnosticki swipe log
        SettingToggleDataStore(
            title = stringResource(R.string.alex_swipe_log),
            subtitle = stringResource(R.string.alex_swipe_log_subtitle),
            setting = org.futo.inputmethod.latin.uix.alex.SwipeLogSetting
        )
        val ctx = LocalContext.current
        var logKb by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(org.futo.inputmethod.latin.uix.alex.SwipeLog.sizeKb(ctx)) }
        org.futo.inputmethod.latin.uix.settings.SettingItem(
            title = stringResource(R.string.alex_swipe_log_clear),
            subtitle = "$logKb KB",
            onClick = {
                org.futo.inputmethod.latin.uix.alex.SwipeLog.clear(ctx)
                logKb = org.futo.inputmethod.latin.uix.alex.SwipeLog.sizeKb(ctx)
            }
        ) { }
        org.futo.inputmethod.latin.uix.settings.SettingItem(
            title = stringResource(R.string.alex_swipe_log_save),
            subtitle = "Download/FUTO/",
            onClick = {
                val msg = try {
                    org.futo.inputmethod.latin.uix.alex.ShareSwipeLogActivity.saveToDownloads(ctx)
                        ?.let { ctx.getString(R.string.alex_swipe_log_saved, it) }
                        ?: ctx.getString(R.string.alex_swipe_log_empty)
                } catch (e: Exception) { e.toString() }
                android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
            }
        ) { }
        org.futo.inputmethod.latin.uix.settings.SettingItem(
            title = stringResource(R.string.alex_swipe_log_share),
            onClick = {
                ctx.startActivity(android.content.Intent(ctx, org.futo.inputmethod.latin.uix.alex.ShareSwipeLogActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        ) { }
        org.futo.inputmethod.latin.uix.settings.SettingItem(
            title = stringResource(R.string.alex_swipe_log_shortcut),
            subtitle = stringResource(R.string.alex_swipe_log_shortcut_subtitle),
            onClick = {
                val i = android.content.Intent(ctx, org.futo.inputmethod.latin.uix.alex.ShareSwipeLogActivity::class.java)
                    .setAction(org.futo.inputmethod.latin.uix.alex.ShareSwipeLogActivity.ACTION_SAVE)
                val sc = androidx.core.content.pm.ShortcutInfoCompat.Builder(ctx, "alex_swipe_log")
                    .setShortLabel(ctx.getString(R.string.alex_swipe_log_shortcut_label))
                    .setIcon(androidx.core.graphics.drawable.IconCompat.createWithResource(ctx, R.mipmap.ic_launcher))
                    .setIntent(i)
                    .build()
                if (androidx.core.content.pm.ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) {
                    androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(ctx, sc, null)
                } else {
                    android.widget.Toast.makeText(ctx, R.string.alex_swipe_log_shortcut_unsupported, android.widget.Toast.LENGTH_LONG).show()
                }
            }
        ) { }
}

// alex: ponude za tapnutu rec - gore (prozorcic iznad reci) ili dole (u traci); sivo kad je iskljuceno
@Composable
fun WordFixPlaceSetting() {
    val on = org.futo.inputmethod.latin.uix.settings.useSharedPrefsBool(SpaceMenu.PREF_WORD_FIX_POPUP, true)
    val bottom = org.futo.inputmethod.latin.uix.settings.useSharedPrefsBool(SpaceMenu.PREF_WORD_FIX_BOTTOM, false)
    androidx.compose.foundation.layout.Column(
        androidx.compose.ui.Modifier
            .padding(start = 78.dp, end = 16.dp, bottom = 8.dp)
            .alpha(if (on.value) 1f else 0.4f)
    ) {
        val cursorEnd = org.futo.inputmethod.latin.uix.settings.useSharedPrefsBool(SpaceMenu.PREF_WORD_FIX_CURSOR_END, true)
        listOf(false to R.string.alex_word_fix_up, true to R.string.alex_word_fix_down).forEach { (v, name) ->
            androidx.compose.foundation.layout.Row(
                androidx.compose.ui.Modifier
                    .fillMaxWidth()
                    .clickable(enabled = on.value) { bottom.setValue(v) }
                    .padding(vertical = 6.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                androidx.compose.material3.RadioButton(selected = bottom.value == v, onClick = null, enabled = on.value)
                androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.width(12.dp))
                androidx.compose.material3.Text(
                    stringResource(name),
                    style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onBackground
                )
            }
        }
        val underline = org.futo.inputmethod.latin.uix.settings.useSharedPrefsBool(SpaceMenu.PREF_WORD_FIX_UNDERLINE, true)
        // dve kvacice: podvlacenje reci i kursor na kraj (iskljuceno = gde je tapnuto, kao ranije)
        androidx.compose.foundation.layout.Row(
            androidx.compose.ui.Modifier
                .fillMaxWidth()
                .clickable(enabled = on.value) { cursorEnd.setValue(!cursorEnd.value) }
                .padding(vertical = 6.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            androidx.compose.material3.Checkbox(checked = cursorEnd.value, onCheckedChange = null, enabled = on.value)
            androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.width(12.dp))
            androidx.compose.material3.Text(
                stringResource(R.string.alex_word_fix_cursor_end),
                style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onBackground
            )
        }
                androidx.compose.foundation.layout.Row(
            androidx.compose.ui.Modifier
                .fillMaxWidth()
                .clickable(enabled = on.value) { underline.setValue(!underline.value) }
                .padding(vertical = 6.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            androidx.compose.material3.Checkbox(checked = underline.value, onCheckedChange = null, enabled = on.value)
            androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.width(12.dp))
            androidx.compose.material3.Text(
                stringResource(R.string.alex_word_fix_underline),
                style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onBackground
            )
        }
    }
}
