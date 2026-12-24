/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarInset
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneSearchTabRoot
import me.him188.ani.app.ui.foundation.tv.tvImeVisible
import me.him188.ani.app.ui.foundation.tv.tvTouchTap
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.exploration_search
import me.him188.ani.app.ui.lang.search_tv_clear_history
import me.him188.ani.app.ui.lang.search_tv_filter
import me.him188.ani.app.ui.lang.search_tv_results_all
import me.him188.ani.app.ui.lang.touch_phone_search_clear
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_GAP
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_PILL_ICON
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_PILL_ICON_GAP
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_PILL_PADDING
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_SIDE_PADDING
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_VERTICAL_PADDING
import me.him188.ani.app.ui.main.TouchPhoneGlassCircle
import me.him188.ani.app.ui.main.touchPhoneGlassColors
import me.him188.ani.app.ui.main.touchPhoneTopGlass
import org.jetbrains.compose.resources.stringResource

/**
 * 手机搜索页的搜索框 ([TouchPhoneSearchBar]) 在不在打字. 框在页面一层, 下面是候选还是搜索结果都是同一个, 换过去时焦点与键盘不断.
 * [box] = 没在打字时框自己的焦点 (页面别处把焦点送回搜索框用它).
 */
@Stable
internal class TouchPhoneSearchBarState(val box: FocusRequester) {
    /** 正在打字: 输入框持焦, 键盘弹着 */
    var editing by mutableStateOf(false)
        private set

    /** 要开始打字的次数: 已经在打字时再要一次, 键盘收着也重新弹出来 */
    internal var requests by mutableIntStateOf(0)
        private set

    /** 下面列着搜索历史 ([TouchPhoneSearchCandidates] 报上来) */
    internal var showsHistory by mutableStateOf(false)

    /** 下面的海报墙把顶上这一行盖掉了几成 (点开卡片时跟着淡没), 结果态给 ([TouchPhoneSearchBarEffect]) */
    internal var covered: () -> Float by mutableStateOf({ 0f })

    /** 框自己拿到焦点时 */
    internal var onBoxFocused: () -> Unit by mutableStateOf({})

    fun startEditing() {
        editing = true
        requests++
    }

    /**
     * 不打字了, 键盘收起. 焦点当场交给框: 等输入框变得不可聚焦才交的话, 中间整页没有焦点, 结果态会把它送回上次那张卡、把列表滚过去.
     * [keepFocus] = false: 焦点不留在这里 (页面离开前台).
     */
    fun stopEditing(keepFocus: Boolean = true) {
        if (!editing) return
        editing = false
        if (keepFocus) runCatching { box.requestFocus() }
    }
}

/**
 * 手机 (isTouchPhone) 搜索页顶上那一行, 照首页顶栏: 左边让出返回圆钮 (底栏「搜索」标签最上面一页没有返回, 不让), 搜索框是同底栏的玻璃胶囊, 右边筛选圆钮
 * (有筛选生效时带角标). 输入与结果两态共用这一个:
 * - 点框 (或再点一下底栏的「搜索」, 见 [TouchPhoneSearchReselectEffect]) 就地开始打字, 下面原来是什么还是什么; 字一改 ([onEdited]) 页面才把结果换成候选;
 * - 框里有字时最右是清除钮 ([TouchPhoneSearchClearButton]), 点了清空、接着打字; 没字且下面列着历史时是「清除历史」;
 * - 收起键盘、返回键、滚动结果、离开这一页都算不打字了, 结果还在.
 *
 * @param onEdited 在框里改了字 (打字或清除; 只是选中、移光标不算)
 * @param onResults 下面是搜索结果 (没有词、只按筛选浏览时框里写「搜索结果」)
 */
