/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.subject.staticSubjectImageLargeUrl
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.downloads.TvSubscribeAttention
import me.him188.ani.app.ui.downloads.tvAttentionLineText
import me.him188.ani.app.ui.downloads.tvSubscribeAttentionHeading

/*
 * 订阅交给通知的几种 (产品设计「通知」) 共用的: 那句话用哪一条、消息说的事办了没有、作品名.
 */

/**
 * 订阅「出了问题」那一条的标题: 照最早那一集的原因一句, 接同一种写法的那几集的集号 ([tvSubscribeAttentionHeading]: 「当前版本尚未更新第 N 集」
 * 「下载失败 · 第 N 集」「下载停滞 · 第 N 集」, 连号并成「第 01–24 集」, 多于三段写「下载失败 · 12 集」); 不写作品名 (作品名是摘要, 见 [TvNoticeKind.summary]).
 */
internal suspend fun tvSubscribeAttentionTitle(attention: TvSubscribeAttention): String = tvAttentionLineText(tvSubscribeAttentionHeading(attention))

/**
 * 自动下载暂停那一条在控制台上的去处: 空间不够去「缓存」(删下载), 数据源都连不上去「数据源」; 盘没接上、BT 服务连不上手机上处理不了
 * (前者「在电视上打开」去设置的「存储」, 后者电视上也没有去处).
 */
internal fun tvSubscribePausedConsoleHref(pause: DevicePause): String? = when (pause) {
    DevicePause.LOW_SPACE -> "#cache"
    DevicePause.UNREACHABLE, DevicePause.DRIVE_LOGIN, DevicePause.DRIVE_SPACE -> "#sources"
    DevicePause.STORAGE_MISSING, DevicePause.STORAGE_UNUSABLE, DevicePause.BT_SERVICE -> null
}

/** 「订阅」总开关关着 (应用没起来时照开着): 这时没有订阅的入口, 新作通知也不列 */
internal suspend fun tvSubscriptionsOff(): Boolean = GlobalKoin.getOrNull<SubscriptionReads>()?.settings()?.enabled == false

/**
 * 新作通知看的状态 (见 [TvNoticeKind.textChanges]): 「订阅」总开关 ([tvSubscriptionsOff]), 开关一关就不列.
 * 说的事办了 (新作订上了、关了这个系列的通知、过了时候) 由来源去掉 (见 [me.him188.ani.app.domain.subscription.SubscriptionNotices]).
 */
internal fun tvSubscribeNoticeTextChanges(): Flow<*>? =
    GlobalKoin.getOrNull<SubscriptionReads>()?.settingsFlow?.map { it.enabled }?.distinctUntilChanged()

/**
 * 通知左边画的封面 (见 [TvNoticeKind.cover]): 这部作品 (参数 [subjectArg]) 本地条目里的竖版封面; 本地没有这部 (刚公布的新作)、
 * 没记封面的照条目编号取. 带上它的名字 (参数 [titleArg], 见 [tvSubscribeNoticeName]): 横幅的第一行写它.
 */
internal suspend fun tvSubscribeNoticeCover(notice: Notice, subjectArg: String, titleArg: String): TvNoticeCover? {
    val subjectId = notice.args[subjectArg]?.toIntOrNull() ?: return null
    val local = GlobalKoin.getOrNull<SubjectCollectionRepository>()?.subjectCollectionOffline(subjectId)?.subjectInfo?.imageLarge
    val name = tvSubscribeNoticeName(notice, titleArg, subjectArg)
    return TvNoticeCover(subjectId, local?.ifBlank { null } ?: staticSubjectImageLargeUrl(subjectId), name)
}

/** 通知里写的作品名: 发的时候记下的 (参数 [titleArg]), 没记下的读本地条目 (作品是参数 [subjectArg]); 都没有为 null */
internal suspend fun tvSubscribeNoticeName(notice: Notice, titleArg: String, subjectArg: String): String? {
    notice.args[titleArg]?.ifBlank { null }?.let { return it }
    val subjectId = notice.args[subjectArg]?.toIntOrNull() ?: return null
    val repository = GlobalKoin.getOrNull<SubjectCollectionRepository>() ?: return null
    return repository.subjectCollectionOffline(subjectId)?.subjectInfo?.displayName?.ifBlank { null }
}
