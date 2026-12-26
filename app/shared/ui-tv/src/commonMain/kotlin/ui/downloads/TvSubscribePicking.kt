/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import me.him188.ani.app.domain.media.query.QueryHold
import me.him188.ani.app.domain.subscription.view.SubjectPicking
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_low_memory
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_offline
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_playing
import me.him188.ani.app.ui.lang.tv_subscribe_version_checking
import me.him188.ani.app.ui.lang.tv_subscribe_version_queued
import me.him188.ani.app.ui.lang.tv_subscribe_version_retry
import org.jetbrains.compose.resources.stringResource

/**
 * 一部作品在选版本里时, 订阅页的卡与订阅详情「版本」那一行写的几句 (模板, 占位符由 [tvFill] 填): 正在查 [checking]「正在查找版本」、
 * 排着 [queued]「等待查找版本 · 排第 %1$d 位，共 %2$d 部」、上次查不成等着再来 [retry]「部分数据源无法访问，稍后重新查找」; 停着时写原因, 同动作面板任务格的三句: 播放中 [playing]、没网 [offline]、内存低 [lowMemory].
 */
@Immutable
internal data class TvSubscribePickingTexts(
    val checking: String = "",
    val queued: String = "",
    val playing: String = "",
    val offline: String = "",
    val lowMemory: String = "",
    val retry: String = "",
)

/** [TvSubscribePickingTexts] 的字: 停着的三句同动作面板的「正在为订阅查找版本」 */
@Composable
internal fun rememberTvSubscribePickingTexts(): TvSubscribePickingTexts {
    val checking = stringResource(Lang.tv_subscribe_version_checking)
    val queued = stringResource(Lang.tv_subscribe_version_queued, "%1\$d", "%2\$d")
    val playing = stringResource(Lang.tv_background_task_subscribe_versions_playing)
    val offline = stringResource(Lang.tv_background_task_subscribe_versions_offline)
    val lowMemory = stringResource(Lang.tv_background_task_subscribe_versions_low_memory)
    val retry = stringResource(Lang.tv_subscribe_version_retry)
    return remember(checking, queued, playing, offline, lowMemory, retry) { TvSubscribePickingTexts(checking, queued, playing, offline, lowMemory, retry) }
}

/**
 * [picking] (读模型给的这一部在选版本里的样子, 见 [SubjectPicking]) 写成字: 停着的写原因; 不然正在查的写「正在查找版本」(不写源数: 每查一个源换一次字,
 * 整页跟着重排), 上次查不成、等着再来的 ([SubjectPicking.Queued.retryAtMillis]) 写稍后重新查找, 排着的写第几 / 共几 (正在查的算在前面).
 */
internal fun tvSubscribePickingText(picking: SubjectPicking, texts: TvSubscribePickingTexts): String = when (picking.pausedBy) {
    QueryHold.Playing -> texts.playing
    QueryHold.Offline -> texts.offline
    QueryHold.LowMemory -> texts.lowMemory
    // 读模型只给上面三样整批的挡; 按源的挡不算停着
    is QueryHold.DriveLogin, is QueryHold.Budget, null -> when (picking) {
        is SubjectPicking.Checking -> texts.checking
        is SubjectPicking.Queued -> if (picking.retryAtMillis > 0) texts.retry else tvFill(texts.queued, picking.position, picking.total)
    }
}