@Composable
internal fun TouchPhoneSearchBar(
    state: TouchPhoneSearchBarState,
    query: TextFieldValue,
    onQueryChange: (TextFieldValue) -> Unit,
    onEdited: () -> Unit,
    onSubmit: (String) -> Unit,
    onResults: Boolean,
    hasFilters: Boolean,
    onOpenFilter: () -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val editor = remember { FocusRequester() }
    var editorFocused by remember { mutableStateOf(false) }
    TouchPhoneSearchKeyboardEffects(state, editor)
    val change: (TextFieldValue) -> Unit = {
        if (it.text != query.text) onEdited()
        onQueryChange(it)
    }

    val glass = touchPhoneGlassColors()
    Row(
        modifier.graphicsLayer { alpha = 1f - state.covered() }
            .padding(start = if (LocalTouchPhoneSearchTabRoot.current) 0.dp else TOUCH_PHONE_HEADER_ITEM + TOUCH_PHONE_HEADER_GAP)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_HEADER_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f)
                .focusRequester(state.box)
                .focusProperties { canFocus = !state.editing }
                .onFocusChanged { if (it.isFocused) state.onBoxFocused() }
                .tvTouchTap(onTap = state::startEditing)
                .semantics {
                    onClick {
                        state.startEditing()
                        true
                    }
                }
                .focusable()
                .height(TOUCH_PHONE_HEADER_ITEM)
                .touchPhoneTopGlass(CircleShape, glass)
                .padding(horizontal = TOUCH_PHONE_HEADER_PILL_PADDING),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_HEADER_PILL_ICON_GAP),
        ) {
            Icon(Icons.Default.Search, contentDescription = null, Modifier.size(TOUCH_PHONE_HEADER_PILL_ICON), tint = glass.contentSecondary)
            val textStyle = MaterialTheme.typography.bodyLarge.copy(color = glass.content)
            TouchPhoneSearchEditor(
                query = query,
                onQueryChange = change,
                editing = state.editing,
                onSubmit = onSubmit,
                textStyle = textStyle,
                hint = {
                    val filterOnly = onResults && !state.editing
                    Text(
                        stringResource(if (filterOnly) Lang.search_tv_results_all else Lang.exploration_search),
                        color = if (filterOnly) glass.content else glass.contentSecondary,
                        style = textStyle,
                        maxLines = 1,
                    )
                },
                modifier = Modifier.weight(1f)
                    .focusRequester(editor)
                    .focusProperties { canFocus = state.editing }
                    .onFocusChanged {
                        // 只认「持焦 -> 失焦」: 挂上时那一下初始回调也是未持焦
                        val lost = editorFocused && !it.isFocused
                        editorFocused = it.isFocused
                        if (lost) state.stopEditing(keepFocus = false)
                    },
            )
            if (query.text.isNotEmpty()) {
                TouchPhoneSearchClearButton(
                    onClear = {
                        change(TextFieldValue(""))
                        state.startEditing()
                    },
                    tint = glass.contentSecondary,
                )
            } else if (state.showsHistory) {
                TvSearchInlineClearIcon(
                    armed = false,
                    focusRequester = remember { FocusRequester() },
                    onDisarm = {},
                    onClear = {
                        // 点图标时框也收到了同一下 (开始打字), 撤回
                        state.stopEditing()
                        onClearHistory()
                    },
                    onEscape = {},
                    label = stringResource(Lang.search_tv_clear_history),
                    tint = glass.contentSecondary,
                )
            }
        }
        TouchPhoneGlassCircle(onClick = onOpenFilter) {
            BadgedBox(badge = { if (hasFilters) Badge() }) {
                Icon(Icons.Rounded.Tune, contentDescription = stringResource(Lang.search_tv_filter))
            }
        }
    }
}

