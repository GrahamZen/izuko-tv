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
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.encodedKey
import me.him188.ani.app.domain.media.selection.VersionMismatch
import me.him188.ani.app.domain.media.selection.category
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/*
 * 一部订阅着的作品记着的 (产品设计 subscription-design.md §7.1 记录表; 怎么存见 [SubscriptionRecordStore]), 整台电视一份:
 * - [Subscription]: R1 订上时刻、R2 类、R5 下载开关与 R5a、R6 每集记录 ([EpisodeRecord])、R7 已查到版本里看过没有;
 * - [SubjectSelection]: R3 版本方式与 R4 用的那一路 ([SubscribedVersion]; R8 这一路最近几集晚了多久在 [PickedVersion.recentLags])、
 *   R9 选版本是谁要的.
 * 看到哪 (看过没有、追平没有) 不存, 照当前用户档的进度读.
 */

/** 版本是哪一种 (R3, 产品设计 T5) */
@Serializable
enum class VersionMode {
    /** 自动: 用的那一路是照版本偏好挑的 ([SubscribedVersion.auto]). 订上时都是它 */
    AUTO,

    /** 指定: 你在版本列表里选的 ([SubscribedVersion.pinned]); 只在你改时换 (J1.4) */
    PINNED,
}

/**
 * 定下的一个版本 (R4 用的那一路).
 *
 * @property lineage 跟的是哪一路 (main 的播放线索; 同一路的资源顺着它找)
 * @property label 给人看的名字 (字幕组、分辨率, 或分享文件夹、线路)
 * @property lagMillis 这一路通常比播出晚多久 (毫秒): [recentLags] 的中位数 (rules.LookTimes.usualLagOf); 不知道为 0
 * @property recentLags R8 这一路最近几集各比播出晚多久 (毫秒, 早的按 0; 旧的在前, 至多 rules.LookTimes.RECENT_LAGS 个): 定下时照版本列表里它最近几集的
 *   发布时刻, 之后每查到一集记一个 (E2)
 * @property pickedAtMillis 这一路成了用的那一路的时刻 (J4 只判这以后播出的集); 重挑挑回同一路不改
 * @property chosenAtMillis 选版本最近一次挑定它的时刻 (重挑挑回同一路也改): J1.2 / J1.3 / R9 照 [chosenAt] 比; 0 = 没另记
 */
@Serializable
data class PickedVersion(
    val lineage: PlaybackLineage,
    val label: String,
    val lagMillis: Long = 0,
    val pickedAtMillis: Long = 0,
    val recentLags: List<Long> = emptyList(),
    val chosenAtMillis: Long = 0,
) {
    /** 认版本用的键 (同一路线索同一个键) */
    val key: String get() = lineage.encodedKey()

    /** 选版本最近一次挑定它的时刻 (没另记的照 [pickedAtMillis]) */
    val chosenAt: Long get() = maxOf(chosenAtMillis, pickedAtMillis)

    /** 类别 (界面上写的 BT / 网盘 / 在线), 照线索的种类 */
    val kind: SourceCategory get() = lineage.category
}

/**
 * 没有版本 (R4「还没有」): 为什么 [reason] (查完了没有满足版本偏好的 ([MissReason.NO_MATCH]), 或该开播了还没有能查的集), [atMillis] 记下的时刻.
 * 查完没有的记清楚是哪一种 (界面照这几样写一句为什么, 见 ui-tv 的 TvSubscribeMissReasons.kt):
 * - [others]: 不满足偏好的版本几个, 差在哪 [mismatches] (几个版本合起来), 简短写法 [found] (分辨率, 没有写名字; 至多 3 个, 如「720P」);
 * - [excluded]: 整个被选源器排除的版本几个, 为什么 [excludedBy];
 * - 都没有: 没有找到任何版本.
 * [waiting] = 不告诉: 首播后两天内还在等资源 (E4), 没有能查的集而订阅的提示说过为什么的也是 (见 rules.unlistedToldAtOf).
 * [sinceMillis] = 这一回没有版本从哪一刻起 (一直没有时补查改写 [atMillis], 它不变); [toldAtMillis] = 告诉的那一刻 (不再 [waiting] 的第一次, N2 的时间;
 * 还在等时为 0).
 */
