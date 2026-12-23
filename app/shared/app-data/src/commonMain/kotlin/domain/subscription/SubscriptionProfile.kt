/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.serialization.Serializable
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.files
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.resolve

/**
 * 收藏通知里的一部 (产品设计基本规则 2、12): 这个用户档把它的收藏改成了 [type], 照收藏联动的清单该 [action] (订阅 / 取消订阅); 不替他办,
 * 等他在通知里定 (订阅那一侧开导入收藏, 取消那一侧开勾选弹窗). [atMillis] 是记下的时刻, [name] 是本地收藏里记着的名字 (记下那一刻还没读到的为空,
 * 读到了补上). 取消那一侧是 [subscribedAtMillis] 订上的那一次订阅的 (取消再订是新的一次, 之前记的不算); 订阅那一侧为 null.
 * 只在这个档的数据里; 照此刻的订阅已经不用问的不算 ([stillAsked]).
 */
@Serializable
data class CollectionAsk(
    val type: UnifiedCollectionType,
    val action: SubscriptionBindingAction,
    val atMillis: Long,
    val name: String = "",
    val subscribedAtMillis: Long? = null,
) {
    /** 照此刻这一部订阅着的样子 [subscribed] (没订为 null) 还要问: 订阅那一侧还没订着, 取消那一侧还是记下时那一次订阅 */
    fun stillAsked(subscribed: SubscribedSubject?): Boolean = when (action) {
        SubscriptionBindingAction.SUBSCRIBE -> subscribed == null
        SubscriptionBindingAction.UNSUBSCRIBE -> subscribed != null && subscribed.subscribedAtMillis == subscribedAtMillis
    }
}

/** 留着的一条新剧集通知 [mark], 是 [subscribedAtMillis] 订上的那一次订阅的 (取消再订是新的一次, 之前留着的不算) */
@Serializable
data class StandingNewEpisodes(val subscribedAtMillis: Long, val mark: NewEpisodeMark)

/**
 * 一个用户档在订阅里记着的, 只属于这个人 (产品设计规则 2、13; 订阅着的作品从订上那一刻起整机一份, 见 [SubscriptionStoreState]). 存在这个档自己的数据里
 * ([FILE_NAME], 按用户档的文件, 见 [subscriptionProfileFile]): 换电视跟着这个档走, 删档跟着删. 只经 [SubscriptionRecordStore] 写 (同整机的一把锁).
 *
 * @property seen 收藏联动上次看到的这个档的收藏
 * @property asks 收藏通知 (作品 → [CollectionAsk])
 * @property newEpisodes 留着的新剧集通知 (作品 → [StandingNewEpisodes]; 照这个档的进度发、照这个档的进度清)
 * @property watchedHere R11 本机记的看过 (作品 → 集; Bangumi 上没收藏的作品, 见 [SubscriptionWatchedHere]); 取消订阅不清
 * @property watchedHereAt R11 那几集最后一次改的时刻 (作品 → 时刻; 都撤销了的也留着), 跟手机同步时照它定谁的新 ([SubscriptionSync]); 没有的是旧版本记的
 * @property synced 跟别的设备同步过订阅 ([SubscriptionSync]): 第一次同步只合并, 不照另一边以前的取消来取消
 */
@Serializable
data class SubscriptionProfileState(
    val seen: SeenCollections = SeenCollections(),
    val asks: Map<Int, CollectionAsk> = emptyMap(),
    val newEpisodes: Map<Int, StandingNewEpisodes> = emptyMap(),
    val watchedHere: Map<Int, Set<Int>> = emptyMap(),
    val watchedHereAt: Map<Int, Long> = emptyMap(),
    val synced: Boolean = false,
) {
    /** 留着的新剧集通知里照此刻订阅着的 [subjects] 还算数的: 订阅着、而且是同一次订阅的 */
    fun newEpisodesOf(subjects: Map<Int, SubscribedSubject>): Map<Int, NewEpisodeMark> =
        newEpisodes.mapNotNull { (subjectId, standing) ->
            standing.mark.takeIf { subjects[subjectId]?.subscribedAtMillis == standing.subscribedAtMillis }?.let { subjectId to it }
        }.toMap()

    companion object {
        /** 不带用户后缀的名字 (1 号用户就是它; 别的用户见 [UserProfile.scopedFileName]) */
        const val FILE_NAME = "subscription_profile.json"
    }
}

/** 用户档 [profile] 的订阅记录文件 (数据目录里, 按用户档加后缀) */
fun subscriptionProfileFile(context: Context, profile: UserProfile): SystemPath =
    context.files.dataDir.resolve(profile.scopedFileName(SubscriptionProfileState.FILE_NAME))
