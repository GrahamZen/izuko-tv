/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.subscription.TroubleKind

/** 一集的阶段 (产品设计 §10 J7, 从上往下第一条成立的), 给人看的. 不存, 每次照记录与下载那边的事实现算, 不拿来做决定 */
enum class EpisodeStage {
    /** J7.1 还没播出 */
    NOT_AIRED,

    /** J7.2 出了问题: 断更 (J4) 或这一集订阅的请求下不成 (J6) 还没解决 (本机另有下好的旧份也是它), 见 [EpisodeStatus.problem] */
    PROBLEM,

    /** J7.3 这一集订阅的请求在下或在排队 (换资源时也是, 旧份还在也是) */
    DOWNLOADING,

    /** J7.4 要下 (J2), 被整机的事挡着还没交给下载那边: 「等待下载 · 原因」, 见 [EpisodeStatus.hold] */
    HELD,

    /** J7.5 本机有下好的一份 (下载那边还没读出来时记录是交付的也是它; 盘没接上见 [EpisodeStatus.unplugged]) */
    DOWNLOADED,

    /** J7.6 交付过, 下载那边已经读出来、本机没有下好的一份 (不再自动下; 要再下在订阅里要它) */
    DELETED,

    /** J7.7 记录是跳过: 写「不下载」 */
    SKIPPED,

    /** J7.8 这一集不下 (不下载的作品, 或自动下载的作品里打开下载时没勾的已播出集), 用的那一路上有了 */
    AVAILABLE,

    /** J7.9 有版本, 用的那一路上还没有 */
    WAITING,

    /** J7.10 这部还没有版本 */
    NO_VERSION,
}

/** 订阅下的一份怎么下不成的 (J6, 下载那边 D6 报的) */
enum class FailWhy {
    /** BT 建好 30 分钟还没拿到种子信息 */
    NO_INFO,

    /** 应用开着时好一阵没进度 (订阅的 BT 照设置「BT 下载停滞时限」, 判的那一档见 [EpisodeProblem.stalledAfterHours]; 网盘与在线 30 分钟) */
    STUCK,

    /** 建了几次都建不成, 或下到一半出错 */
    FAILED,

    /** BT 种子里没有这一集的文件 (没写集数的整包, 真有几集拿到种子信息才知道) */
    NO_FILE,

    /** 你要的旧集在用的那一路上没有, 别的版本有而不满足偏好 (J2.4) */
    NOT_ON_VERSION,

    /** 你挑的那条资源手里没有 (重启后) 而取不回来: 它所在的源停用、删掉了, 或连着 3 次没取成 (产品设计 7.1b) */
    RELEASE_GONE,

    /** 建的时候视频服务器拒绝这个地区 (换了新地址还被拒, 见 DownloadRejection.REGION_DENIED) */
    REGION_DENIED,

    /** 建的时候视频服务器拒绝访问 (401 / 没写明原因的 403) */
    FORBIDDEN,

    /** 建的时候视频链接已失效 (404 / 410) */
    LINK_GONE,

    /** 建的时候视频服务器的证书不受这台设备信任 */
    CERT_UNTRUSTED,
}

/** 这一集现在不让查的原因 (该看的时刻到了也先不看) */
sealed interface LookHold {
    /** 用的那一路所在的站被拦, 冷却到 [untilMillis] */
    data class Cooling(val untilMillis: Long) : LookHold

    /** 这个站这一小时的次数用完了 (留给用户按的), [untilMillis] 起能查 */
    data class SiteBudget(val untilMillis: Long) : LookHold

    /** 设备忙 (播放页在眼前、没网、内存低) */
    data class Busy(val reason: String) : LookHold
}

/**
 * 这一集订阅的那一份 (下载那边读到的). [progress] 是算这一轮时的进度 (协调器只在下载的样子变了时重算, 不跟着进度走; 要实时的进度直接读缓存).
 *
 * @property lineageKey 这一份实际是从哪一路下的 (版本的键): 建它的那条请求记的那一路 (用的那一路上查到的那一条; 换了版本、重启以后还是原来那一路);
 *   替你挑的、你挑的为 null. 界面跟整部此刻的版本比, 不一样的标「其他版本」, null 不标
 */
data class EpisodeDownload(
    val mediaId: String,
    val progress: Float,
    val totalBytes: Long,
    val finished: Boolean,
    val bt: Boolean,
    /** BT 还在等种子信息 (拿到之前不知道多大) */
    val awaitingInfo: Boolean,
    /** 因为空间不够停着 */
    val pausedForSpace: Boolean,
    /** 用户在缓存页里暂停着 (不是空间不够、不是给播放让路) */
    val pausedByUser: Boolean = false,
    val lineageKey: String? = null,
)

/** 另找、替你挑到了哪一步 (R6.8; 给通知 N3) */
enum class SearchState {
    /** 在所有来源里找着, 还没找完过 */
    LOOKING,

    /** 找到了一条, 照它下这一集 (自动下载的断更、下不成, J5.1 / J6.2) */
    FOUND,