@Serializable
data class VersionMiss(
    val atMillis: Long,
    val found: List<String> = emptyList(),
    val waiting: Boolean = false,
    val reason: MissReason = MissReason.NO_MATCH,
    val sinceMillis: Long = atMillis,
    val others: Int = 0,
    val mismatches: Set<VersionMismatch> = emptySet(),
    val excluded: Int = 0,
    val excludedBy: Set<MissExclusion> = emptySet(),
    val toldAtMillis: Long = 0,
)

/** 整个被排除的版本为什么被排除 (见 [VersionMiss.excludedBy]; 选源器的原因合成几种给人看的) */
@Serializable
enum class MissExclusion {
    /** 没有字幕 */
    NO_SUBTITLE,

    /** 字幕组在排除的那一列里 */
    GROUP,

    /** 标题里有排除的词 */
    TITLE,

    /** 认成了别的季、别的作品 (条目名对不上、续作、系列里别的一部、播出前就发了的) */
    OTHER_WORK,

    /** 别的 (认不出集数、播放器放不了…) */
    OTHER,
}

/** 为什么没有版本 (见 [VersionMiss.reason]); 后三种是首播日期过了还没有能查的集 (照 Bangumi 的条目与分集), 查不了 */
@Serializable
enum class MissReason {
    /** 查完了, 没有满足版本偏好的 */
    NO_MATCH,

    /** Bangumi 上还没有这部作品的正片分集 */
    NO_EPISODES,

    /** 连载中, Bangumi 上的正片分集都还没写播出日期 (不知道哪一集播出了) */
    UNDATED,

    /** 本地没有这部作品的分集, 从 Bangumi 也没取到 (连不上、超时) */
    UNREAD,
}

/**
 * 一部作品的版本 (R3 版本方式、R4 用的那一路). 用的那一路只在你改时换 (O7); 断更、资源下不成, 应用只为那一集另找 (J5、J6).
 *
 * @property mode R3: 订上时是自动, 之后只在你改 (O7) 时变
 * @property auto 自动挑的那一路 (只在 [VersionMode.AUTO] 时有: 指定时不备); 还没挑到为 null
 * @property pinned 你指定的 (只在 [VersionMode.PINNED] 时有)
 * @property miss 选版本查完了也定不下 ([auto] 还没有); 挑到了清掉
 * @property createdAtMillis 建这一份的时刻 (那次订阅订上的时刻)
 * @property updatedAtMillis 最后一次改的时刻
 */
@Serializable
data class SubscribedVersion(
    val mode: VersionMode = VersionMode.AUTO,
    val auto: PickedVersion? = null,
    val pinned: PickedVersion? = null,
    val miss: VersionMiss? = null,
    val createdAtMillis: Long = 0,
    val updatedAtMillis: Long = createdAtMillis,
) {
    /** 版本定下了 (有了自动选的或指定的), 或选版本查完了也定不下 */
    val decided: Boolean get() = auto != null || pinned != null || miss != null

    /** R4 用的那一路: 指定的 → [pinned]; 自动 → [auto]; 那一种还没有为 null */
    val inUse: PickedVersion?
        get() = when (mode) {
            VersionMode.PINNED -> pinned
            VersionMode.AUTO -> auto
        }
}

/**
 * R5 下载开关与 R5a.
 *
 * @property on 自动下载 (开着) / 不下载
 * @property onAtMillis 最近一次打开的时刻: 这以后播出的集都下 (J2.5)
 * @property airedUnread R5a: 打开下载时分集表还读不出来, 已播出那一批还没定 (先照之后播出的下, 读到了照 O3 定那一批, E14)
 * @property airedBy R5a 时打开下载的是谁 ([AiredBy]): 读到分集表时只在那个用户档里、照那一刻「下载已看剧集」的勾补定 (E14); 不是 R5a 为 null
 * @property airedTouched R5a 时你在选集弹窗里勾上、去掉勾的集 (保存时分集表读不出来, 当场照你的勾记下了): 读到分集表时不补它们 (E14), 只补别的
 */
@Serializable
data class DownloadSwitch(
    val on: Boolean = false,
    val onAtMillis: Long = 0,
    val airedUnread: Boolean = false,
    val airedBy: AiredBy? = null,
    val airedTouched: Set<Int> = emptySet(),
)

