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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.subscription.view.VersionDraft

/*
 * 版本列表 (换版本、单集更换资源、偏好弹窗底下的计数) 怎么收读模型的那一份: 一打开先画手上的, 一次打开只开一个收集者
 * (读模型每开始收一次就判一次要不要重列、照存着的重读一遍, 见 SubscriptionLiveView.versions).
 */

/**
 * 收 [subjectId] (第 [episodeId] 集; null 为整部) 的版本列表, [flow] 是那一条 (见 [TvSubscribeModel.versionsOf]; 只建一次, 这几样与 [extra] 变了再建).
 * 第一份到之前照读模型手上的那一份 ([TvSubscribeModel.versionsNow]: 存着的旧行, 照 [draft] 标当前版本), 手上也没有才写在读
 * ([TV_SUBSCRIBE_VERSIONS_READING]). 换了一部 (几部一部一页时翻页) 照新那部重来, 不拿上一部的行先顶着.
 * 重列由读模型在开始收时自己判 (过期了或没列过才列), 这里不另叫它重列.
 */
@Composable
internal fun rememberTvSubscribeVersions(
    model: TvSubscribeModel,
    subjectId: Int,
    episodeId: Int? = null,
    draft: VersionDraft? = null,
    extra: Any? = null,
    flow: () -> Flow<TvSubscribeVersions>,
): TvSubscribeVersions = key(subjectId, episodeId, draft, extra) {
    val versions = remember { flow() }
    versions.collectAsState(remember { tvSubscribeVersionsStart(model.versionsNow(subjectId, episodeId, draft)) }).value
}

/** 版本列表一打开画的那一份: 手上有的 [now] (存着的旧行), 没有写在读 */
internal fun tvSubscribeVersionsStart(now: TvSubscribeVersions?): TvSubscribeVersions = now ?: TV_SUBSCRIBE_VERSIONS_READING

/**
 * 版本列表 (见 [TvSubscribeVersionPicker]) 收的那一条: 照 [current] 标当前版本 (弹窗里没保存的交给读模型, 见 [TvVersionCurrent.versionDraft]).
 * 弹窗里没保存的、要照另一套偏好分满足 / 不满足时 ([preferences] 是那一套交给选源服务的样子, 跟着那一套的内容变) 与那一套接在同一条流里:
 * 一打开就收, 那一套的第一份到了就照它列, 内容变了换一份 (一样的不换); 不是弹窗里没保存的不照另一套分.
 * [versionsOf] 照交去的那一份 (null = 照订阅记录) 给读模型的版本列表.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun tvSubscribeVersionsFlow(
    current: TvVersionCurrent,
    preferences: Flow<SelectionPreferences>?,
    versionsOf: (VersionDraft?) -> Flow<TvSubscribeVersions>,
): Flow<TvSubscribeVersions> =
    if (preferences == null || !current.draft) versionsOf(current.versionDraft())
    else preferences.distinctUntilChanged().flatMapLatest { versionsOf(current.versionDraft(it)) }

/**
 * 偏好弹窗底下那一句的数 (满足偏好的几个、其余几个, 见 [TvSubscribeVersions.preferredAndOthers]); 手上什么都没有、还在读的
 * ([TV_SUBSCRIBE_VERSIONS_READING]) 为 null: 不写成「0 个」.
 */
internal fun tvSubscribePrefsCountsOf(versions: TvSubscribeVersions): Pair<Int, Int>? =
    if (versions === TV_SUBSCRIBE_VERSIONS_READING) null else versions.preferredAndOthers()

/**
 * [subjectId] 此刻照哪一套版本偏好 (开着下载照下载那套, 见 [TvSubscribeModel.prefsTabFlow]): 一打开照已经读出来的订阅当场认, 之后只在换了一套时变
 * (订阅记录别的地方变了不重组); 订阅还没读出来为 null.
 */
@Composable
internal fun rememberTvSubscribePrefsTab(model: TvSubscribeModel, subjectId: Int): TvSubscribePrefsTab? = key(subjectId) {
    remember { model.prefsTabFlow(subjectId) }.collectAsState(remember { model.prefsTabNow(subjectId) }).value
}
