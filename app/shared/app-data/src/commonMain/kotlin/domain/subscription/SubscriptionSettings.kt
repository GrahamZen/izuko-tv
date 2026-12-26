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
import me.him188.ani.app.data.models.preference.TvPlayNextAction
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.schedule.DownloadVersionPreference
import me.him188.ani.app.domain.subscription.schedule.SubscriptionVersionPreferences
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * 订阅这一层的设置 (整台电视一份, 只在订阅里用; 找哪种资源、要什么分辨率与字幕之类的数据源偏好在 main, 播放与订阅同一份).
 *
 * @property defaults 两类作品的默认 (见 [SubscribeDefaults])
 * @property downloadWatched 「下载已看剧集」(出厂不勾): 勾上时打开下载 (O1、O3) 那一刻已播出、当前用户档看过的集也记「要」
 * @property newEpisodeNoticeTiming 「新集通知时间」(出厂「下载完成后」): 自动下载的作品什么时候算新集能看、发新剧集通知 (产品设计 11.1,
 *   见 [NewEpisodeNoticeTiming]); 卡片与订阅详情照旧
 * @property noDownloadNotice 「不下载作品的新集通知」(出厂「找到资源后」): 不下载的作品在后台找不找资源、新集什么时候算能看 (产品设计 11.1, 见 [NoDownloadNotice])
 * @property downloadPreference 下载那套版本偏好里存下的 (在弹窗里改过才有); null = 跟着播放的那套现算 (见 [SubscriptionVersionPreferences])
 * @property maxActiveDownloads 订阅同时最多下几集 (自动的和用户按的一起算; BT 一个种子算一个)
 * @property confirms 「操作前确认」: 取消订阅、删除下载先不先弹确认 (见 [SubscribeConfirms])
 * @property playNextAction 「主屏操作」: 在系统主屏「继续观看」里添加、移除作品时改收藏还是订阅, 默认改收藏
 * @property optionHelp 订阅弹窗里各档的详细说明显不显示 (弹窗标题右边「说明」切换), 默认不显示
 * @property onboarded 走过订阅的引导
 * @property introduced 看过「要用订阅吗」那一页 (更新后「本版新功能」关掉时只接一次)
 * @property btStallHours 订阅下的 BT 多少小时没进度算下不成 ([SUBSCRIPTION_BT_STALL_HOURS] 里的一档, 出厂 2); null = 不限 (BT 没进度就一直等).
 *   只管订阅那一回建的 BT: 拿不到种子信息 (30 分钟)、网盘与在线 (30 分钟)、手动下载与播放时缓存的 BT (2 小时) 不照它. 见 [btStalledAfter]
 * @property lateWait 「断更等待时间」(T10、S2): 从哪一刻算起, 再等多久 (BT、网盘、在线各一档; 见 [LateWaits])
 * @property lateAction 「当前版本断更时」(J5.1): 自动下载的作品为断更的那一集换其他版本 (出厂), 还是只通知 (见 [LateAction])
 * @property advanced 高级订阅 (产品设计 4a; 设置「订阅方式」里叫「跟踪版本」, 基础订阅叫「播出提醒」): true 开、false 关 (基础订阅); null = 没切过, 照看没看过引导 (见 [advancedOn])
 */
@Serializable
data class SubscriptionSettings(
    val defaults: SubscribeDefaults = SubscribeDefaults(),
    val downloadWatched: Boolean = false,
    val newEpisodeNoticeTiming: NewEpisodeNoticeTiming = NewEpisodeNoticeTiming.DOWNLOADED,
    val noDownloadNotice: NoDownloadNotice = NoDownloadNotice.FOUND,
    val downloadPreference: DownloadVersionPreference? = null,
    val maxActiveDownloads: Int = 2,
    val confirms: SubscribeConfirms = SubscribeConfirms(),
    val playNextAction: TvPlayNextAction = TvPlayNextAction.Doing,
    val optionHelp: Boolean = false,
    val onboarded: Boolean = false,
    val introduced: Boolean = false,
    val btStallHours: Int? = DEFAULT_BT_STALL_HOURS,
    val lateWait: LateWaits = LateWaits(),
    val lateAction: LateAction = LateAction.REPLACE,
    val advanced: Boolean? = null,
) {
    /**
     * 此刻是不是高级订阅 (产品设计 4a): 切过的照你选的; 没切过的, 这台设备上看过引导第 1 页或走完过引导的算高级 (升级上来已经在用这一套), 别的 (新装) 是基础订阅
     */
    val advancedOn: Boolean get() = advanced ?: (onboarded || introduced)

    /**
     * 照这一档实际办的设置 (B0.9): 高级订阅就是存着的; 基础订阅两类作品都不下载、不下载作品的新集通知照「播出后」. 存着的值不改, 切回高级订阅照旧.
     * 订上时的下载开关、导入、协调器 (选不选版本、通知怎么判) 都照它
     */
    fun applied(): SubscriptionSettings =
        if (advancedOn) this else copy(defaults = SubscribeDefaults(), noDownloadNotice = NoDownloadNotice.AIRED)

    /** 订阅下的 BT 多久没进度算下不成; null = 不限. 存的不是 [SUBSCRIPTION_BT_STALL_HOURS] 里的一档时照出厂的 */
    val btStalledAfter: Duration?
        get() = when (val hours = btStallHours) {
            null -> null
            in SUBSCRIPTION_BT_STALL_HOURS -> hours.hours
            else -> DEFAULT_BT_STALL_HOURS.hours
        }

    companion object {
        /** 订阅下的 BT 多少小时没进度算下不成, 出厂的一档 */
        const val DEFAULT_BT_STALL_HOURS = 2
    }
}