/**
 * R5a 打开下载的那一刻: 哪个用户档 [profileId] (照它的进度补定那一批; 这个档被删了照读到分集表时的档)、「下载已看剧集」勾没勾 [includeWatched]
 */
@Serializable
data class AiredBy(val profileId: Int, val includeWatched: Boolean)

/** 一集的状态 (R6.1–R6.3) */
@Serializable
enum class EpisodeState {
    /** R6.1 要: 你明确要下这一集 (订上或打开下载时勾着的已播出集、不下载的作品里要的集) */
    WANT,

    /** R6.1a 要 (换): 这一集已经有下好的一份, 要照新挑的那条换掉它 (换资源 O10); 新的那一份下好了才算交付 */
    REPLACE,

    /** R6.2 跳过: 不自动下 */
    SKIP,

    /** R6.3 交付 (T12): 本机出现过下好的一份, 不再自动下 (那一份后来删了、盘拔了都不改) */
    DELIVERED,
}

/**
 * R6.4 一条资源: [mediaId] (在源 [sourceId] 上), [atMillis] 定下的. 当前请求 ([EpisodeRequest]) 的目标 (你挑的, O10) 或它另找到的 (替你挑的, E6) 都是这个样子.
 * [fileInTorrent] 是你在「更换资源」里指定的种子里的那个文件 (种子里的完整路径; 交给下载那边照它取, 见 DownloadRequest.fileInTorrent); 没指定为 null
 */
@Serializable
data class EpisodeMedia(val mediaId: String, val sourceId: String, val atMillis: Long, val fileInTorrent: String? = null)

/**
 * R6.6 用的那一路 ([lineageKey]) 上查到的这一集 [mediaId]; [atMillis] 是交出它的那次查询的时刻 (重启后照它认回来);
 * [sourceId] 是这一路平时问的那个站没答上来、这一路在别的站上查到的那个站 (J4.1; 重启后手里没有那条资源时到那个站再取), 平时那个站查到的为 null
 */
@Serializable
data class FoundMedia(val mediaId: String, val lineageKey: String, val atMillis: Long, val sourceId: String? = null)

/** R6.7 问题的两种 */
@Serializable
enum class TroubleKind {
    /** 断更 (J4) */
    LATE,

    /** 下不成 (J6) */
    FAILED,
}

/**
 * R6.7 当前请求的问题, 从 [sinceMillis] 起 (同一请求里换了一条又下不成的照第一次判的时刻); 解决了清掉 (J4.5、J4.6、J6.6), 跟着请求结束, 重启本身不清.
 *
 * @property lineageKey 断更: 在哪一路上 (那一路是此刻用的那一路、按此刻的断更等待时间到了预计更新时刻才显示, 7.1a、J4.8)
 * @property unreachable 断更: 这一路的源没答上来、照 J4.2 当成没有的 (通知里写来源暂时打不开)
 * @property mediaId 下不成: 那一份的资源
 * @property failWhy 下不成: 原因
 * @property stalledAfterHours 下不成是订阅的 BT 照设置判的没进度时, 判的那一档时限 (小时); 别的为 null
 */
@Serializable
data class EpisodeTrouble(
    val kind: TroubleKind,
    val sinceMillis: Long,
    val lineageKey: String? = null,
    val unreachable: Boolean = false,
    val mediaId: String? = null,
    val failWhy: FailWhy? = null,
    val stalledAfterHours: Int? = null,
)

/**
 * R6.8 替你挑的进度 (在所有来源里为这一集找, J3.2): 从 [sinceMillis] 起要找, 上次找完、没找到在 [lookedAtMillis] (没找完过为 0);
 * 源都没答上来的 [retryAtMillis] 以后再来 (J3.3; 没有为 0); 上次找完时别的版本有、只是不满足偏好的 [outsidePreference] 为 true (不替你挑, 通知你).
 * 记在当前请求上, 找到了清掉.
 */
@Serializable
data class EpisodeSearch(val sinceMillis: Long, val lookedAtMillis: Long = 0, val retryAtMillis: Long = 0, val outsidePreference: Boolean = false)

