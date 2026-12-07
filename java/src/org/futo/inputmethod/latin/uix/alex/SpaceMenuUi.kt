package org.futo.inputmethod.latin.uix.alex

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.uix.LocalKeyboardScheme
import org.futo.inputmethod.latin.uix.actions.AllActionsMap
import org.futo.inputmethod.latin.uix.settings.ScreenTitle
import org.futo.inputmethod.latin.uix.settings.UserSetting
import org.futo.inputmethod.latin.uix.settings.UserSettingsMenu
import org.futo.inputmethod.latin.uix.settings.userSettingNavigationItem
import org.futo.inputmethod.latin.uix.settings.userSettingToggleSharedPrefs
import org.futo.inputmethod.latin.uix.settings.NavigationItemStyle
import org.futo.inputmethod.latin.uix.theme.Typography
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState

// alex: podesavanja menija na razmaknici, poteza preko brojeva i Enter prozorcica (Settings -> Swipe & gestures)
val SpaceMenuSettingsMenu = UserSettingsMenu(
    title = R.string.alex_space_menu_title,
    navPath = "alex_space_menu",
    registerNavPath = true,
    settings = listOf(
        userSettingToggleSharedPrefs(
            title = R.string.alex_space_menu,
            subtitle = R.string.alex_space_menu_subtitle,
            key = SpaceMenu.PREF_ENABLED,
            default = { true }
        ),
        userSettingNavigationItem(
            title = R.string.alex_space_menu_edit,
            style = NavigationItemStyle.Misc,
            navigateTo = "alex_space_menu_edit"
        ),
        userSettingToggleSharedPrefs(
            title = R.string.alex_number_flick,
            subtitle = R.string.alex_number_flick_subtitle,
            key = SpaceMenu.PREF_NUMBER_FLICK,
            default = { true }
        ),
        userSettingToggleSharedPrefs(
            title = R.string.alex_enter_popup,
            subtitle = R.string.alex_enter_popup_subtitle,
            key = SpaceMenu.PREF_ENTER_POPUP,
            default = { false }
        ),
    )
)

private sealed class MenuEditItem {
    data class Sep(val row: Int) : MenuEditItem()
    data class Act(val id: String) : MenuEditItem()

    fun key(): String = when(this) { is Sep -> "sep$row"; is Act -> "act$id" }
}

/** Ekran: prevlacenje akcija izmedju "Prvi red", "Drugi red" i "Nije u meniju". */
@Composable
fun SpaceMenuEditorScreen(navController: NavHostController) {
    val context = LocalContext.current
    val view = LocalView.current

    val list = remember {
        val rows = SpaceMenu.rows(context)
        val used = (rows[0] + rows[1]).toSet()
        val rest = AllActionsMap.entries.filter { it.key !in used && it.value.shownInEditor }.map { it.key }
        (listOf<MenuEditItem>(MenuEditItem.Sep(0)) + rows[0].map { MenuEditItem.Act(it) } +
                MenuEditItem.Sep(1) + rows[1].map { MenuEditItem.Act(it) } +
                MenuEditItem.Sep(2) + rest.map { MenuEditItem.Act(it) }).toMutableStateList()
    }

    val gridState = rememberLazyGridState()
    val reorderState = rememberReorderableLazyGridState(gridState) { from, to ->
        // prvi separator ostaje na vrhu
        if(to.index == 0) return@rememberReorderableLazyGridState
        list.add(to.index, list.removeAt(from.index))
        view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK)
    }

    DisposableEffect(Unit) {
        onDispose {
            val rows = listOf(ArrayList<String>(), ArrayList<String>())
            var cur = 0
            for(it in list) {
                when(it) {
                    is MenuEditItem.Sep -> cur = it.row
                    is MenuEditItem.Act -> if(cur < 2) rows[cur].add(it.id)
                }
            }
            SpaceMenu.save(context, rows)
        }
    }

    Column {
        ScreenTitle(stringResource(R.string.alex_space_menu_edit), showBack = true, navController)
        Text(
            stringResource(R.string.alex_space_menu_hint),
            style = Typography.Body.Medium,
            modifier = Modifier.padding(16.dp, 0.dp, 16.dp, 8.dp),
            color = LocalContentColor.current.copy(alpha = 0.7f)
        )
        LazyVerticalGrid(
            modifier = Modifier.fillMaxSize().padding(12.dp, 0.dp),
            state = gridState,
            columns = GridCells.Fixed(1),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(list, key = { it.key() }) { item ->
                ReorderableItem(reorderState, key = item.key(), enabled = !(item is MenuEditItem.Sep && item.row == 0)) { _ ->
                    when(item) {
                        is MenuEditItem.Sep -> {
                            // broj akcija u redu iznad 5 -> upozorenje (visak se ne cuva)
                            val idx = list.indexOf(item)
                            val count = list.drop(idx + 1).takeWhile { it is MenuEditItem.Act }.size
                            val title = stringResource(when(item.row) {
                                0 -> R.string.alex_space_menu_row1
                                1 -> R.string.alex_space_menu_row2
                                else -> R.string.alex_space_menu_unused
                            })
                            Text(
                                if(item.row < 2) "$title  ($count/${SpaceMenu.MAX_PER_ROW})" else title,
                                style = Typography.Heading.MediumMl,
                                color = if(item.row < 2 && count > SpaceMenu.MAX_PER_ROW) MaterialTheme.colorScheme.error
                                        else LocalContentColor.current.copy(alpha = 0.6f),
                                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
                            )
                        }
                        is MenuEditItem.Act -> {
                            val action = AllActionsMap[item.id]
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = LocalKeyboardScheme.current.keyboardContainer,
                                contentColor = LocalKeyboardScheme.current.onKeyboardContainer,
                                modifier = Modifier.fillMaxWidth().longPressDraggableHandle(
                                    onDragStarted = { view.performHapticFeedback(HapticFeedbackConstants.DRAG_START) },
                                    onDragStopped = { view.performHapticFeedback(HapticFeedbackConstants.GESTURE_END) }
                                )
                            ) {
                                Row(modifier = Modifier.padding(12.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if(action != null) Icon(painterResource(action.icon), contentDescription = null, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(14.dp))
                                    Text(
                                        action?.let { stringResource(it.name) } ?: item.id,
                                        style = Typography.Body.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        painterResource(R.drawable.move), contentDescription = null,
                                        modifier = Modifier.size(20.dp).draggableHandle(),
                                        tint = LocalContentColor.current.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
