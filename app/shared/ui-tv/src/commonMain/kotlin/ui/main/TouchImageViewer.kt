/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import me.him188.ani.app.ui.foundation.ImageViewer
import me.him188.ani.app.ui.foundation.ImageViewerHandler
import me.him188.ani.app.ui.foundation.LocalPlatform
import me.him188.ani.app.ui.foundation.dialogs.PlatformDialogProperties
import me.him188.ani.app.ui.foundation.rememberImageViewerHandler
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.tv.TvTouchDialogSystemBars
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.utils.platform.isDesktop

/**
 * 触屏看大图: [viewer] 里有图时开一层全屏窗口 (盖住下面的面板、顶栏与底栏), 双指缩放、保存, 单击或返回键关闭。
 * 单独一层窗口: 页面里的覆盖层盖不住原生的顶栏与底栏。
 */
@Composable
internal fun TouchImageViewerDialog(viewer: ImageViewerHandler) {
    if (!viewer.viewing.value) return
    // 电脑版的大图自己就是一个窗口
    if (LocalPlatform.current.isDesktop()) return ImageViewer(viewer) { viewer.clear() }
    Dialog(
        onDismissRequest = { viewer.clear() },
        properties = PlatformDialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, usePlatformInsets = false),
    ) {
        TvTouchDialogSystemBars()
        Box(Modifier.fillMaxSize()) { ImageViewer(viewer) { viewer.clear() } }
    }
}

/**
 * 盖在详情页封面上的一块, 点了看 [url] 的大图。大小由 [modifier] 给: 平板是那张小封面, 手机是满宽封面露着的上半截。
 * 没有图、或这部作品设为打码时什么也不放 (不给清晰的)。
 */
@Composable
internal fun TouchCoverTapArea(url: String?, subjectId: Int?, modifier: Modifier = Modifier) {
    val nsfw = rememberNsfwPolicy()
    if (url.isNullOrBlank() || subjectId == null || nsfw.blurs(subjectId)) return
    val viewer = rememberImageViewerHandler()
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.testTag(TAG_TOUCH_COVER_TAP_AREA).clickable(
            interaction,
            // 手机上这一块有半屏大, 按下整片变色太抢眼
            indication = if (isTouchPhone()) null else ripple(),
            role = Role.Image,
        ) { viewer.viewImage(url) },
    )
    TouchImageViewerDialog(viewer)
}

internal const val TAG_TOUCH_COVER_TAP_AREA = "touchCoverTapArea"