/**
 * 7.1b 查到的、你挑的那条手里没有 (重启后) 时取回的样子: 连着没取成 [failures] 次, [retryAtMillis] 以后再取
 */
@Serializable
data class Refetch(val failures: Int, val retryAtMillis: Long)

/**
 * 7.1b 一集的当前请求: 此刻在办的那一件事. 只有换了目标的操作开新请求 (O10 你挑、O10a 改回自动、取消以后再要、O7 换版本时你挑的那条判过下不成的;
 * 照版本取的请求在用的那一路这一次选定的时刻变了、它那一份不在动时由引擎重开), 开了新请求旧的就结束, 旧请求上的东西不再算.
 *
 * @property id 编号: 你开的是开的那一刻, 引擎记下的「照版本取」为 0. 交给下载那边时带着它 (编号变了同一条资源也算新的一回, D1)
 * @property chosenAt 开的时候用的那一路这一次选定的时刻 ([PickedVersion.pickedAtMillis]; 还没有版本为 0): 照版本取的照它认换没换版本 (你挑的不看它)
 * @property pick R6.4 你挑的 (这个请求的目标); 为 null 照订阅的版本取
 * @property found R6.6 这个请求在它那一路上查到的
 * @property appPick R6.4 这个请求替你挑的 (另找到的)
 * @property search R6.8 这个请求替你挑的进度
 * @property trouble R6.7 这个请求的问题
 * @property refetch 查到的、你挑的那条手里没有时取回的样子; 没在取回为 null
 */
@Serializable
data class EpisodeRequest(
    val id: Long = 0,
    val chosenAt: Long = 0,
    val pick: EpisodeMedia? = null,
    val found: FoundMedia? = null,
    val appPick: EpisodeMedia? = null,
    val search: EpisodeSearch? = null,
    val trouble: EpisodeTrouble? = null,
    val refetch: Refetch? = null,
) {
    /** 引擎的「照版本取」, 什么都还没记下 (不用存: 用到时当作这一刻的照版本取) */
    val isBare: Boolean get() = this == EpisodeRequest(chosenAt = chosenAt)

    /** 7.1b 请求被取消 (O6、O4、O3 去勾) 以后还留着的: 还在盯的集的查到的与断更 (不下载的作品也提醒断更); 别的都不再算. 什么都不剩为 null */
    fun ended(): EpisodeRequest? =
        EpisodeRequest(chosenAt = chosenAt, found = found, trouble = trouble?.takeIf { it.kind == TroubleKind.LATE }).takeUnless { it.isBare }
}

/**
 * R6 一集的记录 (只记有话要说的集; 没有记录的照 J2 算要不要).
 *
 * @property state R6.1–R6.3
 * @property dead R6.5 这一集失效的资源 (下不成换掉的那几条; 不清, 不跟请求走)
 * @property deadHashes R6.5 应用挑的那几条下不成时它们的种子 (infohash; 不清): 别的站上同一个种子也不再替你挑, 不管这一次查回来的里有没有原来那条
 * @property request 7.1b 当前请求 (R6.1a 要换掉的、R6.4 你挑的与替你挑的、R6.6 查到的、R6.7 问题、R6.8 替你挑的进度都在它上面); 没有为 null
 */
@Serializable
data class EpisodeRecord(
    val state: EpisodeState? = null,
    val dead: Set<String> = emptySet(),
    val deadHashes: Set<String> = emptySet(),
    val request: EpisodeRequest? = null,
) {
    /** 什么都没记 (这一集的记录可以去掉) */
    val isEmpty: Boolean get() = this == Empty

    /** 当前请求换成 [next] (什么都还没记下的照版本取不存) */
    fun withRequest(next: EpisodeRequest?): EpisodeRecord = copy(request = next?.takeUnless { it.isBare })

    companion object {
        val Empty = EpisodeRecord()
    }
}

/** R7: 这部在「已查到版本」里还没看过, 有了版本 (E3) 在 [atMillis] */
@Serializable
data class VersionNews(val atMillis: Long)