/** 打字与键盘、返回键、页面前后台的对应. */
@Composable
private fun TouchPhoneSearchKeyboardEffects(state: TouchPhoneSearchBarState, editor: FocusRequester) {
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(state.editing, state.requests) {
        if (state.editing) {
            runCatching { editor.requestFocus() }
            keyboard?.show()
        } else if (state.requests > 0) {
            keyboard?.hide()
        }
    }
    // 键盘被系统收起 (返回键、键盘自己的收起键) = 不打字了. 只认「先弹出、再收起」, 键盘高度报不上来的设备上这一条不起作用.
    // 用 rememberUpdatedState: 效应里要看得到之后的变化
    val imeVisible = rememberUpdatedState(tvImeVisible())
    LaunchedEffect(state.editing) {
        if (!state.editing) return@LaunchedEffect
        snapshotFlow { imeVisible.value }.first { it }
        snapshotFlow { imeVisible.value }.first { !it }
        state.stopEditing()
    }
    // 开始打字时才登记: 排在结果态自己那几层返回后面, 先接到
    if (state.editing) BackHandler { state.stopEditing() }
    // 点开了一张卡、去了别的页: 键盘不跟过去
    val foreground = LocalPageIsForeground.current
    LaunchedEffect(foreground) {
        snapshotFlow { foreground.value }.collect { if (!it) state.stopEditing(keepFocus = false) }
    }
}

/** 结果态挂上: 海报墙盖住顶上这一行几成 ([covered]), 框拿到焦点时告诉海报墙的焦点那一套 ([onBoxFocused]). */
@Composable
internal fun TouchPhoneSearchBarEffect(state: TouchPhoneSearchBarState, covered: () -> Float, onBoxFocused: () -> Unit) {
    DisposableEffect(state) {
        state.covered = covered
        state.onBoxFocused = onBoxFocused
        onDispose {
            state.covered = { 0f }
            state.onBoxFocused = {}
        }
    }
}

/** 手机输入态搜索框下面的候选, 铺满宽; 底栏盖在页面下面, 末行滚得到它上面 ([LocalTouchPhoneBarInset]). */
@Composable
internal fun TouchPhoneSearchCandidates(
    state: TouchPhoneSearchBarState,
    text: String,
    historyPager: Flow<PagingData<String>>,
    suggestionsPager: (String) -> Flow<PagingData<String>>,
    onSubmit: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val candidates = rememberTvSearchCandidates(text, historyPager, suggestionsPager)
    val hasHistory = candidates.hasHistory
    DisposableEffect(state, hasHistory) {
        state.showsHistory = hasHistory
        onDispose { state.showsHistory = false }
    }
    TvSearchCandidateList(
        candidates,
        onSubmit = onSubmit,
        onRemoveHistory = onRemoveHistory,
        onRemovedWhileFocused = { runCatching { state.box.requestFocus() } },
        modifier = modifier.fillMaxSize().imePadding().padding(
            start = TOUCH_PHONE_HEADER_SIDE_PADDING,
            end = TOUCH_PHONE_HEADER_SIDE_PADDING,
            top = TOUCH_PHONE_HEADER_VERTICAL_PADDING + TOUCH_PHONE_HEADER_ITEM + TV_SEARCH_LIST_TOP_GAP,
        ),
        contentPadding = PaddingValues(bottom = LocalTouchPhoneBarInset.current),
    )
}

/**
 * 手机搜索框最右的清除钮 (照 iOS 搜索框: 框里有字时出现的实心圆叉, 次一级的灰).
 * 点按区 [TOUCH_PHONE_SEARCH_CLEAR_TOUCH] 见方, 往右挪进胶囊的内边距, 叉的右缘与左边放大镜的左缘离胶囊边一样远. 不拿焦点.
 */
@Composable
private fun TouchPhoneSearchClearButton(onClear: () -> Unit, tint: Color, modifier: Modifier = Modifier) {
    val label = stringResource(Lang.touch_phone_search_clear)
    Box(
        modifier
            .offset(x = (TOUCH_PHONE_SEARCH_CLEAR_TOUCH - TOUCH_PHONE_SEARCH_CLEAR_GLYPH) / 2)
            .size(TOUCH_PHONE_SEARCH_CLEAR_TOUCH)
            .focusProperties { canFocus = false }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClear),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Cancel, contentDescription = label, Modifier.size(TOUCH_PHONE_SEARCH_CLEAR_GLYPH), tint = tint)
    }
}

private val TOUCH_PHONE_SEARCH_CLEAR_GLYPH = 18.dp
private val TOUCH_PHONE_SEARCH_CLEAR_TOUCH = 32.dp
