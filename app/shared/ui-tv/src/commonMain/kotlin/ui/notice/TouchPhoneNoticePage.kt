/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.subject.details.layout.TvDetailsTheme

/**
 * 手机上的通知中心 (isTouchPhone; 通知弹窗 [TvNoticeDialog] 在手机上画成这个): 页面导航里的一页 (见 TouchPhoneNoticeRoute), 同设置等整页
 * (左上返回, 顶上一行是签或标题与刷新; 底色同详情页、设置那一系), 内容同弹窗 ([TvNoticeDialogBody], 列表与说明分两级).
 * 左上返回、返回键与右滑返回一次退一层: 说明回列表, 列表上退出这一页. 一条的操作开的弹窗叠在这一页上, 跳去的页面压在这一页上面.
 */
@Composable
internal fun TouchPhoneNoticePage(
    items: List<TvShownNotice>,
    state: TvNoticeDialogState,
    tabs: List<TvNoticeTab>,
    onAction: (index: Int, item: TvNoticeColumnItem, action: TvNoticeAction) -> Unit,
    onRead: (key: String) -> Unit,
    onSelectTab: (id: String, intoList: Boolean, focusKey: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val refresh = rememberTvNoticeRefresh()
    // 说明那一级开着的是哪一次打开 (见 LocalTvNoticePhoneDetail); 没开 null
    val detail = remember { mutableStateOf<Any?>(null) }
    val back = { if (detail.value != null) detail.value = null else onDismiss() }
    TvDetailsTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            CompositionLocalProvider(LocalTvNoticePhoneDetail provides detail) {
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                    TvNoticeDialogBody(
                        items,
                        state,
                        tabs,
                        onAction,
                        onRead,
                        onSelectTab,
                        onDismiss,
                        refreshUi = { rememberTvNoticeRefreshUi() },
                        onRefresh = refresh,
                        navigationIcon = {
                            // 照「电视」页等整页的返回摆: 箭头离屏幕左边与它们一样远
                            IconButton(onClick = back, Modifier.offset(x = (-8).dp)) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * 手机整页 ([TouchPhoneNoticePage]) 里「说明」那一级开着的是哪一次打开 (TvNoticeColumns 的 `opening`, 没开 null): 列表与说明两级照它,
 * 左上返回在说明时回列表. 记的是哪一次打开而不是开没开: 换签算新的一次打开, 第一帧就是列表 (只记开没开的话要等事后关, 新签先闪一帧说明).
 * 不在整页里 (弹窗) 为 null, 两级自己记.
 */
internal val LocalTvNoticePhoneDetail = staticCompositionLocalOf<MutableState<Any?>?> { null }