/**
 * 一部订阅着的作品记着的 (整台电视一份).
 *
 * @property subscribedAtMillis R1 在这台设备上订上的时刻 (从别的设备同步来的是同步过来的那一刻): 认是不是同一次订阅 (取消再订是新的一次; 下载监督的归属照它),
 *   新剧集、已完结这些通知与盯哪几集都从它算起
 * @property actedAtMillis R1b 见 [actedAt]; 与 [subscribedAtMillis] 一样时为 null
 * @property subscribedBy R1a 谁订的: 这台设备上的用户档编号, 只用来定跟手机同步哪几部 ([SubscriptionSync]); 没记过的 (旧版本订的) 为 null
 * @property finished R2 类: 订上时是已完结的 (只用来定订上时下载开关的初始值, T3)
 * @property download R5 下载开关、R5a
 * @property news R7: 还在「已查到版本」里、没看过 (看过了、还没有版本为 null)
 * @property episodes R6 每集记录 (集 → [EpisodeRecord]; 没有的集照 J2 算)
 */
@Serializable
data class Subscription(
    val subscribedAtMillis: Long,
    val subscribedBy: Int? = null,
    val finished: Boolean = false,
    val download: DownloadSwitch = DownloadSwitch(),
    val news: VersionNews? = null,
    val episodes: Map<Int, EpisodeRecord> = emptyMap(),
    val actedAtMillis: Long? = null,
) {
    /**
     * R1b 按下订阅的那一刻: 从别的设备同步来的是在那台上按的 (那台的钟), 总比上一次取消晚. 只用来跟别的设备比先后 ([SubscriptionSync]) 与排列表的先后
     */
    val actedAt: Long get() = actedAtMillis ?: subscribedAtMillis

    /** 第 [episodeId] 集的记录; 没有为空的 */
    fun episode(episodeId: Int): EpisodeRecord = episodes[episodeId] ?: EpisodeRecord.Empty
}

/**
 * 一部订阅着的作品整机记着的版本那一份: R3 / R4 [version] (T6 用的那一路) 与 R9 [request] (要挑版本的这一次是谁、什么时候按的; 选完清掉).
 * 订阅着的每一部都有一份, 不订了去掉 (见 [SubscriptionsState.normalized]).
 */
@Serializable
data class SubjectSelection(
    val version: SubscribedVersion,
    val request: SelectionRequest? = null,
)

/**
 * 一部在整机上结束的订阅: [atMillis] 取消的时刻, [version] 那时用的那一路 (指定的, 没有时自动挑的; 再订时版本列表里标「上次使用」),
 * [subscribedBy] 取消的是谁订的那一次 (同 [Subscription.subscribedBy]).
 */
@Serializable
data class Ended(val atMillis: Long, val version: PickedVersion? = null, val subscribedBy: Int? = null)

/** 订阅着的一部 (读的时候合成): 记着的 [subscription] 与版本那一份 [selection] */
data class SubscribedSubject(
    val subjectId: Int,
    val subscription: Subscription,
    val selection: SubjectSelection,
) {
    val version: SubscribedVersion get() = selection.version
    val subscribedAtMillis: Long get() = subscription.subscribedAtMillis
    val actedAt: Long get() = subscription.actedAt
    val download: DownloadSwitch get() = subscription.download

    /** R5 开着 (自动下载) */
    val autoDownload: Boolean get() = subscription.download.on
    val news: VersionNews? get() = subscription.news
    val episodes: Map<Int, EpisodeRecord> get() = subscription.episodes
}

/** 一部番的收藏状态与它的更新时间 (Bangumi 记的; 本地档是改的时刻), 收藏联动按它处理; [name] 是本地收藏里记着的名字 (没有为空) */
data class CollectionStatus(val subjectId: Int, val type: UnifiedCollectionType, val updatedAtMillis: Long, val name: String = "")

/**
 * 留着的新剧集通知 (按用户档记, 见 [SubscriptionProfileState.newEpisodes]): 它实际包含的集 [episodeIds] (同一批里后来能看了的并进来, 看过的去掉),
 * [atMillis] 是第一次发时的时刻 (通知的时间, 留着期间不变). 包含的集都看完才清掉; 留着时这部作品不给这个档发新的.
 * [finished] = 这一条是已完结通知 (产品设计 11.2): 包含的是此刻没看的全部正片, 正片都看完才清掉.
 */
@Serializable
data class NewEpisodeMark(val episodeIds: List<Int> = emptyList(), val atMillis: Long, val finished: Boolean = false)