/** 「新集通知时间」: 自动下载的作品出了新集, 什么时候发新剧集通知 (产品设计 11.1). 不下载的作品照用的那一路上有了, 不看它 */
@Serializable
enum class NewEpisodeNoticeTiming {
    /** 下载完成后 (出厂): 这一集交付了才算能看 (T13) */
    DOWNLOADED,

    /** 开始下载时: 订阅的那一份下到数据就算能看 (排着队、等种子信息、停着的不算), 播放可能要等缓冲 */
    DOWNLOAD_STARTED,
}

/**
 * 「不下载作品的新集通知」: 下载关着的作品在后台找不找资源、新集什么时候算能看 (产品设计 11.1). 自动下载的作品要下, 照旧找, 不看它;
 * 不下载的作品里你亲手要下的集 (J2.4) 照旧找.
 */
@Serializable
enum class NoDownloadNotice {
    /** 找到资源后 (出厂): 为不下载的作品选版本、顺着用的那一路看, 这一集在那一路上有了才算能看 (T13) */
    FOUND,

    /**
     * 播出后: 不在后台为不下载的作品选版本、顺着那一路看, 也不判断更; 这一集到了首发时刻 (时间表), 或在 BT 源的全站最新列表里出现了, 就算能看.
     * 给不想让设备在后台查数据源的情况: 通知时可能还没有能播的资源
     */
    AIRED,
}

/** 「BT 下载停滞时限」能选的几档 (小时); 另有「不限」([SubscriptionSettings.btStallHours] 为 null). 界面列选项、领域层认存的值都照它 */
val SUBSCRIPTION_BT_STALL_HOURS: List<Int> = listOf(1, 2, 6, 12, 24)

/** 「断更等待时间」能选的几档 (小时). 界面列选项、领域层认存的值都照它 */
val SUBSCRIPTION_LATE_WAIT_HOURS: List<Int> = listOf(6, 12, 24, 48, 72, 168)

/**
 * 「当前版本断更时」(J5): 自动下载的作品有一集断更了怎么办, 照界面列的先后. 不下载的作品只通知, 不看它; 你亲手要下的集 (J2.4)、资源下不成的 (J6) 照旧另找.
 */
@Serializable
enum class LateAction {
    /** 为本集换其他版本 (出厂): 只为这一集在所有来源里照偏好另找一条来下, 之后的集照旧用原来那一路 (J5.1) */
    REPLACE,

    /** 只通知: 不另找, 接着等这一路, 出了照常下 (J5.2) */
    NOTIFY,
}

/** 「断更等待时间」从哪一刻算起 (T10), 照界面列的先后 */
@Serializable
enum class LateWaitFrom {
    /** 这一路平时更新的时刻: 播出加上平常晚多久 (最近 4 集的中位数, R8); 还不知道平常晚多久时照播出 */
    USUAL,

    /** 电视播出的时刻 */
    AIRED,
}

/**
 * 「断更等待时间」(T10、S2): 从 [startsFrom] 算起, 再等 BT [bt]、网盘 [drive]、在线 [web] 各一档 ([SUBSCRIPTION_LATE_WAIT_HOURS] 里的小时数).
 * 出厂从平时更新的时刻算起, BT 1 天、网盘 1 天、在线 6 小时.
 *
 * 1.1.0-alpha03 与以前没有 [from], 都从播出算起, 时长可以是 null (「按以往的更新速度」, 等于平时更新的时刻再加 [PAST_PACE_HOURS]);
 * 那时存的读出来怎么算见 [startsFrom] 与 [of].
 */