    /** 找完了, 别的版本也还没有 (照 J3.2 的节奏再找) */
    NONE,

    /** 找完了, 别的版本有、只是不满足偏好: 不替你挑 (照 J3.2 的节奏再找, 你可以自己挑一条) */
    OUTSIDE_PREFERENCE,

    /** 不另找 (断更只通知的 J5.2: 不下载的作品, 或「当前版本断更时」选了「只通知」; 你挑的资源下不成 J6.4) */
    NOT_SEARCHED,
}

/** 别的版本已经有这一集 (J5.2): 「播放第 N 集」从那一路 [lineage] (名字 [label]) 播, 只显示、不改订阅 */
data class OtherVersion(val lineage: PlaybackLineage, val label: String)

/**
 * 断更 (J4) 时用的那一路的来源怎么了: 通知 (N3) 正文与订阅详情照它多写一句. 停用、删掉照此刻的样子 (启用回来那句就没了);
 * 都不是时才看判的时候来源打不开没有.
 */
enum class LateSource {
    /** J4.2: 判断更时这一路的来源打不开 (最近 1 小时别的数据源答上来过) */
    UNREACHABLE,

    /** 这一路的数据源还在数据源列表里, 停用了 (J4.4) */
    DISABLED,

    /** 这一路的数据源已经从数据源列表里删掉了 (J4.4) */
    REMOVED,
}

/**
 * 一集的问题 (R6.7; 阶段 [EpisodeStage.PROBLEM], 通知 N3).
 *
 * @property kind 断更 (J4) / 下不成 (J6)
 * @property sinceMillis 从什么时候起
 * @property failWhy 下不成的原因
 * @property stalledAfterHours 下不成是订阅的 BT 照设置判的没进度时, 判的那一档时限 (小时, 事后改了设置照旧); 别的为 null
 * @property userPicked 这一集的资源是你挑的 (J6.4: 不换, 那一份留着接着等)
 * @property keptCopy 这一集原来交付过的那份还在 (J6.4: 原来下载的版本仍保留)
 * @property leftDownloading 判下不成的那一份 (停滞: 没进度、拿不到种子信息) 此刻还在接着下、没下完: 你挑的 (J6.4) 留着等; 照版本取的、替你挑的
 *   找到替换以前不撤 (J6.2)。有进度照常下好、交付, 交付了提醒自然消失. 照此刻现算
 * @property lateSource 断更时用的那一路的来源怎么了 (见 [LateSource]); 不是断更、来源没事为 null
 * @property search 另找到哪一步
 * @property elsewhere J5.2 断更只通知的作品, 存着的版本列表看得出别的版本已经有这一集: 那一路; 没有为 null
 * @property expectedAtMillis 这一集预计更新的时刻 (T10a; 断更从它算); 没有为 null
 */
data class EpisodeProblem(
    val kind: TroubleKind,
    val sinceMillis: Long,
    val failWhy: FailWhy? = null,
    val stalledAfterHours: Int? = null,
    val userPicked: Boolean = false,
    val keptCopy: Boolean = false,
    val leftDownloading: Boolean = false,
    val lateSource: LateSource? = null,
    val search: SearchState = SearchState.NOT_SEARCHED,
    val elsewhere: OtherVersion? = null,
    val expectedAtMillis: Long? = null,
)

/**
 * 一集现在的样子 ([stage] 照事实现算).
 *
 * @property problem [EpisodeStage.PROBLEM] 时的问题
 * @property hold [EpisodeStage.HELD] 时挡着的整机的事
 * @property download 这一集订阅的那一份; 没有为 null
 * @property unplugged [EpisodeStage.DOWNLOADED] 而那一份所在的盘没接上 (「已下载 · 存储设备未连接」)
 * @property wanted J2 说要下
 * @property userPicked 这一集的资源是你挑的 (R6.4)
 * @property dueMillis 下一次去查这一集的时刻 (只在还在用的那一路上查它时有); 不是这一集该有的时刻 (那个是 [expectedAtMillis])
 * @property expectedAtMillis 这一集在用的那一路上预计更新的时刻 (T10a): 「已 N 小时未更新」从它算. 没有用的那一路、没写播出日期的为 null
 * @property lateAtMillis 到了这一刻用的那一路还没有这一集就判断更 (J4): 同 [expectedAtMillis], 只在还等着、到时会判的集有 (这一路成了用的那一路以前播出的、
 *   你亲手要的、已经判了的、没播出的不判, 为 null)
 * @property searchedWhenLate 这一集判断更时应用会为它在所有来源里另找 (J5.1); 只通知的 (J5.2) 为 false
 * @property lookHold 现在不让查的原因
 * @property tracked 在盯新剧集的那一批里 (照当前用户档的进度)
 * @property availableAtMillis 用的那一路上查到这一集的时刻 (R6.6); 还没查到为 null
 * @property watchableAtMillis 这一集能看了的时刻 (T13, 新剧集通知照它): 自动下载的作品要交付了 (本机有下好的一份), 不下载的要用的那一路上查到了;
 *   不能看为 null; 时刻不知道 (别处下好的) 为 0
 * @property deadMediaIds R6.5 失效的资源 (单集选资源的列表上标「失效」)
 * @property deadHashes R6.5 失效的那几条的种子 (infohash): 别的站上同一个种子的那条在列表上也标「失效」
 * @property copies 本机这一集的各份 (谁建的都在)
 * @property otherVersionOnly 交付过, 而本机下好的各份都不是此刻用的那一路的 (O5a): 下载管理里勾上它按「下载」照当前版本再下一份, 原来那份留着
 * @property byAiring [EpisodeStage.AVAILABLE] 是照「播出后」通知算的 (到了首发时刻或在全站最新列表里出现了, 没查过用的那一路上有没有):
 *   界面写「已播出」不写「可播放」, 新剧集通知写可能还没有能播的资源. 到了首发时刻而资源大概还没出的 [watchableAtMillis] 为 null (还不算能看)
 * @property missingOnRoute 不下的集 [EpisodeStage.WAITING], 而用的那一路上已经有更后面的集: 这一路多半不会再补它, 界面写「当前版本未找到」不写「等待更新」
 */
