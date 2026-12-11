/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.search.SubjectSearchQuery
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.media_selector_bt_filter_reset
import me.him188.ani.app.ui.lang.search_tv_filter_confirm
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_VERTICAL_PADDING
import org.jetbrains.compose.resources.stringResource

/**
 * 手机上的搜索筛选 (照哔哩哔哩搜索页的「筛选」): 从顶栏那一行下面往下展开一块占满屏宽的面板, 下面压暗; 点压暗处或按返回收起 (不应用),
 * 顶栏照样能点. 面板底色同搜索页 ([background]), 看着是顶栏往下展开, 与页面之间只隔着压暗. 面板里是同电视筛选弹窗的各节
 * ([TvSearchFilterSections]), 改动先记着 ([TvSearchFilterDraft]), 底部「重置」回到不筛选, 「确定」收起并应用 ([onConfirm]).
 *
 * 垫在顶栏那一行 (返回、搜索框、筛选) 下面一层 ([LocalTouchPhoneSearchUnderTopRow]: 两态各自在画那一行之前画它), 盖在页面内容上面:
 * 顶栏后面也铺一块同色的底 (打开时淡入), 那几颗玻璃按钮的阴影落在面板上, 顶栏与面板之间没有接缝, 底下滚动的内容也不透上来.
 * 放在已经让开状态栏的那一层里 (页面内容同一层), 自己不再让.
 *
 * @param background 搜索页的底色 (海报墙那一档, 进出 hero 态时逐帧在变), 绘制时读
 */
@Composable
internal fun TouchPhoneSearchFilterPanel(
    query: SubjectSearchQuery,
    filterState: SearchFilterState,
    years: List<Int>,
    background: () -> Color,
    onConfirm: (SubjectSearchQuery) -> Unit,
    onDismiss: () -> Unit,
) {
    val draft = remember { TvSearchFilterDraft(query) }
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    // 确定时要应用的查询; 收起的动画放完再交出去
    var confirmed by remember { mutableStateOf<SubjectSearchQuery?>(null) }
    fun close(result: SubjectSearchQuery?) {
        confirmed = result
        shown.targetState = false
    }
    LaunchedEffect(shown.isIdle, shown.currentState) {
        if (!shown.targetState && shown.isIdle && !shown.currentState) {
            confirmed?.let(onConfirm) ?: onDismiss()
        }
    }
    BackHandler { close(null) }
    // 正在打字时键盘收起来, 不挡面板
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager: FocusManager = LocalFocusManager.current
    LaunchedEffect(Unit) {
        keyboard?.hide()
        focusManager.clearFocus()
    }
    val headerHeight = TOUCH_PHONE_HEADER_ITEM + TOUCH_PHONE_HEADER_VERTICAL_PADDING * 2
    AnimatedVisibility(
        visibleState = shown,
        // 压暗、顶栏后面那块与面板各自的动画见下 (animateEnterExit)
        enter = EnterTransition.None,
        exit = ExitTransition.None,
        modifier = Modifier.fillMaxSize(),
    ) {
        // 顶栏后面那块: 同面板的底色, 不接点按 (点按落到上面那一行)
        Box(
            Modifier.fillMaxWidth().height(headerHeight)
                .animateEnterExit(enter = fadeIn(), exit = fadeOut())
                .drawBehind { drawRect(background()) },
        )
        BoxWithConstraints(Modifier.fillMaxSize().padding(top = headerHeight)) {
            Box(
                Modifier.fillMaxSize()
                    .animateEnterExit(enter = fadeIn(), exit = fadeOut())
                    .background(Color.Black.copy(alpha = SCRIM_ALPHA))
                    .pointerInput(Unit) { detectTapGestures { close(null) } },
            )
            val shape = RoundedCornerShape(bottomStart = PANEL_CORNER, bottomEnd = PANEL_CORNER)
            Surface(
                Modifier.fillMaxWidth()
                    .animateEnterExit(
                        enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                        exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                    )
                    .clip(shape)
                    .drawBehind { drawRect(background()) },
                shape = shape,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Column(Modifier.heightIn(max = maxHeight * PANEL_MAX_HEIGHT_FRACTION)) {
                    Column(
                        Modifier.weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        TvSearchFilterSections(draft, filterState, years)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(onClick = { draft.reset() }, Modifier.weight(1f)) {
                            Text(stringResource(Lang.media_selector_bt_filter_reset))
                        }
                        Button(onClick = { close(draft.applyTo(query)) }, Modifier.weight(1f)) {
                            Text(stringResource(Lang.search_tv_filter_confirm))
                        }
                    }
                }
            }
        }
    }
}

/**
 * 手机上垫在搜索页顶上那一行 (返回、搜索框、筛选) 下面一层、盖在页面内容上面的东西 (筛选面板, 见 [TouchPhoneSearchFilterPanel]):
 * 输入态与结果态各自在画那一行之前画它; null = 没有. 页面根提供, 只给此刻在场的那一态.
 */
internal val LocalTouchPhoneSearchUnderTopRow = compositionLocalOf<(@Composable () -> Unit)?> { null }

private const val SCRIM_ALPHA = 0.5f
private const val PANEL_MAX_HEIGHT_FRACTION = 0.75f
private val PANEL_CORNER = 20.dp
