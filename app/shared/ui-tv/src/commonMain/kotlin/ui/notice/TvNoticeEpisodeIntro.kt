/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import me.him188.ani.app.navigation.SubjectDetailPlaceholder
import me.him188.ani.app.ui.downloads.TvSubscribeNoticeSources
import me.him188.ani.app.ui.exploration.TvEpisodeIntroDialog

/**
 * 新剧集通知的「本集介绍」: 作品 [subjectId] (名为 [title]) 第 [episodeId] 集的介绍卡, 同继续观看长按 ([TvEpisodeIntroDialog]: 剧照、简介、
 * 标记看过, 左右翻这部的正片), 上面一颗「查看详情」进这部的详情页 (经 [LocalTvNoticeOverlayHost] 跳: 通知弹窗收起, 回来重新打开).
 * 作品的收藏信息取订阅里的 (订阅着才有这条通知); 读出来了却没有 (这时不再订阅了) 直接关.
 */
@Composable
internal fun TvNoticeEpisodeIntro(subjectId: Int, episodeId: Int, title: String, onDismiss: () -> Unit) {
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val snapshot by TvSubscribeNoticeSources.model.snapshot.collectAsState()
    val host = LocalTvNoticeOverlayHost.current
    val ownScope = rememberCoroutineScope()
    val loaded = snapshot ?: return
    val info = loaded.of(subjectId)?.info
    if (info == null) {
        LaunchedEffect(Unit) { currentOnDismiss() }
        return
    }
    val openDetails = host?.let { overlay ->
        {
            overlay.openPage(
                TvNoticeDestination.Page { it.navigateSubjectDetails(subjectId, SubjectDetailPlaceholder(subjectId, name = title)) },
            )
        }
    }
    TvEpisodeIntroDialog(info, episodeId, host?.scope ?: ownScope, onOpenDetails = openDetails, onDismiss = onDismiss)
}