data class EpisodeStatus(
    val episodeId: Int,
    val sort: String,
    val stage: EpisodeStage,
    val problem: EpisodeProblem? = null,
    val hold: DeviceHold? = null,
    val download: EpisodeDownload? = null,
    val unplugged: Boolean = false,
    val wanted: Boolean = false,
    val userPicked: Boolean = false,
    val dueMillis: Long? = null,
    val expectedAtMillis: Long? = null,
    val lateAtMillis: Long? = null,
    val searchedWhenLate: Boolean = false,
    val lookHold: LookHold? = null,
    val tracked: Boolean = false,
    val availableAtMillis: Long? = null,
    val watchableAtMillis: Long? = null,
    val deadMediaIds: Set<String> = emptySet(),
    val deadHashes: Set<String> = emptySet(),
    val copies: List<EpisodeCopy> = emptyList(),
    val otherVersionOnly: Boolean = false,
    val byAiring: Boolean = false,
    val missingOnRoute: Boolean = false,
)

/**
 * 本机一集的一份 (见 [EpisodeStatus.copies]): [cacheId]、谁建的 [owner]、哪一条资源、下完没有、进度与大小 (不知道为 0)、所在的盘读不读得到.
 */
data class EpisodeCopy(
    val cacheId: String,
    val owner: CopyOwner,
    val mediaId: String,
    val finished: Boolean,
    val progress: Float,
    val totalBytes: Long,
    val readable: Boolean,
)

/** 一份是谁建的 */
enum class CopyOwner {
    /** 这一次订阅 (只能在订阅里取消、删除, D7) */
    THIS_SUBSCRIPTION,

    /** 这一部上一次 (取消前) 的订阅 */
    EARLIER_SUBSCRIPTION,

    /** 用户自己建的、播放时缓存的 */
    OTHER,
}

/**
 * 一部订阅着的作品现在的样子.
 *
 * @property toDownload 记了要、还没交付、已经播出的集数 (N1「自动下载 N 集及新剧集」)
 * @property nextLookMillis 下次看这一部的时刻; 不用看为 null
 * @property progressSynced 这个进程里从 bgm 对过这一部的看过进度 (取不成的照本机的, 也算对过); 对过之前不发新剧集通知
 * @property airedOnly 照「播出后」通知、不在后台为它选版本 (「不下载作品的新集通知」选了「播出后」、下载关着、没有你亲手要下的集):
 *   订阅详情的版本那行不写「找到后自动选择」
 */
data class SubjectStatus(
    val subjectId: Int,
    val episodes: List<EpisodeStatus>,
    val toDownload: Int = 0,
    val nextLookMillis: Long? = null,
    val progressSynced: Boolean = false,
    val airedOnly: Boolean = false,
)

/**
 * 整个订阅现在的样子 (调度现算, 界面与通知读它).
 *
 * @property deviceHold 整机为什么停着 (E11), 带 [deviceHoldSinceMillis]; 没停着为 null
 * @property nextWakeMillis 调度下次醒的时刻
 * @property roundsRun 这个进程里跑了几轮, [lastRoundAtMillis] 最近一轮的时刻
 * @property unreachableSinceMillis 数据源都连不上 (E11) 从这一刻起: 有要查的而所有数据源都没答上来; 答上来过为 0
 */
data class SubscriptionStatus(
    val subjects: Map<Int, SubjectStatus> = emptyMap(),
    val deviceHold: DeviceHold? = null,
    val deviceHoldSinceMillis: Long = 0,
    val nextWakeMillis: Long? = null,
    val roundsRun: Int = 0,
    val lastRoundAtMillis: Long? = null,
    val unreachableSinceMillis: Long = 0,
)