@Serializable
data class LateWaits(
    val bt: Int? = DEFAULT_BT,
    val drive: Int? = DEFAULT_DRIVE,
    val web: Int? = DEFAULT_WEB,
    val from: LateWaitFrom? = null,
) {
    /** 从哪一刻算起; 没选过的照出厂的, 只有时长改过、又没选「按以往的更新速度」的 (那时的时长都从播出算) 照播出 */
    val startsFrom: LateWaitFrom
        get() = from ?: if (bt == null || drive == null || web == null || SourceCategory.entries.all { of(it) == defaultOf(it) }) LateWaitFrom.USUAL else LateWaitFrom.AIRED

    /** [category] 那一类等几小时; 存的不是 [SUBSCRIPTION_LATE_WAIT_HOURS] 里的一档时照出厂的 */
    fun of(category: SourceCategory): Int {
        val hours = when (category) {
            SourceCategory.BT -> bt
            SourceCategory.DRIVE -> drive
            SourceCategory.WEB -> web
        } ?: PAST_PACE_HOURS
        return if (hours in SUBSCRIPTION_LATE_WAIT_HOURS) hours else defaultOf(category)
    }

    /** [category] 那一类改成等 [hours] 小时, 别的类与从哪一刻算起不动 */
    fun with(category: SourceCategory, hours: Int): LateWaits {
        if (of(category) == hours) return this
        val pinned = copy(from = startsFrom)
        return when (category) {
            SourceCategory.BT -> pinned.copy(bt = hours)
            SourceCategory.DRIVE -> pinned.copy(drive = hours)
            SourceCategory.WEB -> pinned.copy(web = hours)
        }
    }

    /** 改成从 [from] 算起, 各类等多久不动 */
    fun startingFrom(from: LateWaitFrom): LateWaits = if (startsFrom == from) this else copy(from = from)

    companion object {
        /** 存着的时长是 null (「按以往的更新速度」) 时等几小时 */
        private const val PAST_PACE_HOURS = 6

        const val DEFAULT_BT = 24
        const val DEFAULT_DRIVE = 24
        const val DEFAULT_WEB = 6

        /** [category] 那一类出厂的一档 (小时) */
        fun defaultOf(category: SourceCategory): Int = when (category) {
            SourceCategory.BT -> DEFAULT_BT
            SourceCategory.DRIVE -> DEFAULT_DRIVE
            SourceCategory.WEB -> DEFAULT_WEB
        }
    }
}

/**
 * 在电视上先弹确认的几类操作: 「操作前确认」里一类一个开关 (见 [SubscribeConfirms]), 都是丢东西的 (取消订阅、删除下载);
 * 确认上没有「不再询问」, 只在设置里关.
 */
enum class SubscribeConfirmKind {
    /** 取消订阅 (菜单里、订阅详情里点的; 这台设备上改收藏接上联动的那一下不论开没开都问, 见产品设计规则 12): 确认上写没下完的停下、已下载的留着; 关着时直接取消、保留下载 */
    UNSUBSCRIBE,

    /** 删除下载 (订阅详情里长按一集删除): 关着时直接删 */
    DELETE,
}

/** 「操作前确认」: 各类操作 ([SubscribeConfirmKind]) 要不要先弹确认, 默认都要. 一类关掉不牵连别的类. */
@Serializable
data class SubscribeConfirms(
    val unsubscribe: Boolean = true,
    val delete: Boolean = true,
) {
    operator fun get(kind: SubscribeConfirmKind): Boolean = when (kind) {
        SubscribeConfirmKind.UNSUBSCRIBE -> unsubscribe
        SubscribeConfirmKind.DELETE -> delete
    }

    /** [kind] 这一类改成 [on], 别的类不动 */
    fun with(kind: SubscribeConfirmKind, on: Boolean): SubscribeConfirms = when (kind) {
        SubscribeConfirmKind.UNSUBSCRIBE -> copy(unsubscribe = on)
        SubscribeConfirmKind.DELETE -> copy(delete = on)
    }

    /** 开着的几类, 按 [SubscribeConfirmKind] 的先后 */
    val enabled: List<SubscribeConfirmKind> get() = SubscribeConfirmKind.entries.filter { this[it] }

    companion object {
        /** 各类都先确认 (默认) */
        val All = SubscribeConfirms()

        /** 各类都不确认 */
        val None = SubscribeConfirms(unsubscribe = false, delete = false)
    }
}
